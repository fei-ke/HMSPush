package one.yufz.xposedkit

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HookIdRegistryTest {
    @Test
    fun registeringSameKeyInvalidatesPreviousHandle() {
        val registry = HookIdRegistry<String, FakeHandle>()
        val first = FakeHandle()
        val second = FakeHandle()

        registry.transaction { register("method#id", first) }
        registry.transaction { register("method#id", second) }

        assertFalse(first.active)
        assertTrue(second.active)
        assertTrue(registry.transaction { isCurrent("method#id", second) })
    }

    @Test
    fun differentKeysDoNotInvalidateEachOther() {
        val registry = HookIdRegistry<String, FakeHandle>()
        val first = FakeHandle()
        val second = FakeHandle()

        registry.transaction {
            register("first#id", first)
            register("second#id", second)
        }

        assertTrue(first.active)
        assertTrue(second.active)
    }

    @Test
    fun staleHandleCannotRemoveCurrentHandle() {
        val registry = HookIdRegistry<String, FakeHandle>()
        val first = FakeHandle()
        val second = FakeHandle()

        registry.transaction {
            register("method#id", first)
            register("method#id", second)
            remove("method#id", first)
        }

        assertTrue(registry.transaction { isCurrent("method#id", second) })
    }

    private class FakeHandle : InvalidatableHookHandle {
        var active = true
            private set

        override fun invalidate() {
            active = false
        }
    }
}
