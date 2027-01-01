package com.juhao.murexide.repository

import com.juhao.murexide.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class InviteProgressInfo(
    val currentNumberTotal: Long = 0L,
    val targetNumberTotal: Long = 0L,
    val currentNumberDay: Long = 0L,
    val targetNumberDay: Long = 0L
)

@Serializable
data class InviteRankItem(
    val userId: String = "",
    val nickname: String = "",
    val avatarUrl: String = "",
    val count: Long = 0L
)

@Serializable
data class InviteRankBundle(
    val week: List<InviteRankItem> = emptyList(),
    val month: List<InviteRankItem> = emptyList(),
    val total: List<InviteRankItem> = emptyList()
)

@Serializable
data class InviteRecordItem(
    val userId: String = "",
    val nickname: String = "",
    val avatarUrl: String = "",
    val createTime: Long = 0L,
    val statusText: String = ""
)

@Serializable
data class BetaInfoData(
    val status: Int = 0,
    val statusText: String = "",
    val continuousOnlineDays: Int = 0,
    val requiredDays: Int = 7,
    val isQualified: Boolean = false,
    val isBetaUser: Boolean = false,
    val rawSummary: String = ""
)

@Serializable
data class CloudMsgNoticeConfig(
    val messageLocalNotice: Boolean = true,
    val userSound: Boolean = true,
    val userVibrate: Boolean = true,
    val groupSound: Boolean = true,
    val groupVibrate: Boolean = false,
    val botSound: Boolean = true,
    val botVibrate: Boolean = false
)

/**
 * 青少年模式、邀请裂变、公测/内测申请、云端通知配置与推送回执接口。
 */
