package one.yufz.hmspush.app.icon

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.Log
import com.caverock.androidsvg.SVG
import one.yufz.hmspush.common.IconData
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

internal object AnipIconRepository {
    fun fetch(url: String): List<IconData> = IconLoader(
        download = ::downloadBytes,
        decode = ::decodeBitmap,
        create = ::IconData,
        legacy = { IconData.fromJson(it) },
        warn = { pkg, error -> Log.w("AnipIconRepository", "Skipping $pkg", error) }
    ).load(url)

    private fun decodeBitmap(format: String, bytes: ByteArray): Bitmap {
        if (format == "png") {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            require(options.outWidth in 1..512 && options.outHeight in 1..512) { "Invalid PNG dimensions" }
            return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)) { "Invalid PNG" }
        }
        validateSvg(bytes)
        val svg = SVG.getFromInputStream(bytes.inputStream())
        val width = svg.documentWidth
        val height = svg.documentHeight
        if (svg.documentViewBox == null && width > 0 && height > 0) {
            svg.setDocumentViewBox(0f, 0f, width, height)
        }
        svg.documentWidth = 96f
        svg.documentHeight = 96f
        return Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).also {
            svg.renderToCanvas(Canvas(it))
        }
    }
}

internal fun validateSvg(bytes: ByteArray) {
    require(!(bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte())) {
        "Compressed SVG is unsupported"
    }
    val xml = bytes.decodeToString(throwOnInvalidSequence = true)
    require('\u0000' !in xml && !xml.contains("<!ENTITY", ignoreCase = true)) {
        "Expected UTF-8 SVG without entity declarations"
    }
}

private const val MAX_BYTES = 32 * 1024 * 1024

private fun InputStream.readLimited(limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) return output.toByteArray()
        require(count <= limit - output.size()) { "Icon library exceeds size limit" }
        output.write(buffer, 0, count)
    }
}

private fun downloadBytes(request: URL): ByteArray {
    var url = request
    repeat(6) {
        require(url.protocol == "https" || url.protocol == "http") { "Expected an HTTP or HTTPS URL" }
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            connection.setRequestProperty("User-Agent", "HMSPush/ANIP")
            when (val status = connection.responseCode) {
                in 200..299 -> return connection.inputStream.use { it.readLimited(MAX_BYTES) }
                301, 302, 303, 307, 308 -> {
                    val location = connection.getHeaderField("Location") ?: throw IOException("Missing redirect URL")
                    url = URL(url, location)
                }
                else -> throw IOException("Icon download failed (HTTP $status)")
            }
        } finally {
            connection.disconnect()
        }
    }
    throw IOException("Too many icon download redirects")
}

private fun releaseUrl(url: URL): URL {
    val base = url.toExternalForm().substringBefore('#').substringBefore('?').trimEnd('/')
    return URL("$base/anip-release.json" + (url.query?.let { "?$it" } ?: ""))
}

private val packagePattern = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)*")
private val colorPattern = Regex("#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})")
private val zipMagic = byteArrayOf(0x50, 0x4b, 3, 4)

private fun JSONObject.text(key: String) = (opt(key) as? String)?.trim()?.takeIf { it.isNotEmpty() }

private fun String.parseColor(): Int? {
    if (!colorPattern.matches(this)) return null
    val value = substring(1).toLong(16).toInt()
    return if (length == 7) value or 0xff000000.toInt() else value
}

