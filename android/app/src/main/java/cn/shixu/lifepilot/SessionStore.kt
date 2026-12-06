package cn.shixu.lifepilot

import android.content.Context
import android.content.SharedPreferences
import java.net.URI

data class WorkspacePreferences(
    val darkTheme: Boolean = false,
    val showTasks: Boolean = true,
    val showCompleted: Boolean = true,
    val priorityOrder: List<String> = emptyList()
)

/**
 * Persistent session cookie & server endpoint manager.
 * Cookie persistence logic follows the SharedPreferences-backed CookiePersistor pattern
 * popularized by franmontiel/PersistentCookieJar (Apache-2.0), tailored for LifePilot's
 * HttpOnly SameSite=Strict `lifepilot_session` cookie.
 */
object SessionHttpParser {
    const val SESSION_COOKIE_NAME = "lifepilot_session"

    fun normalizeServerUrl(raw: String, allowCleartext: Boolean = true): Result<String> {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("请输入服务器地址，例如 http://192.168.1.10:8000"))
        }
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return Result.failure(IllegalArgumentException("服务器地址格式不正确，请包含 http:// 或 https://"))
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            return Result.failure(IllegalArgumentException("服务器地址须以 http:// 或 https:// 开头"))
        }
        if (scheme == "http" && !allowCleartext) {
            return Result.failure(IllegalArgumentException("正式发布版仅允许连接 https:// 安全加密地址"))
        }
        val host = uri.host
        if (host.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("服务器地址缺少有效主机名或 IP"))
        }
        if (uri.rawQuery != null || uri.rawFragment != null) {
            return Result.failure(IllegalArgumentException("服务器地址不应包含查询参数或 # 片段"))
        }
        val portPart = if (uri.port != -1) ":${uri.port}" else ""
        val pathPart = (uri.rawPath ?: "").trimEnd('/')
        return Result.success("$scheme://$host$portPart$pathPart")
    }

    fun originKey(serverUrl: String): String {
        return try {
            val uri = URI(serverUrl.trim().trimEnd('/'))
            val scheme = (uri.scheme ?: "http").lowercase()
            val host = (uri.host ?: "localhost").lowercase()
            val port = if (uri.port != -1) uri.port else if (scheme == "https") 443 else 80
            "$scheme://$host:$port"
        } catch (_: Exception) {
            serverUrl.trim().trimEnd('/')
        }
    }

    /**
     * Inspects HTTP `Set-Cookie` headers and extracts any update to `lifepilot_session`.
     * Returns:
     * - `null` if no `lifepilot_session` header was present (keep current cookie),
     * - `""` if the server explicitly cleared/expired `lifepilot_session`,
     * - non-empty token string when a new session token was issued.
     */
    fun parseSessionCookieUpdate(setCookieHeaders: List<String>): String? {
        var outcome: String? = null
        for (header in setCookieHeaders) {
            val segments = header.split(';').map { it.trim() }.filter { it.isNotEmpty() }
            if (segments.isEmpty()) continue
            val nameValue = segments.first()
            val eqIndex = nameValue.indexOf('=')
            if (eqIndex <= 0) continue
            val name = nameValue.substring(0, eqIndex).trim()
            if (name != SESSION_COOKIE_NAME) continue
            val value = nameValue.substring(eqIndex + 1).trim().trim('"')
            val expired = value.isEmpty() || segments.drop(1).any { attr ->
                val lower = attr.lowercase()
                lower.startsWith("max-age=0") || lower.startsWith("max-age=-")
            }
            outcome = if (expired) "" else value
        }
        return outcome
    }
}

class SessionStore(context: Context? = null) {
    private val prefs: SharedPreferences? = context?.applicationContext
        ?.getSharedPreferences("lifepilot_client_store", Context.MODE_PRIVATE)

    @Volatile
    private var memoryServerUrl: String = BuildConfig.API_BASE_URL.trim().trimEnd('/')

    @Volatile
    private var memoryUseApiKey: Boolean = BuildConfig.API_TOKEN.isNotBlank() && BuildConfig.API_BASE_URL.endsWith(":8001")

    private val memoryCookies = mutableMapOf<String, String>()

    @Volatile
    private var memoryPreferences = WorkspacePreferences()

    var serverUrl: String
        get() = prefs?.getString(KEY_SERVER_URL, null)?.takeIf { it.isNotBlank() } ?: memoryServerUrl
        set(value) {
            val normalized = value.trim().trimEnd('/')
            memoryServerUrl = normalized
            prefs?.edit()?.putString(KEY_SERVER_URL, normalized)?.apply()
        }

    var useDevApiKey: Boolean
        get() = prefs?.getBoolean(KEY_USE_DEV_API_KEY, memoryUseApiKey) ?: memoryUseApiKey
        set(value) {
            memoryUseApiKey = value
            prefs?.edit()?.putBoolean(KEY_USE_DEV_API_KEY, value)?.apply()
        }

    fun getSessionToken(url: String = serverUrl): String? {
        val key = COOKIE_PREFIX + SessionHttpParser.originKey(url)
        val stored = prefs?.getString(key, null) ?: memoryCookies[key]
        return stored?.takeIf { it.isNotBlank() }
    }

    fun updateSessionToken(token: String?, url: String = serverUrl) {
        val key = COOKIE_PREFIX + SessionHttpParser.originKey(url)
        if (token.isNullOrBlank()) {
            memoryCookies.remove(key)
            prefs?.edit()?.remove(key)?.apply()
        } else {
            memoryCookies[key] = token
            prefs?.edit()?.putString(key, token)?.apply()
        }
    }

    fun clearCurrentSession() {
        updateSessionToken(null, serverUrl)
        useDevApiKey = false
    }

    fun readWorkspacePreferences(): WorkspacePreferences {
        val p = prefs ?: return memoryPreferences
        val orderRaw = p.getString(KEY_PRIORITY_ORDER, "") ?: ""
        val order = orderRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return WorkspacePreferences(
            darkTheme = p.getBoolean(KEY_DARK_THEME, false),
            showTasks = p.getBoolean(KEY_SHOW_TASKS, true),
            showCompleted = p.getBoolean(KEY_SHOW_COMPLETED, true),
            priorityOrder = order
        )
    }

    fun saveWorkspacePreferences(value: WorkspacePreferences) {
        memoryPreferences = value
        prefs?.edit()
            ?.putBoolean(KEY_DARK_THEME, value.darkTheme)
            ?.putBoolean(KEY_SHOW_TASKS, value.showTasks)
            ?.putBoolean(KEY_SHOW_COMPLETED, value.showCompleted)
            ?.putString(KEY_PRIORITY_ORDER, value.priorityOrder.joinToString(","))
            ?.apply()
    }

    companion object {
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_USE_DEV_API_KEY = "use_dev_api_key"
        private const val COOKIE_PREFIX = "cookie_"
        private const val KEY_DARK_THEME = "pref_dark_theme"
        private const val KEY_SHOW_TASKS = "pref_show_tasks"
        private const val KEY_SHOW_COMPLETED = "pref_show_completed"
        private const val KEY_PRIORITY_ORDER = "pref_priority_order"
    }
}
