package com.juhao.murexide.ui.components

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.juhao.murexide.network.NetworkClient
import com.juhao.murexide.ui.icons.AppIcons
import com.juhao.murexide.utils.BrowserLauncher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.Locale

private data class ReverseSearchEngine(
    val id: String,
    val name: String,
    val subtitle: String,
    val buildUrl: (encodedImageUrl: String) -> String
)

private val reverseSearchEngines = listOf(
    ReverseSearchEngine(
        id = "google_lens",
        name = "Google Lens",
        subtitle = "全网万物 / 人物 / 截图识别",
        buildUrl = { "https://lens.google.com/uploadbyurl?url=$it" }
    ),
    ReverseSearchEngine(
        id = "baidu",
        name = "百度识图",
        subtitle = "中文网页 / 相似图片搜索",
        buildUrl = { "https://graph.baidu.com/details?isfromtusoupc=1&tn=pc&carousel=0&image=$it" }
    ),
    ReverseSearchEngine(
        id = "yandex",
        name = "Yandex 识图",
        subtitle = "高精度原图与相似图查找",
        buildUrl = { "https://yandex.com/images/search?rpt=imageview&url=$it" }
    ),
    ReverseSearchEngine(
        id = "bing",
        name = "Bing 视觉搜索",
        subtitle = "多源网页视觉检索",
        buildUrl = { "https://www.bing.com/images/search?view=detailv2&iss=sbi&q=imgurl:$it" }
    ),
    ReverseSearchEngine(
        id = "saucenao",
        name = "SauceNAO",
        subtitle = "Pixiv / 推特 / 二次元插画溯源",
        buildUrl = { "https://saucenao.com/search.php?url=$it" }
    ),
    ReverseSearchEngine(
        id = "ascii2d",
        name = "ASCII2D",
        subtitle = "二次元特征与色合检索",
        buildUrl = { "https://ascii2d.net/search/url/$it" }
    )
)

private data class TraceMoeMatch(
    val title: String,
    val episode: String,
    val timestamp: String,
    val similarity: Int,
    val previewImage: String
)

