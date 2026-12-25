package cn.shixu.lifepilot

/*
 * 移动端后端 `HTTP` 通信层。
 * 统一附加会话 `Cookie` 或调试用 `X-API-Key`、请求幂等键与超时参数，解析 `Set-Cookie` 更新登录态，
 * 并在业务接口返回 `401` 时清空本地会话并触发登录页回退回调。
 */

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class ApiException(val statusCode: Int, override val message: String) : IllegalStateException(message)

object Api {
    @Volatile
    var store: SessionStore = SessionStore()
        private set

    @Volatile
    var appContext: Context? = null
        private set

    @Volatile
    var onUnauthorized: (() -> Unit)? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        val current = store
        if (current === defaultMemoryStore || !isContextInitialized) {
            store = SessionStore(context.applicationContext)
            isContextInitialized = true
        }
    }

    private val defaultMemoryStore = store

    @Volatile
    private var isContextInitialized = false

    suspend fun checkHealth(targetServerUrl: String = store.serverUrl): JSONObject = withContext(Dispatchers.IO) {
        val normalized = SessionHttpParser.normalizeServerUrl(targetServerUrl, allowCleartext = BuildConfig.DEBUG).getOrThrow()
        val raw = executeRequest(
            baseUrl = normalized,
            path = "/health",
            method = "GET",
            body = null,
            idempotencyKey = null,
            includeApiKeyIfAllowed = true,
            notifyUnauthorized = false
        )
        JSONObject(raw)
    }

    // 账号鉴权路径 `/account/*` 禁用调试密钥自动代填与全局 `401` 广播，交由登录/改密表单直接呈现服务端错误详情
    suspend fun request(
        path: String,
        method: String = "GET",
        body: JSONObject? = null,
        idempotencyKey: String? = null,
        notifyUnauthorized: Boolean = true
    ): String = withContext(Dispatchers.IO) {
        val isAccountEndpoint = path.startsWith("/account/")
        executeRequest(
            baseUrl = store.serverUrl,
            path = path,
            method = method,
            body = body,
            idempotencyKey = idempotencyKey,
            includeApiKeyIfAllowed = !isAccountEndpoint,
            notifyUnauthorized = notifyUnauthorized && !isAccountEndpoint
        )
    }

    private fun executeRequest(
        baseUrl: String,
        path: String,
        method: String,
        body: JSONObject?,
        idempotencyKey: String?,
        includeApiKeyIfAllowed: Boolean,
        notifyUnauthorized: Boolean
    ): String {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val connection = URL("$cleanBase$path").openConnection() as HttpURLConnection
        try {
            // 关闭自动重定向，避免跨协议跳转时丢失会话头或泄漏鉴权凭据
            connection.instanceFollowRedirects = false
            connection.requestMethod = method
            connection.connectTimeout = 10000
            connection.readTimeout = 30000

            val sessionToken = store.getSessionToken(cleanBase)
            if (!sessionToken.isNullOrBlank()) {
                connection.setRequestProperty("Cookie", "${SessionHttpParser.SESSION_COOKIE_NAME}=$sessionToken")
            } else if (includeApiKeyIfAllowed && BuildConfig.API_TOKEN.isNotBlank() && (store.useDevApiKey || cleanBase.endsWith(":8001"))) {
                connection.setRequestProperty("X-API-Key", BuildConfig.API_TOKEN)
            }

            idempotencyKey?.let { connection.setRequestProperty("Idempotency-Key", it) }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }

            val status = connection.responseCode
            val setCookies = connection.headerFields
                ?.entries
                ?.filter { it.key != null && it.key.equals("Set-Cookie", ignoreCase = true) }
                ?.flatMap { it.value.orEmpty() }
                .orEmpty()
            if (setCookies.isNotEmpty()) {
                val updated = SessionHttpParser.parseSessionCookieUpdate(setCookies)
                if (updated != null) {
                    store.updateSessionToken(updated.ifEmpty { null }, cleanBase)
                }
            }

            if (status !in 200..299) {
                val errorText = runCatching {
                    connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                }.getOrDefault("")
                val detail = runCatching {
                    val parsed = JSONObject(errorText)
                    val d = parsed.opt("detail")
                    if (d is String && d.isNotBlank()) d else null
                }.getOrNull()

                if (status == 401 && notifyUnauthorized) {
                    store.clearCurrentSession()
                    onUnauthorized?.invoke()
                }

                val friendly = detail ?: when (status) {
                    401 -> "登录已失效或访问密钥不匹配，请重新登录工作空间。"
                    403 -> "当前请求被安全策略拒绝，请检查服务器地址配置。"
                    404 -> "这条记录已不存在，请刷新工作空间。"
                    409 -> "这条操作与已有内容冲突，请刷新后重试。"
                    422 -> "字段格式有误，请检查名称、时间和预计耗时。"
                    429 -> "尝试次数过多，请稍后再试。"
                    503 -> "数据库暂时不可用，请稍后重试。"
                    else -> "操作未完成（$status），请稍后重试。"
                }
                throw ApiException(status, friendly)
            }
            return if (status == 204) "" else connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}

fun JSONObject.optional(name: String): String = if (isNull(name)) "" else optString(name)
fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
fun JSONArray.strings(): List<String> = (0 until length()).map { optString(it) }.filter { it.isNotBlank() }
