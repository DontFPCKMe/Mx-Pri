package com.juhao.murexide.repository

import android.net.Uri
import com.juhao.murexide.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class OAuthRequestInfo(
    val requestId: String,
    val clientName: String = "",
    val clientDomain: String = "",
    val scope: String = "",
    val status: String = ""
) {
    val scopeItems: List<String>
        get() = scope.split(Regex("[\\s,]+"))
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinct()
}

class OAuthRepository(
    private val client: OkHttpClient = NetworkClient.okHttpClient
) {
    companion object {
        const val OAUTH_HOST = "oauth2.jwzhd.com"
        const val OAUTH_BASE_URL = "https://$OAUTH_HOST"
        private val REQUEST_ID_REGEX = Regex("^[A-Za-z0-9_-]{27}$")

        fun isValidRequestId(requestId: String): Boolean =
            REQUEST_ID_REGEX.matches(requestId.trim())

        /**
         * 从云湖 OAuth 唤起链接或纯 27 位 request_id 中提取并严格校验 request_id。
         * 仅接受:
         * - yunhu://oauth/app/open?request_id=<27位ID>
         * - https://oauth2.jwzhd.com/oauth/app/open?request_id=<27位ID>
         * - 27位纯 request_id
         */
        fun extractRequestId(input: String): String? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null
            if (isValidRequestId(trimmed)) return trimmed

            val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase().orEmpty()
            val host = uri.host?.lowercase().orEmpty()
            val path = uri.path.orEmpty().trimEnd('/')

            val isValidScheme = when {
                scheme == "yunhu" && host == "oauth" && path == "/app/open" -> true
                scheme == "https" && host == OAUTH_HOST && path == "/oauth/app/open" -> true
                else -> false
            }
            if (!isValidScheme) return null

            val candidate = uri.getQueryParameter("request_id")?.trim()
                ?: uri.getQueryParameter("id")?.trim()
                ?: return null
            return candidate.takeIf(::isValidRequestId)
        }

        fun describeScope(scope: String): Pair<String, String> = when (scope.lowercase()) {
            "openid" -> "用户唯一标识 (openid)" to "获取你在云湖中的唯一账号标识"
            "profile", "user_info" -> "基础个人资料 ($scope)" to "获取你的云湖昵称与头像信息"
            else -> scope to "允许第三方应用访问 $scope 权限"
        }
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun getRequestInfo(requestId: String): Result<OAuthRequestInfo> =
        withContext(Dispatchers.IO) {
            val safeId = requestId.trim()
            if (!isValidRequestId(safeId)) {
                return@withContext Result.failure(IllegalArgumentException("无效的 OAuth 授权请求 ID"))
            }
            try {
                val url = "$OAUTH_BASE_URL/oauth/app/request"
                    .toHttpUrl()
                    .newBuilder()
                    .addQueryParameter("id", safeId)
                    .build()
                val request = Request.Builder()
                    .url(url)
                    .get()
                    .build()

                client.newCall(request).execute().use { response ->
                    val text = response.body.string()
                    val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                    if (!response.isSuccessful) {
                        val err = obj?.str("error", "msg", "message")
                        return@use Result.failure(
                            Exception(err?.takeIf(String::isNotBlank) ?: "获取授权详情失败 (HTTP ${response.code})")
                        )
                    }
                    if (obj == null) {
                        return@use Result.failure(Exception("授权服务响应格式无效"))
                    }
                    val err = obj.str("error")
                    if (!err.isNullOrBlank()) {
                        return@use Result.failure(Exception(err))
                    }
                    val data = (obj["data"] as? JsonObject) ?: obj
                    Result.success(
                        OAuthRequestInfo(
                            requestId = safeId,
                            clientName = data.str("client_name", "clientName").orEmpty(),
                            clientDomain = data.str("client_domain", "clientDomain").orEmpty(),
                            scope = data.str("scope").orEmpty(),
                            status = data.str("status").orEmpty()
                        )
                    )
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun approve(requestId: String, token: String): Result<String> =
        postDecision("/oauth/app/approve", requestId, token, "授权确认失败")

    suspend fun deny(requestId: String, token: String): Result<String> =
        postDecision("/oauth/app/deny", requestId, token, "拒绝授权失败")

    private suspend fun postDecision(
        path: String,
        requestId: String,
        token: String,
        fallbackError: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val safeId = requestId.trim()
        if (!isValidRequestId(safeId)) {
            return@withContext Result.failure(IllegalArgumentException("无效的 OAuth 授权请求 ID"))
        }
        if (token.isBlank()) {
            return@withContext Result.failure(IllegalStateException("当前未登录云湖账号"))
        }
        try {
            val payload = buildJsonObject {
                put("request_id", safeId)
                put("token", token)
            }
            val request = Request.Builder()
                .url("$OAUTH_BASE_URL$path")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()

            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                val err = obj?.str("error")
                if (!response.isSuccessful) {
                    val msg = err ?: obj?.str("msg", "message")
                    return@use Result.failure(
                        Exception(msg?.takeIf(String::isNotBlank) ?: "$fallbackError (HTTP ${response.code})")
                    )
                }
                if (!err.isNullOrBlank()) {
                    return@use Result.failure(Exception(err))
                }
                val statusMsg = obj?.str("message", "msg", "status")
                    ?.takeIf(String::isNotBlank)
                    ?: "操作成功"
                Result.success(statusMsg)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun JsonObject.str(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key ->
            (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
        }
}
