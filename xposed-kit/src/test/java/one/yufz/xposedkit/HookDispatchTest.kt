package one.yufz.xposedkit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HookDispatchTest {
    private val executable = Target::class.java.getDeclaredMethod("value", String::class.java)

    @Test
    fun protectiveBeforeFailureRestoresArgumentsAndContinues() {
        val failure = IllegalStateException("broken callback")
        var reported: Throwable? = null
        val arguments = arrayOf<Any?>("input")
        val hook = prepareHook {
            doBefore {
                args[0] = "partially mutated"
                throw failure
            }
        }

        val decision = HookDispatch.before(
            hook = hook,
            executable = executable,
            thisObject = Target(),
            arguments = arguments,
            extras = mutableMapOf(),
            policy = CallbackErrorPolicy.PROTECTIVE,
            onProtectiveError = { reported = it },
        )

        assertSame(HookDecision.Continue, decision)
        assertSame(failure, reported)
        assertEquals("input", arguments[0])
    }

    @Test
    fun replacementFailurePropagatesUnderDefaultProtectivePolicy() {
        val failure = IllegalStateException("replacement failed")
        val hook = prepareHook { replace { throw failure } }

        val decision = HookDispatch.before(
            hook = hook,
            executable = executable,
            thisObject = Target(),
            arguments = arrayOf("input"),
            extras = mutableMapOf(),
            policy = HookOptions().callbackErrorPolicy,
            onProtectiveError = { error("must not report") },
        )

        assertSame(failure, (decision as HookDecision.Throw).throwable)
    }

    @Test
    fun passthroughBeforeFailureBecomesThrownDecision() {
        val failure = IllegalArgumentException("bad input")
        val hook = prepareHook {
            doBefore { throw failure }
        }

        val decision = HookDispatch.before(
            hook = hook,
            executable = executable,
            thisObject = Target(),
            arguments = arrayOf("input"),
            extras = mutableMapOf(),
            policy = CallbackErrorPolicy.PASSTHROUGH,
            onProtectiveError = { error("must not report") },
        )

        assertSame(failure, (decision as HookDecision.Throw).throwable)
    }

    @Test
    fun dslSharesExtrasAndAllowsAfterToChangeResult() {
        val arguments = arrayOf<Any?>("before")
        val extras = mutableMapOf<String, Any?>()
        val hook = prepareHook {
            doBefore {
                args[0] = "after"
                extras["marker"] = 42
            }
            doAfter {
                assertEquals("after", args[0])
                assertEquals(42, extras["marker"])
                assertEquals("original", result)
                result = "changed"
            }
        }

        val decision = HookDispatch.before(
            hook,
            executable,
            Target(),
            arguments,
            extras,
            CallbackErrorPolicy.PROTECTIVE,
        ) { error("unexpected") }
        assertSame(HookDecision.Continue, decision)

        val outcome = HookDispatch.after(
            hook,
            executable,
            Target(),
            arguments,
            extras,
            HookOutcome.Returned("original"),
            CallbackErrorPolicy.PROTECTIVE,
        ) { error("unexpected") }

        assertEquals("changed", (outcome as HookOutcome.Returned).value)
    }

    @Test
    fun replaceTakesPrecedenceOverBefore() {
        var beforeCalled = false
        val hook = prepareHook {
            doBefore { beforeCalled = true }
            replace { "replacement" }
        }

        val decision = HookDispatch.before(
            hook,
            executable,
            Target(),
            arrayOf("input"),
            mutableMapOf(),
            CallbackErrorPolicy.PROTECTIVE,
        ) { error("unexpected") }

        assertEquals("replacement", (decision as HookDecision.Return).value)
        assertEquals(false, beforeCalled)
    }

    @Test
    fun staticHookFailsWhenCallbackReadsThisObject() {
        val staticExecutable = Target::class.java.getDeclaredMethod("staticValue")
        val hook = prepareHook {
            doBefore { thisObject }
        }

        val decision = HookDispatch.before(
            hook,
            staticExecutable,
            null,
            emptyArray(),
            mutableMapOf(),
            CallbackErrorPolicy.PASSTHROUGH,
        ) { error("must not report") }

        val failure = (decision as HookDecision.Throw).throwable
        assertTrue(failure is IllegalStateException)
        assertTrue(checkNotNull(failure.message).contains("static"))
    }

    @Suppress("unused")
    private class Target {
        fun value(input: String): String = input

        companion object {
            @JvmStatic
            fun staticValue() = Unit
        }
    }
}
