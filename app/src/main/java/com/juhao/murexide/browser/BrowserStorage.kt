package com.juhao.murexide.browser

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import com.juhao.murexide.network.NetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.TimeUnit

class BrowserStorage private constructor(private val appContext: Context) {

    private val rootDir = File(appContext.filesDir, "browser").apply { mkdirs() }
    private val adBlockDir = File(rootDir, "adblock").apply { mkdirs() }
    private val settingsFile = File(rootDir, "settings.json")
    private val subscriptionsFile = File(rootDir, "adblock_subscriptions.json")
    private val customRulesFile = File(rootDir, "adblock_custom_rules.txt")
    private val userScriptsFile = File(rootDir, "userscripts.json")

    private val ioLock = Any()

    private val _settings = MutableStateFlow(loadSettingsInternal())
    val settings: StateFlow<BrowserSettings> = _settings.asStateFlow()

    private val _subscriptions = MutableStateFlow(loadSubscriptionsInternal())
    val subscriptions: StateFlow<List<AdBlockSubscription>> = _subscriptions.asStateFlow()

    private val _customRules = MutableStateFlow(loadCustomRulesInternal())
    val customRules: StateFlow<String> = _customRules.asStateFlow()

    private val _userScripts = MutableStateFlow(loadUserScriptsInternal())
    val userScripts: StateFlow<List<UserScriptItem>> = _userScripts.asStateFlow()

    val currentSettings: BrowserSettings
        get() = _settings.value

    suspend fun updateSettings(transform: (BrowserSettings) -> BrowserSettings) {
        withContext(Dispatchers.IO) {
            synchronized(ioLock) {
                val updated = transform(_settings.value).let {
                    it.copy(
                        textZoom = it.textZoom.coerceIn(75, 150),
                        customScriptMirrorPrefix = it.customScriptMirrorPrefix.trim()
                    )
                }
                saveSettingsInternal(updated)
                _settings.value = updated
            }
        }
    }

    suspend fun saveCustomRules(rules: String) {
        withContext(Dispatchers.IO) {
            synchronized(ioLock) {
                val trimmed = rules.replace("\r\n", "\n")
                customRulesFile.writeText(trimmed, Charsets.UTF_8)
                _customRules.value = trimmed
            }
            BrowserAdBlockEngine.rebuildFromStorage(this@BrowserStorage)
        }
    }

    fun readSubscriptionContent(subscriptionId: String): String {
        val file = resolveSafeSubscriptionFile(subscriptionId) ?: return ""
        return runCatching {
            if (file.exists() && file.isFile) file.readText(Charsets.UTF_8) else ""
        }.getOrDefault("")
    }

    suspend fun addOrUpdateSubscriptionFromUrl(
        rawUrl: String,
        preferredName: String? = null
    ): Result<AdBlockSubscription> = withContext(Dispatchers.IO) {
        val normalizedUrl = rawUrl.trim()
        val fetched = BrowserNetworkFetcher.fetchText(
            rawUrl = normalizedUrl,
            maxBytes = MAX_FILTER_BYTES
        ).getOrElse { return@withContext Result.failure(it) }

        val content = fetched.body
        val ruleCount = BrowserAdBlockEngine.countEffectiveRules(content)
        if (ruleCount == 0) {
            return@withContext Result.failure(IllegalArgumentException("未在订阅内容中解析到有效规则"))
        }

        val parsedTitle = parseSubscriptionTitle(content)
        val existing = _subscriptions.value.firstOrNull { it.url.equals(normalizedUrl, ignoreCase = true) }
        val id = existing?.id ?: generateSafeId("sub")
        val finalName = preferredName?.trim()?.takeIf { it.isNotBlank() }
            ?: existing?.name?.takeIf { it.isNotBlank() }
            ?: parsedTitle
            ?: deriveNameFromUrl(normalizedUrl, "AdGuard 规则")

        val safeFile = resolveSafeSubscriptionFile(id)
            ?: return@withContext Result.failure(IllegalStateException("规则文件存储路径无效"))

        val updatedSub = AdBlockSubscription(
            id = id,
            name = finalName,
            url = normalizedUrl,
            enabled = existing?.enabled ?: true,
            ruleCount = ruleCount,
            lastUpdatedAt = System.currentTimeMillis()
        )

        synchronized(ioLock) {
            safeFile.writeText(content, Charsets.UTF_8)
            val list = _subscriptions.value.toMutableList()
            val idx = list.indexOfFirst { it.id == id }
            if (idx >= 0) list[idx] = updatedSub else list.add(0, updatedSub)
            saveSubscriptionsInternal(list)
            _subscriptions.value = list
        }
        BrowserAdBlockEngine.rebuildFromStorage(this@BrowserStorage)
        Result.success(updatedSub)
    }