/**
 * 聊天图片识图弹窗：
 * - 支持多引擎网页识图（Google Lens / 百度 / Yandex / Bing / SauceNAO / ASCII2D）
 * - 内置 Trace.moe 番剧直传识别（自动携带云湖图片 Referer 下载后直接上传识别，不受防盗链限制）
 * - 支持一键将原图直接分享到系统识图应用（如 Google Lens、百度 App、夸克等）
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReverseImageSearchSheet(
    imageUrl: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var traceLoading by remember { mutableStateOf(false) }
    var traceMatches by remember { mutableStateOf<List<TraceMoeMatch>>(emptyList()) }
    var traceError by remember { mutableStateOf<String?>(null) }
    var sharingToApp by remember { mutableStateOf(false) }

    val imageRequest = remember(imageUrl) {
        ImageRequest.Builder(context)
            .data(imageUrl)
            .crossfade(true)
            .apply {
                if (imageUrl.contains("jwznb.com")) {
                    addHeader("Referer", "https://myapp.jwznb.com")
                }
            }
            .build()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.testTag("reverse_image_search_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = "待识别图片",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "以图搜图 / 识图",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "选择识图引擎或直接以原图发送到本机识图应用",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 直传番剧识图（Trace.moe，带云湖 Referer 直传，精准可靠）
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilledTonalButton(
                    onClick = {
                        if (traceLoading) return@FilledTonalButton
                        traceLoading = true
                        traceError = null
                        scope.launch {
                            val result = queryTraceMoeByImageBytes(imageUrl)
                            traceLoading = false
                            result.onSuccess { matches ->
                                traceMatches = matches
                                if (matches.isEmpty()) {
                                    traceError = "未匹配到相关番剧画面"
                                }
                            }.onFailure { err ->
                                traceError = err.message ?: "识番失败，请稍后重试"
                            }
                        }
                    },
                    enabled = !traceLoading,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reverse_search_tracemoe_btn")
                ) {
                    if (traceLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(AppIcons.ImageSearch, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("Trace.moe 搜番")
                }

                FilledTonalButton(
                    onClick = {
                        if (sharingToApp) return@FilledTonalButton
                        sharingToApp = true
                        scope.launch {
                            shareImageBytesToExternalApp(context, imageUrl)
                            sharingToApp = false
                        }
                    },
                    enabled = !sharingToApp,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("reverse_search_share_app_btn")
                ) {
                    if (sharingToApp) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("本机识图应用")
                }
            }

            AnimatedVisibility(
                visible = traceMatches.isNotEmpty() || traceError != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        traceError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        traceMatches.take(3).forEach { match ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (match.previewImage.isNotBlank()) {
                                    AsyncImage(
                                        model = match.previewImage,
                                        contentDescription = match.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(width = 64.dp, height = 40.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = match.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "第 ${match.episode} 集 · ${match.timestamp} · 相似度 ${match.similarity}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Text(
                text = "在线识图引擎",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = 2,
                modifier = Modifier.fillMaxWidth()
            ) {
                reverseSearchEngines.forEach { engine ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                val encoded = URLEncoder.encode(imageUrl, "UTF-8")
                                val targetUrl = engine.buildUrl(encoded)
                                onDismiss()
                                BrowserLauncher.openRawInBrowser(context, targetUrl, preferBuiltIn = true)
                            }
                            .testTag("reverse_search_engine_${engine.id}")
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = engine.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = engine.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

private suspend fun fetchImageBytesWithReferer(imageUrl: String): Pair<ByteArray, String> = withContext(Dispatchers.IO) {
    val req = Request.Builder()
        .url(imageUrl)
        .apply {
            if (imageUrl.contains("jwznb.com")) {
                header("Referer", "https://myapp.jwznb.com")
            }
            header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36")
        }
        .build()
    NetworkClient.okHttpClient.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) error("下载图片失败 (HTTP ${resp.code})")
        val mime = resp.body.contentType()?.toString()?.substringBefore(';') ?: "image/jpeg"
        val bytes = resp.body.bytes()
        if (bytes.isEmpty()) error("图片内容为空")
        bytes to mime
    }
}

private suspend fun queryTraceMoeByImageBytes(imageUrl: String): Result<List<TraceMoeMatch>> = withContext(Dispatchers.IO) {
    runCatching {
        val (bytes, mime) = fetchImageBytesWithReferer(imageUrl)
        val req = Request.Builder()
            .url("https://api.trace.moe/search?anilistInfo")
            .post(bytes.toRequestBody(mime.toMediaType()))
            .build()
        NetworkClient.okHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Trace.moe 服务暂不可用 (${resp.code})")
            val root = JSONObject(resp.body.string())
            val arr = root.optJSONArray("result") ?: return@use emptyList()
            buildList {
                for (i in 0 until minOf(arr.length(), 4)) {
                    val item = arr.optJSONObject(i) ?: continue
                    val anilist = item.optJSONObject("anilist")
                    val titleObj = anilist?.optJSONObject("title")
                    val title = titleObj?.optString("native").orEmpty()
                        .ifBlank { titleObj?.optString("romaji").orEmpty() }
                        .ifBlank { item.optString("filename") }
                    val ep = item.opt("episode")?.toString()?.takeIf { it != "null" && it.isNotBlank() } ?: "?"
                    val fromSec = item.optDouble("from", 0.0).toInt().coerceAtLeast(0)
                    val ts = String.format(Locale.CHINA, "%02d:%02d", fromSec / 60, fromSec % 60)
                    val sim = (item.optDouble("similarity", 0.0) * 100.0).toInt().coerceIn(0, 100)
                    add(
                        TraceMoeMatch(
                            title = title,
                            episode = ep,
                            timestamp = ts,
                            similarity = sim,
                            previewImage = item.optString("image")
                        )
                    )
                }
            }
        }
    }
}

private suspend fun shareImageBytesToExternalApp(context: Context, imageUrl: String) {
    withContext(Dispatchers.IO) {
        runCatching {
            val (bytes, mime) = fetchImageBytesWithReferer(imageUrl)
            val ext = when {
                mime.contains("png") -> "png"
                mime.contains("webp") -> "webp"
                mime.contains("gif") -> "gif"
                else -> "jpg"
            }
            val file = File(context.cacheDir, "reverse_search_${System.currentTimeMillis()}.$ext")
            file.writeBytes(bytes)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            withContext(Dispatchers.Main) {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/*"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "选择识图应用"))
            }
        }.onFailure { err ->
            withContext(Dispatchers.Main) {
                Toast.makeText(context, err.message ?: "无法发送图片到外部应用", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
