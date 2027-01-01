package com.juhao.murexide.utils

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
 * 统一处理 yunhu:// 协议链接与官方 OAuth2 授权链接。
 *
 * 支持：
 * - yunhu://post-detail?id=xxx     跳转文章详情
 * - yunhu://chat-add?id=xxx&type=  打开聊天（user/group/bot）
 * - yunhu://alley-detail?id=xxx    跳转文章分区页面
 * - yunhu://oauth/app/open?request_id=xxx / https://oauth2.jwzhd.com/oauth/app/open?request_id=xxx 跳转 OAuth2 授权确认页
 * - yunhu://ad?id=xxx              观看广告（不支持）
 *
 * 供 Markdown 链接、静态 HTML 消息、消息点击等各处复用。
 */
object UrlSchemeHandler {

    private const val TAG = "UrlSchemeHandler"

    fun isYunhuScheme(url: String): Boolean =
        url.startsWith("yunhu://") || OAuthRepository.extractRequestId(url) != null

    fun handle(context: Context, url: String): Boolean {
        val oauthReqId = OAuthRepository.extractRequestId(url)
        if (oauthReqId != null && (url.startsWith("yunhu://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true))) {
            OAuthAuthorizeActivity.start(context, oauthReqId)
            return true
        }
        if (!url.startsWith("yunhu://")) return false

        return try {
            val uri = url.toUri()
            when (uri.host) {
                "oauth" -> {
                    val reqId = OAuthRepository.extractRequestId(url)
                    if (reqId != null) {
                        OAuthAuthorizeActivity.start(context, reqId)
                    } else {
                        toast(context, "无效的 OAuth 授权链接")
                    }
                    true
                }

                "post-detail" -> {
                    val id = uri.getQueryParameter("id")?.toIntOrNull()
                    if (id != null && id > 0) {
                        PostDetailActivity.start(context, id)
                    } else {
                        toast(context, "无效的文章链接")
                    }
                    true
                }

                "chat-add" -> {
                    val id = uri.getQueryParameter("id")
                    val type = uri.getQueryParameter("type")
                    if (!id.isNullOrEmpty()) {
                        ConversationDetailActivity.start(
                            context = context,
                            chatId = id,
                            chatType = chatTypeOf(type)
                        )
                    } else {
                        toast(context, "无效的聊天链接")
                    }
                    true
                }

                "alley-detail" -> {
                    val id = uri.getQueryParameter("id")?.toIntOrNull()
                    if (id != null && id > 0) {
                        BaDetailActivity.start(context, id)
                    } else {
                        toast(context, "无效的分区链接")
                    }
                    true
                }

                "ad" -> {
                    toast(context, "不支持观看广告")
                    true
                }

                else -> {
                    // 未知的 yunhu 链接，尝试交给系统
                    tryStartView(context, uri.toString())
                    true
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "处理 yunhu 链接失败: $url", e)
            true
        }
    }

    /** type: user-1, group-2, bot-3 */
    private fun chatTypeOf(type: String?): Int = when (type) {
        "user" -> 1
        "group" -> 2
        "bot" -> 3
        else -> 1
    }

    private fun tryStartView(context: Context, url: String) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, url.toUri())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.let { }
    }

    private fun toast(context: Context, msg: String) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }
}
