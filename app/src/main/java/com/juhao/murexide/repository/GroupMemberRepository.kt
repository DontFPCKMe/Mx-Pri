package com.juhao.murexide.repository

import com.juhao.murexide.data.GroupMember
import com.juhao.murexide.data.local.LocalCache
import com.juhao.murexide.network.NetworkClient
import com.juhao.murexide.proto.group.list_member
import com.juhao.murexide.proto.group.list_member_send
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * 群成员相关操作
 */
class GroupMemberRepository {
    private val client = NetworkClient.okHttpClient
    private val baseUrl get() = NetworkClient.BASE_URL
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun listMembers(
        token: String,
        groupId: String,
        page: Int = 1,
        size: Int = 50,
        keywords: String = ""
    ): Result<List<GroupMember>> = withContext(Dispatchers.IO) {
        try {
            val body = list_member_send(
                data_ = list_member_send.Data(size = size, page = page),
                group_id = groupId,
                keywords = keywords
            ).encode()

            val request = Request.Builder()
                .url("$baseUrl/v1/group/list-member")
                .post(body.toRequestBody("application/octet-stream".toMediaType()))
                .header("token", token)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use Result.failure(Exception("HTTP error: ${response.code}"))
                }
                val result = list_member.ADAPTER.decode(response.body.bytes())
                if (result.status?.code != 1) {
                    return@use Result.failure(Exception(result.status?.msg ?: "加载失败"))
                }
                val members = result.user.mapNotNull { u ->
                    val info = u.user_info ?: return@mapNotNull null
                    GroupMember(
                        userId = info.user_id,
                        name = info.name,
                        avatarUrl = info.avatar_url,
                        permissionLevel = u.permission_level,
                        isVip = info.is_vip == 1,
                        isGag = u.is_gag == 1,
                        gagTime = u.gag_time
                    )
                }
                LocalCache.currentAccountId()?.let { accountId ->
                    val scope = "$groupId:$page"
                    if (page == 1) {
                        LocalCache.deletePayloadsByScopePrefix(
                            accountId,
                            LocalCache.KIND_MEMBERS,
                            "$groupId:%"
                        )
                    }
                    LocalCache.putPayload(
                        accountId = accountId,
                        kind = LocalCache.KIND_MEMBERS,
                        scope = scope,
                        payload = json.encodeToString(ListSerializer(GroupMember.serializer()), members),
                        ttlMs = 5 * 60_000L
                    )
                }
                Result.success(members)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getCachedMembers(groupId: String, page: Int): List<GroupMember>? {
        val accountId = LocalCache.currentAccountId() ?: return null
        val cached = LocalCache.getPayload(accountId, LocalCache.KIND_MEMBERS, "$groupId:$page")
            ?: return null
        return runCatching {
            json.decodeFromString(ListSerializer(GroupMember.serializer()), cached.payload)
        }.getOrNull()
    }

    /** 获取群管理员列表（1.6.46 Protobuf POST /v1/group/list-manage） */
    suspend fun listAdmins(
        token: String,
        groupId: String,
        page: Int = 1,
        size: Int = 50
    ): Result<List<GroupMember>> = withContext(Dispatchers.IO) {
        try {
            val body = list_member_send(
                data_ = list_member_send.Data(size = size, page = page),
                group_id = groupId
            ).encode()

            val request = Request.Builder()
                .url("$baseUrl/v1/group/list-manage")
                .post(body.toRequestBody("application/x-protobuf".toMediaType()))
                .header("token", token)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use Result.failure(Exception("HTTP error: ${response.code}"))
                }
                val result = list_member.ADAPTER.decode(response.body.bytes())
                if (result.status?.code != 1) {
                    return@use Result.failure(Exception(result.status?.msg ?: "获取管理员列表失败"))
                }
                val admins = result.user.mapNotNull { u ->
                    val info = u.user_info ?: return@mapNotNull null
                    GroupMember(
                        userId = info.user_id,
                        name = info.name,
                        avatarUrl = info.avatar_url,
                        permissionLevel = u.permission_level,
                        isVip = info.is_vip == 1,
                        isGag = u.is_gag == 1,
                        gagTime = u.gag_time
                    )
                }
                Result.success(admins)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

data class GroupBlockedMember(
    val senderId: String,
    val nickname: String
)

class GroupRepository {
    private val client = NetworkClient.okHttpClient
    private val baseUrl get() = NetworkClient.BASE_URL


    suspend fun removeMember(
        token: String,
        groupId: String,
        userId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val json = JSONObject().apply {
                put("groupId", groupId)
                put("userId", userId)
            }

            val request = Request.Builder()
                .url("$baseUrl/v1/group/remove-member")
                .post(json.toString().toRequestBody("application/json".toMediaType()))
                .header("token", token)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use Result.failure(Exception("HTTP error: ${response.code}"))
                }
                val resp = JSONObject(response.body.string())
                if (resp.optInt("code") != 1) {
                    return@use Result.failure(Exception(resp.optString("msg", "操作失败")))
                }
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }


    suspend fun gagMember(
        token: String,
        groupId: String,
        userId: String,
        gag: Int
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val json = JSONObject().apply {
                put("groupId", groupId)
                put("userId", userId)
                put("gag", gag)
            }

            val request = Request.Builder()
                .url("$baseUrl/v1/group/gag-member")
                .post(json.toString().toRequestBody("application/json".toMediaType()))
                .header("token", token)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use Result.failure(Exception("HTTP error: ${response.code}"))
                }
                val resp = JSONObject(response.body.string())
                if (resp.optInt("code") != 1) {
                    return@use Result.failure(Exception(resp.optString("msg", "操作失败")))
                }
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** 移除群聊内机器人（/v1/group/remove-bot，群主/管理员可用）。 */
    suspend fun removeBot(
        token: String,
        groupId: String,
        botId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val json = JSONObject().apply {
                put("groupId", groupId)
                put("botId", botId)
            }

            val request = Request.Builder()
                .url("$baseUrl/v1/group/remove-bot")
                .post(json.toString().toRequestBody("application/json".toMediaType()))
                .header("token", token)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use Result.failure(Exception("HTTP error: ${response.code}"))
                }
                val resp = JSONObject(response.body.string())
                if (resp.optInt("code") != 1) {
                    return@use Result.failure(Exception(resp.optString("msg", "操作失败")))
                }
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    
/** 设置消息类型限制（/v1/group/msg-type-limit，群主/管理员可用）。type 为逗号分隔字符串，如 "1,2,3"。 */
    suspend fun setMsgTypeLimit(
        token: String,
        groupId: String,
        type: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val json = JSONObject().apply {
                put("groupId", groupId)
                put("type", type)
            }

            val request = Request.Builder()
                .url("$baseUrl/v1/group/msg-type-limit")
                .post(json.toString().toRequestBody("application/json".toMediaType()))
                .header("token", token)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use Result.failure(Exception("HTTP error: ${response.code}"))
                }
                val resp = JSONObject(response.body.string())
                if (resp.optInt("code") != 1) {
                    return@use Result.failure(Exception(resp.optString("msg", "操作失败")))
                }
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** 设置群口令（/v1/group/edit-group-keyword，需 vip 且为群主）。 */
    suspend fun editGroupKeyword(
        token: String,
        groupId: String,
        keyword: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val json = JSONObject().apply {
                put("groupId", groupId)
                put("keyword", keyword)
            }

            val request = Request.Builder()
                .url("$baseUrl/v1/group/edit-group-keyword")
                .post(json.toString().toRequestBody("application/json".toMediaType()))
                .header("token", token)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use Result.failure(Exception("HTTP error: ${response.code}"))
                }
                val resp = JSONObject(response.body.string())
                if (resp.optInt("code") != 1) {
                    return@use Result.failure(Exception(resp.optString("msg", "操作失败")))
                }
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** 设置禁止群成员上传到群云盘（/v1/group/edit-stop-member-upload-group-file，需群主）。 */
    suspend fun setStopMemberUploadGroupFile(
        token: String,
        groupId: String,
        stop: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val json = JSONObject().apply {
                put("groupId", groupId)
                put("stopMemberUploadGroupFile", if (stop) 1 else 0)
            }

            val request = Request.Builder()
                .url("$baseUrl/v1/group/edit-stop-member-upload-group-file")
                .post(json.toString().toRequestBody("application/json".toMediaType()))
                .header("token", token)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use Result.failure(Exception("HTTP error: ${response.code}"))
                }
                val resp = JSONObject(response.body.string())
                if (resp.optInt("code") != 1) {
                    return@use Result.failure(Exception(resp.optString("msg", "操作失败")))
                }
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun setAdmin(
        token: String,
        groupId: String,
        userId: String,
        isAdmin: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val json = JSONObject().apply {
                put("groupId", groupId)
                put("userId", userId)
                put("userLevel", if (isAdmin) 2 else 0)
            }

            val request = Request.Builder()
                .url("$baseUrl/v1/group/manage-setting")
                .post(json.toString().toRequestBody("application/json".toMediaType()))
                .header("token", token)
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use Result.failure(Exception("HTTP error: ${response.code}"))
                }
                val resp = JSONObject(response.body.string())
                if (resp.optInt("code") != 1) {
                    return@use Result.failure(Exception(resp.optString("msg", "操作失败")))
                }
                Result.success(Unit)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * 全员禁言开关（群主/管理员可用）。
     * 云湖服务端并无 `/v1/group/gag` 或 `/v1/group/gag-all` 接口（请求会返回 404），
     * 实际通过 `POST /v1/group/msg-type-limit` 限制普通成员发送全部消息类型实现（群主与管理员不受限）。
     */
    suspend fun setGroupGagAll(
        token: String,
        groupId: String,
        gagAll: Boolean
    ): Result<Set<Int>> = withContext(Dispatchers.IO) {
        if (!gagAll) {
            return@withContext setMsgTypeLimit(token, groupId, "").map { emptySet() }
        }
        val fullResult = setMsgTypeLimit(token, groupId, ALL_MUTE_MSG_TYPES_FULL.sorted().joinToString(","))
        if (fullResult.isSuccess) {
            return@withContext Result.success(ALL_MUTE_MSG_TYPES_FULL)
        }
        setMsgTypeLimit(token, groupId, ALL_MUTE_MSG_TYPES_CORE.sorted().joinToString(","))
            .map { ALL_MUTE_MSG_TYPES_CORE }
    }

    companion object {
        /** 云湖标准消息类型（全选后普通成员无法发送任何消息，群主/管理员可正常发言）。 */
        val ALL_MUTE_MSG_TYPES_CORE: Set<Int> = setOf(1, 2, 3, 4, 6, 7, 8, 10, 11, 13)
        val ALL_MUTE_MSG_TYPES_FULL: Set<Int> = ALL_MUTE_MSG_TYPES_CORE + 14
    }

    /** 设置群消息自动销毁时长（秒，0 为关闭，群主可用）。 */
    suspend fun setAutoDeleteMessage(
        token: String,
        groupId: String,
        seconds: Long
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("groupId", groupId)
            put("autoDeleteMessage", seconds)
        }.toString()
        postGroupJsonWithFallback(
            token = token,
            body = body,
            paths = listOf(
                "/v1/group/edit-auto-delete-message",
                "/v1/group/auto-delete-message",
                "/v1/group/edit-auto-delete",
                "/v1/group/auto-delete"
            ),
            fallbackError = "设置自动销毁失败"
        )
    }

    /** 设置是否加入群推荐（1.6.46: POST /v1/group/recommend/switch，hide: 0 允许推荐 / 1 隐藏）。 */
    suspend fun setGroupRecommendation(
        token: String,
        groupId: String,
        recommend: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val switchBody = JSONObject().apply {
            put("groupId", groupId)
            put("hide", if (recommend) 0 else 1)
        }.toString()
        val primary = postGroupJsonWithFallback(
            token = token,
            body = switchBody,
            paths = listOf("/v1/group/recommend/switch"),
            fallbackError = "修改群推荐状态失败"
        )
        if (primary.isSuccess) return@withContext primary
        val flag = if (recommend) 1 else 0
        val legacyBody = JSONObject().apply {
            put("groupId", groupId)
            put("recommend", flag)
            put("recommandation", flag)
        }.toString()
        postGroupJsonWithFallback(
            token = token,
            body = legacyBody,
            paths = listOf("/v1/group/edit-recommend", "/v1/group/recommend"),
            fallbackError = "修改群推荐状态失败"
        ).fold(onSuccess = { Result.success(Unit) }, onFailure = { primary })
    }

    /** 转让群主身份（1.6.46: POST /v1/group/transfer-group，仅群主可用）。 */
    suspend fun transferGroupOwner(
        token: String,
        groupId: String,
        newOwnerUserId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("groupId", groupId)
            put("userId", newOwnerUserId)
        }.toString()
        postGroupJsonWithFallback(
            token = token,
            body = body,
            paths = listOf("/v1/group/transfer-group", "/v1/group/transfer-owner", "/v1/group/change-owner"),
            fallbackError = "转让群主失败"
        )
    }

