package com.juhao.murexide.utils

import android.content.Context
import com.juhao.murexide.BuildConfig
import com.juhao.murexide.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

private val BUILD_RELEASE_PREFIXES = listOf("MurexideX CI ", "MurexideX ", "Murexide CI ")
private val REPO_SLUG_REGEX = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")

const val UPDATE_SOURCE_OFFICIAL = "official"
const val UPDATE_SOURCE_MIRROR_GHFAST = "mirror_ghfast"
const val UPDATE_SOURCE_MIRROR_GHPROXY = "mirror_ghproxy"
const val UPDATE_SOURCE_CUSTOM = "custom"

const val DEFAULT_GH_MIRROR_GHFAST = "https://ghfast.top/"
const val DEFAULT_GH_MIRROR_GHPROXY = "https://gh-proxy.com/"

data class UpdateInfo(
    val version: String = "",
    val releaseUrl: String = "",
    val apkDownloadUrl: String = "",
    val apkFileName: String = "",
    val apkSizeBytes: Long = 0L,
    val releaseNotes: String = "",
    val isPreRelease: Boolean = false,
    val shouldUpdate: Boolean = false,
    val repoSlug: String = defaultUpdateRepoSlug(),
    val errorMessage: String? = null
)

fun defaultUpdateRepoSlug(): String {
    val configured = BuildConfig.UPDATE_REPO.trim()
    return if (REPO_SLUG_REGEX.matches(configured)) configured else "TunRat/mx-pri"
}

fun resolveUpdateRepoSlug(repoOverride: String?): String {
    val trimmed = repoOverride?.trim().orEmpty()
    return if (REPO_SLUG_REGEX.matches(trimmed)) trimmed else defaultUpdateRepoSlug()
}

fun resolveMirrorPrefix(sourceMode: String, customMirrorPrefix: String = ""): String? {
    val raw = when (sourceMode) {
        UPDATE_SOURCE_OFFICIAL -> return null
        UPDATE_SOURCE_MIRROR_GHFAST -> DEFAULT_GH_MIRROR_GHFAST
        UPDATE_SOURCE_MIRROR_GHPROXY -> DEFAULT_GH_MIRROR_GHPROXY
        UPDATE_SOURCE_CUSTOM -> customMirrorPrefix.trim()
        else -> return null
    }
    val normalized = raw.trim()
    val parsed = normalized.toHttpUrlOrNull() ?: return null
    if (parsed.scheme != "https") return null
    val host = parsed.host.lowercase()
    if (host.isBlank() || host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) {
        return null
    }
    return if (normalized.endsWith("/")) normalized else "$normalized/"
}

fun applyUpdateMirrorUrl(
    rawUrl: String,
    sourceMode: String,
    customMirrorPrefix: String = ""
): String {
    val trimmed = rawUrl.trim()
    if (trimmed.isBlank()) return ""
    val prefix = resolveMirrorPrefix(sourceMode, customMirrorPrefix) ?: return trimmed
    return "$prefix$trimmed"
}

