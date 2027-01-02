package com.juhao.murexide.utils

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.juhao.murexide.browser.BrowserStorage
import com.juhao.murexide.repository.ExternalContentParserRepository
import com.juhao.murexide.ui.community.ba.BaDetailActivity
import com.juhao.murexide.ui.community.detail.PostDetailActivity
import com.juhao.murexide.ui.conversationdetail.ConversationDetailActivity
import com.juhao.murexide.ui.reader.ContentReaderActivity
import com.juhao.murexide.ui.webview.WebViewActivity

object BrowserLauncher {
    fun open(context: Context, url: String) {
        val trimmed = UrlSchemeHandler.normalizeUrl(url)
        if (trimmed.isBlank()) return
        if (openInApp(context, trimmed)) return
        openRawInBrowser(context, trimmed)
    }

    fun openRawInBrowser(context: Context, url: String, preferBuiltIn: Boolean? = null) {
        val trimmed = UrlSchemeHandler.normalizeUrl(url)
        if (trimmed.isBlank()) return
        val useBuiltIn = preferBuiltIn ?: runCatching {
            BrowserStorage.getInstance(context).currentSettings.useBuiltInBrowser
        }.getOrDefault(true)
        val lower = trimmed.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            if (useBuiltIn) WebViewActivity.start(context, trimmed) else openExternal(context, trimmed)
            return
        }
        if (lower.startsWith("www.")) {
            val withHttps = "https://$trimmed"
            if (useBuiltIn) WebViewActivity.start(context, withHttps) else openExternal(context, withHttps)
            return
        }
        openExternal(context, trimmed)
    }

    fun openInApp(context: Context, url: String): Boolean {
        val trimmed = UrlSchemeHandler.normalizeUrl(url)
        if (trimmed.isBlank()) return false
        if (UrlSchemeHandler.isYunhuScheme(trimmed)) {
            return UrlSchemeHandler.handle(context, trimmed)
        }
        val lower = trimmed.lowercase()
        val normalizedHttp = when {
            lower.startsWith("http://") || lower.startsWith("https://") -> trimmed
            lower.startsWith("www.") -> "https://$trimmed"
            else -> return false
        }
        val uri = runCatching { Uri.parse(normalizedHttp) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        val path = uri.path.orEmpty()

        // 云湖分享页外链：https://yhfx.jwznb.com/share?key=...&ts=...
        if ((host == "yhfx.jwznb.com" || host == "jwznb.com") && path.startsWith("/share")) {
            val key = uri.getQueryParameter("key") ?: uri.getQueryParameter("share_key")
            val ts = uri.getQueryParameter("ts") ?: uri.getQueryParameter("share_ts")
            if (key.isNullOrBlank() || ts.isNullOrBlank()) return false
            val intent = Intent(context, ConversationDetailActivity::class.java).apply {
                data = uri
                putExtra("share_key", key.trim())
                putExtra("share_ts", ts.trim())
                if (context !is Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
            return true
        }

        // 云湖官网社区外链：文章 /c/p/{id} 与分区 /c/b/{id}
        if (host == "www.yhchat.com" || host == "yhchat.com") {
            val postId = extractNumericSegment(path, listOf("/c/p/", "/post/"))
                ?: uri.getQueryParameter("postId")?.toIntOrNull()
            if (postId != null && postId > 0) {
                PostDetailActivity.start(context, postId)
                return true
            }
            val boardId = extractNumericSegment(path, listOf("/c/b/", "/c/ba/", "/c/alley/", "/ba/"))
                ?: uri.getQueryParameter("boardId")?.toIntOrNull()
            if (boardId != null && boardId > 0) {
                BaDetailActivity.start(context, boardId)
                return true
            }
        }

        // 多平台免登录原生速览（B站、酷安、抖音、快手、小红书、知乎、微博、今日头条、GitHub）
        if (ExternalContentParserRepository.isSupportedShareUrl(normalizedHttp)) {
            ContentReaderActivity.start(context, normalizedHttp)
            return true
        }

        return false
    }

    private fun extractNumericSegment(path: String, prefixes: List<String>): Int? {
        for (prefix in prefixes) {
            if (path.startsWith(prefix, ignoreCase = true)) {
                val id = path.substring(prefix.length)
                    .substringBefore('/')
                    .substringBefore('?')
                    .toIntOrNull()
                if (id != null && id > 0) return id
            }
        }
        return null
    }

    fun openExternal(context: Context, url: String) {
        val cleaned = UrlSchemeHandler.normalizeUrl(url)
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(cleaned)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "无法打开链接：没有可处理该链接的应用", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, "无法打开链接", Toast.LENGTH_SHORT).show()
        }
    }
}
