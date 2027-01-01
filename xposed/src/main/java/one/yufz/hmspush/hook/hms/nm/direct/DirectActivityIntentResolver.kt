package one.yufz.hmspush.hook.hms.nm.direct

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Patterns
import one.yufz.hmspush.hook.XLog

data class ResolvedActivityCandidate(
    val packageName: String?,
    val exported: Boolean,
    val permission: String?,
)

interface IntentResolutionEnvironment<I> {
    fun parseUri(intentUri: String): I?
    fun createActionIntent(action: String): I
    fun getLaunchIntentForPackage(packageName: String): I?
    fun clearSelector(intent: I)
    fun ensureAntiPermissionLeakClipData(intent: I)
    fun getComponentPackageName(intent: I): String?
    fun getIntentPackage(intent: I): String?
    fun setPackage(intent: I, packageName: String)
    fun resolveActivity(intent: I): ResolvedActivityCandidate?
    fun hasPermission(permission: String): Boolean
    fun addFlags(intent: I, flags: Int)
    fun setFlags(intent: I, flags: Int)
    fun putStringExtra(intent: I, key: String, value: String)
    fun putIntExtra(intent: I, key: String, value: Int)
    fun isWebUrl(url: String): Boolean
}

object DirectActivityIntentResolver {
    const val FLAGS_INTENT_URI = Intent.FLAG_ACTIVITY_NEW_TASK
    const val FLAGS_DEFAULT_LAUNCH =
        Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_SINGLE_TOP or
            Intent.FLAG_ACTIVITY_REORDER_TO_FRONT

    fun resolve(
        context: Context,
        rawSelfShowInfo: ByteArray,
        notificationPackageName: String,
        notifyId: Int,
    ): Intent? {
        return resolve(
            rawSelfShowInfo = rawSelfShowInfo,
            notificationPackageName = notificationPackageName,
            notifyId = notifyId,
            env = AndroidIntentResolutionEnvironment(context),
        )
    }

    internal fun <I> resolve(
        rawSelfShowInfo: ByteArray,
        notificationPackageName: String,
        notifyId: Int,
        env: IntentResolutionEnvironment<I>,
    ): I? {
        val message = PushSelfShowParser.parse(rawSelfShowInfo) ?: return null
        val spec = PushSelfShowParser.resolveLaunchSpec(
            message = message,
            notificationPackageName = notificationPackageName,
            notifyId = notifyId,
            isWebUrl = env::isWebUrl,
        ) ?: return null

        val intent = when (spec) {
            is DirectLaunchSpec.ParseUri -> {
                val parsed = env.parseUri(spec.intentUri) ?: return null
                env.clearSelector(parsed)
                env.ensureAntiPermissionLeakClipData(parsed)
                parsed
            }

            is DirectLaunchSpec.Action -> {
                val actionIntent = env.createActionIntent(spec.action)
                env.clearSelector(actionIntent)
                actionIntent
            }

            is DirectLaunchSpec.LauncherHome -> {
                val launchIntent = env.getLaunchIntentForPackage(spec.targetPackage) ?: return null
                env.clearSelector(launchIntent)
                launchIntent
            }
        }

        val componentPkg = env.getComponentPackageName(intent)
        if (componentPkg != null && componentPkg != spec.targetPackage) {
            return null
        }

        val existingIntentPkg = env.getIntentPackage(intent)
        if (existingIntentPkg != null && existingIntentPkg != spec.targetPackage) {
            return null
        }

        env.clearSelector(intent)
        env.setPackage(intent, spec.targetPackage)

        val resolved = env.resolveActivity(intent) ?: return null
        if (resolved.packageName != spec.targetPackage) return null
        if (!resolved.exported) return null

        val requiredPermission = resolved.permission
        if (!requiredPermission.isNullOrEmpty() && !env.hasPermission(requiredPermission)) {
            return null
        }

        if (spec.useIntentUriFlags) {
            env.addFlags(intent, FLAGS_INTENT_URI)
        } else {
            env.setFlags(intent, FLAGS_DEFAULT_LAUNCH)
        }

        applyExtras(intent, spec.extras, env)
        return intent
    }

