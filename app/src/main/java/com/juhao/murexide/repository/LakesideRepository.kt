package com.juhao.murexide.repository

import com.juhao.murexide.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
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
data class LakesideCard(
    val id: String,
    val type: Int = 1, // 1-群聊, 2-分区/吧, 3-文章, 4-产品
    val sourceId: String = "",
    val title: String = "",
    val caption: String = "",
    val introduction: String = "",
    val about: String = "",
    val description: String = "",
    val url: String = "",
    val intent: Int = 0, // 产品发布意图: 1-分享作品, 2-招募内测, 3-寻找合作, 4-征集反馈
    val iconUrl: String = "",
    val bannerUrl: String = "",
    val coverMode: Int = 1, // 1-文本/图文封面, 2-无封面标题
    val screenshots: List<String> = emptyList(),
    val publisherId: String = "",
    val publisherName: String = "",
    val publisherAvatar: String = "",
    val publishTime: Long = 0L,
    val mine: Boolean = false,
    val isPublished: Boolean = false,
    val reviewStatus: Int = 0,
    val reviewStatusText: String = "",
    val reviewId: String = "",
    val rejectReason: String = "",
    val memberCount: Long = 0L,
    val postCount: Long = 0L,
    val likeCount: Long = 0L,
    val commentCount: Long = 0L,
    val sourceName: String = "",
    val boardId: Int = 0,
    val boardName: String = "",
    val boardAvatar: String = "",
    val boardMemberCount: Long = 0L,
    val boardPostCount: Long = 0L,
    val linkedGroupId: String = "",
    val linkedBaId: Int = 0
) {
    val displayTitle: String
        get() = title.ifBlank { sourceName }.ifBlank { caption.take(24) }.ifBlank { "湖畔卡片 #$id" }
}

@Serializable
data class LakesideFeedPage(
    val list: List<LakesideCard> = emptyList(),
    val nextCursor: String = "",
    val hasMore: Boolean = false
)

@Serializable
data class LakesideSourceOption(
    val id: String,
    val name: String,
    val avatarUrl: String = "",
    val subtitle: String = "",
    val type: Int = 1 // 1-群聊, 2-吧, 3-文章
)

@Serializable
data class LakesideBlockedPublisher(
    val publisherId: String,
    val name: String = "",
    val avatarUrl: String = "",
    val createTime: Long = 0L
)

data class LakesidePublishInput(
    val id: String = "",
    val type: Int = 1, // 1-群聊, 2-分区/吧, 3-文章, 4-产品
    val sourceId: String = "",
    val caption: String = "",
    val coverMode: Int = 1, // 1-图文封面, 2-无封面标题
    val name: String = "",
    val introduction: String = "",
    val about: String = "",
    val description: String = "",
    val url: String = "",
    val intent: Int = 1, // 1-分享作品, 2-招募内测, 3-寻找合作, 4-征集反馈
    val icon: String = "",
    val banner: String = "",
    val screenshots: List<String> = emptyList(),
    val groupId: String = "",
    val baId: Int = 0
)

