package one.yufz.hmspush.app.icon

import one.yufz.hmspush.app.prefs.AppPrefs
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class AnipIconRepositoryTest {
    private data class Icon(val name: String, val pkg: String, val image: Any, val color: Int?, val author: String?)

    private val requests = mutableListOf<String>()
    private val skipped = mutableListOf<String>()
    private val formats = mutableListOf<String>()
    private val direct = "https://example.org/icons.zip?key=1#test"
    private val mirror = "https://gh-proxy.com/https://github.com/org/repo/releases/latest/download"
    private val bundle = zip(
        "./app/manifest.json" to """{
            "root":{"format":"png","label":{"en":"Chat","ZH_cn":"微信","zh-Hant":"繁體"},"color":"#123abc","contributors":"A"},
            "alias":{"target":"root","format":"svg","label":"Alias","contributors":"B"},
            "leaf":{"target":"alias","label":" ","color":"#80010203","contributors":""},
            "broken":{"target":"unknown"},"a":{"target":"b"},"b":{"target":"a"},
            "missing":{"format":"png"},"invalid":{"format":"svg"},"../unsafe":{"target":"root"}
        }""",
        "app/res/root.png" to "png",
        "app/res/invalid.svg" to "bad",
        "game/manifest.json" to """{"game":{"format":"svg","color":"#bad"},"cross":{"target":"root"}}""",
        "game/res/game.svg" to "svg",
        "system/manifest.json" to """{"system":{"format":"png"}}""",
        "system/res/system.png" to "png"
    )

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { stream ->
            for ((name, body) in files) {
                stream.putNextEntry(ZipEntry(name))
                stream.write(body.toByteArray())
                stream.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun loader(first: ByteArray = bundle, locale: Locale = Locale.CHINA, failProbe: Boolean = false) = IconLoader(
        download = { url ->
            requests.add(url.toString())
            if (failProbe && requests.size == 1) throw IOException("HTTP 404")
            if (requests.size == (if (failProbe) 2 else 1)) first else bundle
        },
        decode = { format, data ->
            if (data.decodeToString() == "deep") throw StackOverflowError()
            check(data.decodeToString() != "bad")
            formats.add(format)
            Any()
        },
        create = ::Icon,
        legacy = { Icon(it.getString("appName"), it.getString("packageName"), Any(), null, null) },
        warn = { pkg, _ -> skipped.add(pkg) },
        locale = locale
    )

    @Test fun mirrorAndDigest() {
        val hash = MessageDigest.getInstance("SHA-256").digest(bundle).joinToString("") { "%02X".format(it) }
        val json = """{"downloadUrl":"anip-bundle-5a2a763.zip","sha256":"$hash"}"""
        val url = "$mirror/anip-release.json?key=1"
        loader(json.toByteArray()).load(url)
        assertEquals(listOf(url, "$mirror/anip-bundle-5a2a763.zip"), requests)
    }

    @Test fun staticDirectoryAndAbsoluteDownload() {
        for (base in listOf(mirror, "$mirror/")) {
            requests.clear()
            loader("""{"downloadUrl":"$direct"}""".toByteArray()).load(base)
            assertEquals(listOf("$mirror/anip-release.json", direct), requests)
        }
    }

    @Test fun rejectsWrongDigestBeforeDecoding() {
        val e = assertThrows(IllegalArgumentException::class.java) {
            loader("""{"downloadUrl":"bundle.zip","sha256":"123"}""".toByteArray()).load(mirror)
        }
        assertTrue(e.message!!.contains("SHA-256"))
        assertTrue(formats.isEmpty())
    }

    @Test fun directZipAndInheritance() {
        val icons = loader().load(" $direct ").associateBy { it.pkg }
        assertEquals(listOf(direct), requests)
        assertEquals(setOf("root", "alias", "leaf", "game"), icons.keys)
        assertEquals(listOf("png", "svg"), formats)
        val root = icons.getValue("root")
        assertEquals("微信", root.name)
        assertEquals(0xff123abc.toInt(), root.color)
        assertEquals("A", root.author)
        assertSame(root.image, icons.getValue("alias").image)
        assertEquals(Icon("Alias", "leaf", root.image, 0x80010203.toInt(), "B"), icons["leaf"])
        assertEquals("game", icons["game"]?.name)
        assertNull(icons["game"]?.color)
        assertEquals(setOf("broken", "a", "b", "missing", "invalid", "../unsafe", "cross"), skipped.toSet())
    }

    @Test fun detectsZipMagicAndLocalizes() {
        for ((tag, label) in mapOf("en-US" to "Chat", "fr" to "微信", "zh-Hant-TW" to "繁體")) {
            val icons = loader(locale = Locale.forLanguageTag(tag)).load("$mirror/icons.json")
            assertEquals(label, icons.single { it.pkg == "root" }.name)
        }
        assertEquals(3, requests.size)
    }

    @Test fun legacyArray() {
        val json = """  [{"appName":"Chat","packageName":"org.chat"},{"packageName":"../x"}]"""
        val icon = loader(json.toByteArray()).load("$mirror/old.json").single()
        assertEquals("org.chat", icon.pkg)
        assertEquals("Chat", icon.name)
        assertEquals(listOf("../x"), skipped)
    }

    @Test fun extensionlessLegacyFallback() {
        val url = "https://gist.githubusercontent.com/u/id/raw"
        val json = """[{"appName":"Chat","packageName":"org.chat"}]"""
        val icons = loader(json.toByteArray(), failProbe = true).load(url)
        assertEquals("org.chat", icons.single().pkg)
        assertEquals(listOf("$url/anip-release.json", url), requests)
    }

    @Test fun queryProxyZipFallback() {
        val query = "?url=https://example.org/icons.zip&key=1"
        val url = "https://proxy/$query"
        assertTrue(loader(failProbe = true).load(url).any { it.pkg == "root" })
        assertEquals(listOf("https://proxy/anip-release.json$query", url), requests)
    }

    @Test fun fallbackReleaseResolvesAgainstOriginalUrl() {
        val json = """{"schemaVersion":1,"downloadUrl":"icons.zip"}"""
        loader(json.toByteArray(), failProbe = true).load("$mirror/raw")
        assertEquals(listOf("$mirror/raw/anip-release.json", "$mirror/raw", "$mirror/icons.zip"), requests)
    }

    @Test fun unsupportedSchemaDoesNotRetryOrDownloadBundle() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            loader("""{"schemaVersion":2,"downloadUrl":"icons.zip"}""".toByteArray()).load(mirror)
        }
        assertTrue(error.message!!.contains("schemaVersion"))
        assertEquals(listOf("$mirror/anip-release.json"), requests)
    }

    @Test fun rejectsCompressedSvgAndEntityDeclarations() {
        val svg = "<!DOCTYPE svg><svg/>".toByteArray()
        validateSvg(svg)
        val compressed = ByteArrayOutputStream()
        GZIPOutputStream(compressed).use { it.write(svg) }
        assertThrows(IllegalArgumentException::class.java) { validateSvg(compressed.toByteArray()) }
        for (keyword in listOf("ENTITY", "EnTiTy")) {
            assertThrows(IllegalArgumentException::class.java) {
                validateSvg("<!DOCTYPE svg [<!$keyword x 'value'>]><svg/>".toByteArray())
            }
        }
    }

    @Test fun skipsDeeplyNestedSvg() {
        val data = zip(
            "app/manifest.json" to """{"deep":{"format":"svg"},"ok":{"format":"png"}}""",
            "app/res/deep.svg" to "deep",
            "app/res/ok.png" to "png"
        )
        assertEquals("ok", loader(data).load(direct).single().pkg)
        assertEquals(listOf("deep"), skipped)
    }

    @Test fun emptyLibraryFails() {
        assertThrows(IllegalArgumentException::class.java) {
            loader(zip("app/manifest.json" to "{}")).load(direct)
        }
    }

    @Test fun migratesOnlyDefaultUrls() {
        for (value in listOf(null, "  ", AppPrefs.LEGACY_DEFAULT_ICON_URL)) {
            assertEquals(AppPrefs.DEFAULT_ICON_URL, AppPrefs.effectiveIconUrl(value))
        }
        assertEquals(mirror, AppPrefs.effectiveIconUrl(" $mirror "))
    }
}
