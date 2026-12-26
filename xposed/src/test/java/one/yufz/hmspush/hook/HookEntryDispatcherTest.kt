package one.yufz.hmspush.hook

import one.yufz.hmspush.hook.HookEntryDispatcher.Route
import one.yufz.xposedkit.HookTarget
import org.junit.Assert.assertEquals
import org.junit.Test

class HookEntryDispatcherTest {
    private fun route(packageName: String, processName: String = packageName, uid: Int = 10001): Route =
        HookEntryDispatcher.route(HookTarget(packageName, processName, javaClass.classLoader!!), uid)

    @Test
    fun androidPackageInSystemServerUsesSystemHook() {
        assertEquals(Route.SYSTEM_SERVER, route("android"))
        assertEquals(Route.SYSTEM_SERVER, route("android", "system"))
        assertEquals(Route.IGNORE, route("android", "android:ui", 1000))
    }

    @Test
    fun ignoresOtherPackagesLoadedInSystemServer() {
        assertEquals(Route.IGNORE, route("com.android.providers.settings", "android"))
        assertEquals(Route.IGNORE, route("com.android.providers.settings", "system"))
    }

    @Test
    fun systemUidTakesPrecedenceOverAppRoutes() {
        assertEquals(Route.IGNORE, route("com.example.app", "other", 1000))
        assertEquals(Route.IGNORE, route("com.huawei.hwid", "com.huawei.hwid.core", 1000))
    }

    @Test
    fun ignoresSecondaryUserSystemUid() {
        assertEquals(Route.IGNORE, route("com.example.app", uid = 1_001_000))
    }

    @Test
    fun secondaryUserOrdinaryAppUsesFakeDevice() {
        assertEquals(Route.FAKE_DEVICE, route("com.example.app", uid = 1_010_001))
    }

    @Test
    fun onlyHmsCoreProcessUsesHmsHook() {
        assertEquals(Route.HMS, route("com.huawei.hwid", "com.huawei.hwid.core"))
        assertEquals(Route.IGNORE, route("com.huawei.hwid"))
    }

    @Test
    fun ignoresSystemUi() {
        assertEquals(Route.IGNORE, route("com.android.systemui"))
    }

    @Test
    fun ordinaryAppUsesFakeDevice() {
        assertEquals(Route.FAKE_DEVICE, route("com.tencent.mobileqq"))
    }
}
