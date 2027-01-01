package one.yufz.hmspush.hook.hms.nm.direct

import org.json.JSONException
import org.json.JSONObject

data class PushSelfShowMessageData(
    val msgId: String,
    val cmd: String,
    val dispPkgName: String,
    val appPackageName: String,
    val intentUri: String,
    val acn: String,
    val url: String,
    val analyticInfo: String,
    val from: String,
    val dataExtras: Map<String, String>,
    val notifyIdFromJson: Int?,
    val hasLegacyClickExtras: Boolean = false,
)

data class DirectLaunchExtras(
    val msgId: String,
    val cmdType: String,
    val notifyId: Int,
    val analyticInfo: String,
    val dataVersion: String = PushSelfShowParser.PUSH_DATA_VERSION,
    val hwFrom: String,
    val dataExtras: Map<String, String>,
)

sealed class DirectLaunchSpec {
    abstract val targetPackage: String
    abstract val useIntentUriFlags: Boolean
    abstract val extras: DirectLaunchExtras

    data class ParseUri(
        override val targetPackage: String,
        val intentUri: String,
        override val extras: DirectLaunchExtras,
    ) : DirectLaunchSpec() {
        override val useIntentUriFlags: Boolean = true
    }

    data class Action(
        override val targetPackage: String,
        val action: String,
        override val extras: DirectLaunchExtras,
    ) : DirectLaunchSpec() {
        override val useIntentUriFlags: Boolean = false
    }

    data class LauncherHome(
        override val targetPackage: String,
        override val extras: DirectLaunchExtras,
    ) : DirectLaunchSpec() {
        override val useIntentUriFlags: Boolean = false
    }
}

object PushSelfShowParser {
    const val CMD_COSA = "cosa"
    const val CMD_APP = "app"
    const val CMD_URL = "url"

    const val EXTRA_PUSH_MSG_ID = "_push_msgid"
    const val EXTRA_PUSH_CMD_TYPE = "_push_cmd_type"
    const val EXTRA_PUSH_NOTIFY_ID = "_push_notifyid"
    const val EXTRA_ANALYTIC_INFO = "analyticInfo"
    const val EXTRA_PUSH_DATA_VERSION = "_push_data_version"
    const val EXTRA_HW_FROM = "_hw_from"
    const val PUSH_DATA_VERSION = "1"

    private const val ANALYTIC_KEY_SOURCE = "source"
    private const val ANALYTIC_VALUE_SOURCE = "Huawei Push"
    private const val ANALYTIC_KEY_MEDIUM = "medium"
    private const val ANALYTIC_VALUE_MEDIUM = "Push"

    private val BARE_DOMAIN_REGEX = Regex("^[a-zA-Z0-9-]+(\\.[a-zA-Z0-9-]+)+([/?#].*)?$")

    fun parse(rawBytes: ByteArray): PushSelfShowMessageData? {
        if (rawBytes.isEmpty()) return null
        return parse(String(rawBytes, Charsets.UTF_8))
    }

    fun parse(rawJson: String): PushSelfShowMessageData? {
        if (rawJson.isBlank()) return null
        val root = try {
            JSONObject(rawJson)
        } catch (_: JSONException) {
            return null
        }

        val from = root.optNonNullString("from")
        val msgContent = root.optJSONObject("msgContent") ?: return null
        val msgId = when (val rawMsgId = msgContent.opt("msgId")) {
            is String -> rawMsgId
            is Int -> rawMsgId.toString()
            is Long -> rawMsgId.toString()
            else -> return null
        }

        val dispPkgName = msgContent.optNonNullString("dispPkgName")
        val notifyIdFromJson = if (msgContent.has("notifyId") && !msgContent.isNull("notifyId")) {
            val value = msgContent.optInt("notifyId", -1)
            value.takeIf { it != -1 }
        } else {
            null
        }
        val analyticInfo = normalizeAnalyticInfo(msgContent.optNonNullString("analyticInfo"))
        val dataExtras = parseDataExtras(msgContent.optNonNullString("data"))
        val hasLegacyClickExtras = (msgContent.optJSONArray("extras")?.length() ?: 0) > 0

        val psContent = msgContent.optJSONObject("psContent") ?: return null
        val cmd = psContent.optNonNullString("cmd")
        if (cmd.isEmpty()) return null

        val param = psContent.optJSONObject("param") ?: return null
        return when (cmd) {
            CMD_COSA, CMD_APP -> PushSelfShowMessageData(
                msgId = msgId,
                cmd = cmd,
                dispPkgName = dispPkgName,
                appPackageName = param.optNonNullString("appPackageName"),
                intentUri = param.optNonNullString("intentUri"),
                acn = param.optNonNullString("acn"),
                url = "",
                analyticInfo = analyticInfo,
                from = from,
                dataExtras = dataExtras,
                notifyIdFromJson = notifyIdFromJson,
                hasLegacyClickExtras = hasLegacyClickExtras,
            )

            CMD_URL -> PushSelfShowMessageData(
                msgId = msgId,
                cmd = cmd,
                dispPkgName = dispPkgName,
                appPackageName = param.optNonNullString("appPackageName"),
                intentUri = "",
                acn = "",
                url = param.optNonNullString("url"),
                analyticInfo = analyticInfo,
                from = from,
                dataExtras = dataExtras,
                notifyIdFromJson = notifyIdFromJson,
                hasLegacyClickExtras = hasLegacyClickExtras,
            )

            else -> null
        }
    }

