package com.juhao.murexide.repository

import com.juhao.murexide.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class UserApiKeyItem(
    val keyId: String,
    val name: String,
    val maskedKey: String = "",
    val apiKey: String = "",
    val createdAt: Long = 0L,
    val lastUsedAt: Long = 0L
)

class ApiKeyRepository(
    private val client: OkHttpClient = NetworkClient.okHttpClient,
    private val overrideBaseUrl: String? = null
) {
    private val baseUrl get() = overrideBaseUrl ?: NetworkClient.BASE_URL
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun listApiKeys(token: String): Result<List<UserApiKeyItem>> = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext Result.failure(IllegalStateException("未登录"))
        try {
            val request = Request.Builder()
                .url("$baseUrl/v1/user/api-keys")
                .get()
                .header("token", token)
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                if (!response.isSuccessful) {
                    return@use Result.failure(Exception(parseError(text, "获取 API 密钥列表失败 (HTTP ${response.code})")))
                }
                val root = json.parseToJsonElement(text) as? JsonObject
                    ?: return@use Result.failure(Exception("响应格式无效"))
                val code = (root["code"] as? JsonPrimitive)?.intOrNull ?: 0
                if (code != 1) {
                    return@use Result.failure(Exception(root.str("msg").ifBlank { "获取 API 密钥列表失败" }))
                }
                val dataEl = root["data"]
                val array = when (dataEl) {
                    is JsonArray -> dataEl
                    is JsonObject -> (dataEl["keys"] as? JsonArray)
                        ?: (dataEl["list"] as? JsonArray)
                        ?: JsonArray(emptyList())
                    else -> JsonArray(emptyList())
                }
                val items = array.mapNotNull { el -> (el as? JsonObject)?.toApiKeyItem() }
                Result.success(items)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createApiKey(token: String, name: String): Result<UserApiKeyItem> = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext Result.failure(IllegalStateException("未登录"))
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@withContext Result.failure(IllegalArgumentException("密钥名称不能为空"))
        if (trimmed.length > 64) return@withContext Result.failure(IllegalArgumentException("密钥名称不能超过 64 个字符"))

        try {
            val payload = buildJsonObject { put("name", trimmed) }
            val request = Request.Builder()
                .url("$baseUrl/v1/user/api-keys")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .header("token", token)
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                if (!response.isSuccessful) {
                    return@use Result.failure(Exception(parseError(text, "创建 API 密钥失败 (HTTP ${response.code})")))
                }
                val root = json.parseToJsonElement(text) as? JsonObject
                    ?: return@use Result.failure(Exception("响应格式无效"))
                val code = (root["code"] as? JsonPrimitive)?.intOrNull ?: 0
                if (code != 1) {
                    return@use Result.failure(Exception(root.str("msg").ifBlank { "创建 API 密钥失败" }))
                }
                val dataObj = (root["data"] as? JsonObject)
                    ?: return@use Result.failure(Exception("服务端未返回密钥数据"))
                val item = dataObj.toApiKeyItem()
                    ?: return@use Result.failure(Exception("密钥响应缺少必要字段"))
                Result.success(item)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun revokeApiKey(token: String, keyId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext Result.failure(IllegalStateException("未登录"))
        val safeKeyId = keyId.trim()
        if (safeKeyId.isEmpty() || safeKeyId.contains('/') || safeKeyId.contains("..")) {
            return@withContext Result.failure(IllegalArgumentException("无效的密钥 ID"))
        }
        try {
            val url = "$baseUrl/v1/user/api-keys"
                .toHttpUrl()
                .newBuilder()
                .addPathSegment(safeKeyId)
                .build()
            val request = Request.Builder()
                .url(url)
                .delete()
                .header("token", token)
                .build()
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                if (!response.isSuccessful) {
                    return@use Result.failure(Exception(parseError(text, "撤销 API 密钥失败 (HTTP ${response.code})")))
                }
                if (text.isBlank()) return@use Result.success(Unit)
                val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                val code = (root?.get("code") as? JsonPrimitive)?.intOrNull ?: 1
                if (code == 1) Result.success(Unit)
                else Result.failure(Exception(root?.str("msg").orEmpty().ifBlank { "撤销 API 密钥失败" }))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseError(text: String, fallback: String): String {
        val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        return obj?.str("msg", "message", "error").orEmpty().ifBlank { fallback }
    }

    private fun JsonObject.toApiKeyItem(): UserApiKeyItem? {
        val id = str("keyId", "key_id", "id")
        val apiKey = str("apiKey", "api_key", "key")
        val masked = str("maskedKey", "masked_key")
        if (id.isBlank() && apiKey.isBlank()) return null
        return UserApiKeyItem(
            keyId = id,
            name = str("name", "title").ifBlank { "未命名密钥" },
            maskedKey = masked,
            apiKey = apiKey,
            createdAt = longVal("createdAt", "created_at", "createTime"),
            lastUsedAt = longVal("lastUsedAt", "last_used_at", "lastUseTime")
        )
    }

    private fun JsonObject.str(vararg keys: String): String =
        keys.firstNotNullOfOrNull { key ->
            (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
        }.orEmpty()

    private fun JsonObject.longVal(vararg keys: String): Long =
        keys.firstNotNullOfOrNull { key ->
            val p = this[key] as? JsonPrimitive ?: return@firstNotNullOfOrNull null
            p.longOrNull ?: p.contentOrNull?.toLongOrNull()
        } ?: 0L
}