suspend fun checkForUpdateWithDetails(
    context: Context,
    repoSlugOverride: String = "",
    includeBuilds: Boolean = false,
    sourceMode: String = UPDATE_SOURCE_OFFICIAL,
    customMirrorPrefix: String = ""
): UpdateInfo = withContext(Dispatchers.IO) {
    val effectiveSlug = resolveUpdateRepoSlug(repoSlugOverride)
    val owner = effectiveSlug.substringBefore("/")
    val repo = effectiveSlug.substringAfter("/")

    try {
        val currentInfo = context.getAppVersionInfo()
        val isSnapshot = currentInfo.isSnapShotVersion
        val currentBaseVersion = currentInfo.baseVersion
        val currentCommit = currentInfo.commitHash

        val officialUrl = if (includeBuilds) {
            "https://api.github.com/repos/$owner/$repo/releases?per_page=30"
        } else {
            "https://api.github.com/repos/$owner/$repo/releases/latest"
        }

        val candidateUrls = buildList {
            if (sourceMode != UPDATE_SOURCE_OFFICIAL) {
                val mirrored = applyUpdateMirrorUrl(officialUrl, sourceMode, customMirrorPrefix)
                if (mirrored != officialUrl) add(mirrored)
            }
            add(officialUrl)
        }

        var body: String? = null
        var lastError: String? = null
        for (url in candidateUrls) {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "MurexideX")
                .header("Accept", "application/vnd.github+json")
                .build()
            try {
                NetworkClient.okHttpClient.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val content = response.body.string()
                        if (content.isNotBlank() && (content.trimStart().startsWith("{") || content.trimStart().startsWith("["))) {
                            body = content
                        }
                    } else {
                        lastError = "HTTP ${response.code}"
                    }
                }
            } catch (e: Exception) {
                lastError = e.message ?: "网络连接失败"
            }
            if (body != null) break
        }

        // If /releases/latest returned 404 (e.g. only prereleases exist), fall back to /releases?per_page=20
        if (body == null && !includeBuilds) {
            val fallbackListUrl = "https://api.github.com/repos/$owner/$repo/releases?per_page=20"
            val fallbackCandidates = buildList {
                if (sourceMode != UPDATE_SOURCE_OFFICIAL) {
                    val mirrored = applyUpdateMirrorUrl(fallbackListUrl, sourceMode, customMirrorPrefix)
                    if (mirrored != fallbackListUrl) add(mirrored)
                }
                add(fallbackListUrl)
            }
            for (url in fallbackCandidates) {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "MurexideX")
                    .header("Accept", "application/vnd.github+json")
                    .build()
                runCatching {
                    NetworkClient.okHttpClient.newCall(request).execute().use { response ->
                        if (response.isSuccessful) {
                            val content = response.body.string()
                            if (content.trimStart().startsWith("[")) body = content
                        }
                    }
                }
                if (body != null) break
            }
        }

        val rawBody = body ?: return@withContext UpdateInfo(
            repoSlug = effectiveSlug,
            errorMessage = lastError ?: "无法连接更新服务器"
        )

        val trimmedBody = rawBody.trimStart()
        val targetRelease = if (trimmedBody.startsWith("[")) {
            val all = parseAllReleases(trimmedBody).filterNot { it.isDraft }
            if (includeBuilds) {
                all.maxByOrNull { it.publishedAt }
            } else {
                all.firstOrNull { !it.isPreRelease } ?: all.maxByOrNull { it.publishedAt }
            }
        } else {
            parseReleaseInfo(trimmedBody)?.takeUnless { it.isDraft }
        }

        if (targetRelease == null) {
            return@withContext UpdateInfo(
                repoSlug = effectiveSlug,
                errorMessage = "仓库暂未发布任何 Release"
            )
        }

        val latestVersionDisplay = extractDisplayVersion(targetRelease)
        val parsedLatest = parseVersionParts(latestVersionDisplay)

        val shouldUpdate = when {
            parsedLatest.commitHash.isNotEmpty() && isSnapshot -> {
                val baseCmp = compareVersion(parsedLatest.baseVersion, currentBaseVersion)
                when {
                    baseCmp > 0 -> true
                    baseCmp < 0 -> false
                    else -> currentCommit.isNotEmpty() &&
                        !currentCommit.equals(parsedLatest.commitHash, ignoreCase = true)
                }
            }
            parsedLatest.commitHash.isNotEmpty() -> {
                compareVersion(parsedLatest.baseVersion, currentInfo.versionName) >= 0 &&
                    !latestVersionDisplay.equals(currentInfo.versionName, ignoreCase = true)
            }
            isSnapshot -> compareVersion(parsedLatest.baseVersion, currentBaseVersion) >= 0
            else -> compareVersion(parsedLatest.baseVersion, currentInfo.versionName) > 0
        }

        UpdateInfo(
            version = latestVersionDisplay,
            releaseUrl = targetRelease.url,
            apkDownloadUrl = targetRelease.apkDownloadUrl,
            apkFileName = targetRelease.apkFileName,
            apkSizeBytes = targetRelease.apkSizeBytes,
            releaseNotes = targetRelease.body,
            isPreRelease = targetRelease.isPreRelease || parsedLatest.commitHash.isNotEmpty(),
            shouldUpdate = shouldUpdate,
            repoSlug = effectiveSlug
        )
    } catch (e: Exception) {
        UpdateInfo(
            repoSlug = effectiveSlug,
            errorMessage = e.message ?: "检查更新失败"
        )
    }
}

