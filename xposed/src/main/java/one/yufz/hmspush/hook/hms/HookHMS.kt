package one.yufz.hmspush.hook.hms

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.database.CursorWindow
import android.os.Build
import android.os.Bundle
import com.huawei.android.app.NotificationManagerEx
import dalvik.system.DexClassLoader
import one.yufz.xposedkit.HookTarget
import one.yufz.hmspush.hook.XLog
import one.yufz.hmspush.hook.bridge.HookContentProvider
import one.yufz.hmspush.hook.hms.dummy.HookDummyActivity
import one.yufz.hmspush.hook.hms.nm.direct.PendingIntentIntentCache
import one.yufz.reflectkit.Reflector
import one.yufz.xposed.*
import org.lsposed.hiddenapibypass.HiddenApiBypass

class HookHMS {
    companion object {
        private const val TAG = "HookHMS"
    }

    fun hook(target: HookTarget) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            HiddenApiBypass.addHiddenApiExemptions("")
        }
        hookPendingIntent()

        DexClassLoader::class.java.hookAllConstructor {
            doAfter {
                val dexPath = args[0] as String
                if (dexPath.contains("com.huawei.hms.push")) {
                    XLog.d(TAG, "load push related dex path: $dexPath")

                    val paths = dexPath.split("/")
                    val version = paths.getOrNull(paths.size - 2)?.toIntOrNull() ?: 0

                    XLog.d(TAG, "load push version: $version")

                    val classLoader = thisObject as ClassLoader

                    if (HookPushNC.canHook(classLoader)) {
                        HookPushNC.hook(classLoader)
                    } else {
                        hookLegacyPush(classLoader)
                    }
                } else if (dexPath.contains("com.huawei.hms.runtimekit")) {
                    RuntimeKitHook.hook(thisObject as ClassLoader)
                    HookLegacyTokenRequest.hook(thisObject as ClassLoader)
                }
            }
        }

        if (Build.VERSION.SDK_INT >= 33) {
            CursorWindow::class.java["sCursorWindowSize"] = 1024 * 1024 * 8
        }

        HookContentProvider().hook(target.classLoader)
        fakeFingerprint(target.classLoader)

        HookForegroundService.hook(target.classLoader)

        HookDummyActivity.hook(target.classLoader)
    }

    private fun hookPendingIntent() {
        val activityHook: HookCallback = {
            doBefore {
                val intent = args[2] as? Intent ?: return@doBefore
                if (intent.component?.className == PendingIntentIntentCache.PUSH_EARTHQUAKE_ACTIVITY) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                }
            }
            doAfter {
                PendingIntentIntentCache.capture(result as? PendingIntent, args[2] as? Intent)
            }
        }

        hookPendingIntentMethod(
            "getActivity",
            arrayOf(Context::class.java, Int::class.java, Intent::class.java, Int::class.java),
            activityHook,
        )
        hookPendingIntentMethod(
            "getActivity",
            arrayOf(Context::class.java, Int::class.java, Intent::class.java, Int::class.java, Bundle::class.java),
            activityHook,
        )
        hookPendingIntentMethod(
            "getBroadcast",
            arrayOf(Context::class.java, Int::class.java, Intent::class.java, Int::class.java),
        ) {
            doAfter {
                PendingIntentIntentCache.capture(result as? PendingIntent, args[2] as? Intent)
            }
        }
    }

    private fun hookPendingIntentMethod(
        methodName: String,
        parameterTypes: Array<Class<*>>,
        callback: HookCallback,
    ) {
        try {
            PendingIntent::class.java.hookMethod(methodName, *parameterTypes, callback = callback)
        } catch (e: NoSuchMethodException) {
            XLog.e(TAG, "PendingIntent.$methodName not found, skipping hook", e)
        }
    }

    private fun hookLegacyPush(classLoader: ClassLoader) {
        XLog.d(TAG, "hookLegacyPush() called with: classLoader = $classLoader")

        try {
            Reflector(classLoader).findClass("com.huawei.hms.pushnc.entity.PushSelfShowMessage")
        } catch (e: ClassNotFoundException) {
            XLog.d(TAG, "PushSelfShowMessage not Found, stop hook")
            return
        }

        PushSignWatcher.watch()

        Class::class.java.hookMethod("forName", String::class.java, Boolean::class.java, ClassLoader::class.java) {
            doBefore {
                if (args[0] == NotificationManagerEx::class.java.name) {
                    result = NotificationManagerEx::class.java
                }
            }
        }
    }

    private fun fakeFingerprint(classLoader: ClassLoader) {
        classLoader.findClass("com.huawei.hms.auth.api.CheckFingerprintRequest")
            .hookMethod("parseEntity", String::class.java) {
                doBefore {
                    if (Prefs.isDisableSignature()) {
                        val request = args[0] as String
                        if (request.contains("auth.checkFingerprint")) {
                            val response = """{"header":{"auth_rtnCode":"0"},"body":{}}"""
                            thisObject.callMethod("call", response)
                            result = null
                        }
                    }
                }
            }
    }
}
