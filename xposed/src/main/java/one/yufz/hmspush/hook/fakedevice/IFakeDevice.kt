package one.yufz.hmspush.hook.fakedevice

import one.yufz.xposedkit.HookTarget

interface IFakeDevice {
    fun fake(target: HookTarget): Boolean
}
