package one.yufz.xposedkit

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Executable

class XposedHooksTest {
    private val executable = Target::class.java.getDeclaredMethod("value")

    @Before
    fun setUp() {
        XposedHooks.resetForTests()
    }

    @After
    fun tearDown() {
        XposedHooks.resetForTests()
    }

    @Test
    fun initializationIsProcessLocalAndIdempotentForSameInstance() {
        val api = FakeHookApi(XposedBackend.LEGACY)

        assertFalse(XposedHooks.isInitialized)
        assertSame(api, XposedHooks.initialize(api))
        assertSame(api, XposedHooks.initialize(api))
        assertSame(api, XposedHooks.api)
        assertTrue(XposedHooks.isInitialized)
    }

    @Test(expected = IllegalStateException::class)
    fun differentBackendInstanceCannotSilentlyReplaceGlobalBinding() {
        XposedHooks.initialize(FakeHookApi(XposedBackend.LEGACY))
        XposedHooks.initialize(FakeHookApi(XposedBackend.MODERN))
    }

    @Test(expected = IllegalStateException::class)
    fun globalHookFailsClearlyBeforeInitialization() {
        executable.hook { replace { null } }
    }

    @Test
    fun globalHookExtensionDelegatesToInitializedApi() {
        val api = FakeHookApi(XposedBackend.MODERN)
        XposedHooks.initialize(api)

        executable.hook(HookOptions(id = "global-hook")) {
            replace { "replacement" }
        }

        assertSame(executable, api.lastExecutable)
        assertEquals("global-hook", api.lastOptions?.id)
    }

    private class FakeHookApi(
        override val backend: XposedBackend,
    ) : HookApi {
        override val capabilities: Set<HookCapability> = emptySet()
        var lastExecutable: Executable? = null
            private set
        var lastOptions: HookOptions? = null
            private set

        override fun hook(
            executable: Executable,
            options: HookOptions,
            callback: HookCallback,
        ): HookHandle {
            lastExecutable = executable
            lastOptions = options
            return FakeHookHandle(executable, options.id)
        }
    }

    private class FakeHookHandle(
        override val executable: Executable,
        override val id: String?,
    ) : HookHandle {
        override var isActive: Boolean = true
            private set

        override fun unhook() {
            isActive = false
        }

        override fun replace(callback: HookCallback): HookHandle = this
    }

    @Suppress("unused")
    private class Target {
        fun value() = Unit
    }
}
