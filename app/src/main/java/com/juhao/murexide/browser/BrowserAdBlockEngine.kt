package com.juhao.murexide.browser

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * 参考 Via 浏览器实现的 AdGuard / ABP / EasyList 广告拦截引擎：
 * - 网络层：支持 hosts、||domain^ 纯域名哈希快查、通配符/子串 URL 规则、@@ 白名单与常见修饰符（$third-party/$domain/$script/$image/$important 等）
 * - 视图层：支持 ## 与 #@# 元素隐藏（Cosmetic Filtering）规则，生成安全 CSS 注入网页
 */
object BrowserAdBlockEngine {

    private data class NetworkRule(
        val pattern: String,
        val isDomainAnchor: Boolean,
        val isStartAnchor: Boolean,
        val isEndAnchor: Boolean,
        val hasWildcardOrSeparator: Boolean,
        val regex: Regex?,
        val thirdPartyOnly: Boolean? = null,
        val includeDomains: Set<String> = emptySet(),
        val excludeDomains: Set<String> = emptySet(),
        val resourceTypes: Int = 0,
        val excludedResourceTypes: Int = 0,
        val isImportant: Boolean = false
    )

    private data class CosmeticRule(
        val selector: String,
        val includeDomains: Set<String>,
        val excludeDomains: Set<String>
    )

    private class CompiledFilterSet(
        val fastBlockDomains: HashSet<String> = HashSet(),
        val fastAllowDomains: HashSet<String> = HashSet(),
        val domainBlockRules: HashMap<String, MutableList<NetworkRule>> = HashMap(),
        val domainAllowRules: HashMap<String, MutableList<NetworkRule>> = HashMap(),
        val patternBlockRules: ArrayList<NetworkRule> = ArrayList(),
        val patternAllowRules: ArrayList<NetworkRule> = ArrayList(),
        val globalCosmeticSelectors: LinkedHashSet<String> = LinkedHashSet(),
        val domainCosmeticRules: HashMap<String, MutableList<CosmeticRule>> = HashMap(),
        val excludedCosmeticRules: ArrayList<CosmeticRule> = ArrayList(),
        val globalCosmeticExceptions: HashSet<String> = HashSet(),
        val domainCosmeticExceptions: HashMap<String, HashSet<String>> = HashMap(),
        val stats: AdBlockStats = AdBlockStats()
    )

    private const val RES_SCRIPT = 1 shl 0
    private const val RES_IMAGE = 1 shl 1
    private const val RES_STYLESHEET = 1 shl 2
    private const val RES_XHR = 1 shl 3
    private const val RES_SUBDOCUMENT = 1 shl 4
    private const val RES_DOCUMENT = 1 shl 5
    private const val RES_FONT = 1 shl 6
    private const val RES_MEDIA = 1 shl 7

    private const val MAX_COSMETIC_SELECTORS_PER_PAGE = 2500
    private const val MAX_PATTERN_RULES = 12000

    private val initialized = AtomicBoolean(false)
    private val compiledRef = AtomicReference(CompiledFilterSet())
    private val _stats = MutableStateFlow(AdBlockStats())
    val stats: StateFlow<AdBlockStats> = _stats.asStateFlow()

    suspend fun ensureInitialized(context: Context) {
        if (initialized.compareAndSet(false, true)) {
            rebuildFromStorage(BrowserStorage.getInstance(context))
        }
    }

    suspend fun rebuildFromStorage(storage: BrowserStorage) = withContext(Dispatchers.Default) {
        val sources = ArrayList<String>()
        storage.subscriptions.value.forEach { sub ->
            if (sub.enabled) {
                val content = storage.readSubscriptionContent(sub.id)
                if (content.isNotBlank()) sources.add(content)
            }
        }
        val custom = storage.customRules.value
        if (custom.isNotBlank()) {
            sources.add(custom)
        }
        val compiled = compileAll(sources)
        compiledRef.set(compiled)
        _stats.value = compiled.stats
        initialized.set(true)
    }

