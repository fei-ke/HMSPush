package one.yufz.hmspush.hook.hms.nm.direct

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectActivityIntentResolverTest {

    private data class FakeIntent(
        val source: String,
        var action: String? = null,
        var componentPackage: String? = null,
        var targetPackage: String? = null,
        var selectorCleared: Boolean = false,
        var clipDataProtected: Boolean = false,
        var flags: Int = 0,
        val stringExtras: MutableMap<String, String> = LinkedHashMap(),
        val intExtras: MutableMap<String, Int> = LinkedHashMap(),
    )

    private class FakeEnvironment(
        private val parseUriHandler: (String) -> FakeIntent? = { uri ->
            FakeIntent(source = "parseUri:$uri", flags = 0x00000004)
        },
        private val launchIntentHandler: (String) -> FakeIntent? = { pkg ->
            FakeIntent(source = "launch:$pkg", componentPackage = pkg)
        },
        private val resolveHandler: (FakeIntent) -> ResolvedActivityCandidate? = { intent ->
            ResolvedActivityCandidate(
                packageName = intent.targetPackage,
                exported = true,
                permission = null,
            )
        },
        private val grantedPermissions: Set<String> = emptySet(),
    ) : IntentResolutionEnvironment<FakeIntent> {
        var launchIntentCallCount = 0
        var resolveCallCount = 0

        override fun parseUri(intentUri: String): FakeIntent? = parseUriHandler(intentUri)

        override fun createActionIntent(action: String): FakeIntent =
            FakeIntent(source = "action:$action", action = action, flags = 0x00000008)

        override fun getLaunchIntentForPackage(packageName: String): FakeIntent? {
            launchIntentCallCount++
            return launchIntentHandler(packageName)
        }

        override fun clearSelector(intent: FakeIntent) {
            intent.selectorCleared = true
        }

        override fun ensureAntiPermissionLeakClipData(intent: FakeIntent) {
            intent.clipDataProtected = true
        }

        override fun getComponentPackageName(intent: FakeIntent): String? = intent.componentPackage

        override fun getIntentPackage(intent: FakeIntent): String? = intent.targetPackage

        override fun setPackage(intent: FakeIntent, packageName: String) {
            intent.targetPackage = packageName
        }

        override fun resolveActivity(intent: FakeIntent): ResolvedActivityCandidate? {
            resolveCallCount++
            return resolveHandler(intent)
        }

        override fun hasPermission(permission: String): Boolean = permission in grantedPermissions

        override fun addFlags(intent: FakeIntent, flags: Int) {
            intent.flags = intent.flags or flags
        }

        override fun setFlags(intent: FakeIntent, flags: Int) {
            intent.flags = flags
        }

        override fun putStringExtra(intent: FakeIntent, key: String, value: String) {
            intent.stringExtras[key] = value
        }

        override fun putIntExtra(intent: FakeIntent, key: String, value: Int) {
            intent.intExtras[key] = value
        }

        override fun isWebUrl(url: String): Boolean = PushSelfShowParser.isLikelyWebUrl(url)
    }

    private fun selfShowBytes(
        cmd: String = "cosa",
        msgId: String = "msg-42",
        dispPkgName: String = "com.example.chat",
        appPackageName: String = "com.example.chat",
        intentUri: String? = null,
        acn: String? = null,
        url: String? = null,
        analyticInfo: String = """{"tag":"t1"}""",
        data: String = """{"roomId":"r-7","sender":"alice"}""",
        from: String = "push-from",
        legacyExtrasJsonArray: String? = null,
    ): ByteArray {
        val param = JSONObject().apply {
            if (appPackageName.isNotEmpty()) put("appPackageName", appPackageName)
            if (intentUri != null) put("intentUri", intentUri)
            if (acn != null) put("acn", acn)
            if (url != null) put("url", url)
        }
        val psContent = JSONObject().apply {
            put("cmd", cmd)
            put("param", param)
        }
        val msgContent = JSONObject().apply {
            put("msgId", msgId)
            put("dispPkgName", dispPkgName)
            put("analyticInfo", analyticInfo)
            put("data", data)
            if (legacyExtrasJsonArray != null) {
                put("extras", org.json.JSONArray(legacyExtrasJsonArray))
            }
            put("psContent", psContent)
        }
        val root = JSONObject().apply {
            put("from", from)
            put("msgContent", msgContent)
        }
        return root.toString().toByteArray(Charsets.UTF_8)
    }

    @Test
    fun resolvesCosaIntentUriWithExactFlagsClipDataAndExtras() {
        val env = FakeEnvironment()
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(intentUri = "myapp://chat/r-7"),
            notificationPackageName = "com.example.chat",
            notifyId = 1001,
            env = env,
        )

        assertNotNull(result)
        result!!
        assertEquals("parseUri:myapp://chat/r-7", result.source)
        assertEquals("com.example.chat", result.targetPackage)
        assertTrue(result.selectorCleared)
        assertTrue(result.clipDataProtected)
        // addFlags preserves existing flag (0x4) while adding FLAG_ACTIVITY_NEW_TASK
        assertEquals(0x00000004 or DirectActivityIntentResolver.FLAGS_INTENT_URI, result.flags)
        assertEquals(0, env.launchIntentCallCount)

        assertEquals("msg-42", result.stringExtras["_push_msgid"])
        assertEquals("cosa", result.stringExtras["_push_cmd_type"])
        assertEquals(1001, result.intExtras["_push_notifyid"])
        assertEquals("1", result.stringExtras["_push_data_version"])
        assertEquals("push-from", result.stringExtras["_hw_from"])
        assertEquals("r-7", result.stringExtras["roomId"])
        assertEquals("alice", result.stringExtras["sender"])

        val analytic = JSONObject(result.stringExtras["analyticInfo"]!!)
        assertEquals("t1", analytic.getString("tag"))
        assertEquals("Huawei Push", analytic.getString("source"))
        assertEquals("Push", analytic.getString("medium"))
    }

    @Test
    fun resolvesCosaAcnWithDefaultLaunchFlags() {
        val env = FakeEnvironment()
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(acn = "com.example.chat.ACTION_OPEN"),
            notificationPackageName = "com.example.chat",
            notifyId = 2002,
            env = env,
        )

        assertNotNull(result)
        result!!
        assertEquals("action:com.example.chat.ACTION_OPEN", result.source)
        assertEquals(DirectActivityIntentResolver.FLAGS_DEFAULT_LAUNCH, result.flags)
        assertFalse(result.clipDataProtected)
        assertEquals(0, env.launchIntentCallCount)
        assertEquals("msg-42", result.stringExtras["_push_msgid"])
        assertEquals(2002, result.intExtras["_push_notifyid"])
    }

    @Test
    fun resolvesAppHomeLaunchOnlyWhenNoDeepLinkIsSpecified() {
        val env = FakeEnvironment()
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(cmd = "app"),
            notificationPackageName = "com.example.chat",
            notifyId = 3003,
            env = env,
        )

        assertNotNull(result)
        result!!
        assertEquals("launch:com.example.chat", result.source)
        assertEquals(1, env.launchIntentCallCount)
        assertEquals(DirectActivityIntentResolver.FLAGS_DEFAULT_LAUNCH, result.flags)
        assertEquals("app", result.stringExtras["_push_cmd_type"])
    }

    @Test
    fun resolvesCustomSchemeUrlUsingDispPkgName() {
        val env = FakeEnvironment()
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(
                cmd = "url",
                dispPkgName = "com.tencent.mobileqq",
                appPackageName = "",
                url = "mqqapi://chat?id=99",
            ),
            notificationPackageName = "com.tencent.mobileqq",
            notifyId = 4004,
            env = env,
        )

        assertNotNull(result)
        result!!
        assertEquals("parseUri:mqqapi://chat?id=99", result.source)
        assertEquals("com.tencent.mobileqq", result.targetPackage)
        assertTrue(result.clipDataProtected)
        assertEquals("url", result.stringExtras["_push_cmd_type"])
        assertEquals(0x00000004 or DirectActivityIntentResolver.FLAGS_INTENT_URI, result.flags)
    }

    @Test
    fun returnsNullWithoutDegradingToHomeWhenIntentUriParseFails() {
        val env = FakeEnvironment(parseUriHandler = { null })
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(intentUri = "bad://uri"),
            notificationPackageName = "com.example.chat",
            notifyId = 1,
            env = env,
        )

        assertNull(result)
        assertEquals(0, env.launchIntentCallCount)
        assertEquals(0, env.resolveCallCount)
    }

    @Test
    fun returnsNullWithoutDegradingToHomeWhenDeepLinkUnresolved() {
        val env = FakeEnvironment(resolveHandler = { null })
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(intentUri = "myapp://missing"),
            notificationPackageName = "com.example.chat",
            notifyId = 1,
            env = env,
        )

        assertNull(result)
        assertEquals(0, env.launchIntentCallCount)
    }

    @Test
    fun returnsNullWhenAcnCannotResolve() {
        val env = FakeEnvironment(resolveHandler = { null })
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(acn = "com.example.chat.UNHANDLED"),
            notificationPackageName = "com.example.chat",
            notifyId = 1,
            env = env,
        )

        assertNull(result)
        assertEquals(0, env.launchIntentCallCount)
    }

    @Test
    fun returnsNullWhenResolvedActivityIsNotExported() {
        val env = FakeEnvironment(
            resolveHandler = {
                ResolvedActivityCandidate(
                    packageName = "com.example.chat",
                    exported = false,
                    permission = null,
                )
            }
        )
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(intentUri = "myapp://private"),
            notificationPackageName = "com.example.chat",
            notifyId = 1,
            env = env,
        )

        assertNull(result)
    }

    @Test
    fun returnsNullWhenAmbiguousResolutionReturnsSystemResolverActivity() {
        val env = FakeEnvironment(
            resolveHandler = {
                ResolvedActivityCandidate(
                    packageName = "android",
                    exported = true,
                    permission = null,
                )
            }
        )
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(intentUri = "myapp://ambiguous"),
            notificationPackageName = "com.example.chat",
            notifyId = 1,
            env = env,
        )

        assertNull(result)
    }

    @Test
    fun returnsNullWhenRequiredPermissionIsNotGranted() {
        val env = FakeEnvironment(
            resolveHandler = {
                ResolvedActivityCandidate(
                    packageName = "com.example.chat",
                    exported = true,
                    permission = "com.example.chat.permission.PRIVATE_PUSH",
                )
            },
            grantedPermissions = emptySet(),
        )
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(intentUri = "myapp://protected"),
            notificationPackageName = "com.example.chat",
            notifyId = 1,
            env = env,
        )

        assertNull(result)
    }

    @Test
    fun succeedsWhenRequiredPermissionIsGranted() {
        val permission = "com.huawei.pushagent.permission.LAUNCH_ACTIVITY"
        val env = FakeEnvironment(
            resolveHandler = {
                ResolvedActivityCandidate(
                    packageName = "com.example.chat",
                    exported = true,
                    permission = permission,
                )
            },
            grantedPermissions = setOf(permission),
        )
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(intentUri = "myapp://protected"),
            notificationPackageName = "com.example.chat",
            notifyId = 1,
            env = env,
        )

        assertNotNull(result)
    }

    @Test
    fun rejectsCrossPackageExplicitComponentInIntentUri() {
        val env = FakeEnvironment(
            parseUriHandler = { uri ->
                FakeIntent(source = "parseUri:$uri", componentPackage = "com.other.evil")
            }
        )
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(intentUri = "intent:#Intent;component=com.other.evil/.Hijack;end"),
            notificationPackageName = "com.example.chat",
            notifyId = 1,
            env = env,
        )

        assertNull(result)
        assertEquals(0, env.resolveCallCount)
    }

    @Test
    fun rejectsCrossPackageIntentPackageAttributeInIntentUri() {
        val env = FakeEnvironment(
            parseUriHandler = { uri ->
                FakeIntent(source = "parseUri:$uri", targetPackage = "com.other.evil")
            }
        )
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(intentUri = "intent://open#Intent;package=com.other.evil;end"),
            notificationPackageName = "com.example.chat",
            notifyId = 1,
            env = env,
        )

        assertNull(result)
        assertEquals(0, env.resolveCallCount)
    }

    @Test
    fun allowsSamePackageIntentPackageAttributeInIntentUri() {
        val env = FakeEnvironment(
            parseUriHandler = { uri ->
                FakeIntent(source = "parseUri:$uri", targetPackage = "com.example.chat")
            }
        )
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(intentUri = "intent://open#Intent;package=com.example.chat;end"),
            notificationPackageName = "com.example.chat",
            notifyId = 1,
            env = env,
        )

        assertNotNull(result)
        assertEquals(1, env.resolveCallCount)
    }

    @Test
    fun rejectsCandidateWithMismatchedResolvedPackage() {
        val env = FakeEnvironment(
            resolveHandler = {
                ResolvedActivityCandidate(
                    packageName = "com.other.app",
                    exported = true,
                    permission = null,
                )
            }
        )
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(intentUri = "myapp://mismatch"),
            notificationPackageName = "com.example.chat",
            notifyId = 1,
            env = env,
        )

        assertNull(result)
    }

    @Test
    fun returnsNullWhenLauncherHomeAppIsNotInstalled() {
        val env = FakeEnvironment(launchIntentHandler = { null })
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(cmd = "app"),
            notificationPackageName = "com.example.missing",
            notifyId = 1,
            env = env,
        )

        assertNull(result)
    }

    @Test
    fun returnsNullForWebUrl() {
        val env = FakeEnvironment()
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(cmd = "url", url = "https://example.com/news"),
            notificationPackageName = "com.example.chat",
            notifyId = 1,
            env = env,
        )

        assertNull(result)
        assertEquals(0, env.resolveCallCount)
    }

    @Test
    fun returnsNullWhenLegacyClickExtrasPresent() {
        val env = FakeEnvironment()
        val result = DirectActivityIntentResolver.resolve(
            rawSelfShowInfo = selfShowBytes(
                cmd = "app",
                legacyExtrasJsonArray = """[{"k":"v"}]""",
            ),
            notificationPackageName = "com.example.chat",
            notifyId = 1,
            env = env,
        )

        assertNull(result)
        assertEquals(0, env.launchIntentCallCount)
        assertEquals(0, env.resolveCallCount)
    }
}
