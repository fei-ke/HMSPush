package one.yufz.xposedkit

import android.util.Log
import java.lang.reflect.Executable

/** Framework-neutral logging and runtime services installed by the active module entry. */
fun interface XposedLogSink {
    fun log(priority: Int, tag: String, message: String, throwable: Throwable?)
}

object XposedLogging {
    private val androidLogSink = XposedLogSink { priority, tag, message, throwable ->
        if (throwable == null) {
            Log.println(priority, tag, message)
        } else {
            Log.println(priority, tag, "$message\n${Log.getStackTraceString(throwable)}")
        }
    }

    @Volatile
    private var sink: XposedLogSink = androidLogSink

    fun initialize(sink: XposedLogSink) {
        this.sink = sink
    }

    fun log(priority: Int, tag: String, message: String, throwable: Throwable? = null) {
        sink.log(priority, tag, message, throwable)
    }
}

object XposedRuntime {
    @Volatile
    private var deoptimizer: (Executable) -> Unit = {}

    fun initialize(deoptimizer: (Executable) -> Unit) {
        this.deoptimizer = deoptimizer
    }

    fun deoptimize(executable: Executable) {
        deoptimizer(executable)
    }
}
