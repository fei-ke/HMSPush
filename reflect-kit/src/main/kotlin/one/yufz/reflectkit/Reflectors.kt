package one.yufz.reflectkit

import java.util.concurrent.ConcurrentHashMap

/**
 * Process-local registry of [Reflector] instances, isolated by ClassLoader identity.
 *
 * Like other static state in an injected module, this registry belongs to the module's
 * ClassLoader. A new module generation therefore receives a new registry.
 */
object Reflectors {
    private val reflectors = ConcurrentHashMap<ClassLoaderKey, Reflector>()

    /** Returns the shared reflector for [classLoader], creating it on first use. */
    @JvmStatic
    operator fun get(classLoader: ClassLoader?): Reflector =
        reflectors.computeIfAbsent(ClassLoaderKey(classLoader)) {
            Reflector(classLoader)
        }

    /** Shared reflector for classes visible to the system ClassLoader. */
    @JvmStatic
    val system: Reflector
        get() = get(ClassLoader.getSystemClassLoader())

    /** Shared reflector for bootstrap classes. */
    @JvmStatic
    val bootstrap: Reflector
        get() = get(null)

    /**
     * Releases the reflector for [classLoader] and clears its caches.
     *
     * Normal application-process use does not need this. It is intended for explicitly
     * unloaded plugin or dynamically created ClassLoaders.
     */
    @JvmStatic
    fun release(classLoader: ClassLoader?): Boolean {
        val removed = reflectors.remove(ClassLoaderKey(classLoader)) ?: return false
        removed.clearCache()
        return true
    }

    /** Releases every shared reflector owned by this module generation. */
    @JvmStatic
    fun clearAll() {
        val removed = reflectors.values.toList()
        reflectors.clear()
        removed.forEach(Reflector::clearCache)
    }

    private class ClassLoaderKey(
        private val classLoader: ClassLoader?,
    ) {
        private val hashCode = System.identityHashCode(classLoader)

        override fun equals(other: Any?): Boolean =
            other is ClassLoaderKey && other.classLoader === classLoader

        override fun hashCode(): Int = hashCode
    }
}

/** Returns the process-local shared reflector for this ClassLoader. */
fun ClassLoader?.reflector(): Reflector = Reflectors[this]
