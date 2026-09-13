package one.yufz.xposedkit

import java.lang.reflect.Executable

/** The Xposed runtime selected by the framework for the current module entry. */
enum class XposedBackend {
    LEGACY,
    MODERN,
}

/** Hook features whose guarantees differ between the two backends. */
enum class HookCapability {
    HOOK_ID,
    ATOMIC_REPLACE,
}

/** Controls failures thrown by a [HookAction] or [ReplaceAction]. */
enum class CallbackErrorPolicy {
    /** Log the callback failure and preserve normal target execution/result. */
    PROTECTIVE,

    /** Deliver the callback failure to the hooked method's caller. */
    PASSTHROUGH,
}

data class HookOptions(
    val priority: Int = DEFAULT_PRIORITY,
    /**
     * A framework-enforced unique id on modern API 102. On legacy it remains
     * descriptive metadata and [HookHandle.replace] is non-atomic.
     */
    val id: String? = null,
    val callbackErrorPolicy: CallbackErrorPolicy = CallbackErrorPolicy.PROTECTIVE,
) {
    init {
        require(id == null || id.isNotBlank()) { "Hook id must not be blank" }
    }

    companion object {
        /** Both legacy Xposed and libxposed use larger values as earlier hooks. */
        const val DEFAULT_PRIORITY: Int = 50
    }
}

typealias HookAction = HookParam.() -> Unit
typealias ReplaceAction = HookParam.() -> Any?
typealias HookCallback = HookContext.() -> Unit

/**
 * Hook-only API shared by legacy Xposed and libxposed API 102.
 *
 * Member discovery and reflection helpers intentionally live outside this API,
 * so callers can use DexKit, libxposed-helper, or another resolver independently.
 */
interface HookApi {
    val backend: XposedBackend
    val capabilities: Set<HookCapability>

    fun hook(
        executable: Executable,
        options: HookOptions = HookOptions(),
        callback: HookCallback,
    ): HookHandle
}

interface HookHandle {
    val executable: Executable
    val id: String?
    val isActive: Boolean

    /** Idempotently removes this hook. */
    fun unhook()

    /**
     * Replaces this callback while retaining the executable and options.
     * Replacement is atomic only when [HookCapability.ATOMIC_REPLACE] is present.
     */
    fun replace(callback: HookCallback): HookHandle
}

/** Configures callbacks for a hook. */
class HookContext internal constructor() {
    internal var beforeAction: HookAction? = null
        private set
    internal var afterAction: HookAction? = null
        private set
    internal var replaceAction: ReplaceAction? = null
        private set

    fun doBefore(action: HookAction) {
        beforeAction = action
    }

    fun doAfter(action: HookAction) {
        afterAction = action
    }

    /** Registers a replacement callback, which takes precedence over [doBefore]. */
    fun replace(action: ReplaceAction) {
        replaceAction = action
    }
}

/** Framework-neutral counterpart of XC_MethodHook.MethodHookParam. */
class HookParam internal constructor(
    val method: Executable,
    private val receiver: Any?,
    /** Mutate array elements to change arguments before target execution. */
    val args: Array<Any?>,
    /** Per-invocation state shared between before/replace and after callbacks. */
    val extras: MutableMap<String, Any?>,
    initialOutcome: HookOutcome?,
    private val control: HookControl,
) {
    /**
     * Receiver of an instance method or constructor.
     *
     * Static methods have no receiver. Accessing this property from their callbacks is a caller
     * error and fails immediately instead of propagating a nullable value through hook code.
     */
    val thisObject: Any
        get() = checkNotNull(receiver) {
            "${method.declaringClass.name}#${method.name} is static and has no thisObject"
        }

    private var outcome: HookOutcome? = initialOutcome
    private var outcomeChanged: Boolean = false

    var result: Any?
        get() = (outcome as? HookOutcome.Returned)?.value
        set(value) {
            outcome = HookOutcome.Returned(value)
            outcomeChanged = true
        }

    var throwable: Throwable?
        get() = (outcome as? HookOutcome.Thrown)?.throwable
        set(value) {
            outcome = if (value == null) HookOutcome.Returned(result) else HookOutcome.Thrown(value)
            outcomeChanged = true
        }

    fun hasThrowable(): Boolean = outcome is HookOutcome.Thrown

    /** Unhooks the callback which created this invocation. */
    fun unhook() = control.unhook()

    internal fun beforeDecision(): HookDecision = when {
        !outcomeChanged -> HookDecision.Continue
        outcome is HookOutcome.Returned -> HookDecision.Return(result)
        else -> HookDecision.Throw(checkNotNull(throwable))
    }

    internal fun afterOutcome(): HookOutcome = checkNotNull(outcome)
}

/** Allows member.hook { ... } without storing framework state globally. */
class HookScope internal constructor(
    private val api: HookApi,
) {
    fun Executable.hook(
        options: HookOptions = HookOptions(),
        callback: HookCallback,
    ): HookHandle = api.hook(this, options, callback)
}

fun HookApi.hooks(block: HookScope.() -> Unit) {
    HookScope(this).block()
}

fun Executable.hook(
    api: HookApi,
    options: HookOptions = HookOptions(),
    callback: HookCallback,
): HookHandle = api.hook(this, options, callback)
