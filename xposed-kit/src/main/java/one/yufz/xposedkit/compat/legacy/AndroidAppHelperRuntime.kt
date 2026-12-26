package one.yufz.xposedkit.compat.legacy

import android.app.AndroidAppHelper
import android.app.Application

/** Legacy-only Application provider, isolated from framework-neutral hook code. */
internal fun legacyCurrentApplication(): Application? = AndroidAppHelper.currentApplication()
