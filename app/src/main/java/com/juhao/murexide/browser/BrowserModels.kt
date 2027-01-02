package com.juhao.murexide.browser

import androidx.compose.runtime.Immutable

@Immutable
data class BrowserSettings(
    val useBuiltInBrowser: Boolean = true,
    val javaScriptEnabled: Boolean = true,
    val adBlockEnabled: Boolean = true,
    val userScriptsEnabled: Boolean = true,
    val userAgentMode: String = UA_MODE_DEFAULT,
    val customUserAgent: String = "",
    val textZoom: Int = 100,
    val blockThirdPartyCookies: Boolean = false,
    val doNotTrack: Boolean = false,
    val blockImages: Boolean = false,
    val blockPopups: Boolean = true,
    val forceDarkMode: Boolean = false
) {
    companion object {
        const val UA_MODE_DEFAULT = "default"
        const val UA_MODE_DESKTOP = "desktop"
        const val UA_MODE_MOBILE_CHROME = "mobile_chrome"
        const val UA_MODE_CUSTOM = "custom"

        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
        const val MOBILE_CHROME_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"

        fun resolveUserAgent(
            settings: BrowserSettings,
            defaultWebViewUa: String,
            sessionDesktopOverride: Boolean? = null
        ): String {
            if (sessionDesktopOverride == true) return DESKTOP_USER_AGENT
            if (sessionDesktopOverride == false && settings.userAgentMode == UA_MODE_DESKTOP) {
                return "$defaultWebViewUa Murexide"
            }
            return when (settings.userAgentMode) {
                UA_MODE_DESKTOP -> DESKTOP_USER_AGENT
                UA_MODE_MOBILE_CHROME -> MOBILE_CHROME_USER_AGENT
                UA_MODE_CUSTOM -> settings.customUserAgent.trim().ifBlank { "$defaultWebViewUa Murexide" }
                else -> "$defaultWebViewUa Murexide"
            }
        }
    }
}

@Immutable
data class AdBlockSubscription(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true,
    val ruleCount: Int = 0,
    val lastUpdatedAt: Long = 0L
)

@Immutable
data class AdBlockPreset(
    val id: String,
    val name: String,
    val description: String,
    val url: String
)

val DefaultAdBlockPresets: List<AdBlockPreset> = listOf(
    AdBlockPreset(
        id = "adguard_base",
        name = "AdGuard 基础规则",
        description = "拦截常见横幅、弹窗与追踪脚本",
        url = "https://filters.adtidy.org/extension/ublock/filters/2.txt"
    ),
    AdBlockPreset(
        id = "adguard_mobile",
        name = "AdGuard 移动广告",
        description = "针对手机网页与 H5 推广优化",
        url = "https://filters.adtidy.org/extension/ublock/filters/11.txt"
    ),
    AdBlockPreset(
        id = "adguard_chinese",
        name = "AdGuard 中文规则",
        description = "针对中文站点广告与元素隐藏",
        url = "https://filters.adtidy.org/extension/ublock/filters/224.txt"
    ),
    AdBlockPreset(
        id = "easylist_china",
        name = "EasyList China",
        description = "社区维护的中文网站去广告规则",
        url = "https://easylist-downloads.adblockplus.org/easylistchina.txt"
    ),
    AdBlockPreset(
        id = "anti_ad",
        name = "Anti-AD 规则",
        description = "高命中率中文网络广告拦截清单",
        url = "https://anti-ad.net/easylist.txt"
    )
)

@Immutable
data class AdBlockStats(
    val networkRuleCount: Int = 0,
    val cosmeticRuleCount: Int = 0,
    val exceptionRuleCount: Int = 0
) {
    val totalRuleCount: Int get() = networkRuleCount + cosmeticRuleCount + exceptionRuleCount
}

@Immutable
data class UserScriptItem(
    val id: String,
    val name: String,
    val namespace: String = "",
    val version: String = "1.0",
    val description: String = "",
    val sourceUrl: String = "",
    val enabled: Boolean = true,
    val runAt: String = RUN_AT_END,
    val matches: List<String> = emptyList(),
    val includes: List<String> = emptyList(),
    val excludes: List<String> = emptyList(),
    val grants: List<String> = emptyList(),
    val code: String = "",
    val updatedAt: Long = 0L
) {
    companion object {
        const val RUN_AT_START = "document-start"
        const val RUN_AT_END = "document-end"
        const val RUN_AT_IDLE = "document-idle"

        const val SAMPLE_SCRIPT_TEMPLATE = """// ==UserScript==
// @name         自定义脚本示例
// @namespace    https://murexide.local/
// @version      1.0.0
// @description  在匹配网页上注入样式或增强体验
// @match        *://*/*
// @run-at       document-end
// @grant        GM_addStyle
// ==/UserScript==

(function() {
    'use strict';
    // 在此编写你的脚本逻辑
})();
"""
    }
}
