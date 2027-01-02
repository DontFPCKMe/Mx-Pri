package com.juhao.murexide.ui.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.juhao.murexide.browser.BrowserSettings
import com.juhao.murexide.browser.BrowserStorage
import com.juhao.murexide.browser.StoreUserScript
import com.juhao.murexide.browser.UserScriptStoreRepository
import com.juhao.murexide.browser.UserScriptStoreSort
import com.juhao.murexide.browser.UserScriptStoreSource
import com.juhao.murexide.ui.icons.AppIcons
import com.juhao.murexide.utils.BrowserLauncher
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 第 19 页：原生在线油猴脚本商店（ScriptCat API v2 / GreasyFork 镜像 / GreasyFork 官方）
 * 支持搜索、排序、分页加载、下载安装、另存为 .user.js、系统分享与打开原页面。
 */
@Composable
fun UserScriptStoreControl(
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current
    val storage = remember(context.applicationContext) {
        BrowserStorage.getInstance(context.applicationContext)
    }
    val scope = rememberCoroutineScope()

    val settings by storage.settings.collectAsStateWithLifecycle()
    val installedScripts by storage.userScripts.collectAsStateWithLifecycle()
    val installedUrlSet = remember(installedScripts) {
        installedScripts.mapNotNull { it.sourceUrl.trim().lowercase().takeIf(String::isNotBlank) }.toSet()
    }

    var selectedSource by remember { mutableStateOf(UserScriptStoreSource.SCRIPTCAT) }
    var selectedSort by remember { mutableStateOf(UserScriptStoreSort.POPULAR) }
    var queryInput by remember { mutableStateOf("") }
    var activeQuery by remember { mutableStateOf("") }
    var currentPage by remember { mutableIntStateOf(1) }
    var scripts by remember { mutableStateOf<List<StoreUserScript>>(emptyList()) }
    var hasMore by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    var selectedScript by remember { mutableStateOf<StoreUserScript?>(null) }
    var busyActionKey by remember { mutableStateOf<String?>(null) }
    var pendingSaveCode by remember { mutableStateOf<Pair<String, String>?>(null) }

    val saveFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/javascript")
    ) { uri: Uri? ->
        val pending = pendingSaveCode
        pendingSaveCode = null
        if (uri == null || pending == null) return@rememberLauncherForActivityResult
        val (fileName, code) = pending
        scope.launch {
            val res = writeScriptToUri(context, uri, code)
            if (res.isSuccess) {
                Toast.makeText(context, "已另存为 $fileName", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, res.exceptionOrNull()?.message ?: "保存失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun resolveSourceMode(source: UserScriptStoreSource): String = when (source) {
        UserScriptStoreSource.SCRIPTCAT -> BrowserSettings.SCRIPT_SOURCE_OFFICIAL
        UserScriptStoreSource.GREASYFORK_OFFICIAL -> BrowserSettings.SCRIPT_SOURCE_OFFICIAL
        UserScriptStoreSource.GREASYFORK_MIRROR -> {
            if (settings.remoteScriptSourceMode != BrowserSettings.SCRIPT_SOURCE_OFFICIAL) {
                settings.remoteScriptSourceMode
            } else {
                BrowserSettings.SCRIPT_SOURCE_MIRROR_GHFAST
            }
        }
    }

    fun triggerSearch() {
        keyboard?.hide()
        activeQuery = queryInput.trim()
        reloadNonce++
    }

    LaunchedEffect(selectedSource, selectedSort, activeQuery, reloadNonce) {
        isLoading = true
        isLoadingMore = false
        errorMessage = null
        currentPage = 1
        val res = UserScriptStoreRepository.fetchScripts(
            source = selectedSource,
            query = activeQuery,
            sort = selectedSort,
            page = 1,
            customMirrorPrefix = settings.customScriptMirrorPrefix
        )
        isLoading = false
        res.onSuccess { page ->
            scripts = page.items
            hasMore = page.hasMore
        }.onFailure { err ->
            scripts = emptyList()
            hasMore = false
            errorMessage = err.message ?: "加载脚本列表失败"
        }
    }

    fun loadNextPage() {
        if (isLoading || isLoadingMore || !hasMore) return
        val nextPage = currentPage + 1
        isLoadingMore = true
        scope.launch {
            val res = UserScriptStoreRepository.fetchScripts(
                source = selectedSource,
                query = activeQuery,
                sort = selectedSort,
                page = nextPage,
                customMirrorPrefix = settings.customScriptMirrorPrefix
            )
            isLoadingMore = false
            res.onSuccess { page ->
                val existingKeys = scripts.map { it.uniqueKey }.toHashSet()
                scripts = scripts + page.items.filterNot { it.uniqueKey in existingKeys }
                currentPage = nextPage
                hasMore = page.hasMore
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "加载更多失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun installScript(script: StoreUserScript) {
        if (busyActionKey != null) return
        busyActionKey = "install_${script.uniqueKey}"
        scope.launch {
            val res = storage.importUserScriptFromUrl(
                rawUrl = script.codeUrl,
                sourceModeOverride = resolveSourceMode(script.source),
                customMirrorOverride = settings.customScriptMirrorPrefix,
                fallbackName = script.name
            )
            busyActionKey = null
            res.onSuccess { saved ->
                Toast.makeText(context, "已安装：${saved.name} v${saved.version}", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "安装脚本失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun saveScriptAs(script: StoreUserScript) {
        if (busyActionKey != null) return
        busyActionKey = "save_${script.uniqueKey}"
        scope.launch {
            val res = storage.fetchRemoteScriptCode(
                rawUrl = script.codeUrl,
                sourceModeOverride = resolveSourceMode(script.source),
                customMirrorOverride = settings.customScriptMirrorPrefix
            )
            busyActionKey = null
            res.onSuccess { code ->
                val fileName = sanitizeUserScriptFileName(script.name)
                pendingSaveCode = fileName to code
                saveFileLauncher.launch(fileName)
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "获取脚本代码失败", Toast.LENGTH_LONG).show()
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(top = contentPadding.calculateTopPadding())
            .testTag("userscript_store_screen")
    ) {
        // 紧凑单行胶囊搜索栏
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .height(48.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 14.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = AppIcons.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (queryInput.isEmpty()) {
                        Text(
                            text = "搜索油猴脚本...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = queryInput,
                        onValueChange = { queryInput = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { triggerSearch() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("userscript_store_search_input")
                    )
                }
                if (queryInput.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            queryInput = ""
                            if (activeQuery.isNotEmpty()) {
                                activeQuery = ""
                                reloadNonce++
                            }
                        },
                        modifier = Modifier.testTag("userscript_store_clear_search")
                    ) {
                        Icon(
                            imageVector = AppIcons.Close,
                            contentDescription = "清除搜索",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(
                    onClick = { triggerSearch() },
                    modifier = Modifier.testTag("userscript_store_search_button")
                ) {
                    Icon(
                        imageVector = AppIcons.ArrowForward,
                        contentDescription = "开始搜索",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // 数据源切换
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(UserScriptStoreSource.entries, key = { it.name }) { source ->
                FilterChip(
                    selected = selectedSource == source,
                    onClick = { if (selectedSource != source) selectedSource = source },
                    label = { Text(source.label, maxLines = 1) },
                    modifier = Modifier.testTag("userscript_store_source_${source.name.lowercase()}")
                )
            }
        }

        // 排序方式
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(UserScriptStoreSort.entries, key = { it.name }) { sort ->
                FilterChip(
                    selected = selectedSort == sort,
                    onClick = { if (selectedSort != sort) selectedSort = sort },
                    label = { Text(sort.label) },
                    modifier = Modifier.testTag("userscript_store_sort_${sort.name.lowercase()}")
                )
            }
        }

        // 主体列表
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            when {
                isLoading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = "正在从 ${selectedSource.label} 加载脚本...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                errorMessage != null -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { reloadNonce++ },
                                modifier = Modifier.testTag("userscript_store_retry_button")
                            ) {
                                Text("重试")
                            }
                            if (selectedSource != UserScriptStoreSource.SCRIPTCAT) {
                                OutlinedButton(
                                    onClick = { selectedSource = UserScriptStoreSource.SCRIPTCAT },
                                    modifier = Modifier.testTag("userscript_store_switch_scriptcat")
                                ) {
                                    Text("切换脚本猫")
                                }
                            } else {
                                OutlinedButton(
                                    onClick = { selectedSource = UserScriptStoreSource.GREASYFORK_MIRROR },
                                    modifier = Modifier.testTag("userscript_store_switch_mirror")
                                ) {
                                    Text("切换镜像源")
                                }
                            }
                        }
                    }
                }

                scripts.isEmpty() -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = AppIcons.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "没有找到匹配的脚本",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("userscript_store_results_list"),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 6.dp,
                            bottom = contentPadding.calculateBottomPadding() + 24.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(scripts, key = { it.uniqueKey }) { script ->
                            val isInstalled = script.codeUrl.trim().lowercase() in installedUrlSet
                            val isInstalling = busyActionKey == "install_${script.uniqueKey}"
                            StoreScriptCard(
                                script = script,
                                isInstalled = isInstalled,
                                isInstalling = isInstalling,
                                onClick = { selectedScript = script },
                                onInstall = { installScript(script) }
                            )
                        }

                        if (hasMore) {
                            item(key = "load_more") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    OutlinedButton(
                                        onClick = { loadNextPage() },
                                        enabled = !isLoadingMore,
                                        modifier = Modifier.testTag("userscript_store_load_more")
                                    ) {
                                        if (isLoadingMore) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text("加载中...")
                                        } else {
                                            Text("加载更多")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedScript?.let { script ->
        val isInstalled = script.codeUrl.trim().lowercase() in installedUrlSet
        val isInstalling = busyActionKey == "install_${script.uniqueKey}"
        val isSaving = busyActionKey == "save_${script.uniqueKey}"
        StoreScriptDetailDialog(
            script = script,
            isInstalled = isInstalled,
            isInstalling = isInstalling,
            isSaving = isSaving,
            onDismiss = { selectedScript = null },
            onInstall = { installScript(script) },
            onSaveAs = { saveScriptAs(script) },
            onShare = { shareStoreScript(context, script) },
            onOpenPage = { BrowserLauncher.open(context, script.homepageUrl) }
        )
    }
}

@Composable
private fun StoreScriptCard(
    script: StoreUserScript,
    isInstalled: Boolean,
    isInstalling: Boolean,
    onClick: () -> Unit,
    onInstall: () -> Unit
) {
    ElevatedCard(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("userscript_store_card_${script.remoteId}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = script.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "v${script.version}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = buildMetaLine(script),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FilledTonalButton(
                    onClick = onInstall,
                    enabled = !isInstalling,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("userscript_store_install_${script.remoteId}")
                ) {
                    if (isInstalling) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = if (isInstalled) AppIcons.Refresh else AppIcons.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (isInstalled) "更新" else "安装")
                    }
                }
            }

            if (script.description.isNotBlank()) {
                Text(
                    text = script.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun StoreScriptDetailDialog(
    script: StoreUserScript,
    isInstalled: Boolean,
    isInstalling: Boolean,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onInstall: () -> Unit,
    onSaveAs: () -> Unit,
    onShare: () -> Unit,
    onOpenPage: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = script.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${script.author} · v${script.version} · ${script.source.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = buildMetaLine(script),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = script.description.ifBlank { "作者暂未提供详细说明。" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onSaveAs,
                        enabled = !isSaving,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("userscript_detail_save_as")
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(AppIcons.SaveAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("另存为")
                        }
                    }
                    OutlinedButton(
                        onClick = onShare,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("userscript_detail_share")
                    ) {
                        Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("分享")
                    }
                }
                OutlinedButton(
                    onClick = onOpenPage,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("userscript_detail_open_page")
                ) {
                    Icon(AppIcons.Explore, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("在浏览器打开脚本原页面")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onInstall,
                enabled = !isInstalling,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("userscript_detail_install")
            ) {
                if (isInstalling) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("安装中...")
                } else {
                    Text(if (isInstalled) "重新下载更新" else "下载并安装")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        }
    )
}

private fun shareStoreScript(context: android.content.Context, script: StoreUserScript) {
    val text = buildString {
        appendLine("${script.name} (v${script.version}) - ${script.author}")
        if (script.description.isNotBlank()) appendLine(script.description)
        appendLine("脚本页面：${script.homepageUrl}")
        append("直链安装：${script.codeUrl}")
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, script.name)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "分享脚本"))
    }.onFailure {
        Toast.makeText(context, "未找到可用于分享的应用", Toast.LENGTH_SHORT).show()
    }
}

private fun buildMetaLine(script: StoreUserScript): String {
    val parts = buildList {
        if (script.author.isNotBlank()) add(script.author)
        if (script.dailyInstalls > 0) add("今日 ${formatCount(script.dailyInstalls)}")
        if (script.totalInstalls > 0) add("总计 ${formatCount(script.totalInstalls)}")
        if (script.ratingScore > 0.0) {
            add(String.format(Locale.getDefault(), "评分 %.1f", script.ratingScore))
        }
        if (script.updatedLabel.isNotBlank()) add(script.updatedLabel)
    }
    return parts.joinToString(" · ")
}

private fun formatCount(value: Long): String = when {
    value >= 100_000L -> String.format(Locale.getDefault(), "%.1f万", value / 10_000.0)
    value >= 10_000L -> String.format(Locale.getDefault(), "%.2f万", value / 10_000.0)
    value >= 1_000L -> String.format(Locale.getDefault(), "%.1fk", value / 1_000.0)
    else -> value.toString()
}
