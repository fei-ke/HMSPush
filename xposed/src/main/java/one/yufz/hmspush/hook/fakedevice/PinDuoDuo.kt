package one.yufz.hmspush.hook.fakedevice

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import one.yufz.xposedkit.HookTarget
import one.yufz.xposed.hookMethod

class PinDuoDuo : Common() {
    companion object {
        private const val TAG = "PddCommon"
    }

    override fun fake(target: HookTarget): Boolean {
        super.fake(target)
        Application::class.java.hookMethod("attach", Context::class.java) {
            doAfter {
                val context: Context = thisObject as Context
                val hwPushReceiver = ComponentName(context, "com.aimi.android.common.push.huawei.HwPushReceiver")
                context.packageManager.setComponentEnabledSetting(hwPushReceiver, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, 0)
            }
        }
        return true
    }
}