    suspend fun refreshSubscription(id: String): Result<AdBlockSubscription> = withContext(Dispatchers.IO) {
        val target = _subscriptions.value.firstOrNull { it.id == id }
            ?: return@withContext Result.failure(IllegalArgumentException("未找到该订阅规则"))
        addOrUpdateSubscriptionFromUrl(target.url, target.name)
    }

    suspend fun refreshAllSubscriptions(): Pair<Int, Int> = withContext(Dispatchers.IO) {
        var successCount = 0
        var failCount = 0
        val targets = _subscriptions.value.filter { it.url.isNotBlank() }
        for (sub in targets) {
            val res = addOrUpdateSubscriptionFromUrl(sub.url, sub.name)
            if (res.isSuccess) successCount++ else failCount++
        }
        successCount to failCount
    }

    suspend fun setSubscriptionEnabled(id: String, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            synchronized(ioLock) {
                val list = _subscriptions.value.map {
                    if (it.id == id) it.copy(enabled = enabled) else it
                }
                saveSubscriptionsInternal(list)
                _subscriptions.value = list
            }
            BrowserAdBlockEngine.rebuildFromStorage(this@BrowserStorage)
        }
    }

    suspend fun deleteSubscription(id: String) {
        withContext(Dispatchers.IO) {
            synchronized(ioLock) {
                resolveSafeSubscriptionFile(id)?.let { file ->
                    if (file.exists()) runCatching { file.delete() }
                }
                val list = _subscriptions.value.filterNot { it.id == id }
                saveSubscriptionsInternal(list)
                _subscriptions.value = list
            }
            BrowserAdBlockEngine.rebuildFromStorage(this@BrowserStorage)
        }
    }

    suspend fun fetchRemoteScriptCode(
        rawUrl: String,
        sourceModeOverride: String? = null,
        customMirrorOverride: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val normalizedUrl = rawUrl.trim()
        val settings = _settings.value
        val mode = sourceModeOverride ?: settings.remoteScriptSourceMode
        val customPrefix = customMirrorOverride ?: settings.customScriptMirrorPrefix
        val candidates = BrowserMirrorResolver.buildCandidateUrls(normalizedUrl, mode, customPrefix)
        var lastError: Throwable? = null
        for (candidate in candidates) {
            val fetched = BrowserNetworkFetcher.fetchText(
                rawUrl = candidate,
                maxBytes = MAX_SCRIPT_BYTES
            )
            if (fetched.isSuccess) {
                val body = fetched.getOrThrow().body
                if (body.isNotBlank() && !looksLikeHtmlErrorPage(body)) {
                    return@withContext Result.success(body)
                }
                lastError = IllegalStateException("远程返回了非脚本页面内容")
            } else {
                lastError = fetched.exceptionOrNull()
            }
        }
        Result.failure(lastError ?: IllegalStateException("下载远程脚本失败"))
    }

    suspend fun importUserScriptFromUrl(
        rawUrl: String,
        sourceModeOverride: String? = null,
        customMirrorOverride: String? = null,
        fallbackName: String? = null
    ): Result<UserScriptItem> = withContext(Dispatchers.IO) {
        val normalizedUrl = rawUrl.trim()
        val code = fetchRemoteScriptCode(
            rawUrl = normalizedUrl,
            sourceModeOverride = sourceModeOverride,
            customMirrorOverride = customMirrorOverride
        ).getOrElse { return@withContext Result.failure(it) }

        val existing = _userScripts.value.firstOrNull {
            it.sourceUrl.isNotBlank() && it.sourceUrl.equals(normalizedUrl, ignoreCase = true)
        }
        val effectiveFallback = fallbackName?.trim()?.takeIf { it.isNotBlank() }
            ?: deriveNameFromUrl(normalizedUrl, "未命名脚本")
        val parsed = BrowserUserScriptEngine.parseScript(
            rawCode = code,
            existingId = existing?.id ?: generateSafeId("us"),
            sourceUrl = normalizedUrl,
            enabled = existing?.enabled ?: true,
            fallbackName = effectiveFallback
        )
        saveUserScript(parsed)
        Result.success(parsed)
    }

    suspend fun saveUserScriptFromCode(
        rawCode: String,
        existingId: String? = null,
        sourceUrl: String = "",
        enabled: Boolean = true
    ): Result<UserScriptItem> = withContext(Dispatchers.IO) {
        if (rawCode.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("脚本代码不能为空"))
        }
        if (rawCode.toByteArray(Charsets.UTF_8).size > MAX_SCRIPT_BYTES) {
            return@withContext Result.failure(IllegalArgumentException("脚本体积超出 1MB 上限"))
        }
        val parsed = BrowserUserScriptEngine.parseScript(
            rawCode = rawCode,
            existingId = existingId ?: generateSafeId("us"),
            sourceUrl = sourceUrl.trim(),
            enabled = enabled,
            fallbackName = "自定义油猴脚本"
        )
        saveUserScript(parsed)
        Result.success(parsed)
    }

    suspend fun saveUserScript(item: UserScriptItem) {
        withContext(Dispatchers.IO) {
            synchronized(ioLock) {
                val list = _userScripts.value.toMutableList()
                val idx = list.indexOfFirst { it.id == item.id }
                if (idx >= 0) list[idx] = item else list.add(0, item)
                saveUserScriptsInternal(list)
                _userScripts.value = list
            }
        }
    }

    suspend fun setUserScriptEnabled(id: String, enabled: Boolean) {
        withContext(Dispatchers.IO) {
            synchronized(ioLock) {
                val list = _userScripts.value.map {
                    if (it.id == id) it.copy(enabled = enabled) else it
                }
                saveUserScriptsInternal(list)
                _userScripts.value = list
            }
        }
    }

    suspend fun deleteUserScript(id: String) {
        withContext(Dispatchers.IO) {
            synchronized(ioLock) {
                val list = _userScripts.value.filterNot { it.id == id }
                saveUserScriptsInternal(list)
                _userScripts.value = list
            }
        }
    }

    suspend fun updateUserScriptFromSource(id: String): Result<UserScriptItem> = withContext(Dispatchers.IO) {
        val target = _userScripts.value.firstOrNull { it.id == id }
            ?: return@withContext Result.failure(IllegalArgumentException("未找到该脚本"))
        if (target.sourceUrl.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("本地脚本没有远程更新地址"))
        }
        importUserScriptFromUrl(target.sourceUrl, fallbackName = target.name)
    }

    suspend fun clearBrowserCacheAndCookies() = withContext(Dispatchers.Main) {
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
        runCatching {
            WebStorage.getInstance().deleteAllData()
        }
        runCatching {
            val tempWebView = WebView(appContext)
            tempWebView.clearCache(true)
            tempWebView.clearHistory()
            tempWebView.clearFormData()
            tempWebView.destroy()
        }
    }

    private fun looksLikeHtmlErrorPage(body: String): Boolean {
        val trimmed = body.trimStart()
        return (trimmed.startsWith("<!DOCTYPE html", ignoreCase = true) ||
            trimmed.startsWith("<html", ignoreCase = true)) &&
            !trimmed.contains("==UserScript==")
    }

    private fun resolveSafeSubscriptionFile(id: String): File? {
        if (!SAFE_ID_REGEX.matches(id)) return null
        val candidate = File(adBlockDir, "$id.txt")
        val canonicalBase = runCatching { adBlockDir.canonicalFile }.getOrNull() ?: return null
        val canonicalTarget = runCatching { candidate.canonicalFile }.getOrNull() ?: return null
        val basePath = canonicalBase.path.trimEnd(File.separatorChar) + File.separatorChar
        return if (canonicalTarget.path.startsWith(basePath)) canonicalTarget else null
    }

    private fun generateSafeId(prefix: String): String {
        val raw = UUID.randomUUID().toString().replace("-", "").take(12)
        return "${prefix}_$raw"
    }

    private fun loadSettingsInternal(): BrowserSettings {
        if (!settingsFile.exists()) return BrowserSettings()
        return runCatching {
            val obj = JSONObject(settingsFile.readText(Charsets.UTF_8))
            BrowserSettings(
                useBuiltInBrowser = obj.optBoolean("useBuiltInBrowser", true),
                javaScriptEnabled = obj.optBoolean("javaScriptEnabled", true),
                adBlockEnabled = obj.optBoolean("adBlockEnabled", true),
                userScriptsEnabled = obj.optBoolean("userScriptsEnabled", true),
                userAgentMode = obj.optString("userAgentMode", BrowserSettings.UA_MODE_DEFAULT),
                customUserAgent = obj.optString("customUserAgent", ""),
                textZoom = obj.optInt("textZoom", 100).coerceIn(75, 150),
                blockThirdPartyCookies = obj.optBoolean("blockThirdPartyCookies", false),
                doNotTrack = obj.optBoolean("doNotTrack", false),
                blockImages = obj.optBoolean("blockImages", false),
                blockPopups = obj.optBoolean("blockPopups", true),
                forceDarkMode = obj.optBoolean("forceDarkMode", false),
                remoteScriptSourceMode = obj.optString(
                    "remoteScriptSourceMode",
                    BrowserSettings.SCRIPT_SOURCE_OFFICIAL
                ),
                customScriptMirrorPrefix = obj.optString("customScriptMirrorPrefix", "")
            )
        }.getOrDefault(BrowserSettings())
    }

    private fun saveSettingsInternal(settings: BrowserSettings) {
        val obj = JSONObject().apply {
            put("useBuiltInBrowser", settings.useBuiltInBrowser)
            put("javaScriptEnabled", settings.javaScriptEnabled)
            put("adBlockEnabled", settings.adBlockEnabled)
            put("userScriptsEnabled", settings.userScriptsEnabled)
            put("userAgentMode", settings.userAgentMode)
            put("customUserAgent", settings.customUserAgent)
            put("textZoom", settings.textZoom)
            put("blockThirdPartyCookies", settings.blockThirdPartyCookies)
            put("doNotTrack", settings.doNotTrack)
            put("blockImages", settings.blockImages)
            put("blockPopups", settings.blockPopups)
            put("forceDarkMode", settings.forceDarkMode)
            put("remoteScriptSourceMode", settings.remoteScriptSourceMode)
            put("customScriptMirrorPrefix", settings.customScriptMirrorPrefix)
        }
        settingsFile.writeText(obj.toString(), Charsets.UTF_8)
    }

    private fun loadSubscriptionsInternal(): List<AdBlockSubscription> {
        if (!subscriptionsFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(subscriptionsFile.readText(Charsets.UTF_8))
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    if (!SAFE_ID_REGEX.matches(id)) continue
                    add(
                        AdBlockSubscription(
                            id = id,
                            name = obj.optString("name", "未命名规则"),
                            url = obj.optString("url", ""),
                            enabled = obj.optBoolean("enabled", true),
                            ruleCount = obj.optInt("ruleCount", 0),
                            lastUpdatedAt = obj.optLong("lastUpdatedAt", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveSubscriptionsInternal(list: List<AdBlockSubscription>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("url", item.url)
                    put("enabled", item.enabled)
                    put("ruleCount", item.ruleCount)
                    put("lastUpdatedAt", item.lastUpdatedAt)
                }
            )
        }
        subscriptionsFile.writeText(arr.toString(), Charsets.UTF_8)
    }

    private fun loadCustomRulesInternal(): String {
        if (!customRulesFile.exists()) return ""
        return runCatching { customRulesFile.readText(Charsets.UTF_8) }.getOrDefault("")
    }

    private fun loadUserScriptsInternal(): List<UserScriptItem> {
        if (!userScriptsFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(userScriptsFile.readText(Charsets.UTF_8))
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    if (id.isBlank()) continue
                    add(
                        UserScriptItem(
                            id = id,
                            name = obj.optString("name", "未命名脚本"),
                            namespace = obj.optString("namespace", ""),
                            version = obj.optString("version", "1.0"),
                            description = obj.optString("description", ""),
                            sourceUrl = obj.optString("sourceUrl", ""),
                            enabled = obj.optBoolean("enabled", true),
                            runAt = obj.optString("runAt", UserScriptItem.RUN_AT_END),
                            matches = obj.optJSONArray("matches").toStringList(),
                            includes = obj.optJSONArray("includes").toStringList(),
                            excludes = obj.optJSONArray("excludes").toStringList(),
                            grants = obj.optJSONArray("grants").toStringList(),
                            code = obj.optString("code", ""),
                            updatedAt = obj.optLong("updatedAt", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveUserScriptsInternal(list: List<UserScriptItem>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("namespace", item.namespace)
                    put("version", item.version)
                    put("description", item.description)
                    put("sourceUrl", item.sourceUrl)
                    put("enabled", item.enabled)
                    put("runAt", item.runAt)
                    put("matches", JSONArray(item.matches))
                    put("includes", JSONArray(item.includes))
                    put("excludes", JSONArray(item.excludes))
                    put("grants", JSONArray(item.grants))
                    put("code", item.code)
                    put("updatedAt", item.updatedAt)
                }
            )
        }
        userScriptsFile.writeText(arr.toString(), Charsets.UTF_8)
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return buildList(length()) {
            for (i in 0 until length()) {
                val value = optString(i).trim()
                if (value.isNotEmpty()) add(value)
            }
        }
    }

    private fun parseSubscriptionTitle(content: String): String? {
        val lines = content.lineSequence().take(30)
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.startsWith("! Title:", ignoreCase = true)) {
                return trimmed.substringAfter(":").trim().takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    private fun deriveNameFromUrl(url: String, fallback: String): String {
        val parsed = url.toHttpUrlOrNull() ?: return fallback
        val lastSeg = parsed.pathSegments.lastOrNull { it.isNotBlank() }
        return lastSeg?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
            ?: parsed.host.takeIf { it.isNotBlank() }
            ?: fallback
    }

    companion object {
        const val MAX_FILTER_BYTES = 10 * 1024 * 1024
        const val MAX_SCRIPT_BYTES = 1 * 1024 * 1024
        private val SAFE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{3,48}$")

        @Volatile
        private var instance: BrowserStorage? = null

        fun getInstance(context: Context): BrowserStorage {
            return instance ?: synchronized(this) {
                instance ?: BrowserStorage(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }
}

internal object BrowserMirrorResolver {
    private const val GREASYFORK_MIRROR_HOST = "gf.qytechs.cn"

    fun resolveMirrorPrefix(mode: String, customPrefix: String): String? {
        val raw = when (mode) {
            BrowserSettings.SCRIPT_SOURCE_OFFICIAL -> return null
            BrowserSettings.SCRIPT_SOURCE_MIRROR_GHFAST -> BrowserSettings.DEFAULT_SCRIPT_MIRROR_GHFAST
            BrowserSettings.SCRIPT_SOURCE_MIRROR_GHPROXY -> BrowserSettings.DEFAULT_SCRIPT_MIRROR_GHPROXY
            BrowserSettings.SCRIPT_SOURCE_CUSTOM -> customPrefix.trim()
            else -> return null
        }
        val parsed = raw.toHttpUrlOrNull() ?: return null
        if (parsed.scheme != "https") return null
        return if (raw.endsWith("/")) raw else "$raw/"
    }

    fun buildCandidateUrls(
        rawUrl: String,
        sourceMode: String,
        customMirrorPrefix: String
    ): List<String> {
        val trimmed = rawUrl.trim()
        val parsed = trimmed.toHttpUrlOrNull() ?: return listOf(trimmed)
        if (sourceMode == BrowserSettings.SCRIPT_SOURCE_OFFICIAL) {
            return listOf(trimmed)
        }
        val host = parsed.host.lowercase()
        val candidates = linkedSetOf<String>()

        if (host == "greasyfork.org" || host == "update.greasyfork.org" || host == "api.greasyfork.org") {
            val gfMirror = parsed.newBuilder()
                .scheme("https")
                .host(GREASYFORK_MIRROR_HOST)
                .build()
                .toString()
            candidates.add(gfMirror)
        }

        val prefix = resolveMirrorPrefix(sourceMode, customMirrorPrefix)
        if (prefix != null && (
                host == "github.com" ||
                host == "raw.githubusercontent.com" ||
                host == "gist.githubusercontent.com" ||
                host == "greasyfork.org" ||
                host == "update.greasyfork.org" ||
                sourceMode == BrowserSettings.SCRIPT_SOURCE_CUSTOM
            )
        ) {
            candidates.add("$prefix$trimmed")
        }

        candidates.add(trimmed)
        return candidates.toList()
    }
}

internal data class FetchedRemoteText(
    val finalUrl: String,
    val body: String
)

/**
 * 安全的远程规则/脚本下载器：
 * - 仅允许 http:// 与 https:// 协议
 * - 阻止访问本机回环、局域网与内网地址
 * - 手动校验重定向目标，限制单次响应体积（规则最高 10MB，脚本最高 1MB）与超时
 */
internal object BrowserNetworkFetcher {
    private const val MAX_REDIRECTS = 5
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36 MurexideX"

    private val client by lazy {
        NetworkClient.okHttpClient.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    fun fetchText(
        rawUrl: String,
        maxBytes: Int,
        acceptHeader: String = "text/plain, text/javascript, application/javascript, application/json, */*;q=0.8"
    ): Result<FetchedRemoteText> {
        var currentUrl = rawUrl.trim().toHttpUrlOrNull()
            ?: return Result.failure(IllegalArgumentException("请输入有效的 http:// 或 https:// 地址"))

        var redirects = 0
        while (redirects <= MAX_REDIRECTS) {
            if (currentUrl.scheme != "https" && currentUrl.scheme != "http") {
                return Result.failure(IllegalArgumentException("仅支持 http 或 https 链接"))
            }
            val hostCheckError = validatePublicHttpHost(currentUrl)
            if (hostCheckError != null) {
                return Result.failure(IllegalArgumentException(hostCheckError))
            }

            val request = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", USER_AGENT)
                .header("Accept", acceptHeader)
                .build()

            try {
                client.newCall(request).execute().use { response ->
                    if (response.code in 300..399) {
                        val location = response.header("Location")
                            ?: return Result.failure(IllegalStateException("重定向缺少目标地址"))
                        val nextUrl = currentUrl.resolve(location)
                            ?: return Result.failure(IllegalArgumentException("无效的重定向地址"))
                        currentUrl = nextUrl
                        redirects++
                        continue
                    }

                    if (!response.isSuccessful) {
                        return Result.failure(IllegalStateException("下载失败（HTTP ${response.code}）"))
                    }

                    val body = response.body
                        ?: return Result.failure(IllegalStateException("服务器返回空内容"))
                    val declaredLength = body.contentLength()
                    if (declaredLength > maxBytes) {
                        return Result.failure(
                            IllegalArgumentException("文件体积超过 ${maxBytes / (1024 * 1024)}MB 限制")
                        )
                    }

                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    body.byteStream().use { input ->
                        var total = 0
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            total += read
                            if (total > maxBytes) {
                                return Result.failure(
                                    IllegalArgumentException("文件体积超过 ${maxBytes / (1024 * 1024)}MB 限制")
                                )
                            }
                            out.write(buffer, 0, read)
                        }
                    }

                    val text = out.toByteArray().toString(Charsets.UTF_8)
                    return Result.success(FetchedRemoteText(currentUrl.toString(), text))
                }
            } catch (e: Exception) {
                return Result.failure(IllegalStateException("网络请求失败：${e.message ?: "请检查网络"}"))
            }
        }
        return Result.failure(IllegalStateException("重定向次数过多"))
    }

    private fun validatePublicHttpHost(url: HttpUrl): String? {
        val host = url.host.lowercase().trim()
        if (host.isBlank() ||
            host == "localhost" ||
            host == "ip6-localhost" ||
            host.endsWith(".localhost") ||
            host.endsWith(".local") ||
            host.endsWith(".internal") ||
            host.endsWith(".home.arpa")
        ) {
            return "出于安全限制，不允许访问本机或内网地址"
        }

        val isIpLiteral = isIpAddressLiteral(host)
        val addresses = try {
            InetAddress.getAllByName(host)
        } catch (_: Exception) {
            return "域名解析失败，请检查网络连接或切换数据源"
        }
        if (addresses.isEmpty()) {
            return "域名解析失败，请检查网络连接或切换数据源"
        }

        val blocked = addresses.any { addr ->
            if (isIpLiteral) {
                isRestrictedAddressStrict(addr)
            } else {
                // 对公网域名允许 Android VPN Fake-IP 段（198.18.0.0/15、100.64.0.0/10、fc00::/7），
                // 避免 Clash / Mihomo / Sing-box 等代理环境下被误判为内网地址。
                isRestrictedAddressForDomain(addr)
            }
        }
        return if (blocked) "出于安全限制，不允许访问本机或内网地址" else null
    }

    private fun isIpAddressLiteral(host: String): Boolean {
        val bare = host.removePrefix("[").removeSuffix("]")
        if (bare.contains(':')) return true
        val parts = bare.split('.')
        return parts.size == 4 && parts.all { part ->
            part.isNotEmpty() && part.all { it.isDigit() } && (part.toIntOrNull() in 0..255)
        }
    }

    private fun isRestrictedAddressStrict(addr: InetAddress): Boolean {
        if (isRestrictedAddressForDomain(addr)) return true
        val bytes = addr.address
        if (addr is Inet4Address && bytes.size == 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 100 && b1 in 64..127) return true
            if (b0 == 198 && (b1 == 18 || b1 == 19)) return true
        } else if (addr is Inet6Address && bytes.size == 16) {
            val b0 = bytes[0].toInt() and 0xFF
            if ((b0 and 0xFE) == 0xFC) return true
        }
        return false
    }

    private fun isRestrictedAddressForDomain(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress ||
            addr.isLoopbackAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress
        ) {
            return true
        }
        val bytes = addr.address
        if (addr is Inet4Address && bytes.size == 4) {
            val b0 = bytes[0].toInt() and 0xFF
            if (b0 == 0 || b0 >= 240) return true
        }
        return false
    }
}
