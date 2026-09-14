package one.yufz.hmspush.hook.fakedevice

import one.yufz.xposedkit.HookTarget

class QQ : Common() {

    override fun fake(target: HookTarget): Boolean {
        if (target.packageName == target.processName || target.processName.endsWith(":MSF")) {
            return super.fake(target)
        }
        return false
    }
}
