package com.juhao.murexide.browser

import android.net.Uri
import org.json.JSONObject

/**
 * 油猴（Tampermonkey / GreasyFork）UserScript 解析与注入引擎：
 * - 解析 ==UserScript== 元数据（@name/@namespace/@version/@description/@match/@include/@exclude/@run-at/@grant）
 * - 支持 Chrome @match、通配符/正则 @include/@exclude 匹配
 * - 提供轻量隔离的 GM_* 兼容 API（GM_addStyle/GM_getValue/GM_setValue/GM_deleteValue/GM_listValues/GM_openInTab/GM_info/unsafeWindow）
 */
object BrowserUserScriptEngine {

    private val metaStartRegex = Regex("""^\s*//\s*==UserScript==\s*$""")
    private val metaEndRegex = Regex("""^\s*//\s*==/UserScript==\s*$""")
    private val metaLineRegex = Regex("""^\s*//\s*@([a-zA-Z0-9_-]+)\s*(.*?)\s*$""")

    fun parseScript(
        rawCode: String,
        existingId: String,
        sourceUrl: String = "",
        enabled: Boolean = true,
        fallbackName: String = "未命名脚本"
    ): UserScriptItem {
        val normalized = rawCode.replace("\r\n", "\n")
        var name = ""
        var namespace = ""
        var version = "1.0"
        var description = ""
        var runAt = UserScriptItem.RUN_AT_END
        var updateUrl = ""
        val matches = ArrayList<String>()
        val includes = ArrayList<String>()
        val excludes = ArrayList<String>()
        val grants = ArrayList<String>()

        var inMeta = false
        for (line in normalized.lineSequence()) {
            if (!inMeta) {
                if (metaStartRegex.matches(line)) {
                    inMeta = true
                }
                continue
            }
            if (metaEndRegex.matches(line)) {
                break
            }
            val match = metaLineRegex.matchEntire(line) ?: continue
            val key = match.groupValues[1].lowercase()
            val value = match.groupValues[2].trim()
            if (value.isEmpty()) continue
            when (key) {
                "name", "name:zh-cn", "name:zh" -> {
                    if (name.isEmpty() || key.startsWith("name:zh")) name = value
                }
                "namespace" -> namespace = value
                "version" -> version = value
                "description", "description:zh-cn", "description:zh" -> {
                    if (description.isEmpty() || key.startsWith("description:zh")) description = value
                }
                "match" -> matches.add(value)
                "include" -> includes.add(value)
                "exclude", "exclude-match" -> excludes.add(value)
                "grant" -> grants.add(value)
                "run-at" -> {
                    runAt = when (value.lowercase()) {
                        "document-start" -> UserScriptItem.RUN_AT_START
                        "document-idle" -> UserScriptItem.RUN_AT_IDLE
                        else -> UserScriptItem.RUN_AT_END
                    }
                }
                "downloadurl", "updateurl" -> {
                    if (updateUrl.isEmpty() && (value.startsWith("http://") || value.startsWith("https://"))) {
                        updateUrl = value
                    }
                }
            }
        }

        if (matches.isEmpty() && includes.isEmpty()) {
            matches.add("*://*/*")
        }

        return UserScriptItem(
            id = existingId,
            name = name.ifBlank { fallbackName },
            namespace = namespace,
            version = version,
            description = description,
            sourceUrl = sourceUrl.ifBlank { updateUrl },
            enabled = enabled,
            runAt = runAt,
            matches = matches.distinct(),
            includes = includes.distinct(),
            excludes = excludes.distinct(),
            grants = grants.distinct(),
            code = normalized,
            updatedAt = System.currentTimeMillis()
        )
    }

