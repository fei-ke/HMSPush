package one.yufz.xposedkit

import java.lang.reflect.Executable
import java.util.concurrent.atomic.AtomicReference

/**
 * Process-local Hook API binding used by the global hook extensions.
 *
 * The binding lives in the module ClassLoader. Android target processes are
 * independent, and a hot-reload generation using a new ClassLoader gets a new
 * binding as well.
 */
object XposedHooks {
    private val current = AtomicReference<HookApi?>()

    val isInitialized: Boolean
        get() = current.get() != null

    val api: HookApi
        get() = current.get()
            ?: error("XposedHooks is not initialized in this process")

    /**
     * Installs the backend once. Repeating the call with the same object is
     * idempotent; binding a different object fails to expose double entry loads.
     */
    fun <T : HookApi> initialize(api: T): T {
        while (true) {
            val existing = current.get()
            if (existing === api) return api
            check(existing == null) {
                "XposedHooks is already initialized with ${existing?.backend}"
            }
            if (current.compareAndSet(null, api)) return api
        }
    }

    internal fun resetForTests() {
        current.set(null)
    }
}

/** Uses the process-local backend initialized through [XposedHooks.initialize]. */
fun Executable.hook(
    options: HookOptions = HookOptions(),
    callback: HookCallback,
): HookHandle = XposedHooks.api.hook(this, options, callback)

/** Uses the process-local backend initialized through [XposedHooks.initialize]. */
fun hooks(block: HookScope.() -> Unit) {
    XposedHooks.api.hooks(block)
}
