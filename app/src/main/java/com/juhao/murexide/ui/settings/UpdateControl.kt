package com.juhao.murexide.ui.settings

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.juhao.murexide.datastore.SettingsStorage
import com.juhao.murexide.ui.components.*
import com.juhao.murexide.ui.icons.AppIcons
import com.juhao.murexide.utils.BrowserLauncher
import com.juhao.murexide.utils.DEFAULT_GH_MIRROR_GHFAST
import com.juhao.murexide.utils.UPDATE_SOURCE_CUSTOM
import com.juhao.murexide.utils.UPDATE_SOURCE_MIRROR_GHFAST
import com.juhao.murexide.utils.UPDATE_SOURCE_MIRROR_GHPROXY
import com.juhao.murexide.utils.UPDATE_SOURCE_OFFICIAL
import com.juhao.murexide.utils.UpdateInfo
import com.juhao.murexide.utils.applyUpdateMirrorUrl
import com.juhao.murexide.utils.checkForUpdateWithDetails
import com.juhao.murexide.utils.defaultUpdateRepoSlug
import com.juhao.murexide.utils.getAppVersionInfo
import com.juhao.murexide.utils.resolveUpdateRepoSlug
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UpdateControl(
    highlightId: String? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val context = LocalContext.current
    val settingsStorage = remember { SettingsStorage(context) }
    val scope = rememberCoroutineScope()
    val autoUpdateCheck by settingsStorage.autoUpdateCheckFlow.collectAsStateWithLifecycle(initialValue = false)
    val updateSourceMode by settingsStorage.updateSourceModeFlow.collectAsStateWithLifecycle(initialValue = UPDATE_SOURCE_OFFICIAL)
    val customMirrorPrefix by settingsStorage.updateCustomMirrorFlow.collectAsStateWithLifecycle(initialValue = "")
    val repoOverride by settingsStorage.updateRepoOverrideFlow.collectAsStateWithLifecycle(initialValue = "")

    var loading by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateChannel by remember { mutableStateOf("stable") }
    var showCustomMirrorDialog by remember { mutableStateOf(false) }
    var showCustomRepoDialog by remember { mutableStateOf(false) }

    val activeRepoSlug = remember(repoOverride) { resolveUpdateRepoSlug(repoOverride) }

    fun check(
        channel: String = updateChannel,
        source: String = updateSourceMode,
        mirror: String = customMirrorPrefix,
        repoSlug: String = repoOverride
    ) {
        loading = true
        scope.launch {
            val info = checkForUpdateWithDetails(
                context = context,
                repoSlugOverride = repoSlug,
                includeBuilds = channel == "build",
                sourceMode = source,
                customMirrorPrefix = mirror
            )
            updateInfo = info
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        val savedChannel = settingsStorage.getUpdateChannel()
        val channel = if (savedChannel == "stable") "stable" else "build"
        if (savedChannel != channel) settingsStorage.setUpdateChannel(channel)
        updateChannel = channel
        val savedSource = settingsStorage.getUpdateSourceMode()
        val savedMirror = settingsStorage.getUpdateCustomMirror()
        val savedRepo = settingsStorage.getUpdateRepoOverride()
        check(channel = channel, source = savedSource, mirror = savedMirror, repoSlug = savedRepo)
    }

    val newestVersion = updateInfo?.version?.ifBlank { "未知" } ?: "检测中..."
    val versionInfo = remember { context.getAppVersionInfo() }
    val shouldUpdate = updateInfo?.shouldUpdate == true
    val hasError = !loading && !updateInfo?.errorMessage.isNullOrBlank()

    val (cardBgColor, cardTextColor) = when {
        shouldUpdate -> Pair(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        hasError -> Pair(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        else -> Pair(MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
    }

    val subtitle = buildString {
        if (hasError) {
            appendLine(updateInfo?.errorMessage ?: "检查更新失败")
            append("当前版本: ${versionInfo.versionName} · 仓库: $activeRepoSlug")
        } else {
            appendLine("最新版本: $newestVersion")
            append("当前版本: ${versionInfo.versionName}")
            if (shouldUpdate) {
                append("\n")
                val type = if (updateInfo?.isPreRelease == true) "构建版" else "正式版"
                val sizeStr = updateInfo?.apkSizeBytes?.takeIf { it > 0L }?.let { bytes ->
                    String.format(Locale.ROOT, " · %.1f MB", bytes / 1048576.0)
                }.orEmpty()
                append("新版本类型：$type$sizeStr")
            }
        }
    }

    val sourceOptions = remember {
        listOf(
            UPDATE_SOURCE_OFFICIAL to "GitHub 官方源",
            UPDATE_SOURCE_MIRROR_GHFAST to "国内镜像 (ghfast.top)",
            UPDATE_SOURCE_MIRROR_GHPROXY to "国内镜像 (gh-proxy.com)",
            UPDATE_SOURCE_CUSTOM to "自定义镜像源"
        )
    }

    fun launchDownload(useMirror: Boolean) {
        val info = updateInfo ?: return
        val baseUrl = info.apkDownloadUrl.ifBlank { info.releaseUrl }
        if (baseUrl.isBlank()) {
            Toast.makeText(context, "暂无可用下载地址", Toast.LENGTH_SHORT).show()
            return
        }
        val finalUrl = if (useMirror) {
            val effectiveMirrorMode = if (updateSourceMode == UPDATE_SOURCE_OFFICIAL) {
                UPDATE_SOURCE_MIRROR_GHFAST
            } else {
                updateSourceMode
            }
            applyUpdateMirrorUrl(baseUrl, effectiveMirrorMode, customMirrorPrefix)
        } else {
            baseUrl
        }
        BrowserLauncher.open(context, finalUrl)
    }

    val allIds = listOf(
        "update_status",
        "update_actions_card",
        "header_update_actions",
        "update_channel",
        "update_source_mode",
        "update_repo",
        "update_auto_check",
        "update_qq"
    )
    val listState = rememberLazyListState()
    LaunchedEffect(highlightId, allIds) {
        if (!highlightId.isNullOrBlank()) {
            val index = allIds.indexOf(highlightId)
            if (index >= 0) listState.animateScrollToItem(index)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("update_settings_list"),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        )
    ) {
        item(key = "update_status") {
            SettingsGroupSurface(isTop = true, isBottom = true, id = "update_status", highlightId = highlightId) {
                Surface(
                    color = cardBgColor,
                    contentColor = cardTextColor,
                    onClick = {
                        if (shouldUpdate) {
                            launchDownload(useMirror = updateSourceMode != UPDATE_SOURCE_OFFICIAL)
                        } else if (!loading) {
                            check()
                        }
                    },
                    modifier = Modifier.testTag("update_status_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(modifier = Modifier.height(6.dp))
                        if (loading) {
                            AppLoadingIndicator(Modifier.size(64.dp))
                        } else {
                            Surface(
                                modifier = Modifier.size(64.dp),
                                shape = MaterialShapes.Pill.toShape(),
                                color = when {
                                    shouldUpdate -> MaterialTheme.colorScheme.primary
                                    hasError -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.tertiary
                                }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = when {
                                            shouldUpdate -> AppIcons.Download
                                            hasError -> AppIcons.Warning
                                            else -> AppIcons.Check
                                        },
                                        contentDescription = null,
                                        tint = when {
                                            shouldUpdate -> MaterialTheme.colorScheme.onPrimary
                                            hasError -> MaterialTheme.colorScheme.onError
                                            else -> MaterialTheme.colorScheme.onTertiary
                                        },
                                        modifier = Modifier.requiredSize(32.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = when {
                                loading -> "正在检测 mx-pri 更新..."
                                shouldUpdate -> "发现 MurexideX 新版本"
                                hasError -> "检测更新失败（点击重试）"
                                else -> "已是最新版本"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        if (!loading && !shouldUpdate) {
                            Icon(
                                AppIcons.Refresh,
                                contentDescription = "重新检测",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }

        item(key = "update_actions_card") {
            AnimatedVisibility(
                visible = shouldUpdate && !loading,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                SettingsGroupSurface(isTop = true, isBottom = true) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val notes = updateInfo?.releaseNotes.orEmpty()
                        if (notes.isNotBlank()) {
                            Text(
                                text = "更新日志",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = notes.take(600),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { launchDownload(useMirror = true) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("update_download_mirror_button")
                            ) {
                                Icon(AppIcons.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("镜像源下载")
                            }
                            FilledTonalButton(
                                onClick = { launchDownload(useMirror = false) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("update_download_official_button")
                            ) {
                                Icon(AppIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("官方源下载")
                            }
                        }

                        val releaseUrl = updateInfo?.releaseUrl.orEmpty()
                        if (releaseUrl.isNotBlank()) {
                            OutlinedButton(
                                onClick = { BrowserLauncher.open(context, releaseUrl) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("update_open_release_page_button")
                            ) {
                                Icon(AppIcons.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("打开 GitHub Release 页面")
                            }
                        }
                    }
                }
            }
        }

        item(key = "header_update_actions") { SettingsGroupHeader("更新设置") }
        item(key = "update_channel") {
            SettingsDropdownItem(
                icon = AppIcons.List,
                title = "更新频道",
                subtitle = if (updateChannel == "stable") "检查最新稳定/自动发布版" else "包含全部预发布与构建快照",
                options = listOf(
                    "stable" to "正式版",
                    "build" to "构建版"
                ),
                selectedValue = updateChannel,
                onOptionSelected = { selected ->
                    updateChannel = selected
                    scope.launch { settingsStorage.setUpdateChannel(selected) }
                    check(channel = selected)
                },
                isTop = true,
                isBottom = false,
                id = "update_channel",
                highlightId = highlightId
            )
        }
        item(key = "update_source_mode") {
            SettingsDropdownItem(
                icon = AppIcons.CloudDownload,
                title = "更新与下载源",
                subtitle = when (updateSourceMode) {
                    UPDATE_SOURCE_MIRROR_GHFAST -> "镜像加速：ghfast.top"
                    UPDATE_SOURCE_MIRROR_GHPROXY -> "镜像加速：gh-proxy.com"
                    UPDATE_SOURCE_CUSTOM -> customMirrorPrefix.ifBlank { "自定义镜像前缀" }
                    else -> "直连 GitHub 官方源"
                },
                options = sourceOptions,
                selectedValue = updateSourceMode,
                onOptionSelected = { selected ->
                    scope.launch { settingsStorage.setUpdateSourceMode(selected) }
                    if (selected == UPDATE_SOURCE_CUSTOM) {
                        showCustomMirrorDialog = true
                    } else {
                        check(source = selected)
                    }
                },
                isTop = false,
                isBottom = false,
                id = "update_source_mode",
                highlightId = highlightId
            )
        }
        if (updateSourceMode == UPDATE_SOURCE_CUSTOM) {
            item(key = "update_custom_mirror_edit") {
                SettingsItem(
                    icon = AppIcons.Edit,
                    title = "编辑自定义镜像前缀",
                    subtitle = customMirrorPrefix.ifBlank { "例如 $DEFAULT_GH_MIRROR_GHFAST" },
                    isTop = false,
                    isBottom = false,
                    onClick = { showCustomMirrorDialog = true }
                )
            }
        }
        item(key = "update_repo") {
            SettingsItem(
                icon = AppIcons.Code,
                title = "更新检查仓库",
                subtitle = activeRepoSlug,
                isTop = false,
                isBottom = false,
                id = "update_repo",
                highlightId = highlightId,
                onClick = { showCustomRepoDialog = true }
            )
        }
        item(key = "update_auto_check") {
            SettingsSwitchItem(
                icon = AppIcons.Update,
                title = "自动检查更新",
                subtitle = "启动应用时自动检查 mx-pri 新版本",
                checked = autoUpdateCheck,
                onCheckedChange = { enabled ->
                    scope.launch { settingsStorage.setAutoUpdateCheck(enabled) }
                },
                isTop = false,
                isBottom = false,
                id = "update_auto_check",
                highlightId = highlightId
            )
        }
        item(key = "update_qq") {
            SettingsItem(
                icon = AppIcons.Download,
                title = "前往交流群更新",
                subtitle = "如果你无法检测更新或难以访问 GitHub，可点此直接进群下载",
                isTop = false,
                isBottom = true,
                id = "update_qq",
                highlightId = highlightId,
                onClick = {
                    BrowserLauncher.open(context, "yunhu://chat-add?id=476660997&type=group")
                }
            )
        }
    }

    if (showCustomMirrorDialog) {
        var mirrorInput by remember(customMirrorPrefix) { mutableStateOf(customMirrorPrefix.ifBlank { DEFAULT_GH_MIRROR_GHFAST }) }
        AlertDialog(
            onDismissRequest = { showCustomMirrorDialog = false },
            title = { Text("自定义 GitHub 镜像源") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "请输入 https:// 开头的镜像加速前缀（例如 https://ghfast.top/）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = mirrorInput,
                        onValueChange = { mirrorInput = it },
                        label = { Text("镜像前缀 URL") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("update_custom_mirror_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleaned = mirrorInput.trim()
                        if (!cleaned.startsWith("https://")) {
                            Toast.makeText(context, "请输入有效的 https:// 镜像地址", Toast.LENGTH_SHORT).show()
                            return@Button
                        }
                        showCustomMirrorDialog = false
                        scope.launch {
                            settingsStorage.setUpdateCustomMirror(cleaned)
                            settingsStorage.setUpdateSourceMode(UPDATE_SOURCE_CUSTOM)
                        }
                        check(source = UPDATE_SOURCE_CUSTOM, mirror = cleaned)
                    },
                    modifier = Modifier.testTag("update_custom_mirror_save_button")
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomMirrorDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (showCustomRepoDialog) {
        var repoInput by remember(repoOverride) { mutableStateOf(activeRepoSlug) }
        AlertDialog(
            onDismissRequest = { showCustomRepoDialog = false },
            title = { Text("设置更新检查仓库") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "默认自动使用构建仓库（${defaultUpdateRepoSlug()}）。如需切换，请填写 owner/repo 格式。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = repoInput,
                        onValueChange = { repoInput = it },
                        label = { Text("GitHub 仓库 (owner/repo)") },
                        placeholder = { Text(defaultUpdateRepoSlug()) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("update_repo_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleaned = repoInput.trim()
                        val target = if (cleaned == defaultUpdateRepoSlug()) "" else cleaned
                        showCustomRepoDialog = false
                        scope.launch { settingsStorage.setUpdateRepoOverride(target) }
                        check(repoSlug = target)
                    },
                    modifier = Modifier.testTag("update_repo_save_button")
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomRepoDialog = false }) {
                    Text("取消")
                }
            }
        )
    }
}
