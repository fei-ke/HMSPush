package one.yufz.xposedkit

/** State which can be invalidated when a framework replaces its hook handle. */
internal interface InvalidatableHookHandle {
    fun invalidate()
}

/**
 * Serializes framework installation and bookkeeping for hooks with an id.
 *
 * Keeping the framework operation inside [transaction] ensures the registry
 * order cannot diverge from the framework's atomic replacement order.
 */
internal class HookIdRegistry<K : Any, H : InvalidatableHookHandle> {
    private val lock = Any()
    private val handles = mutableMapOf<K, H>()

    fun <R> transaction(block: Transaction.() -> R): R = synchronized(lock) {
        Transaction().block()
    }

    inner class Transaction internal constructor() {
        fun register(key: K, handle: H) {
            handles.put(key, handle)?.invalidate()
        }

        fun remove(key: K, handle: H) {
            if (handles[key] === handle) handles.remove(key)
        }

        fun isCurrent(key: K, handle: H): Boolean = handles[key] === handle
    }
}
