package one.yufz.hmspush.app.prefs

import android.content.Context
import androidx.core.content.edit

class AppPrefs(val context: Context) {
    companion object {
        internal const val DEFAULT_ICON_URL = "https://github.com/BetterAndroid/android-notification-icon-project/releases/latest/download/anip-release.json"
        internal const val LEGACY_DEFAULT_ICON_URL = "https://raw.githubusercontent.com/fankes/AndroidNotifyIconAdapt/main/APP/NotifyIconsSupportConfig.json"

        internal fun effectiveIconUrl(value: String?): String =
            value?.trim()?.takeUnless { it.isEmpty() || it == LEGACY_DEFAULT_ICON_URL } ?: DEFAULT_ICON_URL
    }

    private val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    var customIconUrl: String
        get() = effectiveIconUrl(prefs.getString("custom_icon_url", null))
        set(value) = prefs.edit { putString("custom_icon_url", value.trim()) }
}