package one.yufz.xposedkit.compat.legacy

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import one.yufz.xposedkit.HookApi
import one.yufz.xposedkit.HookCallback
import one.yufz.xposedkit.HookCapability
import one.yufz.xposedkit.HookDecision
import one.yufz.xposedkit.HookDispatch
import one.yufz.xposedkit.HookHandle
import one.yufz.xposedkit.HookOptions
import one.yufz.xposedkit.HookOutcome
import one.yufz.xposedkit.XposedBackend
import one.yufz.xposedkit.prepareHook
import java.lang.reflect.Executable
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Legacy de.robv.android.xposed adapter. Never reference this class from a modern entry. */
class LegacyXposedApi : HookApi {
    private companion object {
        val nextStateKey = AtomicLong()
    }

    override val backend: XposedBackend = XposedBackend.LEGACY
    override val capabilities: Set<HookCapability> = emptySet()

    override fun hook(
        executable: Executable,
        options: HookOptions,
        callback: HookCallback,
    ): HookHandle = install(executable, options, callback)

    private fun install(
        executable: Executable,
        options: HookOptions,
        callback: HookCallback,
    ): LegacyHookHandle {
        val hook = prepareHook(callback)
        // The same callback instance can be installed more than once on one method.
        // Each XC_MethodHook therefore needs its own MethodHookParam extra slot.
        val stateKey = "${LegacyXposedApi::class.java.name}:${nextStateKey.incrementAndGet()}"
        val frameworkCallback = object : XC_MethodHook(options.priority) {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val extras = mutableMapOf<String, Any?>()
                param.setObjectExtra(stateKey, extras)
                when (val decision = HookDispatch.before(
                    hook = hook,
                    executable = executable,
                    thisObject = param.thisObject,
                    arguments = param.args,
                    extras = extras,
                    policy = options.callbackErrorPolicy,
                    onProtectiveError = ::logCallbackError,
                )) {
                    HookDecision.Continue -> Unit
                    is HookDecision.Return -> param.result = decision.value
                    is HookDecision.Throw -> param.throwable = decision.throwable
                }
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                @Suppress("UNCHECKED_CAST")
                val extras = param.getObjectExtra(stateKey) as? MutableMap<String, Any?>
                    ?: mutableMapOf()
                val initialOutcome = if (param.hasThrowable()) {
                    HookOutcome.Thrown(param.throwable)
                } else {
                    HookOutcome.Returned(param.result)
                }
                when (val outcome = HookDispatch.after(
                    hook = hook,
                    executable = executable,
                    thisObject = param.thisObject,
                    arguments = param.args,
                    extras = extras,
                    initialOutcome = initialOutcome,
                    policy = options.callbackErrorPolicy,
                    onProtectiveError = ::logCallbackError,
                )) {
                    is HookOutcome.Returned -> param.result = outcome.value
                    is HookOutcome.Thrown -> param.throwable = outcome.throwable
                }
            }
        }
        val unhook = XposedBridge.hookMethod(executable, frameworkCallback)
        return LegacyHookHandle(this, executable, options, unhook).also(hook.control::bind)
    }

    private fun logCallbackError(throwable: Throwable) {
        XposedBridge.log("[xposed-kit] Hook callback failed")
        XposedBridge.log(throwable)
    }

    private class LegacyHookHandle(
        private val api: LegacyXposedApi,
        override val executable: Executable,
        private val options: HookOptions,
        private val delegate: XC_MethodHook.Unhook,
    ) : HookHandle {
        private val active = AtomicBoolean(true)

        override val id: String? = options.id
        override val isActive: Boolean
            get() = active.get()

        override fun unhook() {
            if (active.compareAndSet(true, false)) delegate.unhook()
        }

        @Synchronized
        override fun replace(callback: HookCallback): HookHandle {
            check(active.get()) { "Hook handle is no longer active" }
            // Legacy has no atomic replacement. Install first to avoid an unhooked gap.
            val replacement = api.install(executable, options, callback)
            unhook()
            return replacement
        }
    }
}
