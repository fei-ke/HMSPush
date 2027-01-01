package one.yufz.hmspush.hook.hms.nm.direct

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingIntentIntentCacheTest {

    private class EqualWrapperKey(val token: String) {
        override fun equals(other: Any?): Boolean =
            other is EqualWrapperKey && other.token == token

        override fun hashCode(): Int = token.hashCode()
    }

    @Test
    fun weakKeyCacheStoresAndUpdatesEqualKeys() {
        val cache = WeakKeyCache<EqualWrapperKey, CapturedSelfShowPayload>()
        val key1 = EqualWrapperKey("binder-token-1")
        val key2 = EqualWrapperKey("binder-token-1")
        val payload1 = CapturedSelfShowPayload("first".toByteArray(), 10)
        val payload2 = CapturedSelfShowPayload("second".toByteArray(), 20)

        cache.put(key1, payload1)
        assertEquals(payload1, cache.get(key1))
        assertEquals(payload1, cache.get(key2))

        // Re-inserting with a new equal wrapper replaces value and refreshes the weak key
        cache.put(key2, payload2)
        assertEquals(payload2, cache.get(key2))
        assertEquals(payload2, cache.get(key1))

        cache.clear()
        assertNull(cache.get(key2))
    }

    @Test
    fun capturedPayloadEqualityUsesByteContentAndNotifyId() {
        val a = CapturedSelfShowPayload("hello".toByteArray(), 42)
        val b = CapturedSelfShowPayload("hello".toByteArray(), 42)
        val c = CapturedSelfShowPayload("hello".toByteArray(), 43)
        val d = CapturedSelfShowPayload("world".toByteArray(), 42)

        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertArrayEquals("hello".toByteArray(), a.selfShowInfo)
        assertNotEquals(a, c)
        assertNotEquals(a, d)
    }
}
