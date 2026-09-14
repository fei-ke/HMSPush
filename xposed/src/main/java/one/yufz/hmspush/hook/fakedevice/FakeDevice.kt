package one.yufz.hmspush.hook.fakedevice

import one.yufz.hmspush.common.BridgeWrap
import one.yufz.xposedkit.HookTarget
import one.yufz.hmspush.hook.XLog
import one.yufz.xposed.onApplicationAttachContext

object FakeDevice {
    private const val TAG = "FakeDevice"

    private val Default = arrayOf(Common::class.java)
    private val FakeDeviceConfig: Map<String, Array<Class<out IFakeDevice>>> = mapOf(
        "com.coolapk.market" to arrayOf(CoolApk::class.java),
        "com.tencent.mobileqq" to arrayOf(QQ::class.java),
        "com.tencent.tim" to arrayOf(QQ::class.java),
        "com.sankuai.meituan" to arrayOf(FakeEmuiOnly::class.java),
        "com.sankuai.meituan.takeoutnew" to arrayOf(FakeEmuiOnly::class.java),
        "com.dianping.v1" to arrayOf(FakeEmuiOnly::class.java),
        "com.eg.android.AlipayGphone" to arrayOf(Alipay::class.java),
        "com.xunmeng.pinduoduo" to arrayOf(PinDuoDuo::class.java),
        "com.ss.android.ugc.aweme" to arrayOf(DouYin::class.java),
        "com.tencent.tmgp.sgame" to arrayOf(XGPush::class.java),
    )

    private val ignoredFakePackage = setOf(
        "com.google.android.webview",
        "app.grapheneos.gmscompat.lib",
    )

    fun fake(target: HookTarget) {
        XLog.d(TAG, "fake() called with: packageName = ${target.packageName}, processName = ${target.processName}")
        if (target.packageName in ignoredFakePackage) {
            XLog.d(TAG, "fake() called, ignore ${target.packageName}")
            return
        }

        val fakes = FakeDeviceConfig[target.packageName] ?: Default
        fakes.forEach { it.newInstance().fake(target) }

        fakeOthers(target)
    }

    private fun fakeOthers(target: HookTarget) {
        onApplicationAttachContext {
            XLog.d(TAG, "${this}.attachBaseContext() called")
            try {
                if (BridgeWrap.isDisableSignature(this)) {
                    FakeHmsSignature.hook(target)
                }
            } catch (t: Throwable) {
                XLog.e(TAG, "disable signature error", t)
            }
            HookHmsDeviceId.hook(target)
        }
    }
}
