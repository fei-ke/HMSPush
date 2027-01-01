package one.yufz.hmspush.hook.hms.nm.handler

import android.app.Notification
import android.app.NotificationChannel
import android.content.Context
import android.content.ContextWrapper
import android.service.notification.StatusBarNotification
import one.yufz.hmspush.hook.hms.nm.INotificationManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import sun.misc.Unsafe
import java.util.LinkedList

class DirectActivityIntentHandlerTest {

    private object DummyManager : INotificationManager {
        override fun areNotificationsEnabled(packageName: String, userId: Int): Boolean = true
        override fun getNotificationChannel(packageName: String, userId: Int, channelId: String, boolean: Boolean): NotificationChannel? = null
        override fun notify(context: Context, packageName: String, id: Int, notification: Notification) {}
        override fun createNotificationChannels(packageName: String, userId: Int, channels: List<NotificationChannel>) {}
        override fun cancelNotification(context: Context, packageName: String, id: Int) {}
        override fun deleteNotificationChannel(packageName: String, channelId: String) {}
        override fun getActiveNotifications(packageName: String, userId: Int): Array<StatusBarNotification> = emptyArray()
        override fun getNotificationChannels(packageName: String, userId: Int): List<NotificationChannel> = emptyList()
        override fun clearHmsNotificationChannels(packageName: String, userId: Int) {}
    }

    private fun <T> allocateStub(clazz: Class<T>): T {
        val field = Unsafe::class.java.getDeclaredField("theUnsafe")
        field.isAccessible = true
        val unsafe = field.get(null) as Unsafe
        @Suppress("UNCHECKED_CAST")
        return unsafe.allocateInstance(clazz) as T
    }

    private fun stubContext(): Context = allocateStub(ContextWrapper::class.java)
    private fun stubNotification(): Notification = allocateStub(Notification::class.java)

    @Test
    fun careAboutChecksEnabledAndContentIntentPresence() {
        val ctx = stubContext()
        val notification = stubNotification()

        val disabled = DirectActivityIntentHandler(
            isEnabled = { false },
            hasContentIntent = { true },
            rewriteNotification = { _, _, _, _ -> null },
            onRewriteError = { _, _ -> },
        )
        assertFalse(disabled.careAbout(DummyManager, ctx, "com.example.app", 1, notification))

        val noContentIntent = DirectActivityIntentHandler(
            isEnabled = { true },
            hasContentIntent = { false },
            rewriteNotification = { _, _, _, _ -> null },
            onRewriteError = { _, _ -> },
        )
        assertFalse(noContentIntent.careAbout(DummyManager, ctx, "com.example.app", 1, notification))

        val enabled = DirectActivityIntentHandler(
            isEnabled = { true },
            hasContentIntent = { true },
            rewriteNotification = { _, _, _, _ -> null },
            onRewriteError = { _, _ -> },
        )
        assertTrue(enabled.careAbout(DummyManager, ctx, "com.example.app", 1, notification))
    }

    @Test
    fun handleForwardsRewrittenNotificationDownstream() {
        val ctx = stubContext()
        val original = stubNotification()
        val rewritten = stubNotification()
        var received: Notification? = null

        val handler = DirectActivityIntentHandler(
            isEnabled = { true },
            hasContentIntent = { true },
            rewriteNotification = { _, _, _, _ -> rewritten },
            onRewriteError = { _, _ -> },
        )
        val downstream = object : NotificationHandler {
            override fun careAbout(manager: INotificationManager, context: Context, packageName: String, id: Int, notification: Notification) = true
            override fun handle(chain: NotificationHandler.Chain, manager: INotificationManager, context: Context, packageName: String, id: Int, notification: Notification) {
                received = notification
            }
        }

        NotificationHandlers.HandlerChain(LinkedList(listOf(handler, downstream)))
            .proceed(DummyManager, ctx, "com.example.app", 10, original)

        assertSame(rewritten, received)
    }

    @Test
    fun handleFallsBackToOriginalWhenRewriteReturnsNull() {
        val ctx = stubContext()
        val original = stubNotification()
        var received: Notification? = null

        val handler = DirectActivityIntentHandler(
            isEnabled = { true },
            hasContentIntent = { true },
            rewriteNotification = { _, _, _, _ -> null },
            onRewriteError = { _, _ -> },
        )
        val downstream = object : NotificationHandler {
            override fun careAbout(manager: INotificationManager, context: Context, packageName: String, id: Int, notification: Notification) = true
            override fun handle(chain: NotificationHandler.Chain, manager: INotificationManager, context: Context, packageName: String, id: Int, notification: Notification) {
                received = notification
            }
        }

        NotificationHandlers.HandlerChain(LinkedList(listOf(handler, downstream)))
            .proceed(DummyManager, ctx, "com.example.app", 10, original)

        assertSame(original, received)
    }

    @Test
    fun handleCatchesExceptionAndProceedsWithOriginalNotification() {
        val ctx = stubContext()
        val original = stubNotification()
        var received: Notification? = null
        var recordedErrorPkg: String? = null
        var recordedError: Throwable? = null

        val boom = IllegalStateException("simulated failure")
        val handler = DirectActivityIntentHandler(
            isEnabled = { true },
            hasContentIntent = { true },
            rewriteNotification = { _, _, _, _ -> throw boom },
            onRewriteError = { pkg, t ->
                recordedErrorPkg = pkg
                recordedError = t
            },
        )
        val downstream = object : NotificationHandler {
            override fun careAbout(manager: INotificationManager, context: Context, packageName: String, id: Int, notification: Notification) = true
            override fun handle(chain: NotificationHandler.Chain, manager: INotificationManager, context: Context, packageName: String, id: Int, notification: Notification) {
                received = notification
            }
        }

        NotificationHandlers.HandlerChain(LinkedList(listOf(handler, downstream)))
            .proceed(DummyManager, ctx, "com.example.app", 10, original)

        assertSame(original, received)
        assertEquals("com.example.app", recordedErrorPkg)
        assertSame(boom, recordedError)
    }

    @Test
    fun computeRequestCodeIsDeterministicPerPackageAndId() {
        val a1 = DirectActivityIntentHandler.computeRequestCode("com.example.chat", 101)
        val a1Repeat = DirectActivityIntentHandler.computeRequestCode("com.example.chat", 101)
        val a2 = DirectActivityIntentHandler.computeRequestCode("com.example.chat", 102)
        val b1 = DirectActivityIntentHandler.computeRequestCode("com.example.other", 101)

        assertEquals(a1, a1Repeat)
        assertNotEquals(a1, a2)
        assertNotEquals(a1, b1)
    }
}