    fun countEffectiveRules(rawText: String): Int {
        var count = 0
        rawText.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty()) return@forEach
            if (trimmed.startsWith("!") || trimmed.startsWith("[")) return@forEach
            if (trimmed.startsWith("#") && !trimmed.startsWith("##") && !trimmed.startsWith("#@#")) {
                return@forEach
            }
            count++
        }
        return count
    }

    fun shouldBlock(
        requestUrl: String,
        pageUrl: String?,
        isMainFrame: Boolean,
        acceptHeader: String? = null
    ): Boolean {
        val rules = compiledRef.get()
        if (rules.stats.networkRuleCount == 0) return false
        if (requestUrl.isBlank()) return false

        val reqUri = runCatching { Uri.parse(requestUrl) }.getOrNull() ?: return false
        val scheme = reqUri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        val reqHost = reqUri.host?.lowercase()?.trimEnd('.') ?: return false
        if (reqHost.isBlank()) return false

        val pageHost = pageUrl?.let { runCatching { Uri.parse(it).host?.lowercase()?.trimEnd('.') }.getOrNull() }
            ?: reqHost
        val isThirdParty = !isSameSite(reqHost, pageHost)
        val resourceType = inferResourceType(reqUri, isMainFrame, acceptHeader)
        val lowerUrl = requestUrl.lowercase()

        // 1. Check whitelist / exception rules first
        var isWhitelisted = false
        if (matchesDomainSet(reqHost, rules.fastAllowDomains)) {
            isWhitelisted = true
        }
        if (!isWhitelisted && matchesDomainRules(reqHost, lowerUrl, pageHost, isThirdParty, resourceType, rules.domainAllowRules, false)) {
            isWhitelisted = true
        }
        if (!isWhitelisted && matchesPatternRules(lowerUrl, reqHost, pageHost, isThirdParty, resourceType, rules.patternAllowRules, false)) {
            isWhitelisted = true
        }

        // Main frame navigation is only blocked by explicit $document rules
        if (isMainFrame) {
            if (isWhitelisted) return false
            return matchesDomainRules(reqHost, lowerUrl, pageHost, isThirdParty, RES_DOCUMENT, rules.domainBlockRules, requireDocFlag = true)
        }

        if (isWhitelisted) {
            // Only $important block rules override whitelist
            return matchesDomainRules(reqHost, lowerUrl, pageHost, isThirdParty, resourceType, rules.domainBlockRules, onlyImportant = true) ||
                matchesPatternRules(lowerUrl, reqHost, pageHost, isThirdParty, resourceType, rules.patternBlockRules, onlyImportant = true)
        }

        // 2. Fast O(labels) unconditional domain block lookup
        if (matchesDomainSet(reqHost, rules.fastBlockDomains)) {
            return true
        }

        // 3. Domain-anchored rules with modifiers or paths
        if (matchesDomainRules(reqHost, lowerUrl, pageHost, isThirdParty, resourceType, rules.domainBlockRules, false)) {
            return true
        }

        // 4. General URL substring / wildcard rules
        if (matchesPatternRules(lowerUrl, reqHost, pageHost, isThirdParty, resourceType, rules.patternBlockRules, false)) {
            return true
        }

        return false
    }

    fun buildCosmeticCss(pageUrl: String?): String {
        val rules = compiledRef.get()
        if (rules.stats.cosmeticRuleCount == 0 || pageUrl.isNullOrBlank()) return ""
        val host = runCatching { Uri.parse(pageUrl).host?.lowercase()?.trimEnd('.') }.getOrNull()
            ?: return ""
        if (host.isBlank()) return ""

        val excludedSelectors = HashSet<String>(rules.globalCosmeticExceptions)
        forEachDomainSuffix(host) { suffix ->
            rules.domainCosmeticExceptions[suffix]?.let { excludedSelectors.addAll(it) }
        }

        val activeSelectors = LinkedHashSet<String>()

        // Domain-specific hiding rules (highest relevance first)
        forEachDomainSuffix(host) { suffix ->
            rules.domainCosmeticRules[suffix]?.forEach { rule ->
                if (activeSelectors.size >= MAX_COSMETIC_SELECTORS_PER_PAGE) return@forEach
                if (!matchesAnyDomain(host, rule.excludeDomains) && rule.selector !in excludedSelectors) {
                    activeSelectors.add(rule.selector)
                }
            }
        }

        // Negated-domain hiding rules (~safe.com##.ad)
        for (rule in rules.excludedCosmeticRules) {
            if (activeSelectors.size >= MAX_COSMETIC_SELECTORS_PER_PAGE) break
            if (!matchesAnyDomain(host, rule.excludeDomains) && rule.selector !in excludedSelectors) {
                activeSelectors.add(rule.selector)
            }
        }

        // Global hiding rules (##.ad)
        for (selector in rules.globalCosmeticSelectors) {
            if (activeSelectors.size >= MAX_COSMETIC_SELECTORS_PER_PAGE) break
            if (selector !in excludedSelectors) {
                activeSelectors.add(selector)
            }
        }

        if (activeSelectors.isEmpty()) return ""

        val sb = StringBuilder()
        val chunk = ArrayList<String>(40)
        for (sel in activeSelectors) {
            chunk.add(sel)
            if (chunk.size >= 40) {
                sb.append(chunk.joinToString(",")).append("{display:none!important;visibility:hidden!important;}")
                chunk.clear()
            }
        }
        if (chunk.isNotEmpty()) {
            sb.append(chunk.joinToString(",")).append("{display:none!important;visibility:hidden!important;}")
        }
        return sb.toString()
    }

    fun buildCosmeticInjectionJs(pageUrl: String?): String? {
        val css = buildCosmeticCss(pageUrl)
        if (css.isBlank()) return null
        val quotedCss = JSONObject.quote(css)
        return """
            (function(){
              try {
                var id = '__murexide_adblock_css__';
                var el = document.getElementById(id);
                if (!el) {
                  el = document.createElement('style');
                  el.id = id;
                  (document.head || document.documentElement).appendChild(el);
                }
                el.textContent = $quotedCss;
              } catch(e) {}
            })();
        """.trimIndent()
    }

    fun buildForceDarkInjectionJs(): String {
        val css = "html{filter:invert(0.92) hue-rotate(180deg)!important;background:#111!important;}" +
            "img,video,picture,canvas,svg,iframe{filter:invert(1) hue-rotate(180deg)!important;}"
        val quotedCss = JSONObject.quote(css)
        return """
            (function(){
              try {
                var id = '__murexide_force_dark_css__';
                if (document.getElementById(id)) return;
                var el = document.createElement('style');
                el.id = id;
                el.textContent = $quotedCss;
                (document.head || document.documentElement).appendChild(el);
              } catch(e) {}
            })();
        """.trimIndent()
    }

    private fun compileAll(sources: List<String>): CompiledFilterSet {
        val set = CompiledFilterSet()
        var networkCount = 0
        var cosmeticCount = 0
        var exceptionCount = 0

        for (source in sources) {
            source.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) return@forEach
                if (line.startsWith("#") && !line.startsWith("##") && !line.startsWith("#@#")) return@forEach

                // Skip unsupported AdGuard extended CSS / scriptlet rules gracefully
                if (line.contains("#%#") || line.contains("#?#") || line.contains("$$") || line.contains("$@#")) {
                    return@forEach
                }

                // Cosmetic exception: domain#@#selector
                val cosmeticExcIdx = line.indexOf("#@#")
                if (cosmeticExcIdx >= 0) {
                    val domainsPart = line.substring(0, cosmeticExcIdx).trim()
                    val selector = line.substring(cosmeticExcIdx + 3).trim()
                    if (isSafeCssSelector(selector)) {
                        if (domainsPart.isEmpty()) {
                            set.globalCosmeticExceptions.add(selector)
                        } else {
                            domainsPart.split(',').forEach { rawDom ->
                                val dom = rawDom.trim().lowercase().removePrefix("~")
                                if (dom.isNotEmpty()) {
                                    set.domainCosmeticExceptions.getOrPut(dom) { HashSet() }.add(selector)
                                }
                            }
                        }
                        exceptionCount++
                    }
                    return@forEach
                }

                // Cosmetic hiding: domain##selector or ##selector
                val cosmeticIdx = line.indexOf("##")
                if (cosmeticIdx >= 0) {
                    val domainsPart = line.substring(0, cosmeticIdx).trim()
                    val selector = line.substring(cosmeticIdx + 2).trim()
                    if (isSafeCssSelector(selector)) {
                        if (domainsPart.isEmpty()) {
                            set.globalCosmeticSelectors.add(selector)
                            cosmeticCount++
                        } else {
                            val includes = HashSet<String>()
                            val excludes = HashSet<String>()
                            domainsPart.split(',').forEach { rawDom ->
                                val d = rawDom.trim().lowercase()
                                if (d.startsWith("~") && d.length > 1) {
                                    excludes.add(d.substring(1))
                                } else if (d.isNotEmpty()) {
                                    includes.add(d)
                                }
                            }
                            val cRule = CosmeticRule(selector, includes, excludes)
                            if (includes.isNotEmpty()) {
                                includes.forEach { inc ->
                                    set.domainCosmeticRules.getOrPut(inc) { ArrayList() }.add(cRule)
                                }
                                cosmeticCount++
                            } else if (excludes.isNotEmpty()) {
                                set.excludedCosmeticRules.add(cRule)
                                cosmeticCount++
                            }
                        }
                    }
                    return@forEach
                }

                // Hosts format: 0.0.0.0 example.com / 127.0.0.1 example.com
                if (line.startsWith("0.0.0.0 ") || line.startsWith("127.0.0.1 ") || line.startsWith("0.0.0.0\t") || line.startsWith("127.0.0.1\t")) {
                    val hostToken = line.substringBefore('#').trim().split(Regex("\\s+")).getOrNull(1)?.lowercase()
                    if (!hostToken.isNullOrBlank() && hostToken != "localhost" && hostToken.contains('.')) {
                        set.fastBlockDomains.add(hostToken)
                        networkCount++
                    }
                    return@forEach
                }

                // Network rules (with optional @@ exception prefix and $options suffix)
                val isException = line.startsWith("@@")
                val body = if (isException) line.substring(2) else line
                if (body.length < 3) return@forEach

                val dollarIdx = findOptionsSeparator(body)
                val rawPattern = if (dollarIdx >= 0) body.substring(0, dollarIdx) else body
                val rawOptions = if (dollarIdx >= 0) body.substring(dollarIdx + 1) else ""

                // Skip raw regex filters (/.../) to prevent ReDoS from untrusted filter lists
                if (rawPattern.startsWith("/") && rawPattern.endsWith("/") && rawPattern.length > 2) {
                    return@forEach
                }

                val parsedOpts = parseOptions(rawOptions)
                if (parsedOpts.unsupported) return@forEach

                val isDomainAnchor = rawPattern.startsWith("||")
                val isStartAnchor = !isDomainAnchor && rawPattern.startsWith("|")
                val isEndAnchor = rawPattern.endsWith("|")
                val cleanPattern = rawPattern
                    .removePrefix("||")
                    .removePrefix("|")
                    .removeSuffix("|")
                    .lowercase()

                if (cleanPattern.length < 3) return@forEach

                // Fast path for pure domain rules like ||ads.example.com^ or ||ads.example.com
                if (isDomainAnchor && !isEndAnchor && isPureDomainPattern(cleanPattern)) {
                    val domain = cleanPattern.removeSuffix("^")
                    if (parsedOpts.isSimple && !parsedOpts.isImportant) {
                        if (isException) {
                            set.fastAllowDomains.add(domain)
                            exceptionCount++
                        } else {
                            set.fastBlockDomains.add(domain)
                            networkCount++
                        }
                        return@forEach
                    } else {
                        val rule = NetworkRule(
                            pattern = domain,
                            isDomainAnchor = true,
                            isStartAnchor = false,
                            isEndAnchor = false,
                            hasWildcardOrSeparator = false,
                            regex = null,
                            thirdPartyOnly = parsedOpts.thirdPartyOnly,
                            includeDomains = parsedOpts.includeDomains,
                            excludeDomains = parsedOpts.excludeDomains,
                            resourceTypes = parsedOpts.resourceTypes,
                            excludedResourceTypes = parsedOpts.excludedResourceTypes,
                            isImportant = parsedOpts.isImportant
                        )
                        val map = if (isException) set.domainAllowRules else set.domainBlockRules
                        map.getOrPut(domain) { ArrayList() }.add(rule)
                        if (isException) exceptionCount++ else networkCount++
                        return@forEach
                    }
                }

                // Domain-anchored with path: ||example.com/ads/*
                if (isDomainAnchor) {
                    val domainPart = extractDomainPrefix(cleanPattern)
                    if (domainPart != null) {
                        val hasWildcard = cleanPattern.contains('*') || cleanPattern.contains('^')
                        val regex = if (hasWildcard) compileAdBlockPatternToRegex(cleanPattern, isEndAnchor) else null
                        val rule = NetworkRule(
                            pattern = cleanPattern,
                            isDomainAnchor = true,
                            isStartAnchor = false,
                            isEndAnchor = isEndAnchor,
                            hasWildcardOrSeparator = hasWildcard,
                            regex = regex,
                            thirdPartyOnly = parsedOpts.thirdPartyOnly,
                            includeDomains = parsedOpts.includeDomains,
                            excludeDomains = parsedOpts.excludeDomains,
                            resourceTypes = parsedOpts.resourceTypes,
                            excludedResourceTypes = parsedOpts.excludedResourceTypes,
                            isImportant = parsedOpts.isImportant
                        )
                        val map = if (isException) set.domainAllowRules else set.domainBlockRules
                        map.getOrPut(domainPart) { ArrayList() }.add(rule)
                        if (isException) exceptionCount++ else networkCount++
                        return@forEach
                    }
                }

                // General URL pattern rule (capped to keep per-request matching fast)
                val targetList = if (isException) set.patternAllowRules else set.patternBlockRules
                if (targetList.size < MAX_PATTERN_RULES) {
                    val hasWildcard = cleanPattern.contains('*') || cleanPattern.contains('^')
                    val regex = if (hasWildcard) compileAdBlockPatternToRegex(cleanPattern, isEndAnchor) else null
                    val rule = NetworkRule(
                        pattern = cleanPattern,
                        isDomainAnchor = false,
                        isStartAnchor = isStartAnchor,
                        isEndAnchor = isEndAnchor,
                        hasWildcardOrSeparator = hasWildcard,
                        regex = regex,
                        thirdPartyOnly = parsedOpts.thirdPartyOnly,
                        includeDomains = parsedOpts.includeDomains,
                        excludeDomains = parsedOpts.excludeDomains,
                        resourceTypes = parsedOpts.resourceTypes,
                        excludedResourceTypes = parsedOpts.excludedResourceTypes,
                        isImportant = parsedOpts.isImportant
                    )
                    targetList.add(rule)
                    if (isException) exceptionCount++ else networkCount++
                }
            }
        }

        return CompiledFilterSet(
            fastBlockDomains = set.fastBlockDomains,
            fastAllowDomains = set.fastAllowDomains,
            domainBlockRules = set.domainBlockRules,
            domainAllowRules = set.domainAllowRules,
            patternBlockRules = set.patternBlockRules,
            patternAllowRules = set.patternAllowRules,
            globalCosmeticSelectors = set.globalCosmeticSelectors,
            domainCosmeticRules = set.domainCosmeticRules,
            excludedCosmeticRules = set.excludedCosmeticRules,
            globalCosmeticExceptions = set.globalCosmeticExceptions,
            domainCosmeticExceptions = set.domainCosmeticExceptions,
            stats = AdBlockStats(
                networkRuleCount = networkCount,
                cosmeticRuleCount = cosmeticCount,
                exceptionRuleCount = exceptionCount
            )
        )
    }

    private data class ParsedOptions(
        val thirdPartyOnly: Boolean? = null,
        val includeDomains: Set<String> = emptySet(),
        val excludeDomains: Set<String> = emptySet(),
        val resourceTypes: Int = 0,
        val excludedResourceTypes: Int = 0,
        val isImportant: Boolean = false,
        val unsupported: Boolean = false
    ) {
        val isSimple: Boolean
            get() = thirdPartyOnly == null &&
                includeDomains.isEmpty() &&
                excludeDomains.isEmpty() &&
                resourceTypes == 0 &&
                excludedResourceTypes == 0
    }

    private fun parseOptions(raw: String): ParsedOptions {
        if (raw.isBlank()) return ParsedOptions()
        var thirdParty: Boolean? = null
        val includeDomains = HashSet<String>()
        val excludeDomains = HashSet<String>()
        var resTypes = 0
        var excResTypes = 0
        var important = false

        raw.split(',').forEach { token ->
            val opt = token.trim().lowercase()
            if (opt.isEmpty()) return@forEach
            when {
                opt == "third-party" || opt == "3p" -> thirdParty = true
                opt == "~third-party" || opt == "1p" || opt == "first-party" -> thirdParty = false
                opt == "important" -> important = true
                opt == "script" -> resTypes = resTypes or RES_SCRIPT
                opt == "~script" -> excResTypes = excResTypes or RES_SCRIPT
                opt == "image" -> resTypes = resTypes or RES_IMAGE
                opt == "~image" -> excResTypes = excResTypes or RES_IMAGE
                opt == "stylesheet" -> resTypes = resTypes or RES_STYLESHEET
                opt == "~stylesheet" -> excResTypes = excResTypes or RES_STYLESHEET
                opt == "xmlhttprequest" || opt == "xhr" -> resTypes = resTypes or RES_XHR
                opt == "~xmlhttprequest" || opt == "~xhr" -> excResTypes = excResTypes or RES_XHR
                opt == "subdocument" -> resTypes = resTypes or RES_SUBDOCUMENT
                opt == "~subdocument" -> excResTypes = excResTypes or RES_SUBDOCUMENT
                opt == "document" || opt == "doc" -> resTypes = resTypes or RES_DOCUMENT
                opt == "font" -> resTypes = resTypes or RES_FONT
                opt == "media" -> resTypes = resTypes or RES_MEDIA
                opt.startsWith("domain=") -> {
                    opt.substring(7).split('|').forEach { d ->
                        val dom = d.trim()
                        if (dom.startsWith("~") && dom.length > 1) {
                            excludeDomains.add(dom.substring(1))
                        } else if (dom.isNotEmpty()) {
                            includeDomains.add(dom)
                        }
                    }
                }
                opt.startsWith("csp=") || opt.startsWith("redirect=") || opt.startsWith("removeparam=") ||
                    opt == "elemhide" || opt == "generichide" || opt == "badfilter" || opt == "popup" -> {
                    return ParsedOptions(unsupported = true)
                }
            }
        }
        return ParsedOptions(
            thirdPartyOnly = thirdParty,
            includeDomains = includeDomains,
            excludeDomains = excludeDomains,
            resourceTypes = resTypes,
            excludedResourceTypes = excResTypes,
            isImportant = important
        )
    }

    private fun findOptionsSeparator(body: String): Int {
        val idx = body.lastIndexOf('$')
        if (idx <= 0) return -1
        val after = body.substring(idx + 1)
        if (after.contains('/') || after.contains('?') || after.contains('&')) return -1
        return idx
    }

    private fun isPureDomainPattern(pattern: String): Boolean {
        val candidate = pattern.removeSuffix("^")
        if (candidate.isEmpty() || !candidate.contains('.')) return false
        return candidate.all { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' }
    }

    private fun extractDomainPrefix(pattern: String): String? {
        val sepIdx = pattern.indexOfFirst { it == '/' || it == '^' || it == '?' || it == ':' || it == '*' }
        val hostPart = if (sepIdx > 0) pattern.substring(0, sepIdx) else pattern
        return if (hostPart.contains('.') && hostPart.all { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' }) {
            hostPart
        } else {
            null
        }
    }

    private fun compileAdBlockPatternToRegex(pattern: String, endAnchor: Boolean): Regex? {
        if (pattern.length > 200) return null
        val sb = StringBuilder()
        for (ch in pattern) {
            when (ch) {
                '*' -> sb.append(".*?")
                '^' -> sb.append("(?:[/?#:&=]|$)")
                '.', '+', '?', '(', ')', '[', ']', '{', '}', '|', '\\', '$' -> sb.append('\\').append(ch)
                else -> sb.append(ch)
            }
        }
        if (endAnchor) sb.append('$')
        return runCatching { Regex(sb.toString()) }.getOrNull()
    }

    private fun isSafeCssSelector(selector: String): Boolean {
        if (selector.isBlank() || selector.length > 240) return false
        if (selector.contains('{') || selector.contains('}') || selector.contains("</style", ignoreCase = true)) {
            return false
        }
        // Skip AdGuard/uBO pseudo-procedural selectors unsupported by native CSS
        if (selector.contains(":has-text(") || selector.contains(":-abp-") || selector.contains(":xpath(") ||
            selector.contains(":matches-css(") || selector.contains(":upward(")
        ) {
            return false
        }
        return true
    }

    private fun matchesDomainSet(host: String, domainSet: HashSet<String>): Boolean {
        if (domainSet.isEmpty()) return false
        var current = host
        while (true) {
            if (current in domainSet) return true
            val dot = current.indexOf('.')
            if (dot < 0 || dot == current.lastIndex) break
            current = current.substring(dot + 1)
        }
        return false
    }

    private fun matchesDomainRules(
        reqHost: String,
        lowerUrl: String,
        pageHost: String,
        isThirdParty: Boolean,
        resourceType: Int,
        ruleMap: HashMap<String, MutableList<NetworkRule>>,
        onlyImportant: Boolean = false,
        requireDocFlag: Boolean = false
    ): Boolean {
        if (ruleMap.isEmpty()) return false
        var matched = false
        forEachDomainSuffix(reqHost) { suffix ->
            if (matched) return@forEachDomainSuffix
            val list = ruleMap[suffix] ?: return@forEachDomainSuffix
            for (rule in list) {
                if (onlyImportant && !rule.isImportant) continue
                if (requireDocFlag && (rule.resourceTypes and RES_DOCUMENT) == 0) continue
                if (matchesNetworkRule(rule, lowerUrl, pageHost, isThirdParty, resourceType)) {
                    matched = true
                    return@forEachDomainSuffix
                }
            }
        }
        return matched
    }

    private fun matchesPatternRules(
        lowerUrl: String,
        reqHost: String,
        pageHost: String,
        isThirdParty: Boolean,
        resourceType: Int,
        rules: List<NetworkRule>,
        onlyImportant: Boolean = false
    ): Boolean {
        for (rule in rules) {
            if (onlyImportant && !rule.isImportant) continue
            if (matchesNetworkRule(rule, lowerUrl, pageHost, isThirdParty, resourceType)) {
                return true
            }
        }
        return false
    }

    private fun matchesNetworkRule(
        rule: NetworkRule,
        lowerUrl: String,
        pageHost: String,
        isThirdParty: Boolean,
        resourceType: Int
    ): Boolean {
        if (rule.thirdPartyOnly != null && rule.thirdPartyOnly != isThirdParty) return false
        if (rule.resourceTypes != 0 && (rule.resourceTypes and resourceType) == 0) return false
        if (rule.excludedResourceTypes != 0 && (rule.excludedResourceTypes and resourceType) != 0) return false
        if (rule.includeDomains.isNotEmpty() && !matchesAnyDomain(pageHost, rule.includeDomains)) return false
        if (rule.excludeDomains.isNotEmpty() && matchesAnyDomain(pageHost, rule.excludeDomains)) return false

        if (rule.isDomainAnchor && !rule.hasWildcardOrSeparator && !rule.isEndAnchor && !rule.pattern.contains('/')) {
            return true
        }
        return when {
            rule.regex != null -> rule.regex.containsMatchIn(lowerUrl)
            rule.isStartAnchor -> lowerUrl.startsWith(rule.pattern)
            rule.isEndAnchor -> lowerUrl.endsWith(rule.pattern)
            else -> lowerUrl.contains(rule.pattern)
        }
    }

    private fun matchesAnyDomain(host: String, domainSet: Set<String>): Boolean {
        if (domainSet.isEmpty()) return false
        var current = host
        while (true) {
            if (current in domainSet) return true
            val dot = current.indexOf('.')
            if (dot < 0 || dot == current.lastIndex) break
            current = current.substring(dot + 1)
        }
        return false
    }

    private inline fun forEachDomainSuffix(host: String, action: (String) -> Unit) {
        var current = host
        while (true) {
            action(current)
            val dot = current.indexOf('.')
            if (dot < 0 || dot == current.lastIndex) break
            current = current.substring(dot + 1)
        }
    }

    private fun isSameSite(hostA: String, hostB: String): Boolean {
        if (hostA == hostB) return true
        val rootA = extractRegistrableDomain(hostA)
        val rootB = extractRegistrableDomain(hostB)
        return rootA == rootB
    }

    private fun extractRegistrableDomain(host: String): String {
        val parts = host.split('.')
        if (parts.size <= 2) return host
        val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
        return if (lastTwo in MULTI_PART_TLDS && parts.size >= 3) {
            "${parts[parts.size - 3]}.$lastTwo"
        } else {
            lastTwo
        }
    }

    private fun inferResourceType(uri: Uri, isMainFrame: Boolean, acceptHeader: String?): Int {
        if (isMainFrame) return RES_DOCUMENT
        val path = uri.path?.lowercase().orEmpty()
        val ext = path.substringAfterLast('.', "")
        return when (ext) {
            "js", "mjs" -> RES_SCRIPT
            "css" -> RES_STYLESHEET
            "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "avif", "bmp" -> RES_IMAGE
            "woff", "woff2", "ttf", "otf", "eot" -> RES_FONT
            "mp4", "webm", "m3u8", "mp3", "ogg", "wav" -> RES_MEDIA
            "html", "htm" -> RES_SUBDOCUMENT
            else -> {
                val accept = acceptHeader?.lowercase().orEmpty()
                when {
                    accept.contains("text/css") -> RES_STYLESHEET
                    accept.contains("image/") -> RES_IMAGE
                    accept.contains("javascript") -> RES_SCRIPT
                    accept.contains("application/json") -> RES_XHR
                    else -> RES_XHR or RES_SCRIPT or RES_SUBDOCUMENT
                }
            }
        }
    }

    private val MULTI_PART_TLDS = setOf(
        "com.cn", "net.cn", "org.cn", "gov.cn", "edu.cn",
        "co.uk", "org.uk", "co.jp", "ne.jp", "com.hk", "com.tw", "com.au"
    )
}
