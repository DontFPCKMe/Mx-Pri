package com.juhao.murexide.browser

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class StoreScriptPageResult(
    val items: List<StoreUserScript>,
    val hasMore: Boolean
)

/**
 * 原生在线油猴脚本商店数据源：
 * - ScriptCat 脚本猫公开 API v2（国内访问速度快、结构清晰）
 * - GreasyFork 官方 JSON API（api.greasyfork.org / greasyfork.org）
 * - GreasyFork 镜像加速源（gf.qytechs.cn 及自定义镜像前缀）
 */
object UserScriptStoreRepository {

    private const val PAGE_SIZE = 20
    private const val MAX_JSON_BYTES = 2 * 1024 * 1024

    suspend fun fetchScripts(
        source: UserScriptStoreSource,
        query: String,
        sort: UserScriptStoreSort,
        page: Int,
        customMirrorPrefix: String = ""
    ): Result<StoreScriptPageResult> = withContext(Dispatchers.IO) {
        when (source) {
            UserScriptStoreSource.SCRIPTCAT -> fetchFromScriptCat(query, sort, page)
            UserScriptStoreSource.GREASYFORK_OFFICIAL -> fetchFromGreasyFork(
                query = query,
                sort = sort,
                page = page,
                useMirror = false,
                customMirrorPrefix = customMirrorPrefix
            )
            UserScriptStoreSource.GREASYFORK_MIRROR -> fetchFromGreasyFork(
                query = query,
                sort = sort,
                page = page,
                useMirror = true,
                customMirrorPrefix = customMirrorPrefix
            )
        }
    }

    private fun fetchFromScriptCat(
        query: String,
        sort: UserScriptStoreSort,
        page: Int
    ): Result<StoreScriptPageResult> {
        val sortParam = when (sort) {
            UserScriptStoreSort.POPULAR -> "today_download"
            UserScriptStoreSort.INSTALLS -> "total_download"
            UserScriptStoreSort.RATING -> "score"
            UserScriptStoreSort.UPDATED -> "updatetime"
        }
        val sb = StringBuilder("https://scriptcat.org/api/v2/scripts?page=$page&size=$PAGE_SIZE&sort=$sortParam")
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            sb.append("&keyword=").append(urlEncode(trimmed))
        }

        val fetched = BrowserNetworkFetcher.fetchText(
            rawUrl = sb.toString(),
            maxBytes = MAX_JSON_BYTES,
            acceptHeader = "application/json, */*;q=0.8"
        ).getOrElse { return Result.failure(it) }

