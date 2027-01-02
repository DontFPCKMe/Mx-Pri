package com.juhao.murexide.music

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.juhao.murexide.ui.icons.AppIcons
import kotlinx.coroutines.launch

/**
 * 多平台音乐账号登录与 Cookie 同步弹窗（参考 QPlayer WebView Cookie 登录方式）：
 * - 支持在内置安全 WebView 中直接登录网易云音乐 / QQ音乐 / 酷我 / B站 账号，自动提取登录态 Cookie；
 * - 也支持手动粘贴 Cookie 导入，方便同步个人歌单与「我喜欢的音乐」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicLoginDialog(
    platform: MusicPlatform,
    onDismiss: () -> Unit,
    onLoggedIn: (MusicAccountSession) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var modeTab by remember { mutableIntStateOf(0) } // 0 = 网页登录, 1 = 手动导入 Cookie
    var manualCookie by remember { mutableStateOf("") }
    var syncing by remember { mutableStateOf(false) }

    fun verifyAndSave(rawCookie: String) {
        if (syncing) return
        val cleaned = rawCookie.trim()
        if (cleaned.isBlank()) {
            Toast.makeText(context, "未检测到登录信息，请先完成网页登录或输入 Cookie", Toast.LENGTH_SHORT).show()
            return
        }
        syncing = true
        scope.launch {
            val session = MusicSourceRepository.fetchAccountProfile(platform, cleaned)
            if (session != null && session.isLoggedIn) {
                MusicAccountStorage.getInstance(context).saveSession(session)
                syncing = false
                Toast.makeText(context, "已连接 ${platform.displayName}：${session.nickname}", Toast.LENGTH_SHORT).show()
                onLoggedIn(session)
            } else {
                syncing = false
                Toast.makeText(context, "未检测到有效登录状态，请确认已完成登录后再点同步", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "登录 ${platform.displayName}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "登录后自动同步歌单与喜欢音乐，也可免登录直接畅听",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(AppIcons.Close, contentDescription = "关闭")
                        }
                    },
                    actions = {
                        if (modeTab == 0) {
                            Button(
                                onClick = {
                                    val cookie = runCatching {
                                        CookieManager.getInstance().flush()
                                        CookieManager.getInstance().getCookie(platform.cookieDomain).orEmpty()
                                    }.getOrDefault("")
                                    verifyAndSave(cookie)
                                },
                                enabled = !syncing,
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .testTag("music_login_sync_cookie_btn")
                            ) {
                                if (syncing) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Text("同步登录态")
                                }
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    listOf("网页登录", "导入 Cookie").forEachIndexed { idx, label ->
                        SegmentedButton(
                            selected = modeTab == idx,
                            onClick = { modeTab = idx },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = 2)
                        ) {
                            Text(label)
                        }
                    }
                }

                if (modeTab == 0) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        MusicLoginWebView(
                            url = platform.loginUrl,
                            platform = platform,
                            onAutoDetectedCookie = { cookie ->
                                if (!syncing) verifyAndSave(cookie)
                            }
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "可粘贴来自浏览器或 QPlayer 的 ${platform.displayName} Cookie（仅保存在本地安全存储，不上传第三方）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedTextField(
                            value = manualCookie,
                            onValueChange = { manualCookie = it },
                            label = { Text("Cookie 字符串") },
                            minLines = 4,
                            maxLines = 8,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            OutlinedButton(
                                onClick = onDismiss,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("取消")
                            }
                            Button(
                                onClick = { verifyAndSave(manualCookie) },
                                enabled = !syncing && manualCookie.isNotBlank(),
                                modifier = Modifier.weight(1f)
                            ) {
                                if (syncing) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text("保存并同步")
                            }
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MusicLoginWebView(
    url: String,
    platform: MusicPlatform,
    onAutoDetectedCookie: (String) -> Unit
) {
    var autoTriggered by remember(platform) { mutableStateOf(false) }

    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                cm.setAcceptThirdPartyCookies(this, true)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    allowFileAccess = false
                    allowContentAccess = false
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    userAgentString =
                        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val scheme = request?.url?.scheme?.lowercase().orEmpty()
                        return scheme != "http" && scheme != "https"
                    }

                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                        super.onPageFinished(view, finishedUrl)
                        if (autoTriggered) return
                        val cookie = runCatching {
                            CookieManager.getInstance().getCookie(platform.cookieDomain).orEmpty()
                        }.getOrDefault("")
                        val detected = when (platform) {
                            MusicPlatform.NETEASE -> cookie.contains("MUSIC_U=")
                            MusicPlatform.QQ -> cookie.contains("qm_keyst=") && cookie.contains("uin=")
                            MusicPlatform.BILIBILI -> cookie.contains("SESSDATA=")
                            MusicPlatform.KUWO -> cookie.contains("userid=")
                        }
                        if (detected) {
                            autoTriggered = true
                            onAutoDetectedCookie(cookie)
                        }
                    }
                }
                loadUrl(url)
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}