    /** 解散群聊（仅群主可用）。 */
    suspend fun dismissGroup(
        token: String,
        groupId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("groupId", groupId)
        }.toString()
        postGroupJsonWithFallback(
            token = token,
            body = body,
            paths = listOf(
                "/v1/group/dismiss-group",
                "/v1/group/dismiss",
                "/v1/group/dissolve-group",
                "/v1/group/disband-group",
                "/v1/group/disband",
                "/v1/group/delete-group"
            ),
            fallbackError = "解散群聊失败"
        )
    }

    /** 获取已屏蔽的群成员列表（1.6.46: POST /v1/group/message-blocks）。 */
    suspend fun getMessageBlocks(token: String): Result<List<GroupBlockedMember>> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl/v1/group/message-blocks")
                .post("{}".toRequestBody("application/json".toMediaType()))
                .header("token", token)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use Result.failure(Exception("HTTP error: ${response.code}"))
                }
                val resp = JSONObject(response.body.string())
                if (resp.optInt("code") != 1) {
                    return@use Result.failure(Exception(resp.optString("msg").ifBlank { "获取群消息屏蔽列表失败" }))
                }
                val listArr = resp.optJSONObject("data")?.optJSONArray("list")
                val result = buildList {
                    if (listArr != null) {
                        for (i in 0 until listArr.length()) {
                            val obj = listArr.optJSONObject(i) ?: continue
                            val sid = obj.optString("senderId").ifBlank { obj.optString("userId") }
                            if (sid.isNotBlank()) {
                                add(
                                    GroupBlockedMember(
                                        senderId = sid,
                                        nickname = obj.optString("nickname").ifBlank { obj.optString("name").ifBlank { sid } }
                                    )
                                )
                            }
                        }
                    }
                }
                Result.success(result)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** 屏蔽 / 解除屏蔽指定成员的群消息（1.6.46: POST /v1/group/set-message-block）。 */
    suspend fun setMessageBlock(
        token: String,
        senderId: String,
        blocked: Boolean
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("senderId", senderId)
            put("blocked", blocked)
        }.toString()
        postGroupJsonWithFallback(
            token = token,
            body = body,
            paths = listOf("/v1/group/set-message-block"),
            fallbackError = if (blocked) "屏蔽成员群消息失败" else "解除屏蔽失败"
        )
    }

    /** 检查群主是否为 VIP（1.6.46: POST /v1/group/check-master-is-vip）。 */
    suspend fun checkMasterIsVip(token: String, groupId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply { put("groupId", groupId) }.toString()
            val request = Request.Builder()
                .url("$baseUrl/v1/group/check-master-is-vip")
                .post(body.toRequestBody("application/json".toMediaType()))
                .header("token", token)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use Result.failure(Exception("HTTP error: ${response.code}"))
                }
                val resp = JSONObject(response.body.string())
                if (resp.optInt("code") != 1) {
                    return@use Result.failure(Exception(resp.optString("msg").ifBlank { "查询群主 VIP 状态失败" }))
                }
                val data = resp.optJSONObject("data")
                val isVip = when {
                    data == null -> false
                    data.has("isVip") -> data.optBoolean("isVip", false) || data.optInt("isVip", 0) == 1
                    data.has("isMasterVip") -> data.optBoolean("isMasterVip", false) || data.optInt("isMasterVip", 0) == 1
                    data.has("vip") -> data.optBoolean("vip", false) || data.optInt("vip", 0) == 1
                    else -> false
                }
                Result.success(isVip)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** 获取群商城入口状态（1.6.46: POST /v1/group/shop-entry-status，0-关闭 1-功能面板 2-悬浮）。 */
    suspend fun getShopEntryStatus(token: String, groupId: String): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply { put("groupId", groupId) }.toString()
            val request = Request.Builder()
                .url("$baseUrl/v1/group/shop-entry-status")
                .post(body.toRequestBody("application/json".toMediaType()))
                .header("token", token)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@use Result.failure(Exception("HTTP error: ${response.code}"))
                }
                val resp = JSONObject(response.body.string())
                if (resp.optInt("code") != 1) {
                    return@use Result.failure(Exception(resp.optString("msg").ifBlank { "获取群商城入口状态失败" }))
                }
                val pos = resp.optJSONObject("data")?.optInt("entryPosition", 0) ?: 0
                Result.success(pos)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** 设置群内机器人指令可用权限（1.6.46: POST /v1/group/instruction-setting）。 */
    suspend fun setGroupInstructionAuth(
        token: String,
        groupId: String,
        instructionId: Long,
        auth: Int
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("groupId", groupId)
            put("instructionId", instructionId)
            put("auth", auth)
        }.toString()
        postGroupJsonWithFallback(
            token = token,
            body = body,
            paths = listOf("/v1/group/instruction-setting"),
            fallbackError = "设置群指令权限失败"
        )
    }

    /** 调整群内机器人指令排序（1.6.46: POST /v1/group/instruction-sort）。 */
    suspend fun sortGroupInstructions(
        token: String,
        groupId: String,
        orderedInstructionIds: List<Long>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val sortArr = org.json.JSONArray()
        orderedInstructionIds.forEachIndexed { index, id ->
            sortArr.put(
                JSONObject().apply {
                    put("instructionId", id)
                    put("sort", index + 1)
                }
            )
        }
        val body = JSONObject().apply {
            put("groupId", groupId)
            put("sort", sortArr)
        }.toString()
        postGroupJsonWithFallback(
            token = token,
            body = body,
            paths = listOf("/v1/group/instruction-sort"),
            fallbackError = "保存群指令排序失败"
        )
    }

    private fun postGroupJsonWithFallback(
        token: String,
        body: String,
        paths: List<String>,
        fallbackError: String
    ): Result<Unit> {
        var lastError: Exception? = null
        var sawOnlyUnsupported = true
        for (path in paths) {
            try {
                val request = Request.Builder()
                    .url("$baseUrl$path")
                    .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .header("token", token)
                    .build()
                client.newCall(request).execute().use { response ->
                    if (response.code == 404 || response.code == 405) {
                        return@use
                    }
                    sawOnlyUnsupported = false
                    if (!response.isSuccessful) {
                        lastError = Exception("HTTP error: ${response.code}")
                        return@use
                    }
                    val resp = JSONObject(response.body.string())
                    if (resp.optInt("code") == 1) {
                        return Result.success(Unit)
                    } else {
                        lastError = Exception(resp.optString("msg").ifBlank { fallbackError })
                    }
                }
            } catch (e: Exception) {
                sawOnlyUnsupported = false
                lastError = e
            }
        }
        return if (sawOnlyUnsupported && lastError == null) {
            Result.failure(Exception("服务端暂未开放该功能接口"))
        } else {
            Result.failure(lastError ?: Exception(fallbackError))
        }
    }
}