class LakesideRepository(
    private val client: OkHttpClient = NetworkClient.okHttpClient,
    private val overrideBaseUrl: String? = null
) {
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

    /**
     * 获取湖畔推荐列表（公开接口：POST /v1/lakeside/list?postPreview=1）
     * @param tab 0-推荐, 1-群聊, 2-文章/分区, 3-产品
     * @param excludeCommunity 是否仅展示文章/分区（false-不仅展示, true-仅展示）
     */
    suspend fun listCards(
        token: String,
        tab: Int = 0,
        cursor: String = "",
        keyword: String = "",
        size: Int = 20,
        excludeCommunity: Boolean = false
    ): Result<LakesideFeedPage> = postJson(
        token = token,
        path = "/v1/lakeside/list?postPreview=1",
        payload = buildJsonObject {
            put("tab", tab)
            put("cursor", cursor)
            if (keyword.isNotBlank()) put("keyword", keyword)
            put("size", size)
            put("excludeCommunity", excludeCommunity)
            put("postPreview", "1")
        }
    ).map { root ->
        val data = root["data"] as? JsonObject
        val items = extractArray(data, "list", "items", "cards")
            .mapNotNull { (it as? JsonObject)?.toLakesideCard() }
        val nextCursor = data?.str("nextCursor", "next_cursor", "cursor").orEmpty()
        val hasMore = data?.boolVal("hasMore", "has_more") ?: (nextCursor.isNotBlank() && items.isNotEmpty())
        LakesideFeedPage(list = items, nextCursor = nextCursor, hasMore = hasMore)
    }

    suspend fun getCardDetail(token: String, id: String): Result<LakesideCard> = postJson(
        token = token,
        path = "/v1/lakeside/detail",
        payload = buildJsonObject {
            put("id", id)
        }
    ).mapCatching { root ->
        val data = (root["data"] as? JsonObject) ?: error("卡片详情为空")
        val target = (data["detail"] as? JsonObject) ?: (data["card"] as? JsonObject) ?: data
        target.toLakesideCard() ?: error("卡片数据解析失败")
    }

    /**
     * 获取我的湖畔内容（POST /v1/lakeside/mine）
     * @param tab 1-已发布/审核中, 2-草稿箱
     */
    suspend fun getMyCards(
        token: String,
        tab: Int = 1,
        page: Int = 1,
        size: Int = 50
    ): Result<LakesideFeedPage> = postJson(
        token = token,
        path = "/v1/lakeside/mine",
        payload = buildJsonObject {
            put("tab", tab)
            put("page", page)
            put("size", size)
        }
    ).map { root ->
        val data = root["data"] as? JsonObject
        val items = extractArray(data, "list", "items", "cards")
            .mapNotNull { (it as? JsonObject)?.toLakesideCard() }
        val hasMore = data?.boolVal("hasMore", "has_more") ?: (items.size >= size)
        LakesideFeedPage(list = items, hasMore = hasMore)
    }

    suspend fun publishCard(token: String, input: LakesidePublishInput): Result<Unit> =
        postJson(token, "/v1/lakeside/publish", buildPublishPayload(input)).map { }

    suspend fun saveDraft(token: String, input: LakesidePublishInput): Result<Unit> =
        postJson(token, "/v1/lakeside/save-draft", buildPublishPayload(input)).map { }

    suspend fun cancelReview(token: String, lakeId: String, reviewId: String): Result<Unit> =
        postJson(
            token,
            "/v1/lakeside/cancel-review",
            buildJsonObject {
                put("id", lakeId)
                if (reviewId.isNotBlank()) put("reviewId", reviewId)
            }
        ).map { }

    suspend fun withdrawCard(token: String, lakeId: String): Result<Unit> =
        postJson(
            token,
            "/v1/lakeside/withdraw",
            buildJsonObject {
                put("id", lakeId)
            }
        ).map { }

    suspend fun deleteDraft(token: String, lakeId: String): Result<Unit> =
        postJson(
            token,
            "/v1/lakeside/delete-draft",
            buildJsonObject {
                put("id", lakeId)
            }
        ).map { }

    suspend fun getOwnedGroups(token: String, page: Int = 1, size: Int = 20): Result<List<LakesideSourceOption>> =
        postJson(
            token = token,
            path = "/v1/lakeside/owned-groups",
            payload = buildJsonObject {
                put("page", page)
                put("size", size)
            }
        ).map { root -> parseSourceOptions(root, sourceType = 1) }

    /** 获取当前用户可推荐的社区分区/吧（官方客户端使用 /v1/community/ba/following-ba-list, typ=3） */
    suspend fun getOwnedBas(token: String, page: Int = 1, size: Int = 20): Result<List<LakesideSourceOption>> =
        postJson(
            token = token,
            path = "/v1/community/ba/following-ba-list",
            payload = buildJsonObject {
                put("typ", 3)
                put("page", page)
                put("size", size)
            }
        ).map { root -> parseSourceOptions(root, sourceType = 2) }

    /** 获取当前用户已发布的文章列表（官方客户端使用 /v1/community/posts/my-post-list） */
    suspend fun getOwnedPosts(token: String, page: Int = 1, size: Int = 20): Result<List<LakesideSourceOption>> =
        postJson(
            token = token,
            path = "/v1/community/posts/my-post-list",
            payload = buildJsonObject {
                put("page", page)
                put("size", size)
            }
        ).map { root -> parseSourceOptions(root, sourceType = 3) }

    /** 屏蔽卡片发布者（官方接口仅接收 {"id": lakeId}） */
    suspend fun blockPublisher(token: String, lakeId: String): Result<Unit> =
        postJson(
            token,
            "/v1/lakeside/block",
            buildJsonObject {
                put("id", lakeId)
            }
        ).map { }

    suspend fun unblockPublisher(token: String, publisherId: String): Result<Unit> =
        postJson(
            token,
            "/v1/lakeside/unblock",
            buildJsonObject { put("publisherId", publisherId) }
        ).map { }

    suspend fun getBlackList(token: String, page: Int = 1, size: Int = 20): Result<List<LakesideBlockedPublisher>> =
        postJson(
            token,
            "/v1/lakeside/black-list",
            buildJsonObject {
                put("page", page)
                put("size", size)
            }
        ).map { root ->
            val data = root["data"] as? JsonObject
            extractArray(data, "list", "items", "users").mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                val pid = obj.str("publisherId", "userId", "id")
                if (pid.isBlank()) return@mapNotNull null
                LakesideBlockedPublisher(
                    publisherId = pid,
                    name = obj.str("nickname", "name", "publisherName").ifBlank { pid },
                    avatarUrl = obj.str("avatarUrl", "avatar", "publisherAvatar"),
                    createTime = obj.longVal("createTime", "createdAt", "time")
                )
            }
        }

    private fun parseSourceOptions(root: JsonObject, sourceType: Int): List<LakesideSourceOption> {
        val data = root["data"] as? JsonObject
        val arr = extractArray(data, "list", "groups", "bas", "posts", "items")
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj.str("chatId", "groupId", "baId", "postId", "id")
            if (id.isBlank()) return@mapNotNull null
            val name = obj.str("nickname", "name", "title", "baName", "groupName").ifBlank { id }
            val avatar = obj.str("avatarUrl", "avatar", "coverUrl", "icon", "cover")
            val sub = obj.str("introduction", "desc", "summary", "baName", "content")
            LakesideSourceOption(id = id, name = name, avatarUrl = avatar, subtitle = sub, type = sourceType)
        }
    }

    private fun buildPublishPayload(input: LakesidePublishInput): JsonObject = buildJsonObject {
        if (input.id.isNotBlank()) {
            put("id", input.id)
        }
        put("type", input.type)
        if (input.type in 1..3 && input.sourceId.isNotBlank()) {
            put("sourceId", input.sourceId)
        }
        put("content", buildJsonObject {
            if (input.type == 4) {
                put("name", input.name.trim())
                put("introduction", input.introduction.trim())
                put("description", input.description.trim().ifBlank { input.caption.trim() })
                if (input.about.isNotBlank()) put("about", input.about.trim())
                put("url", input.url.trim())
                put("intent", input.intent.coerceIn(1, 4))
                put("icon", input.icon.trim())
                put("banner", input.banner.trim())
                put("screenshots", buildJsonArray {
                    input.screenshots.filter(String::isNotBlank).forEach { add(it.trim()) }
                })
                if (input.groupId.isNotBlank()) put("groupId", input.groupId.trim())
                if (input.baId > 0) put("baId", input.baId)
            } else {
                put("caption", input.caption.trim())
                put("coverMode", input.coverMode.coerceIn(1, 2))
            }
        })
    }

    private fun JsonObject.toLakesideCard(): LakesideCard? {
        val id = str("id", "lakeId")
        val contentObj = this["content"] as? JsonObject
        val sourceObj = this["source"] as? JsonObject
        val boardObj = this["board"] as? JsonObject
        val publisherObj = this["publisher"] as? JsonObject
        if (id.isBlank() && contentObj == null && sourceObj == null) return null

        val screenshots = ((contentObj?.get("screenshots") as? JsonArray)
            ?: (this["screenshots"] as? JsonArray))
            .orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }

        val type = intVal("type").takeIf { it > 0 } ?: 1
        val sourceName = sourceObj?.str("nickname", "name", "title", "groupName", "baName").orEmpty()
        val title = contentObj?.str("name", "title").orEmpty()
            .ifBlank { str("title", "name") }
            .ifBlank { sourceName }
        val caption = contentObj?.str("caption").orEmpty().ifBlank { str("caption") }
        val intro = contentObj?.str("introduction").orEmpty()
            .ifBlank { sourceObj?.str("introduction", "summary", "content").orEmpty() }
        val description = contentObj?.str("description").orEmpty()
        val icon = contentObj?.str("icon").orEmpty()
            .ifBlank { sourceObj?.str("avatarUrl", "avatar", "senderAvatar", "icon").orEmpty() }
        val banner = contentObj?.str("banner").orEmpty()
            .ifBlank { sourceObj?.str("coverUrl", "cover", "banner").orEmpty() }
            .ifBlank { screenshots.firstOrNull().orEmpty() }

        val parsedSourceId = str("sourceId")
            .ifBlank { sourceObj?.str("chatId", "groupId", "id", "baId", "postId").orEmpty() }

        val boardId = boardObj?.intVal("id", "baId")?.takeIf { it > 0 }
            ?: contentObj?.intVal("baId")?.takeIf { it > 0 }
            ?: sourceObj?.intVal("baId")?.takeIf { it > 0 }
            ?: 0

        return LakesideCard(
            id = id.ifBlank { str("reviewId") },
            type = type,
            sourceId = parsedSourceId,
            title = title,
            caption = caption,
            introduction = intro,
            about = contentObj?.str("about").orEmpty(),
            description = description,
            url = contentObj?.str("url").orEmpty().ifBlank { str("url") },
            intent = contentObj?.intVal("intent")?.takeIf { it > 0 } ?: intVal("intent"),
            iconUrl = icon,
            bannerUrl = banner,
            coverMode = contentObj?.intVal("coverMode")?.takeIf { it in 1..2 } ?: 1,
            screenshots = screenshots,
            publisherId = publisherObj?.str("userId", "id").orEmpty()
                .ifBlank { str("publisherId") }
                .ifBlank { sourceObj?.str("senderId", "createBy").orEmpty() },
            publisherName = publisherObj?.str("nickname", "name").orEmpty()
                .ifBlank { str("publisherName") }
                .ifBlank { sourceObj?.str("senderNickname").orEmpty() },
            publisherAvatar = publisherObj?.str("avatarUrl", "avatar").orEmpty()
                .ifBlank { sourceObj?.str("senderAvatar").orEmpty() },
            publishTime = longVal("publishTime", "updateTime", "createTime"),
            mine = boolVal("mine") ?: false,
            isPublished = boolVal("isPublished", "is_published") ?: false,
            reviewStatus = intVal("reviewStatus", "review_status"),
            reviewStatusText = str("reviewStatusText", "reviewStatusStr"),
            reviewId = str("reviewId", "review_id"),
            rejectReason = str("rejectReason", "reject_reason"),
            memberCount = sourceObj?.longVal("headcount", "memberNum", "memberCount", "members") ?: 0L,
            postCount = sourceObj?.longVal("postNum", "postCount") ?: 0L,
            likeCount = sourceObj?.longVal("likeNum", "likeCount") ?: 0L,
            commentCount = sourceObj?.longVal("commentNum", "commentCount") ?: 0L,
            sourceName = sourceName,
            boardId = boardId,
            boardName = boardObj?.str("name", "baName").orEmpty(),
            boardAvatar = boardObj?.str("avatar", "avatarUrl").orEmpty(),
            boardMemberCount = boardObj?.longVal("memberNum") ?: 0L,
            boardPostCount = boardObj?.longVal("postNum") ?: 0L,
            linkedGroupId = contentObj?.str("groupId").orEmpty(),
            linkedBaId = contentObj?.intVal("baId") ?: 0
        )
    }

    private fun extractArray(obj: JsonObject?, vararg keys: String): JsonArray {
        if (obj == null) return JsonArray(emptyList())
        for (k in keys) {
            val arr = obj[k] as? JsonArray
            if (arr != null) return arr
        }
        return JsonArray(emptyList())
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
}
