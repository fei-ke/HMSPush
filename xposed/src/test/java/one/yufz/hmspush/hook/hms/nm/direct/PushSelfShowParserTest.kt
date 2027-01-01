package one.yufz.hmspush.hook.hms.nm.direct

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PushSelfShowParserTest {

    @Test
    fun parsesCosaWithIntentUriAnalyticInfoAndDataExtras() {
        val raw = """
            {
              "from": "hw-sender-01",
              "msgContent": {
                "msgId": "msg-1001",
                "dispPkgName": "com.example.chat",
                "notifyId": 77,
                "analyticInfo": "{\"campaign\":\"promo\"}",
                "data": "{\"chatId\":\"room-9\",\"unread\":3,\"muted\":false,\"ignored\":null,\"title\":\"你好世界\"}",
                "psContent": {
                  "cmd": "cosa",
                  "param": {
                    "appPackageName": "com.example.chat",
                    "intentUri": "intent://chat/room-9#Intent;scheme=exchat;package=com.example.chat;end",
                    "acn": "com.example.chat.ACTION_FALLBACK"
                  }
                }
              }
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val message = PushSelfShowParser.parse(raw)
        assertNotNull(message)
        message!!

        assertEquals("msg-1001", message.msgId)
        assertEquals("cosa", message.cmd)
        assertEquals("com.example.chat", message.dispPkgName)
        assertEquals("com.example.chat", message.appPackageName)
        assertEquals("intent://chat/room-9#Intent;scheme=exchat;package=com.example.chat;end", message.intentUri)
        assertEquals("com.example.chat.ACTION_FALLBACK", message.acn)
        assertEquals("hw-sender-01", message.from)
        assertEquals(77, message.notifyIdFromJson)

        val analyticJson = JSONObject(message.analyticInfo)
        assertEquals("promo", analyticJson.getString("campaign"))
        assertEquals("Huawei Push", analyticJson.getString("source"))
        assertEquals("Push", analyticJson.getString("medium"))

        assertEquals(
            mapOf(
                "chatId" to "room-9",
                "unread" to "3",
                "muted" to "false",
                "title" to "你好世界",
            ),
            message.dataExtras,
        )

        val spec = PushSelfShowParser.resolveLaunchSpec(message, "com.example.chat", notifyId = 88)
        assertTrue(spec is DirectLaunchSpec.ParseUri)
        spec as DirectLaunchSpec.ParseUri
        assertEquals("com.example.chat", spec.targetPackage)
        assertEquals("intent://chat/room-9#Intent;scheme=exchat;package=com.example.chat;end", spec.intentUri)
        assertTrue(spec.useIntentUriFlags)
        assertEquals(88, spec.extras.notifyId)
        assertEquals("1", spec.extras.dataVersion)
        assertEquals("hw-sender-01", spec.extras.hwFrom)
    }

    @Test
    fun parsesIntegerMsgIdAndAcnFallbackWhenIntentUriAbsent() {
        val raw = """
            {
              "msgContent": {
                "msgId": 987654,
                "dispPkgName": "com.example.app",
                "psContent": {
                  "cmd": "cosa",
                  "param": {
                    "acn": "com.example.app.OPEN_DETAIL"
                  }
                }
              }
            }
        """.trimIndent()

        val message = PushSelfShowParser.parse(raw)
        assertNotNull(message)
        assertEquals("987654", message!!.msgId)

        val spec = PushSelfShowParser.resolveLaunchSpec(message, "com.fallback.pkg", notifyId = 12)
        assertTrue(spec is DirectLaunchSpec.Action)
        spec as DirectLaunchSpec.Action
        assertEquals("com.example.app", spec.targetPackage)
        assertEquals("com.example.app.OPEN_DETAIL", spec.action)
        assertFalse(spec.useIntentUriFlags)
    }

    @Test
    fun resolvesLauncherHomeForAppCmdWithoutDeepLink() {
        val raw = """
            {
              "msgContent": {
                "msgId": "m-home",
                "psContent": {
                  "cmd": "app",
                  "param": {
                    "appPackageName": ""
                  }
                }
              }
            }
        """.trimIndent()

        val message = PushSelfShowParser.parse(raw)
        assertNotNull(message)

        val spec = PushSelfShowParser.resolveLaunchSpec(message!!, "com.notify.pkg", notifyId = 5)
        assertTrue(spec is DirectLaunchSpec.LauncherHome)
        spec as DirectLaunchSpec.LauncherHome
        assertEquals("com.notify.pkg", spec.targetPackage)
        assertFalse(spec.useIntentUriFlags)
        assertEquals("app", spec.extras.cmdType)
    }

    @Test
    fun routesCustomSchemeUrlToParseUriUsingDispPkgName() {
        val raw = """
            {
              "msgContent": {
                "msgId": "m-url-scheme",
                "dispPkgName": "com.tencent.mobileqq",
                "psContent": {
                  "cmd": "url",
                  "param": {
                    "url": "mqqapi://forward/url?uin=12345",
                    "appPackageName": "com.other.pkg"
                  }
                }
              }
            }
        """.trimIndent()

        val message = PushSelfShowParser.parse(raw)
        assertNotNull(message)

        val spec = PushSelfShowParser.resolveLaunchSpec(message!!, "com.tencent.mobileqq", notifyId = 9)
        assertTrue(spec is DirectLaunchSpec.ParseUri)
        spec as DirectLaunchSpec.ParseUri
        assertEquals("com.tencent.mobileqq", spec.targetPackage)
        assertEquals("mqqapi://forward/url?uin=12345", spec.intentUri)
        assertEquals("url", spec.extras.cmdType)
        assertTrue(spec.useIntentUriFlags)
    }

    @Test
    fun skipsWebUrlsToPreserveOriginalHmsBehavior() {
        val webUrls = listOf(
            "https://example.com/news?id=1",
            "http://example.com",
            "http://localhost:8080/test",
            "  https://example.com/trimmed  ",
            "HTTPS://EXAMPLE.COM/path",
            "www.example.com/article",
        )

        for (url in webUrls) {
            val raw = """
                {
                  "msgContent": {
                    "msgId": "m-web",
                    "dispPkgName": "com.example.app",
                    "psContent": {
                      "cmd": "url",
                      "param": {
                        "url": "$url"
                      }
                    }
                  }
                }
            """.trimIndent()

            val message = PushSelfShowParser.parse(raw)
            assertNotNull("Expected message to parse for $url", message)
            assertNull(
                "Expected web URL to return null spec for $url",
                PushSelfShowParser.resolveLaunchSpec(
                    message = message!!,
                    notificationPackageName = "com.example.app",
                    notifyId = 1,
                    isWebUrl = { false },
                ),
            )
        }
    }

    @Test
    fun fallsBackWhenLegacyClickExtrasArrayIsNonEmpty() {
        val raw = """
            {
              "msgContent": {
                "msgId": "m-legacy",
                "dispPkgName": "com.example.legacy",
                "extras": [{"key": "value"}],
                "psContent": {
                  "cmd": "app",
                  "param": {
                    "appPackageName": "com.example.legacy"
                  }
                }
              }
            }
        """.trimIndent()

        val message = PushSelfShowParser.parse(raw)
        assertNotNull(message)
        assertTrue(message!!.hasLegacyClickExtras)
        assertNull(PushSelfShowParser.resolveLaunchSpec(message, "com.example.legacy", notifyId = 1))
    }

    @Test
    fun allowsEmptyLegacyExtrasArray() {
        val raw = """
            {
              "msgContent": {
                "msgId": "m-empty-extras",
                "dispPkgName": "com.example.app",
                "extras": [],
                "psContent": {
                  "cmd": "app",
                  "param": {
                    "appPackageName": "com.example.app"
                  }
                }
              }
            }
        """.trimIndent()

        val message = PushSelfShowParser.parse(raw)
        assertNotNull(message)
        assertFalse(message!!.hasLegacyClickExtras)
        val spec = PushSelfShowParser.resolveLaunchSpec(message, "com.example.app", notifyId = 1)
        assertTrue(spec is DirectLaunchSpec.LauncherHome)
    }

    @Test
    fun treatsExplicitJsonNullsAsEmptyStringsNotLiteralNull() {
        val raw = """
            {
              "from": null,
              "msgContent": {
                "msgId": "m-nulls",
                "dispPkgName": null,
                "analyticInfo": null,
                "data": null,
                "psContent": {
                  "cmd": "cosa",
                  "param": {
                    "appPackageName": null,
                    "intentUri": null,
                    "acn": null
                  }
                }
              }
            }
        """.trimIndent()

        val message = PushSelfShowParser.parse(raw)
        assertNotNull(message)
        message!!
        assertEquals("", message.from)
        assertEquals("", message.dispPkgName)
        assertEquals("", message.appPackageName)
        assertEquals("", message.intentUri)
        assertEquals("", message.acn)
        assertEquals("", message.analyticInfo)
        assertTrue(message.dataExtras.isEmpty())

        val spec = PushSelfShowParser.resolveLaunchSpec(message, "com.example.app", notifyId = 1)
        assertTrue(spec is DirectLaunchSpec.LauncherHome)
        assertEquals("com.example.app", spec!!.targetPackage)
    }

    @Test
    fun handlesInvalidOptionalJsonFieldsGracefully() {
        val raw = """
            {
              "msgContent": {
                "msgId": "m-bad-opt",
                "analyticInfo": "not-json",
                "data": "[not-an-object]",
                "psContent": {
                  "cmd": "cosa",
                  "param": {
                    "appPackageName": "com.example.app"
                  }
                }
              }
            }
        """.trimIndent()

        val message = PushSelfShowParser.parse(raw)
        assertNotNull(message)
        assertEquals("", message!!.analyticInfo)
        assertTrue(message.dataExtras.isEmpty())
    }

    @Test
    fun returnsNullForMalformedOrUnsupportedPayloads() {
        val invalidPayloads = listOf(
            "",
            "   ",
            "{not valid json",
            """{"from":"x"}""",
            """{"msgContent":{"psContent":{"cmd":"cosa","param":{}}}}""",
            """{"msgContent":{"msgId":"1"}}""",
            """{"msgContent":{"msgId":"1","psContent":{"cmd":"cosa"}}}""",
            """{"msgContent":{"msgId":"1","psContent":{"cmd":"","param":{}}}}""",
            """{"msgContent":{"msgId":"1","psContent":{"cmd":"rp","param":{"url":"https://a"}}}}""",
            """{"msgContent":{"msgId":"1","psContent":{"cmd":"unknown","param":{}}}}""",
        )

        for (payload in invalidPayloads) {
            assertNull("Expected null for payload: $payload", PushSelfShowParser.parse(payload))
        }
        assertNull(PushSelfShowParser.parse(ByteArray(0)))
    }
}
