package one.yufz.hmspush.hook.fakedevice

import one.yufz.xposedkit.HookTarget
import one.yufz.xposed.findClass
import one.yufz.xposed.hook

class Alipay : IFakeDevice {
    override fun fake(target: HookTarget): Boolean {
        target.classLoader.findClass("com.alipay.pushsdk.thirdparty.hw.HuaWeiPushWorker")
            .declaredMethods
            .find { it.returnType == Boolean::class.java }
            ?.hook { replace { true } }

        return true
    }
}
