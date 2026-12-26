package one.yufz.xposedkit

import java.lang.reflect.Executable
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal sealed interface HookDecision {
    data object Continue : HookDecision
    data class Return(val value: Any?) : HookDecision
    data class Throw(val throwable: Throwable) : HookDecision
}

internal sealed interface HookOutcome {
    data class Returned(val value: Any?) : HookOutcome
    data class Thrown(val throwable: Throwable) : HookOutcome
}

internal data class PreparedHook(
    val context: HookContext,
    val control: HookControl,
)

internal fun prepareHook(callback: HookCallback): PreparedHook = PreparedHook(
    context = HookContext().apply(callback),
    control = HookControl(),
)

internal class HookControl {
    private val handle = AtomicReference<HookHandle?>()
    private val unhookRequested = AtomicBoolean(false)

    fun bind(value: HookHandle) {
        check(handle.compareAndSet(null, value)) { "Hook control is already bound" }
        if (unhookRequested.get()) value.unhook()
    }

    fun unhook() {
        unhookRequested.set(true)
        handle.get()?.unhook()
    }
}

internal object HookDispatch {
    fun before(
        hook: PreparedHook,
        executable: Executable,
        thisObject: Any?,
        arguments: Array<Any?>,
        extras: MutableMap<String, Any?>,
        policy: CallbackErrorPolicy,
        onProtectiveError: (Throwable) -> Unit,
    ): HookDecision {
        val originalArguments = arguments.copyOf()
        val param = HookParam(
            method = executable,
            receiver = thisObject,
            args = arguments,
            extras = extras,
            initialOutcome = null,
            control = hook.control,
        )
        val replacement = hook.context.replaceAction
        return try {
            if (replacement != null) {
                param.result = replacement(param)
            } else {
                hook.context.beforeAction?.invoke(param)
            }
            param.beforeDecision()
        } catch (throwable: Throwable) {
            if (replacement != null) return HookDecision.Throw(throwable)
            when (policy) {
                CallbackErrorPolicy.PROTECTIVE -> {
                    originalArguments.copyInto(arguments)
                    onProtectiveError(throwable)
                    HookDecision.Continue
                }

                CallbackErrorPolicy.PASSTHROUGH -> HookDecision.Throw(throwable)
            }
        }
    }

    fun after(
        hook: PreparedHook,
        executable: Executable,
        thisObject: Any?,
        arguments: Array<Any?>,
        extras: MutableMap<String, Any?>,
        initialOutcome: HookOutcome,
        policy: CallbackErrorPolicy,
        onProtectiveError: (Throwable) -> Unit,
    ): HookOutcome {
        val action = hook.context.afterAction ?: return initialOutcome
        val param = HookParam(
            method = executable,
            receiver = thisObject,
            args = arguments,
            extras = extras,
            initialOutcome = initialOutcome,
            control = hook.control,
        )
        return try {
            action(param)
            param.afterOutcome()
        } catch (throwable: Throwable) {
            when (policy) {
                CallbackErrorPolicy.PROTECTIVE -> {
                    onProtectiveError(throwable)
                    initialOutcome
                }

                CallbackErrorPolicy.PASSTHROUGH -> HookOutcome.Thrown(throwable)
            }
        }
    }
}