    fun resolveLaunchSpec(
        message: PushSelfShowMessageData,
        notificationPackageName: String,
        notifyId: Int,
        isWebUrl: (String) -> Boolean = ::isLikelyWebUrl,
    ): DirectLaunchSpec? {
        // Legacy v2 customize payloads (msgContent.extras JSONArray) are delivered only via
        // com.huawei.android.push.intent.CLICK broadcast from HMS Core's click handler.
        if (message.hasLegacyClickExtras) {
            return null
        }

        val extras = DirectLaunchExtras(
            msgId = message.msgId,
            cmdType = message.cmd,
            notifyId = notifyId,
            analyticInfo = message.analyticInfo,
            hwFrom = message.from,
            dataExtras = message.dataExtras,
        )

        return when (message.cmd) {
            CMD_COSA, CMD_APP -> {
                val targetPkg = message.appPackageName
                    .ifEmpty { message.dispPkgName }
                    .ifEmpty { notificationPackageName }
                if (targetPkg.isEmpty()) return null

                when {
                    message.intentUri.isNotEmpty() -> DirectLaunchSpec.ParseUri(
                        targetPackage = targetPkg,
                        intentUri = message.intentUri,
                        extras = extras,
                    )

                    message.acn.isNotEmpty() -> DirectLaunchSpec.Action(
                        targetPackage = targetPkg,
                        action = message.acn,
                        extras = extras,
                    )

                    else -> DirectLaunchSpec.LauncherHome(
                        targetPackage = targetPkg,
                        extras = extras,
                    )
                }
            }

            CMD_URL -> {
                if (message.url.isEmpty() || isLikelyWebUrl(message.url) || isWebUrl(message.url)) {
                    return null
                }
                val targetPkg = message.dispPkgName
                    .ifEmpty { message.appPackageName }
                    .ifEmpty { notificationPackageName }
                if (targetPkg.isEmpty()) return null

                DirectLaunchSpec.ParseUri(
                    targetPackage = targetPkg,
                    intentUri = message.url,
                    extras = extras,
                )
            }

            else -> null
        }
    }

    internal fun isLikelyWebUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        if (
            trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("rtsp://", ignoreCase = true) ||
            trimmed.startsWith("ftp://", ignoreCase = true)
        ) {
            return true
        }
        return !trimmed.contains("://") && BARE_DOMAIN_REGEX.matches(trimmed)
    }

    private fun normalizeAnalyticInfo(raw: String): String {
        if (raw.isEmpty()) return ""
        return try {
            JSONObject(raw)
                .put(ANALYTIC_KEY_SOURCE, ANALYTIC_VALUE_SOURCE)
                .put(ANALYTIC_KEY_MEDIUM, ANALYTIC_VALUE_MEDIUM)
                .toString()
        } catch (_: JSONException) {
            ""
        }
    }

    private fun parseDataExtras(rawData: String): Map<String, String> {
        if (rawData.isEmpty()) return emptyMap()
        return try {
            val json = JSONObject(rawData)
            val result = LinkedHashMap<String, String>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = json.opt(key)
                if (value != null && value !== JSONObject.NULL) {
                    result[key] = value.toString()
                }
            }
            result
        } catch (_: JSONException) {
            emptyMap()
        }
    }

    private fun JSONObject.optNonNullString(key: String): String {
        if (isNull(key)) return ""
        return optString(key, "")
    }
}