private data class ParsedVersion(
    val baseVersion: String,
    val commitHash: String
)

private fun extractDisplayVersion(release: ReleaseData): String {
    val cleanTag = release.version.trim().removePrefix("v")
    if (cleanTag.isNotEmpty() && cleanTag.first().isDigit()) {
        return cleanTag
    }
    for (prefix in BUILD_RELEASE_PREFIXES) {
        if (release.name.startsWith(prefix)) {
            val stripped = release.name.removePrefix(prefix).trim().removePrefix("v")
            if (stripped.isNotEmpty()) return stripped
        }
    }
    return cleanTag.ifBlank { release.name.trim() }
}

private fun parseVersionParts(version: String): ParsedVersion {
    val clean = version.trim().removePrefix("v").substringBefore("-")
    val parts = clean.split(".")
    if (parts.size >= 4) {
        val last = parts.last()
        val isHexHash = last.length in 6..12 && last.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
        if (isHexHash) {
            return ParsedVersion(
                baseVersion = parts.dropLast(1).joinToString("."),
                commitHash = last
            )
        }
    }
    return ParsedVersion(baseVersion = clean, commitHash = "")
}

private fun parseAllReleases(json: String): List<ReleaseData> = try {
    val array = JSONArray(json)
    (0 until array.length()).mapNotNull { index ->
        array.optJSONObject(index)?.let(::parseRelease)
    }
} catch (_: Exception) {
    emptyList()
}

private fun parseReleaseInfo(json: String): ReleaseData? = try {
    parseRelease(JSONObject(json))
} catch (_: Exception) {
    null
}

private fun parseRelease(json: JSONObject): ReleaseData {
    val tagName = json.optString("tag_name")
    var apkUrl = ""
    var apkName = ""
    var apkSize = 0L
    val assets = json.optJSONArray("assets")
    if (assets != null) {
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name")
            val dlUrl = asset.optString("browser_download_url")
            if (name.endsWith(".apk", ignoreCase = true) && dlUrl.isNotBlank()) {
                apkUrl = dlUrl
                apkName = name
                apkSize = asset.optLong("size", 0L)
                break
            }
        }
    }
    return ReleaseData(
        name = json.optString("name").ifBlank { tagName },
        version = tagName,
        url = json.optString("html_url"),
        apkDownloadUrl = apkUrl,
        apkFileName = apkName,
        apkSizeBytes = apkSize,
        body = json.optString("body").trim(),
        isPreRelease = json.optBoolean("prerelease", false),
        isDraft = json.optBoolean("draft", false),
        publishedAt = json.optString("published_at").ifBlank { json.optString("created_at") }
    )
}

private data class ReleaseData(
    val name: String,
    val version: String,
    val url: String,
    val apkDownloadUrl: String = "",
    val apkFileName: String = "",
    val apkSizeBytes: Long = 0L,
    val body: String = "",
    val isPreRelease: Boolean,
    val isDraft: Boolean,
    val publishedAt: String = ""
)

private fun compareVersion(v1: String, v2: String): Int {
    val cleanV1 = v1.removePrefix("v").substringBefore("-")
    val cleanV2 = v2.removePrefix("v").substringBefore("-")

    val parts1 = cleanV1.split(".").map { it.toIntOrNull() ?: 0 }
    val parts2 = cleanV2.split(".").map { it.toIntOrNull() ?: 0 }

    for (i in 0 until maxOf(parts1.size, parts2.size)) {
        val num1 = parts1.getOrNull(i) ?: 0
        val num2 = parts2.getOrNull(i) ?: 0
        if (num1 != num2) return if (num1 > num2) 1 else -1
    }
    return 0
}
