package one.yufz.hmspush.hook

import android.util.Log
import one.yufz.xposedkit.XposedLogging
import one.yufz.xposedkit.HookParam
import java.lang.reflect.Method

object XLog {
    fun d(tag: String, message: String?) {
        XposedLogging.log(Log.DEBUG, "[HMSPush] $tag", message.toString())
    }

    fun i(tag: String, message: String?) {
        XposedLogging.log(Log.INFO, "[HMSPush] $tag", message.toString())
    }

    fun e(tag: String, message: String?, throwable: Throwable?) {
        XposedLogging.log(Log.ERROR, "[HMSPush] $tag", message.toString(), throwable)
    }

    fun HookParam.logMethod(tag: String, stackTrace: Boolean = false) {
        d(tag, "╔═══════════════════════════════════════════════════════")
        d(tag, method.toString())
        d(tag, "${method.name} called with ${args.contentDeepToString()}")
        if (stackTrace) {
            d(tag, Log.getStackTraceString(Throwable()))
        }
        if (hasThrowable()) {
            e(tag, "${method.name} thrown", throwable)
        } else if (method is Method && (method as Method).returnType != Void.TYPE) {
            d(tag, "${method.name} return $result")
        }
        d(tag, "╚═══════════════════════════════════════════════════════")
    }
}
