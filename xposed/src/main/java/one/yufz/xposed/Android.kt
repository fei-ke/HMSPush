package one.yufz.xposed

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import dalvik.system.BaseDexClassLoader
import one.yufz.hmspush.common.doOnce
import one.yufz.hmspush.hook.XLog
import one.yufz.xposedkit.HookHandle

private const val TAG = "AndroidHookUtils"

fun onApplicationAttachContext(callback: Application.() -> Unit) {
    ContextWrapper::class.java.hookMethod("attachBaseContext", Context::class.java) {
        doAfter {
            if (thisObject is Application) {
                unhook()
                callback(thisObject as Application)
            }

        }
    }
}

fun onDexClassLoaderLoaded(callback: ClassLoader.(unhook: () -> Unit) -> Unit) {
    var unhooks: Set<HookHandle>? = null

    unhooks = BaseDexClassLoader::class.java.hookAllConstructor {
        doAfter {
            val hookContext = this@hookAllConstructor
            val dexClassLoader = thisObject as ClassLoader

            hookContext.doOnce(dexClassLoader) {
                callback(dexClassLoader) {
                    unhooks?.forEach { it.unhook() }
                }
            }
        }
    }
}
