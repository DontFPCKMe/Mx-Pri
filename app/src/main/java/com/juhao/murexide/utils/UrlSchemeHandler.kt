package com.juhao.murexide.utils

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.Toast
import androidx.core.net.toUri
import com.juhao.murexide.repository.OAuthRepository
import com.juhao.murexide.ui.community.ba.BaDetailActivity
import com.juhao.murexide.ui.community.detail.PostDetailActivity
import com.juhao.murexide.ui.conversationdetail.ConversationDetailActivity
import com.juhao.murexide.ui.oauth.OAuthAuthorizeActivity

/**
 * 统一处理 yunhu:// 协议内链与官方 OAuth2 授权链接。
 *
 * 支持：
 * - yunhu://post-detail?id=xxx             跳转文章详情
 * - yunhu://chat-add?id=xxx&type=          打开会话详情（user/group/bot/1/2/3）
 * - yunhu://group?id=xxx / user / bot      打开对应会话详情
 * - yunhu://alley-detail?id=xxx            跳转文章分区页面（兼容 board-detail / ba-detail）
 * - yunhu://jwznb.com/share?key=..&ts=..   打开云湖分享会话（兼容 yunhu://share?...）
 * - yunhu://oauth/app/open?request_id=xxx  跳转 OAuth2 授权确认页
 * - yunhu://ad?id=xxx                      观看广告（不支持）
 */
object UrlSchemeHandler {

    private const val TAG = "UrlSchemeHandler"

    fun normalizeUrl(raw: String): String {
        val trimmed = raw.trim()
            .removePrefix("<")
            .removeSuffix(">")
            .trim()
        return if (trimmed.contains("&amp;", ignoreCase = true)) {
            trimmed.replace("&amp;", "&", ignoreCase = true)
        } else {
            trimmed
        }
    }

    fun isYunhuScheme(url: String): Boolean {
        val normalized = normalizeUrl(url)
        if (normalized.isEmpty()) return false
        return normalized.startsWith("yunhu://", ignoreCase = true) ||
            OAuthRepository.extractRequestId(normalized) != null
    }

    fun handle(context: Context, rawUrl: String): Boolean {
        val url = normalizeUrl(rawUrl)
        if (url.isEmpty()) return false

        val oauthReqId = OAuthRepository.extractRequestId(url)
        if (oauthReqId != null && (url.startsWith("yunhu://", ignoreCase = true) ||
                url.startsWith("https://", ignoreCase = true) ||
                url.startsWith("http://", ignoreCase = true))
        ) {
            OAuthAuthorizeActivity.start(context, oauthReqId)
            return true
        }
        if (!url.startsWith("yunhu://", ignoreCase = true)) return false

        return try {
            val uri = url.toUri()
            val host = uri.host?.lowercase().orEmpty()
            when (host) {
                "oauth" -> {
                    val reqId = OAuthRepository.extractRequestId(url)
                    if (reqId != null) {
                        OAuthAuthorizeActivity.start(context, reqId)
                    } else {
                        toast(context, "无效的 OAuth 授权链接")
                    }
                    true
                }

                "post-detail", "post" -> {
                    val id = (uri.getQueryParameter("id")
                        ?: uri.getQueryParameter("postId")
                        ?: uri.getQueryParameter("post_id")
                        ?: uri.lastPathSegment)?.toIntOrNull()
                    if (id != null && id > 0) {
                        PostDetailActivity.start(context, id)
                    } else {
                        toast(context, "无效的文章链接")
                    }
                    true
                }

                "chat-add", "chat" -> {
                    val id = uri.getQueryParameter("id")
                        ?: uri.getQueryParameter("chatId")
                        ?: uri.getQueryParameter("chat_id")
                    val type = uri.getQueryParameter("type")
                        ?: uri.getQueryParameter("chatType")
                        ?: uri.getQueryParameter("chat_type")
                    if (!id.isNullOrBlank()) {
                        ConversationDetailActivity.start(
                            context = context,
                            chatId = id.trim(),
                            chatType = chatTypeOf(type)
                        )
                    } else {
                        toast(context, "无效的聊天链接")
                    }
                    true
                }

                "group", "user", "bot" -> {
                    val id = (uri.getQueryParameter("id")
                        ?: uri.getQueryParameter("chatId")
                        ?: uri.lastPathSegment)?.trim()
                    if (!id.isNullOrEmpty()) {
                        ConversationDetailActivity.start(
                            context = context,
                            chatId = id,
                            chatType = chatTypeOf(host)
                        )
                    } else {
                        toast(context, "无效的会话链接")
                    }
                    true
                }

                "alley-detail", "board-detail", "ba-detail", "alley", "board" -> {
                    val id = (uri.getQueryParameter("id")
                        ?: uri.getQueryParameter("boardId")
                        ?: uri.getQueryParameter("baId")
                        ?: uri.lastPathSegment)?.toIntOrNull()
                    if (id != null && id > 0) {
                        BaDetailActivity.start(context, id)
                    } else {
                        toast(context, "无效的分区链接")
                    }
                    true
                }

                "jwznb.com", "yhfx.jwznb.com", "share" -> {
                    val key = uri.getQueryParameter("key") ?: uri.getQueryParameter("share_key")
                    val ts = uri.getQueryParameter("ts") ?: uri.getQueryParameter("share_ts")
                    if (!key.isNullOrBlank() && !ts.isNullOrBlank()) {
                        val intent = Intent(context, ConversationDetailActivity::class.java).apply {
                            data = uri
                            putExtra("share_key", key.trim())
                            putExtra("share_ts", ts.trim())
                            if (context !is Activity) {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        }
                        context.startActivity(intent)
                    } else {
                        toast(context, "无效的分享链接")
                    }
                    true
                }

                "ad" -> {
                    toast(context, "不支持观看广告")
                    true
                }

                else -> {
                    // 未知的 yunhu 链接，尝试交给系统或提示
                    if (!tryStartView(context, uri.toString())) {
                        toast(context, "暂不支持打开该云湖链接")
                    }
                    true
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "处理 yunhu 链接失败: $url", e)
            true
        }
    }

    /** type: user/1 -> 1, group/2 -> 2, bot/3 -> 3 */
    fun chatTypeOf(type: String?): Int = when (type?.trim()?.lowercase()) {
        "user", "1" -> 1
        "group", "2" -> 2
        "bot", "3" -> 3
        else -> 1
    }

    private fun tryStartView(context: Context, url: String): Boolean = runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, url.toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    }.getOrDefault(false)

    private fun toast(context: Context, msg: String) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }
}
