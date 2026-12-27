package one.yufz.hmspush.hook.hms.icon

import android.content.Context
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import one.yufz.hmspush.common.IconData
import one.yufz.hmspush.common.IconData.Companion.scaleForNotification
import one.yufz.hmspush.common.model.IconModel
import one.yufz.hmspush.hook.XLog
import one.yufz.hmspush.hook.hms.StorageContext
import java.io.File

object IconManager {
    private val iconDir = File(StorageContext.get().filesDir, "hms_push/icons")

    private val lock = Any()
    private val cache = LruCache<String, IconData>(20)

    suspend fun saveToLocal(packageName: String, jsonString: String) {
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                iconDir.mkdirs()
                val target = File(iconDir, packageName)
                val temp = File.createTempFile("icon-", ".tmp", iconDir.parentFile)
                try {
                    temp.writeText(jsonString)
                    if (!temp.renameTo(target)) {
                        check(target.isFile && target.delete() && temp.renameTo(target)) {
                            "Failed to replace icon for $packageName"
                        }
                    }
                } finally {
                    temp.delete()
                    cache.remove(packageName)
                }
            }
        }
    }

    fun getNotificationIconData(context: Context, packageName: String): IconData? = synchronized(lock) {
        cache.get(packageName)?.let { return it }
        val file = File(iconDir, packageName)
        if (!file.isFile) return null

        try {
            IconData.fromJson(file.readText()).scaleForNotification(context).also {
                cache.put(packageName, it)
            }
        } catch (t: Throwable) {
            XLog.e("IconManager", "Failed to load icon for $packageName", t)
            null
        }
    }

    suspend fun getAllIconModel(): List<IconModel> = withContext(Dispatchers.IO) {
        synchronized(lock) {
            iconDir.listFiles().orEmpty().map {
                IconModel(it.name, dataFD = ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY))
            }
        }
    }

    suspend fun deleteIcon(packages: Array<String>?) {
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                if (packages.isNullOrEmpty()) {
                    iconDir.deleteRecursively()
                    cache.evictAll()
                } else {
                    packages.forEach {
                        File(iconDir, it).delete()
                        cache.remove(it)
                    }
                }
            }
        }
    }
}
