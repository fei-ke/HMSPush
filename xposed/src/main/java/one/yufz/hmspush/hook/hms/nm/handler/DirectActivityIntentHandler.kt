package one.yufz.hmspush.hook.hms.nm.handler

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import one.yufz.hmspush.hook.XLog
import one.yufz.hmspush.hook.hms.Prefs
import one.yufz.hmspush.hook.hms.nm.INotificationManager
import one.yufz.hmspush.hook.hms.nm.direct.DirectActivityIntentResolver
import one.yufz.hmspush.hook.hms.nm.direct.PendingIntentIntentCache
import one.yufz.hmspush.hook.util.newBuilder

class DirectActivityIntentHandler internal constructor(
    private val isEnabled: () -> Boolean,
    private val hasContentIntent: (Notification) -> Boolean,
    private val rewriteNotification: (Context, String, Int, Notification) -> Notification?,
    private val onRewriteError: (String, Throwable) -> Unit,
) : NotificationHandler {

    constructor() : this(
        isEnabled = { Prefs.prefModel.directOpenActivity },
        hasContentIntent = { it.contentIntent != null },
        rewriteNotification = ::defaultRewriteContentIntent,
        onRewriteError = { packageName, t ->
            XLog.e(TAG, "Failed to rewrite contentIntent for $packageName", t)
        },
    )

    companion object {
        private const val TAG = "DirectActivityIntent"

        internal fun computeRequestCode(packageName: String, id: Int): Int {
            return 31 * packageName.hashCode() + id
        }

        private fun defaultRewriteContentIntent(
            context: Context,
            packageName: String,
            id: Int,
            notification: Notification,
        ): Notification? {
            val originalPendingIntent = notification.contentIntent ?: return null
            val capturedPayload = PendingIntentIntentCache.get(originalPendingIntent) ?: return null

            val notifyId = capturedPayload.notifyId ?: id
            val directIntent = DirectActivityIntentResolver.resolve(
                context = context,
                rawSelfShowInfo = capturedPayload.selfShowInfo,
                notificationPackageName = packageName,
                notifyId = notifyId,
            ) ?: return null

            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val requestCode = computeRequestCode(packageName, id)
            // Use 4-arg getActivity with no creator ActivityOptions: SystemUI is the PendingIntent
            // sender (providing BAL privileges and pull-down freeform windowing options), and passing
            // sender-side BAL options during PendingIntent creation throws IllegalArgumentException
            // on Android 15+ (PENDING_INTENT_OPTIONS_CHECK).
            val directPendingIntent = PendingIntent.getActivity(context, requestCode, directIntent, flags)

            XLog.d(TAG, "Rewrote contentIntent directly to target activity for $packageName (id=$id)")
            return notification.newBuilder(context)
                .setContentIntent(directPendingIntent)
                .build()
        }
    }

    override fun careAbout(
        manager: INotificationManager,
        context: Context,
        packageName: String,
        id: Int,
        notification: Notification,
    ): Boolean {
        return isEnabled() && hasContentIntent(notification)
    }

    override fun handle(
        chain: NotificationHandler.Chain,
        manager: INotificationManager,
        context: Context,
        packageName: String,
        id: Int,
        notification: Notification,
    ) {
        val updatedNotification = try {
            rewriteNotification(context, packageName, id, notification) ?: notification
        } catch (t: Throwable) {
            onRewriteError(packageName, t)
            notification
        }

        chain.proceed(manager, context, packageName, id, updatedNotification)
    }
}