    private fun <I> applyExtras(
        intent: I,
        extras: DirectLaunchExtras,
        env: IntentResolutionEnvironment<I>,
    ) {
        env.putStringExtra(intent, PushSelfShowParser.EXTRA_PUSH_MSG_ID, extras.msgId)
        env.putStringExtra(intent, PushSelfShowParser.EXTRA_PUSH_CMD_TYPE, extras.cmdType)
        env.putIntExtra(intent, PushSelfShowParser.EXTRA_PUSH_NOTIFY_ID, extras.notifyId)
        env.putStringExtra(intent, PushSelfShowParser.EXTRA_ANALYTIC_INFO, extras.analyticInfo)
        env.putStringExtra(intent, PushSelfShowParser.EXTRA_PUSH_DATA_VERSION, extras.dataVersion)
        env.putStringExtra(intent, PushSelfShowParser.EXTRA_HW_FROM, extras.hwFrom)
        extras.dataExtras.forEach { (key, value) ->
            env.putStringExtra(intent, key, value)
        }
    }
}

private class AndroidIntentResolutionEnvironment(
    private val context: Context,
) : IntentResolutionEnvironment<Intent> {
    companion object {
        private const val TAG = "DirectIntentEnv"
        private const val CLIP_DATA_LABEL = "avoid intent add read permission flags"
        private const val CLIP_DATA_TEXT = "avoid"
    }

    override fun parseUri(intentUri: String): Intent? {
        return try {
            Intent.parseUri(intentUri, 0)
        } catch (t: Throwable) {
            XLog.e(TAG, "Failed to parse intentUri", t)
            null
        }
    }

    override fun createActionIntent(action: String): Intent = Intent(action)

    override fun getLaunchIntentForPackage(packageName: String): Intent? {
        return try {
            context.packageManager.getLaunchIntentForPackage(packageName)
        } catch (t: Throwable) {
            XLog.e(TAG, "getLaunchIntentForPackage failed for $packageName", t)
            null
        }
    }

    override fun clearSelector(intent: Intent) {
        intent.selector = null
    }

    override fun ensureAntiPermissionLeakClipData(intent: Intent) {
        if (intent.clipData == null) {
            intent.clipData = ClipData.newPlainText(CLIP_DATA_LABEL, CLIP_DATA_TEXT)
        }
    }

    override fun getComponentPackageName(intent: Intent): String? = intent.component?.packageName

    override fun getIntentPackage(intent: Intent): String? = intent.`package`

    override fun setPackage(intent: Intent, packageName: String) {
        intent.setPackage(packageName)
    }

    override fun resolveActivity(intent: Intent): ResolvedActivityCandidate? {
        return try {
            val info = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                ?: return null
            val activityInfo = info.activityInfo ?: return null
            val effectivePermission = activityInfo.permission?.takeIf { it.isNotEmpty() }
                ?: activityInfo.applicationInfo?.permission?.takeIf { it.isNotEmpty() }
            ResolvedActivityCandidate(
                packageName = activityInfo.packageName ?: activityInfo.applicationInfo?.packageName,
                exported = activityInfo.exported,
                permission = effectivePermission,
            )
        } catch (t: Throwable) {
            XLog.e(TAG, "resolveActivity failed", t)
            null
        }
    }

    override fun hasPermission(permission: String): Boolean {
        return try {
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        } catch (t: Throwable) {
            XLog.e(TAG, "checkSelfPermission failed for $permission", t)
            false
        }
    }

    override fun addFlags(intent: Intent, flags: Int) {
        intent.addFlags(flags)
    }

    override fun setFlags(intent: Intent, flags: Int) {
        intent.flags = flags
    }

    override fun putStringExtra(intent: Intent, key: String, value: String) {
        intent.putExtra(key, value)
    }

    override fun putIntExtra(intent: Intent, key: String, value: Int) {
        intent.putExtra(key, value)
    }

    override fun isWebUrl(url: String): Boolean {
        if (PushSelfShowParser.isLikelyWebUrl(url)) return true
        val webUrlPattern = Patterns.WEB_URL
        return webUrlPattern?.matcher(url.trim())?.matches() == true
    }
}
