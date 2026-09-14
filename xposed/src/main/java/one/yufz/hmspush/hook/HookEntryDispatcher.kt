package one.yufz.hmspush.hook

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

    private fun hook(target: HookTarget) {
        if (target.processName == ANDROID_PACKAGE_NAME) {
            if (target.packageName == ANDROID_PACKAGE_NAME) {
                HookSystemService().hook(target.classLoader)
            }
            return
        }

        if (target.packageName == HMS_PACKAGE_NAME) {
            if (target.processName == HMS_CORE_PROCESS) {
                HookHMS().hook(target)
            }
            return
        }

        if (target.packageName == "com.android.systemui") return

        FakeDevice.fake(target)
    }
}
