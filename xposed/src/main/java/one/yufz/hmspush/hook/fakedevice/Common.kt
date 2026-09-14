package one.yufz.hmspush.hook.fakedevice

import one.yufz.xposedkit.HookTarget
import one.yufz.hmspush.hook.XLog

open class Common : IFakeDevice {
    companion object {
        private const val TAG = "Common"
    }

    override fun fake(target: HookTarget): Boolean {
        XLog.d(TAG, "fake() called with: packageName = ${target.packageName}")
        fakeAllBuildInProperties()
        return true
    }
}
