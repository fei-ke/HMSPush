package one.yufz.xposedkit

/** Framework-neutral description of the package currently being hooked. */
data class HookTarget(
    val packageName: String,
    val processName: String,
    val classLoader: ClassLoader,
)
