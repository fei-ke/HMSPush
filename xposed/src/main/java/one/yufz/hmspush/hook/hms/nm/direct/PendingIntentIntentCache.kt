package one.yufz.hmspush.hook.hms.nm.direct

import android.app.PendingIntent
import android.content.Intent
import one.yufz.hmspush.hook.XLog
import java.util.WeakHashMap

data class CapturedSelfShowPayload(
    val selfShowInfo: ByteArray,
    val notifyId: Int?,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CapturedSelfShowPayload) return false
        return selfShowInfo.contentEquals(other.selfShowInfo) && notifyId == other.notifyId
    }

    override fun hashCode(): Int {
        var result = selfShowInfo.contentHashCode()
        result = 31 * result + (notifyId ?: 0)
        return result
    }
}

internal class WeakKeyCache<K : Any, V> {
    private val lock = Any()
    private val cache = WeakHashMap<K, V>()

    fun put(key: K, value: V) {
        synchronized(lock) {
            // Remove first so WeakHashMap replaces the weak key reference when an equal key
            // (e.g. a new PendingIntent wrapper for the same IIntentSender) is re-inserted.
            cache.remove(key)
            cache[key] = value
        }
    }

    fun get(key: K): V? {
        synchronized(lock) {
            return cache[key]
        }
    }

    fun clear() {
        synchronized(lock) {
            cache.clear()
        }
    }
}

object PendingIntentIntentCache {
    private const val TAG = "PendingIntentIntentCache"

    const val ACTION_HMS_PUSH = "com.huawei.intent.action.PUSH"
    const val PUSH_EARTHQUAKE_ACTIVITY = "com.huawei.hms.runtimekit.stubexplicit.PushEarthquakeActivity"

    const val EXTRA_SELFSHOW_INFO = "selfshow_info"
    const val EXTRA_SELFSHOW_EVENT_ID = "selfshow_event_id"
    const val EXTRA_SELFSHOW_NOTIFY_ID = "selfshow_notify_id"
    const val EVENT_ID_CLICK = "1"

    private val cache = WeakKeyCache<PendingIntent, CapturedSelfShowPayload>()

    fun capture(pendingIntent: PendingIntent?, intent: Intent?) {
        if (pendingIntent == null || intent == null) return
        if (intent.action != ACTION_HMS_PUSH && intent.component?.className != PUSH_EARTHQUAKE_ACTIVITY) {
            return
        }

        try {
            if (intent.getStringExtra(EXTRA_SELFSHOW_EVENT_ID) != EVENT_ID_CLICK) {
                return
            }
            val rawInfo = intent.getByteArrayExtra(EXTRA_SELFSHOW_INFO)
            if (rawInfo == null || rawInfo.isEmpty()) {
                return
            }
            val notifyId = if (intent.hasExtra(EXTRA_SELFSHOW_NOTIFY_ID)) {
                intent.getIntExtra(EXTRA_SELFSHOW_NOTIFY_ID, 0)
            } else {
                null
            }
            cache.put(pendingIntent, CapturedSelfShowPayload(rawInfo.copyOf(), notifyId))
        } catch (t: Throwable) {
            XLog.e(TAG, "Failed to capture selfshow payload from PendingIntent", t)
        }
    }

    fun get(pendingIntent: PendingIntent): CapturedSelfShowPayload? = cache.get(pendingIntent)
}
