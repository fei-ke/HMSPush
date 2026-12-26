package one.yufz.xposedkit.compat.modern

import io.github.libxposed.api.XposedInterface
import one.yufz.xposedkit.HookApi
import one.yufz.xposedkit.HookCallback
import one.yufz.xposedkit.HookCapability
import one.yufz.xposedkit.HookDecision
import one.yufz.xposedkit.HookDispatch
import one.yufz.xposedkit.HookHandle
import one.yufz.xposedkit.HookIdRegistry
import one.yufz.xposedkit.HookOptions
import one.yufz.xposedkit.HookOutcome
import one.yufz.xposedkit.InvalidatableHookHandle
import one.yufz.xposedkit.PreparedHook
import one.yufz.xposedkit.XposedBackend
import one.yufz.xposedkit.prepareHook
import java.lang.reflect.Executable
import java.util.concurrent.atomic.AtomicBoolean

/** libxposed API 102 adapter. It has no linkage to legacy de.robv API classes. */
class LibXposedApi(
    private val framework: XposedInterface,
) : HookApi {
    private data class HookKey(
        val executable: Executable,
        val id: String,
    )

    private val idHandles = HookIdRegistry<HookKey, ModernHookHandle>()

    override val backend: XposedBackend = XposedBackend.MODERN
    override val capabilities: Set<HookCapability> = setOf(
        HookCapability.HOOK_ID,
        HookCapability.ATOMIC_REPLACE,
    )

    override fun hook(
        executable: Executable,
        options: HookOptions,
        callback: HookCallback,
    ): HookHandle {
        val hook = prepareHook(callback)
        val key = options.id?.let { HookKey(executable, it) }
        if (key == null) {
            return createHandle(executable, options, hook, key).also(hook.control::bind)
        }
        return idHandles.transaction {
            createHandle(executable, options, hook, key).also { handle ->
                register(key, handle)
                hook.control.bind(handle)
            }
        }
    }

    private fun createHandle(
        executable: Executable,
        options: HookOptions,
        hook: PreparedHook,
        key: HookKey?,
    ): ModernHookHandle {
        val delegate = framework.hook(executable)
            .setPriority(options.priority)
            // The adapter normalizes callback errors itself and must propagate a
            // HookOutcome.Thrown, including exceptions originating from proceed().
            .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
            .apply { options.id?.let(::setId) }
            .intercept(createHooker(options, hook))
        return ModernHookHandle(executable, options, key, delegate)
    }

    private fun createHooker(
        options: HookOptions,
        hook: PreparedHook,
    ): XposedInterface.Hooker = object : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? {
            val arguments = chain.args.toTypedArray()
            val extras = mutableMapOf<String, Any?>()
            val decision = HookDispatch.before(
                hook = hook,
                executable = chain.executable,
                thisObject = chain.thisObject,
                arguments = arguments,
                extras = extras,
                policy = options.callbackErrorPolicy,
                onProtectiveError = ::logCallbackError,
            )
            val initialOutcome = when (decision) {
                HookDecision.Continue -> try {
                    HookOutcome.Returned(chain.proceed(arguments))
                } catch (throwable: Throwable) {
                    HookOutcome.Thrown(throwable)
                }

                is HookDecision.Return -> HookOutcome.Returned(decision.value)
                is HookDecision.Throw -> HookOutcome.Thrown(decision.throwable)
            }
            return when (val outcome = HookDispatch.after(
                hook = hook,
                executable = chain.executable,
                thisObject = chain.thisObject,
                arguments = arguments,
                extras = extras,
                initialOutcome = initialOutcome,
                policy = options.callbackErrorPolicy,
                onProtectiveError = ::logCallbackError,
            )) {
                is HookOutcome.Returned -> outcome.value
                is HookOutcome.Thrown -> throw outcome.throwable
            }
        }
    }

    private fun logCallbackError(throwable: Throwable) {
        framework.log(6, "xposed-kit", "Hook callback failed", throwable)
    }

    private inner class ModernHookHandle(
        override val executable: Executable,
        private val options: HookOptions,
        private val key: HookKey?,
        private val delegate: XposedInterface.HookHandle,
    ) : HookHandle, InvalidatableHookHandle {
        private val active = AtomicBoolean(true)

        override val id: String? = options.id
        override val isActive: Boolean
            get() = active.get()

        override fun unhook() {
            val hookKey = key
            if (hookKey == null) {
                if (active.compareAndSet(true, false)) delegate.unhook()
                return
            }
            idHandles.transaction {
                if (active.compareAndSet(true, false)) {
                    delegate.unhook()
                    remove(hookKey, this@ModernHookHandle)
                }
            }
        }

        override fun replace(callback: HookCallback): HookHandle {
            val hookKey = key
            return if (hookKey == null) {
                synchronized(this) { replaceWithoutId(callback) }
            } else {
                idHandles.transaction {
                    if (!isCurrent(hookKey, this@ModernHookHandle)) {
                        invalidate()
                        error("Hook handle is no longer active")
                    }
                    check(active.get()) { "Hook handle is no longer active" }
                    val hook = prepareHook(callback)
                    val replacementDelegate = delegate.replaceHook(createHooker(options, hook))
                    val replacement = ModernHookHandle(
                        executable,
                        options,
                        hookKey,
                        replacementDelegate,
                    )
                    register(hookKey, replacement)
                    hook.control.bind(replacement)
                    replacement
                }
            }
        }

        private fun replaceWithoutId(callback: HookCallback): HookHandle {
            check(active.get()) { "Hook handle is no longer active" }
            val hook = prepareHook(callback)
            val replacement = delegate.replaceHook(createHooker(options, hook))
            active.set(false)
            return ModernHookHandle(executable, options, null, replacement).also(hook.control::bind)
        }

        override fun invalidate() {
            active.set(false)
        }
    }
}
