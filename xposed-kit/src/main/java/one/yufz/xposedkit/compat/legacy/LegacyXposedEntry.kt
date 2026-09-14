package one.yufz.xposedkit.compat.legacy

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam
import one.yufz.xposedkit.HookTarget
import one.yufz.xposedkit.XposedHooks
import one.yufz.xposedkit.XposedLogging
import one.yufz.xposedkit.XposedApplicationRuntime
import one.yufz.xposedkit.XposedRuntime
import java.lang.reflect.Executable
import java.lang.reflect.Member

/**
 * Legacy entry base that initializes the legacy hook backend before dispatching a neutral target.
 * Subclasses contain only module-specific routing and never need legacy framework types.
 */
abstract class LegacyXposedEntry : IXposedHookLoadPackage {
    private companion object {
        val hookApi = XposedHooks.initialize(LegacyXposedApi()).also {
            XposedApplicationRuntime.initialize(::legacyCurrentApplication)
            XposedLogging.initialize { _, tag, message, throwable ->
                XposedBridge.log("[Xposed] $tag $message")
                throwable?.let(XposedBridge::log)
            }
            XposedRuntime.initialize(::deoptimize)
        }

        val deoptimizeMethod = runCatching {
            XposedBridge::class.java.getDeclaredMethod("deoptimizeMethod", Member::class.java)
        }.getOrNull()

        fun deoptimize(executable: Executable) {
            runCatching { deoptimizeMethod?.invoke(null, executable) }
        }
    }

    final override fun handleLoadPackage(lpparam: LoadPackageParam) {
        hookApi
        val processName = lpparam.processName ?: return
        onPackageReady(
            HookTarget(
                packageName = lpparam.packageName,
                processName = processName,
                classLoader = lpparam.classLoader,
            ),
        )
    }

    protected abstract fun onPackageReady(target: HookTarget)
}
