package one.yufz.hmspush.app.xposed

import one.yufz.hmspush.hook.HookEntryDispatcher
import one.yufz.xposedkit.HookTarget
import one.yufz.xposedkit.compat.modern.ModernXposedEntry

/** Modern entry resource delegates business routing without depending on libxposed API types. */
class ModernHmsPushEntry : ModernXposedEntry() {
    override fun onPackageReady(target: HookTarget) {
        HookEntryDispatcher.onTargetReady(target)
    }

    override fun onSystemServerReady(classLoader: ClassLoader) {
        HookEntryDispatcher.onSystemServerReady(classLoader)
    }
}
