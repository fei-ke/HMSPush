package one.yufz.hmspush.hook

import android.os.Process
import one.yufz.hmspush.common.ANDROID_PACKAGE_NAME
import one.yufz.hmspush.common.HMS_CORE_PROCESS
import one.yufz.hmspush.common.HMS_PACKAGE_NAME
import one.yufz.hmspush.common.doOnce
import one.yufz.hmspush.hook.fakedevice.FakeDevice
import one.yufz.hmspush.hook.hms.HookHMS
import one.yufz.hmspush.hook.system.HookSystemService
import one.yufz.xposedkit.HookTarget

/** Routes framework lifecycle events without exposing a framework-specific parameter type. */
object HookEntryDispatcher {
    private const val TAG = "HookEntryDispatcher"
    private const val PER_USER_RANGE = 100_000

    private fun isSystemUid(uid: Int): Boolean =
        uid >= 0 && uid % PER_USER_RANGE == Process.SYSTEM_UID

    fun onTargetReady(target: HookTarget) {
        doOnce(target.classLoader) {
            XLog.d(TAG, "Loaded app: ${target.packageName} process:${target.processName}")
            hook(target)
        }
    }

    fun onSystemServerReady(classLoader: ClassLoader) {
        doOnce(classLoader) {
            HookSystemService().hook(classLoader)
        }
    }

    internal enum class Route { SYSTEM_SERVER, HMS, FAKE_DEVICE, IGNORE }

    private fun hook(target: HookTarget) {
        when (route(target, Process.myUid())) {
            Route.SYSTEM_SERVER -> HookSystemService().hook(target.classLoader)
            Route.HMS -> HookHMS().hook(target)
            Route.FAKE_DEVICE -> FakeDevice.fake(target)
            Route.IGNORE -> Unit
        }
    }

    internal fun route(target: HookTarget, uid: Int): Route {
        val isSystemServerProcess =
            target.processName == ANDROID_PACKAGE_NAME || target.processName == "system"
        if (isSystemServerProcess || isSystemUid(uid)) {
            return if (isSystemServerProcess && target.packageName == ANDROID_PACKAGE_NAME) {
                Route.SYSTEM_SERVER
            } else {
                Route.IGNORE
            }
        }

        return when (target.packageName) {
            HMS_PACKAGE_NAME -> if (target.processName == HMS_CORE_PROCESS) Route.HMS else Route.IGNORE
            "com.android.systemui" -> Route.IGNORE
            else -> Route.FAKE_DEVICE
        }
    }
}
