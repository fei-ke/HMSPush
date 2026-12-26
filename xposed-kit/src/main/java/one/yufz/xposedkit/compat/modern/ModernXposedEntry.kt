package one.yufz.xposedkit.compat.modern

import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import one.yufz.xposedkit.HookTarget
import one.yufz.xposedkit.XposedHooks
import one.yufz.xposedkit.XposedLogging
import one.yufz.xposedkit.XposedRuntime

/**
 * libxposed API 102 entry base that dispatches framework-neutral lifecycle callbacks.
 * Subclasses contain only module-specific routing and never need libxposed types.
 */
abstract class ModernXposedEntry : XposedModule() {
    private lateinit var processName: String
    private var isSystemServer = false

    final override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName
        isSystemServer = param.isSystemServer
        XposedHooks.initialize(LibXposedApi(this))
        XposedLogging.initialize { priority, tag, message, throwable ->
            log(priority, tag, message, throwable)
        }
        XposedRuntime.initialize(::deoptimize)
    }

    final override fun onPackageReady(param: PackageReadyParam) {
        if (isSystemServer) return

        onPackageReady(
            HookTarget(
                packageName = param.packageName,
                processName = processName,
                classLoader = param.classLoader,
            ),
        )
    }

    final override fun onSystemServerStarting(param: SystemServerStartingParam) {
        onSystemServerReady(param.classLoader)
    }

    protected abstract fun onPackageReady(target: HookTarget)

    protected abstract fun onSystemServerReady(classLoader: ClassLoader)
}
