package one.yufz.hmspush.hook.fakedevice

import one.yufz.xposedkit.HookTarget

class FakeEmuiOnly : IFakeDevice {
    override fun fake(target: HookTarget): Boolean {
        fakeProperty(Property.EMUI_VERSION)
        return true
    }
}