internal class IconLoader<B : Any, T : Any>(
    private val download: (URL) -> ByteArray,
    private val decode: (String, ByteArray) -> B,
    private val create: (String, String, B, Int?, String?) -> T,
    private val legacy: (JSONObject) -> T,
    private val warn: (String, Throwable) -> Unit,
    private val locale: Locale = Locale.getDefault()
) {
    fun load(input: String): List<T> {
        val original = URL(input.trim())
        if (original.path.endsWith(".json", true) || original.path.endsWith(".zip", true)) {
            return parse(original, download(original))
        }
        val manifest = releaseUrl(original)
        val bytes = try {
            download(manifest)
        } catch (_: IOException) {
            return parse(original, download(original))
        }
        return parse(manifest, bytes)
    }

    private fun parse(url: URL, bytes: ByteArray): List<T> {
        val icons = if (url.path.endsWith(".zip", true) || zipMagic.indices.all { bytes.getOrNull(it) == zipMagic[it] }) {
            bundle(bytes)
        } else {
            val json = bytes.decodeToString().removePrefix("\uFEFF").trimStart()
            if (json.startsWith("[")) readLegacy(JSONArray(json)) else release(url, JSONObject(json))
        }
        require(icons.isNotEmpty()) { "No valid icons found in the icon library" }
        return icons
    }

    private fun release(request: URL, manifest: JSONObject): List<T> {
        require(!manifest.has("schemaVersion") || manifest.optInt("schemaVersion", -1) == 1) {
            "Unsupported ANIP schemaVersion: ${manifest.opt("schemaVersion")}"
        }
        val path = requireNotNull(manifest.text("downloadUrl")) { "Missing ANIP downloadUrl" }
        // Resolve against the requested mirror, even if the manifest redirected to a CDN.
        val bytes = download(URL(request, path))
        manifest.text("sha256")?.let { expected ->
            val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            require(actual.equals(expected, true)) { "ANIP SHA-256 mismatch (expected $expected, got $actual)" }
        }
        return bundle(bytes)
    }

    private inline fun readEntry(pkg: String, read: () -> T): T? = try {
        // Package names become file names in HMS Core, including for legacy imports.
        require(packagePattern.matches(pkg)) { "Invalid package name" }
        read()
    } catch (e: StackOverflowError) {
        warn(pkg, e)
        null
    } catch (e: Exception) {
        warn(pkg, e)
        null
    }

    private fun readLegacy(array: JSONArray): List<T> = (0 until array.length()).mapNotNull { index ->
        val obj = array.optJSONObject(index)
        readEntry(obj?.opt("packageName") as? String ?: "") {
            legacy(requireNotNull(obj))
        }
    }

    private fun bundle(bytes: ByteArray): List<T> {
        val files = readBundleFiles(bytes)
        val decoded = mutableMapOf<String, B>()
        return listOf("app", "game").flatMap { category ->
            val manifestBytes = files["$category/manifest.json"] ?: return@flatMap emptyList()
            val manifest = JSONObject(manifestBytes.decodeToString())
            manifest.keys().asSequence().mapNotNull { pkg ->
                readEntry(pkg) {
                    val entry = resolve(manifest, pkg, locale)
                    val path = "$category/res/${entry.root}.${entry.format}"
                    val bitmap = decoded.getOrPut(path) {
                        decode(entry.format, requireNotNull(files[path]) { "Missing $path" })
                    }
                    create(entry.label ?: pkg, pkg, bitmap, entry.color?.parseColor(), entry.contributors)
                }
            }.toList()
        }
    }
}

private val bundlePath = Regex("(app|game)/(manifest\\.json|res/[^/]+\\.(png|svg))")

private fun readBundleFiles(bytes: ByteArray): Map<String, ByteArray> {
    val files = mutableMapOf<String, ByteArray>()
    ZipInputStream(bytes.inputStream()).use { zip ->
        var remaining = MAX_BYTES
        while (true) {
            val entry = zip.nextEntry ?: break
            val path = entry.name.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }.joinToString("/")
            val data = zip.readLimited(remaining)
            remaining -= data.size
            if (!entry.isDirectory && bundlePath.matches(path)) files[path] = data
        }
    }
    return files
}

private data class ResolvedIcon(
    val root: String,
    val format: String,
    val label: String?,
    val color: String?,
    val contributors: String?
)

private fun resolve(manifest: JSONObject, pkg: String, locale: Locale): ResolvedIcon {
    val visited = mutableSetOf<String>()
    var current = pkg
    var label: String? = null
    var color: String? = null
    var contributors: String? = null
    while (true) {
        require(visited.add(current)) { "Circular icon target at $current" }
        val item = requireNotNull(manifest.optJSONObject(current)) { "Missing icon entry $current" }
        label = label ?: item.text("label") ?: item.optJSONObject("label")?.localized(locale)
        color = color ?: item.text("color")
        contributors = contributors ?: item.text("contributors")
        val target = item.text("target")
        if (target == null) {
            val format = item.text("format")?.lowercase()
            require(format == "png" || format == "svg") { "Unsupported icon format $format" }
            return ResolvedIcon(current, format, label, color, contributors)
        }
        current = target
    }
}

private fun JSONObject.localized(locale: Locale): String? {
    val labels = keys().asSequence().mapNotNull { key ->
        text(key)?.let { key.replace('_', '-').lowercase() to it }
    }.toMap()
    val language = locale.language.lowercase()
    fun match(tag: String): String? = labels[tag] ?: labels.entries.firstOrNull { it.key.startsWith("$tag-") }?.value
    return labels[locale.toLanguageTag().lowercase()]
        ?: locale.script.takeIf { it.isNotEmpty() }?.let { match("$language-${it.lowercase()}") }
        ?: locale.country.takeIf { it.isNotEmpty() }?.let { match("$language-${it.lowercase()}") }
        ?: match(language) ?: labels["zh-cn"] ?: labels["en"] ?: labels.values.firstOrNull()
}