class UserAccountExtrasRepository(
    private val client: OkHttpClient = NetworkClient.okHttpClient,
    private val overrideBaseUrl: String? = null
) {
    companion object {
        private val TEENAGE_PIN_REGEX = Regex("^\\d{4}$")
        fun isValidTeenagePin(pin: String): Boolean = TEENAGE_PIN_REGEX.matches(pin)
    }

    private val baseUrl get() = overrideBaseUrl ?: NetworkClient.BASE_URL
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private suspend fun postJson(token: String, path: String, payload: JsonObject): Result<JsonObject> =
        withContext(Dispatchers.IO) {
            if (token.isBlank()) return@withContext Result.failure(IllegalStateException("未登录"))
            try {
                val request = Request.Builder()
                    .url("$baseUrl$path")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .header("token", token)
                    .build()
                client.newCall(request).execute().use { response ->
                    val text = response.body.string()
                    val root = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                    if (!response.isSuccessful) {
                        val msg = root?.str("msg", "message").orEmpty()
                        return@use Result.failure(Exception(msg.ifBlank { "HTTP error: ${response.code}" }))
                    }
                    if (root == null) return@use Result.failure(Exception("响应格式无效"))
                    val code = root.intVal("code")
                    if (code == 1) Result.success(root)
                    else Result.failure(Exception(root.str("msg", "message").ifBlank { "请求失败 ($code)" }))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    // ---------- 青少年模式 (/v1/teenage/*) ----------

    suspend fun enableTeenageMode(token: String, password: String): Result<Unit> {
        if (!isValidTeenagePin(password)) {
            return Result.failure(IllegalArgumentException("青少年模式密码必须为 4 位纯数字"))
        }
        return postJson(token, "/v1/teenage/save", buildJsonObject {
            put("password", password)
        }).map { }
    }

    suspend fun disableTeenageMode(token: String, password: String): Result<Unit> {
        if (!isValidTeenagePin(password)) {
            return Result.failure(IllegalArgumentException("请输入 4 位数字密码"))
        }
        return postJson(token, "/v1/teenage/check", buildJsonObject {
            put("password", password)
        }).map { }
    }

    // ---------- 邀请与公测进度 (/v1/user/invite/*) ----------

    suspend fun getInviteProgress(token: String): Result<InviteProgressInfo> =
        postJson(token, "/v1/user/invite/invite-progress", JsonObject(emptyMap())).map { root ->
            val d = root["data"] as? JsonObject
            InviteProgressInfo(
                currentNumberTotal = d?.longVal("currentNumberTotal") ?: 0L,
                targetNumberTotal = d?.longVal("targetNumberTotal") ?: 0L,
                currentNumberDay = d?.longVal("currentNumberDay") ?: 0L,
                targetNumberDay = d?.longVal("targetNumberDay") ?: 0L
            )
        }

    suspend fun getInviteRank(token: String): Result<InviteRankBundle> =
        postJson(token, "/v1/user/invite/invite-rank", JsonObject(emptyMap())).map { root ->
            val d = root["data"] as? JsonObject
            fun parseRank(key: String): List<InviteRankItem> =
                (d?.get(key) as? JsonArray).orEmpty().mapNotNull { el ->
                    val obj = el as? JsonObject ?: return@mapNotNull null
                    InviteRankItem(
                        userId = obj.str("userId", "id"),
                        nickname = obj.str("nickname", "name").ifBlank { obj.str("userId", "id") },
                        avatarUrl = obj.str("avatarUrl", "avatar"),
                        count = obj.longVal("count", "inviteCount", "num", "total")
                    )
                }
            InviteRankBundle(
                week = parseRank("weekRes"),
                month = parseRank("monthRes"),
                total = parseRank("totalRes")
            )
        }

    suspend fun getInviteList(
        token: String,
        page: Int = 1,
        size: Int = 20
    ): Result<Pair<List<InviteRecordItem>, Int>> =
        postJson(token, "/v1/user/invite/invite-list", buildJsonObject {
            put("page", page)
            put("size", size)
        }).map { root ->
            val d = root["data"] as? JsonObject
            val list = (d?.get("list") as? JsonArray).orEmpty().mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                InviteRecordItem(
                    userId = obj.str("userId", "id"),
                    nickname = obj.str("nickname", "name").ifBlank { obj.str("userId", "id") },
                    avatarUrl = obj.str("avatarUrl", "avatar"),
                    createTime = obj.longVal("createTime", "time", "registerTime"),
                    statusText = obj.str("statusText", "status")
                )
            }
            val total = d?.intVal("total") ?: list.size
            list to total
        }

    suspend fun bindInviteCode(token: String, inviteCode: String): Result<Unit> {
        val code = inviteCode.trim()
        if (code.isEmpty()) return Result.failure(IllegalArgumentException("邀请码不能为空"))
        return postJson(token, "/v1/user/invite/invite-user", buildJsonObject {
            put("inviteCode", code)
        }).map { }
    }

    // ---------- 内测资格与申请 (/v1/beta/*) ----------

    suspend fun getBetaInfo(token: String): Result<BetaInfoData> =
        postJson(token, "/v1/beta/info", JsonObject(emptyMap())).map { root ->
            val d = root["data"] as? JsonObject
            val status = d?.intVal("status", "applyStatus") ?: 0
            val isBeta = d?.boolVal("isBeta", "isBetaUser") ?: (status == 2)
            val days = d?.intVal("continuousOnlineDay", "onlineDays", "days") ?: 0
            BetaInfoData(
                status = status,
                statusText = d?.str("statusText", "msg", "desc").orEmpty(),
                continuousOnlineDays = days,
                requiredDays = d?.intVal("requiredDays")?.takeIf { it > 0 } ?: 7,
                isQualified = d?.boolVal("isQualified", "canApply") ?: (days >= 7),
                isBetaUser = isBeta,
                rawSummary = d?.toString().orEmpty()
            )
        }

    suspend fun applyBeta(token: String, age: String, device: String, why: String): Result<Unit> {
        val a = age.trim()
        val d = device.trim()
        val w = why.trim()
        if (a.isEmpty() || d.isEmpty() || w.isEmpty()) {
            return Result.failure(IllegalArgumentException("请完整填写年龄、设备与申请理由"))
        }
        return postJson(token, "/v1/beta/apply", buildJsonObject {
            put("age", a)
            put("device", d)
            put("why", w)
        }).map { }
    }

    // ---------- 云端细分通知配置与推送打开回执 (/v1/user/msg-notice-config-*, /v1/user/notification-open) ----------

    suspend fun getMsgNoticeConfig(token: String, deviceId: String): Result<CloudMsgNoticeConfig> =
        postJson(token, "/v1/user/msg-notice-config-info", buildJsonObject {
            put("platform", "android")
            put("deviceId", deviceId)
        }).map { root ->
            val d = root["data"] as? JsonObject
            CloudMsgNoticeConfig(
                messageLocalNotice = d?.flagBool("messageLocalNotice", default = true) ?: true,
                userSound = d?.flagBool("userSound", default = true) ?: true,
                userVibrate = d?.flagBool("userVibrate", default = true) ?: true,
                groupSound = d?.flagBool("groupSound", default = true) ?: true,
                groupVibrate = d?.flagBool("groupVibrate", default = false) ?: false,
                botSound = d?.flagBool("botSound", default = true) ?: true,
                botVibrate = d?.flagBool("botVibrate", default = false) ?: false
            )
        }

    suspend fun updateMsgNoticeConfig(
        token: String,
        deviceId: String,
        config: CloudMsgNoticeConfig
    ): Result<Unit> = postJson(token, "/v1/user/msg-notice-config-update", buildJsonObject {
        put("platform", "android")
        put("deviceId", deviceId)
        put("messageLocalNotice", if (config.messageLocalNotice) 1 else 0)
        put("userSound", if (config.userSound) 1 else 0)
        put("userVibrate", if (config.userVibrate) 1 else 0)
        put("groupSound", if (config.groupSound) 1 else 0)
        put("groupVibrate", if (config.groupVibrate) 1 else 0)
        put("botSound", if (config.botSound) 1 else 0)
        put("botVibrate", if (config.botVibrate) 1 else 0)
    }).map { }

    suspend fun reportNotificationOpen(token: String, batchId: String): Result<Unit> {
        if (batchId.isBlank()) return Result.success(Unit)
        return postJson(token, "/v1/user/notification-open", buildJsonObject {
            put("batchId", batchId.trim())
        }).map { }
    }

    private fun JsonObject.str(vararg keys: String): String =
        keys.firstNotNullOfOrNull { key ->
            (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)
        }.orEmpty()

    private fun JsonObject.intVal(vararg keys: String): Int =
        keys.firstNotNullOfOrNull { key ->
            val p = this[key] as? JsonPrimitive ?: return@firstNotNullOfOrNull null
            p.intOrNull ?: p.contentOrNull?.toIntOrNull()
        } ?: 0

    private fun JsonObject.longVal(vararg keys: String): Long =
        keys.firstNotNullOfOrNull { key ->
            val p = this[key] as? JsonPrimitive ?: return@firstNotNullOfOrNull null
            p.longOrNull ?: p.contentOrNull?.toLongOrNull()
        } ?: 0L

    private fun JsonObject.boolVal(vararg keys: String): Boolean? =
        keys.firstNotNullOfOrNull { key ->
            val p = this[key] as? JsonPrimitive ?: return@firstNotNullOfOrNull null
            p.booleanOrNull ?: p.contentOrNull?.toBooleanStrictOrNull() ?: p.intOrNull?.let { it != 0 }
        }

    private fun JsonObject.flagBool(key: String, default: Boolean): Boolean =
        boolVal(key) ?: default
}