        return runCatching {
            val root = JSONObject(fetched.body)
            val dataObj = root.optJSONObject("data") ?: root
            val list = dataObj.optJSONArray("list") ?: JSONArray()
            val total = dataObj.optInt("total", 0)
            val items = buildList(list.length()) {
                for (i in 0 until list.length()) {
                    val obj = list.optJSONObject(i) ?: continue
                    val id = obj.optLong("id", 0L).takeIf { it > 0L }?.toString()
                        ?: obj.optString("id").trim()
                    if (id.isBlank()) continue
                    val name = obj.optString("name").trim().ifBlank { "未命名脚本 #$id" }
                    val description = obj.optString("description").trim()
                    val author = obj.optString("username").trim()
                        .ifBlank { obj.optString("author").trim() }
                        .ifBlank { "ScriptCat 作者" }
                    val scriptObj = obj.optJSONObject("script")
                    val version = scriptObj?.optString("version")?.trim()?.takeIf { it.isNotBlank() }
                        ?: obj.optString("version").trim().ifBlank { "1.0" }
                    val todayInstalls = obj.optLong("today_install", obj.optLong("today_download", 0L))
                    val totalInstalls = obj.optLong("total_install", obj.optLong("total_download", 0L))
                    val rawScore = obj.optDouble("score", 0.0)
                    val scoreNum = obj.optInt("score_num", 0)
                    val normalizedScore = if (scoreNum > 0 && rawScore > 5.0) rawScore / scoreNum else rawScore
                    val updateSec = obj.optLong("updatetime", obj.optLong("createtime", 0L))
                    val updatedLabel = if (updateSec > 0L) {
                        formatEpochSeconds(updateSec)
                    } else {
                        obj.optString("updated_at").trim().take(10).ifBlank { "近期更新" }
                    }
                    val safeSlug = urlEncode(name.take(48).replace("/", "_"))
                    val codeUrl = "https://scriptcat.org/scripts/code/$id/$safeSlug.user.js"
                    val homepageUrl = "https://scriptcat.org/zh-CN/script-show-page/$id"
                    add(
                        StoreUserScript(
                            uniqueKey = "scriptcat_$id",
                            remoteId = id,
                            name = name,
                            description = description,
                            author = author,
                            version = version,
                            dailyInstalls = todayInstalls,
                            totalInstalls = totalInstalls,
                            ratingScore = normalizedScore,
                            updatedLabel = updatedLabel,
                            homepageUrl = homepageUrl,
                            codeUrl = codeUrl,
                            source = UserScriptStoreSource.SCRIPTCAT
                        )
                    )
                }
            }
            val hasMore = if (total > 0) page * PAGE_SIZE < total else items.size >= PAGE_SIZE
            StoreScriptPageResult(items = items, hasMore = hasMore)
        }.recoverCatching { err ->
            throw IllegalStateException("解析 ScriptCat 脚本列表失败：${err.message ?: "格式异常"}")
        }
    }

    private fun fetchFromGreasyFork(
        query: String,
        sort: UserScriptStoreSort,
        page: Int,
        useMirror: Boolean,
        customMirrorPrefix: String
    ): Result<StoreScriptPageResult> {
        val sortParam = when (sort) {
            UserScriptStoreSort.POPULAR -> null
            UserScriptStoreSort.INSTALLS -> "total_installs"
            UserScriptStoreSort.RATING -> "ratings"
            UserScriptStoreSort.UPDATED -> "updated"
        }
        val querySuffix = buildString {
            append("/zh-CN/scripts.json?page=$page")
            if (sortParam != null) {
                append("&sort=").append(sortParam)
            }
            val trimmed = query.trim()
            if (trimmed.isNotEmpty()) {
                append("&q=").append(urlEncode(trimmed))
            }
        }

        val candidateUrls = if (useMirror) {
            buildList {
                add("https://gf.qytechs.cn$querySuffix")
                val prefix = BrowserMirrorResolver.resolveMirrorPrefix(
                    mode = if (customMirrorPrefix.isNotBlank()) BrowserSettings.SCRIPT_SOURCE_CUSTOM else BrowserSettings.SCRIPT_SOURCE_MIRROR_GHFAST,
                    customPrefix = customMirrorPrefix
                )
                if (prefix != null) {
                    add("${prefix}https://api.greasyfork.org$querySuffix")
                }
                add("https://api.greasyfork.org$querySuffix")
            }
        } else {
            listOf(
                "https://api.greasyfork.org$querySuffix",
                "https://greasyfork.org$querySuffix"
            )
        }

        var lastError: Throwable? = null
        var rawJson: String? = null
        for (url in candidateUrls) {
            val res = BrowserNetworkFetcher.fetchText(
                rawUrl = url,
                maxBytes = MAX_JSON_BYTES,
                acceptHeader = "application/json, */*;q=0.8"
            )
            if (res.isSuccess) {
                val body = res.getOrThrow().body.trimStart()
                if (body.startsWith("[")) {
                    rawJson = body
                    break
                } else {
                    lastError = IllegalStateException("该源返回了非 JSON 数据")
                }
            } else {
                lastError = res.exceptionOrNull()
            }
        }

        val jsonText = rawJson ?: return Result.failure(
            lastError ?: IllegalStateException("无法连接 GreasyFork，建议切换至脚本猫或镜像源")
        )

        return runCatching {
            val arr = JSONArray(jsonText)
            val sourceTag = if (useMirror) UserScriptStoreSource.GREASYFORK_MIRROR else UserScriptStoreSource.GREASYFORK_OFFICIAL
            val items = buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optLong("id", 0L).takeIf { it > 0L }?.toString()
                        ?: obj.optString("id").trim()
                    if (id.isBlank()) continue
                    val name = obj.optString("name").trim().ifBlank { "Script #$id" }
                    val description = obj.optString("description").trim()
                    val version = obj.optString("version").trim().ifBlank { "1.0" }
                    val daily = obj.optLong("daily_installs", 0L)
                    val total = obj.optLong("total_installs", 0L)
                    val score = obj.optDouble("fan_score", 0.0)
                    val homepageUrl = obj.optString("url").trim().ifBlank {
                        "https://greasyfork.org/zh-CN/scripts/$id"
                    }
                    val codeUrl = obj.optString("code_url").trim()
                    if (codeUrl.isBlank()) continue
                    val usersArr = obj.optJSONArray("users")
                    val author = usersArr?.optJSONObject(0)?.optString("name")?.trim()
                        ?.takeIf { it.isNotBlank() } ?: "GreasyFork 作者"
                    val updatedAt = obj.optString("code_updated_at").trim().take(10)
                    add(
                        StoreUserScript(
                            uniqueKey = "gf_${sourceTag.name}_$id",
                            remoteId = id,
                            name = name,
                            description = description,
                            author = author,
                            version = version,
                            dailyInstalls = daily,
                            totalInstalls = total,
                            ratingScore = score,
                            updatedLabel = updatedAt.ifBlank { "近期更新" },
                            homepageUrl = homepageUrl,
                            codeUrl = codeUrl,
                            source = sourceTag
                        )
                    )
                }
            }
            StoreScriptPageResult(items = items, hasMore = items.size >= 15)
        }.recoverCatching { err ->
            throw IllegalStateException("解析 GreasyFork 脚本列表失败：${err.message ?: "格式异常"}")
        }
    }

    private fun urlEncode(value: String): String =
        runCatching { URLEncoder.encode(value, "UTF-8") }.getOrDefault(value)

    private fun formatEpochSeconds(epochSeconds: Long): String {
        if (epochSeconds <= 0L) return "近期更新"
        return runCatching {
            val ms = if (epochSeconds > 1_000_000_000_000L) epochSeconds else epochSeconds * 1000L
            SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(ms))
        }.getOrDefault("近期更新")
    }
}
