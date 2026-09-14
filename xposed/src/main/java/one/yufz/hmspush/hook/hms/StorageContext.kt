package one.yufz.hmspush.hook.hms

import one.yufz.xposedkit.currentApplication
import android.content.Context

object StorageContext {

    fun get(): Context {
        return currentApplication().createDeviceProtectedStorageContext()
    }
}
