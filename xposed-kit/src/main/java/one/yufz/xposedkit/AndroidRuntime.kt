package one.yufz.xposedkit

import android.app.Application

/** Android runtime bridge shared by framework-neutral hook implementations. */
object XposedApplicationRuntime {
    @Volatile
    private var provider: (() -> Application?)? = null

    fun initialize(provider: () -> Application?) {
        this.provider = provider
    }

    fun currentApplication(): Application = provider?.invoke()
        ?: findCurrentApplication()
        ?: error("Current Application is unavailable")

    private fun findCurrentApplication(): Application? = runCatching {
        val activityThread = Class.forName("android.app.ActivityThread")
        activityThread.getDeclaredMethod("currentApplication").invoke(null) as? Application
    }.getOrNull()
}

/** Returns the current process application without exposing a framework helper to hook code. */
fun currentApplication(): Application = XposedApplicationRuntime.currentApplication()