    fun getMatchingScripts(
        scripts: List<UserScriptItem>,
        url: String?,
        runAtStage: String
    ): List<UserScriptItem> {
        if (url.isNullOrBlank() || scripts.isEmpty()) return emptyList()
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return emptyList()
        }
        return scripts.filter { script ->
            script.enabled &&
                script.code.isNotBlank() &&
                matchesStage(script.runAt, runAtStage) &&
                matchesUrl(script, url)
        }
    }

    fun matchesUrl(script: UserScriptItem, url: String): Boolean {
        if (script.excludes.any { matchIncludeOrExclude(it, url) || matchChromePattern(it, url) }) {
            return false
        }
        if (script.matches.isEmpty() && script.includes.isEmpty()) {
            return true
        }
        if (script.matches.any { matchChromePattern(it, url) }) {
            return true
        }
        if (script.includes.any { matchIncludeOrExclude(it, url) }) {
            return true
        }
        return false
    }

    fun buildWrappedInjectionJs(script: UserScriptItem): String {
        val scriptIdJson = JSONObject.quote(script.id)
        val storagePrefixJson = JSONObject.quote("__murexide_gm_${script.id}__")
        val infoObj = JSONObject().apply {
            put("scriptHandler", "Murexide UserScript")
            put("version", "1.0")
            put(
                "script",
                JSONObject().apply {
                    put("name", script.name)
                    put("namespace", script.namespace)
                    put("version", script.version)
                    put("description", script.description)
                    put("run-at", script.runAt)
                }
            )
        }

        val infoJson = infoObj.toString()

        return """
            (function(){
              try {
                var __sid = $scriptIdJson;
                var __pageKey = __sid + '@' + location.href;
                window.__murexideRanScripts = window.__murexideRanScripts || {};
                if (window.__murexideRanScripts[__pageKey]) return;
                window.__murexideRanScripts[__pageKey] = true;

                var __prefix = $storagePrefixJson;
                var unsafeWindow = window;
                var GM_info = $infoJson;
                function GM_addStyle(css) {
                  try {
                    var style = document.createElement('style');
                    style.type = 'text/css';
                    style.textContent = String(css || '');
                    (document.head || document.documentElement).appendChild(style);
                    return style;
                  } catch (e) { return null; }
                }
                function GM_getValue(key, defaultValue) {
                  try {
                    var raw = window.localStorage.getItem(__prefix + key);
                    if (raw === null || raw === undefined) return defaultValue;
                    return JSON.parse(raw);
                  } catch (e) { return defaultValue; }
                }
                function GM_setValue(key, value) {
                  try {
                    window.localStorage.setItem(__prefix + key, JSON.stringify(value));
                  } catch (e) {}
                }
                function GM_deleteValue(key) {
                  try {
                    window.localStorage.removeItem(__prefix + key);
                  } catch (e) {}
                }
                function GM_listValues() {
                  var keys = [];
                  try {
                    for (var i = 0; i < window.localStorage.length; i++) {
                      var k = window.localStorage.key(i);
                      if (k && k.indexOf(__prefix) === 0) {
                        keys.push(k.substring(__prefix.length));
                      }
                    }
                  } catch (e) {}
                  return keys;
                }
                function GM_openInTab(url) {
                  try { return window.open(url, '_blank'); } catch (e) { return null; }
                }
                function GM_log() {
                  try { console.log.apply(console, arguments); } catch (e) {}
                }
                function GM_registerMenuCommand() { return 0; }
                function GM_unregisterMenuCommand() {}
                var GM = {
                  info: GM_info,
                  addStyle: function(css) { return Promise.resolve(GM_addStyle(css)); },
                  getValue: function(k, d) { return Promise.resolve(GM_getValue(k, d)); },
                  setValue: function(k, v) { GM_setValue(k, v); return Promise.resolve(); },
                  deleteValue: function(k) { GM_deleteValue(k); return Promise.resolve(); },
                  listValues: function() { return Promise.resolve(GM_listValues()); },
                  openInTab: function(u) { return GM_openInTab(u); }
                };

                (function(unsafeWindow, GM_info, GM_addStyle, GM_getValue, GM_setValue, GM_deleteValue, GM_listValues, GM_openInTab, GM_log, GM_registerMenuCommand, GM_unregisterMenuCommand, GM) {
            ${script.code}
                })(unsafeWindow, GM_info, GM_addStyle, GM_getValue, GM_setValue, GM_deleteValue, GM_listValues, GM_openInTab, GM_log, GM_registerMenuCommand, GM_unregisterMenuCommand, GM);
              } catch (err) {
                try { console.error('[Murexide UserScript]', err); } catch (e) {}
              }
            })();
        """.trimIndent()
    }

    private fun matchesStage(scriptRunAt: String, stage: String): Boolean {
        return when (stage) {
            UserScriptItem.RUN_AT_START -> scriptRunAt == UserScriptItem.RUN_AT_START
            UserScriptItem.RUN_AT_END -> scriptRunAt != UserScriptItem.RUN_AT_START
            else -> scriptRunAt == stage
        }
    }

    private fun matchChromePattern(patternRaw: String, url: String): Boolean {
        val pattern = patternRaw.trim()
        if (pattern == "<all_urls>" || pattern == "*" || pattern == "*://*/*" || pattern == "http*://*/*") {
            return true
        }
        val schemeIdx = pattern.indexOf("://")
        if (schemeIdx < 0) return false
        val schemePattern = pattern.substring(0, schemeIdx).lowercase()
        val rest = pattern.substring(schemeIdx + 3)
        val pathIdx = rest.indexOf('/')
        val hostPattern = (if (pathIdx >= 0) rest.substring(0, pathIdx) else rest).lowercase()
        val pathPattern = if (pathIdx >= 0) rest.substring(pathIdx) else "/*"

        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val urlScheme = uri.scheme?.lowercase() ?: return false
        val urlHost = uri.host?.lowercase() ?: return false
        val urlPathAndQuery = buildString {
            append(uri.encodedPath?.ifEmpty { "/" } ?: "/")
            uri.encodedQuery?.let { append('?').append(it) }
        }

        val schemeMatch = when (schemePattern) {
            "*", "http*" -> urlScheme == "http" || urlScheme == "https"
            else -> urlScheme == schemePattern
        }
        if (!schemeMatch) return false

        val hostMatch = when {
            hostPattern == "*" -> true
            hostPattern.startsWith("*.") -> {
                val base = hostPattern.substring(2)
                urlHost == base || urlHost.endsWith(".$base")
            }
            hostPattern.contains('*') -> globMatches(hostPattern, urlHost)
            else -> urlHost == hostPattern
        }
        if (!hostMatch) return false

        return globMatches(pathPattern, urlPathAndQuery)
    }

    private fun matchIncludeOrExclude(patternRaw: String, url: String): Boolean {
        val pattern = patternRaw.trim()
        if (pattern.isEmpty()) return false
        if (pattern == "*" || pattern == "<all_urls>") return true
        if (pattern.startsWith("/") && pattern.length > 2) {
            val lastSlash = pattern.lastIndexOf('/')
            if (lastSlash > 0) {
                val body = pattern.substring(1, lastSlash)
                val flags = pattern.substring(lastSlash + 1)
                val options = if ('i' in flags) setOf(RegexOption.IGNORE_CASE) else emptySet()
                return runCatching { Regex(body, options).containsMatchIn(url) }.getOrDefault(false)
            }
        }
        return globMatches(pattern, url)
    }

    private fun globMatches(pattern: String, text: String): Boolean {
        if (pattern == "*" || pattern == "/*") return true
        val regexStr = buildString {
            append('^')
            for (ch in pattern) {
                when (ch) {
                    '*' -> append(".*")
                    '.', '+', '?', '^', '$', '(', ')', '[', ']', '{', '}', '|', '\\' -> append('\\').append(ch)
                    else -> append(ch)
                }
            }
            append('$')
        }
        return runCatching { Regex(regexStr, RegexOption.IGNORE_CASE).matches(text) }.getOrDefault(false)
    }
}
