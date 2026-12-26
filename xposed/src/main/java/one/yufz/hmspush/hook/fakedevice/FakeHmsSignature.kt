package one.yufz.hmspush.hook.fakedevice

import android.content.pm.PackageInfo
import android.util.Base64
import dalvik.system.DexClassLoader
import one.yufz.xposedkit.HookTarget
import one.yufz.hmspush.common.HMS_CORE_SIGNATURE
import one.yufz.hmspush.common.HMS_PACKAGE_NAME
import one.yufz.hmspush.hook.XLog
import one.yufz.reflectkit.Reflector
import one.yufz.xposed.*
import one.yufz.xposedkit.HookHandle

object FakeHmsSignature {
    private const val TAG = "FakeHmsSignature"

    private var verifyApkHashHooked = false
    private var verifyApkHashUnhook: HookHandle? = null

    fun hook(lpparam: HookTarget) {
        XLog.d(TAG, "hook() called with: processName = ${lpparam.processName}")

        tryHookVerifyApkHash(lpparam.classLoader)

        if (!verifyApkHashHooked) {
            verifyApkHashUnhook = DexClassLoader::class.java.hookConstructor(String::class.java, String::class.java, String::class.java, ClassLoader::class.java) {
                doAfter { tryHookVerifyApkHash(thisObject as ClassLoader) }
            }
        }

        val classApplicationPackageManager = lpparam.classLoader.findClass("android.app.ApplicationPackageManager")
        classApplicationPackageManager.hookMethod("getPackageInfo", String::class.java, Int::class.java) {
            doAfter {
                val packageName = args[0] as String
                if (packageName == HMS_PACKAGE_NAME) {
                    val info = result as PackageInfo
                    info.signatures?.firstOrNull()?.let {
                        it["mSignature"] = Base64.decode(HMS_CORE_SIGNATURE, Base64.NO_WRAP)
                    }
                }
            }
        }
    }

    private fun tryHookVerifyApkHash(classLoader: ClassLoader) {
        if (verifyApkHashHooked) return

        try {
            // A shared reflector would retain every probed DexClassLoader, even on a miss.
            val reflector = Reflector(classLoader)
            val clazz = reflector.findClass("com.huawei.hms.utils.ReadApkFileUtil")
            reflector.findDeclaredMethod(clazz, "verifyApkHash", String::class.java)
                .hook { replace { true } }

            XLog.d(TAG, "tryHookVerifyApkHash: verifyApkHash() hooked")

            verifyApkHashHooked = true
            verifyApkHashUnhook?.unhook()
        } catch (e: ClassNotFoundException) {
            XLog.d(TAG, "tryHookVerifyApkHash: class not found")
        } catch (e: NoSuchMethodException) {
            XLog.d(TAG, "tryHookVerifyApkHash: method not found")
        } catch (e: Throwable) {
            //ignore
        }
    }
}
