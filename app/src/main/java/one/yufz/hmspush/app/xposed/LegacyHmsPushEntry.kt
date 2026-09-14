package one.yufz.hmspush.app.xposed

import one.yufz.hmspush.hook.HookEntryDispatcher
import one.yufz.xposedkit.HookTarget
import one.yufz.xposedkit.compat.legacy.LegacyXposedEntry

/** Legacy entry resource delegates business routing without depending on legacy API types. */
class LegacyHmsPushEntry : LegacyXposedEntry() {
    override fun onPackageReady(target: HookTarget) {
        HookEntryDispatcher.onTargetReady(target)
    }
}
