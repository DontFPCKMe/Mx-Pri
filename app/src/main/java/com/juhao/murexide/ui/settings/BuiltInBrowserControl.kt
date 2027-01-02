package com.juhao.murexide.ui.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.juhao.murexide.browser.BrowserAdBlockEngine
import com.juhao.murexide.browser.BrowserSettings
import com.juhao.murexide.browser.BrowserStorage
import com.juhao.murexide.browser.DefaultAdBlockPresets
import com.juhao.murexide.browser.UserScriptItem
import com.juhao.murexide.ui.components.CustomItemCell
import com.juhao.murexide.ui.components.SettingsDropdownItem
import com.juhao.murexide.ui.components.SettingsGroupHeader
import com.juhao.murexide.ui.components.SettingsGroupSurface
import com.juhao.murexide.ui.components.SettingsItem
import com.juhao.murexide.ui.components.SettingsSwitchItem
import com.juhao.murexide.ui.components.StyledSwitch
import com.juhao.murexide.ui.icons.AppIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 第 14 页：内置浏览器设置主入口（分类导航 Hub）
 */
@Composable
fun BuiltInBrowserHubControl(
    highlightId: String? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onOpenSubPage: (Int) -> Unit = {}
) {
    val context = LocalContext.current
    val storage = remember(context.applicationContext) {
        BrowserStorage.getInstance(context.applicationContext)
    }
    val scope = rememberCoroutineScope()

    val settings by storage.settings.collectAsStateWithLifecycle()
    val subscriptions by storage.subscriptions.collectAsStateWithLifecycle()
    val userScripts by storage.userScripts.collectAsStateWithLifecycle()
    val adBlockStats by BrowserAdBlockEngine.stats.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        BrowserAdBlockEngine.ensureInitialized(context.applicationContext)
    }

    val sourceLabel = remember(settings.remoteScriptSourceMode) {
        scriptSourceShortLabel(settings.remoteScriptSourceMode)
    }
    val enabledSubCount = remember(subscriptions) { subscriptions.count { it.enabled } }
    val enabledScriptCount = remember(userScripts) { userScripts.count { it.enabled } }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("builtin_browser_hub_list"),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        )
    ) {
        item(key = "header_core") { SettingsGroupHeader("默认行为") }

        item(key = "browser_use_builtin") {
            SettingsSwitchItem(
                icon = AppIcons.Explore,
                title = "优先使用内置浏览器",
                subtitle = "点击网页外链时在应用内打开；关闭后直接调用系统浏览器",
                checked = settings.useBuiltInBrowser,
                onCheckedChange = { checked ->
                    scope.launch { storage.updateSettings { it.copy(useBuiltInBrowser = checked) } }
                },
                isTop = true,
                isBottom = true,
                id = "browser_use_builtin",
                highlightId = highlightId
            )
        }

        item(key = "header_categories") { SettingsGroupHeader("子设置分类") }

        item(key = "cat_general") {
            SettingsItem(
                icon = AppIcons.Tune,
                title = "常规与显示",
                subtitle = "JS、User-Agent、文字缩放 ${settings.textZoom}%、无图省流与深色网页",
                isTop = true,
                id = "browser_nav_general",
                trailingContent = {
                    Icon(
                        AppIcons.ChevronRight,
                        contentDescription = "进入常规与显示",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                onClick = { onOpenSubPage(15) }
            )
        }

        item(key = "cat_privacy") {
            SettingsItem(
                icon = AppIcons.Security,
                title = "隐私与安全",
                subtitle = "弹窗拦截、第三方 Cookie、请勿追踪与缓存清理",
                id = "browser_nav_privacy",
                trailingContent = {
                    Icon(
                        AppIcons.ChevronRight,
                        contentDescription = "进入隐私与安全",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                onClick = { onOpenSubPage(16) }
            )
        }

        item(key = "cat_adblock") {
            SettingsItem(
                icon = AppIcons.Shield,
                title = "广告拦截（AdGuard / Via）",
                subtitle = if (settings.adBlockEnabled) {
                    "已开启 · $enabledSubCount 个订阅 · ${adBlockStats.totalRuleCount} 条规则（≤10MB）"
                } else {
                    "已关闭 · 最高支持 10MB 规则文件"
                },
                id = "browser_nav_adblock",
                trailingContent = {
                    Icon(
                        AppIcons.ChevronRight,
                        contentDescription = "进入广告拦截设置",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                onClick = { onOpenSubPage(17) }
            )
        }

        item(key = "cat_userscripts") {
            SettingsItem(
                icon = AppIcons.Code,
                title = "油猴脚本（UserScript）",
                subtitle = if (settings.userScriptsEnabled) {
                    "已开启 · $enabledScriptCount/${userScripts.size} 个启用 · $sourceLabel"
                } else {
                    "已关闭 · $sourceLabel"
                },
                isBottom = true,
                id = "browser_nav_userscripts",
                trailingContent = {
                    Icon(
                        AppIcons.ChevronRight,
                        contentDescription = "进入油猴脚本设置",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                onClick = { onOpenSubPage(18) }
            )
        }

        item(key = "header_store") { SettingsGroupHeader("扩展生态") }

        item(key = "browser_store_entry_card") {
            UserScriptStoreEntryCard(
                onClick = { onOpenSubPage(19) },
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("browser_hub_store_card")
            )
        }
    }
}

/**
 * 第 15 页：内置浏览器 - 常规与显示
 */
@Composable
fun BrowserGeneralControl(
    highlightId: String? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val context = LocalContext.current
    val storage = remember(context.applicationContext) {
        BrowserStorage.getInstance(context.applicationContext)
    }
    val scope = rememberCoroutineScope()
    val settings by storage.settings.collectAsStateWithLifecycle()

    var showCustomUaDialog by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val sectionIds = remember {
        listOf(
            "browser_javascript",
            "browser_ua",
            "browser_text_zoom",
            "browser_block_images",
            "browser_force_dark"
        )
    }
    LaunchedEffect(highlightId) {
        if (highlightId != null && highlightId in sectionIds) {
            val idx = sectionIds.indexOf(highlightId)
            if (idx >= 0) listState.animateScrollToItem(idx)
        }
    }

    val uaOptions = remember {
        listOf(
            BrowserSettings.UA_MODE_DEFAULT to "默认 (MurexideX)",
            BrowserSettings.UA_MODE_MOBILE_CHROME to "Chrome 移动版",
            BrowserSettings.UA_MODE_DESKTOP to "桌面电脑版 (PC)",
            BrowserSettings.UA_MODE_CUSTOM to "自定义 User-Agent"
        )
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("browser_general_settings_list"),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        )
    ) {
        item(key = "header_general") { SettingsGroupHeader("常规与显示") }

        item(key = "browser_javascript") {
            SettingsSwitchItem(
                icon = AppIcons.Code,
                title = "启用 JavaScript",
                subtitle = "大多数现代网页与油猴脚本依赖 JavaScript 运行",
                checked = settings.javaScriptEnabled,
                onCheckedChange = { checked ->
                    scope.launch { storage.updateSettings { it.copy(javaScriptEnabled = checked) } }
                },
                isTop = true,
                id = "browser_javascript",
                highlightId = highlightId
            )
        }

        item(key = "browser_ua") {
            SettingsDropdownItem(
                icon = AppIcons.LaptopChromebook,
                title = "浏览器标识 (User-Agent)",
                subtitle = if (settings.userAgentMode == BrowserSettings.UA_MODE_CUSTOM && settings.customUserAgent.isNotBlank()) {
                    settings.customUserAgent
                } else {
                    "切换移动版或桌面端网页视图"
                },
                options = uaOptions,
                selectedValue = settings.userAgentMode,
                onOptionSelected = { mode ->
                    scope.launch {
                        storage.updateSettings { it.copy(userAgentMode = mode) }
                        if (mode == BrowserSettings.UA_MODE_CUSTOM) {
                            showCustomUaDialog = true
                        }
                    }
                },
                id = "browser_ua",
                highlightId = highlightId
            )
        }

        if (settings.userAgentMode == BrowserSettings.UA_MODE_CUSTOM) {
            item(key = "browser_custom_ua_edit") {
                SettingsItem(
                    icon = AppIcons.Edit,
                    title = "编辑自定义 User-Agent",
                    subtitle = settings.customUserAgent.ifBlank { "点击填写自定义 UA 字符串" },
                    onClick = { showCustomUaDialog = true }
                )
            }
        }

        item(key = "browser_text_zoom") {
            SettingsGroupSurface(
                id = "browser_text_zoom",
                highlightId = highlightId
            ) {
                CustomItemCell {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                AppIcons.TextFields,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(Modifier.width(16.dp))
                            Text(
                                text = "网页文字缩放",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${settings.textZoom}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Slider(
                            value = settings.textZoom.toFloat(),
                            onValueChange = { raw ->
                                val snapped = ((raw / 5f).roundToInt() * 5).coerceIn(75, 150)
                                scope.launch { storage.updateSettings { it.copy(textZoom = snapped) } }
                            },
                            valueRange = 75f..150f,
                            steps = 14,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("browser_text_zoom_slider")
                        )
                    }
                }
            }
        }

        item(key = "browser_block_images") {
            SettingsSwitchItem(
                icon = AppIcons.ImageNotSupported,
                title = "无图省流模式",
                subtitle = "不自动加载网页中的网络图片以节省流量",
                checked = settings.blockImages,
                onCheckedChange = { checked ->
                    scope.launch { storage.updateSettings { it.copy(blockImages = checked) } }
                },
                id = "browser_block_images",
                highlightId = highlightId
            )
        }

        item(key = "browser_force_dark") {
            SettingsSwitchItem(
                icon = AppIcons.DarkMode,
                title = "强制深色网页",
                subtitle = "通过样式反色让浅色网页适配暗色阅读环境",
                checked = settings.forceDarkMode,
                onCheckedChange = { checked ->
                    scope.launch { storage.updateSettings { it.copy(forceDarkMode = checked) } }
                },
                isBottom = true,
                id = "browser_force_dark",
                highlightId = highlightId
            )
        }
    }

    if (showCustomUaDialog) {
        CustomUserAgentDialog(
            currentUa = settings.customUserAgent,
            onDismiss = { showCustomUaDialog = false },
            onSave = { ua ->
                showCustomUaDialog = false
                scope.launch {
                    storage.updateSettings {
                        it.copy(
                            userAgentMode = BrowserSettings.UA_MODE_CUSTOM,
                            customUserAgent = ua
                        )
                    }
                    Toast.makeText(context, "已保存自定义 User-Agent", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}

/**
 * 第 16 页：内置浏览器 - 隐私与安全
 */
@Composable
fun BrowserPrivacyControl(
    highlightId: String? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val context = LocalContext.current
    val storage = remember(context.applicationContext) {
        BrowserStorage.getInstance(context.applicationContext)
    }
    val scope = rememberCoroutineScope()
    val settings by storage.settings.collectAsStateWithLifecycle()

    var showClearDataDialog by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()
    val sectionIds = remember {
        listOf(
            "browser_block_popups",
            "browser_block_3p_cookies",
            "browser_dnt",
            "browser_clear_data"
        )
    }
    LaunchedEffect(highlightId) {
        if (highlightId != null && highlightId in sectionIds) {
            val idx = sectionIds.indexOf(highlightId)
            if (idx >= 0) listState.animateScrollToItem(idx)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("browser_privacy_settings_list"),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        )
    ) {
        item(key = "header_privacy") { SettingsGroupHeader("隐私与安全") }

        item(key = "browser_block_popups") {
            SettingsSwitchItem(
                icon = AppIcons.Shield,
                title = "拦截网页弹窗",
                subtitle = "禁止网页自动弹出新窗口与广告跳转",
                checked = settings.blockPopups,
                onCheckedChange = { checked ->
                    scope.launch { storage.updateSettings { it.copy(blockPopups = checked) } }
                },
                isTop = true,
                id = "browser_block_popups",
                highlightId = highlightId
            )
        }

        item(key = "browser_block_3p_cookies") {
            SettingsSwitchItem(
                icon = AppIcons.Security,
                title = "阻止第三方 Cookie",
                subtitle = "减少跨站点追踪与广告画像",
                checked = settings.blockThirdPartyCookies,
                onCheckedChange = { checked ->
                    scope.launch { storage.updateSettings { it.copy(blockThirdPartyCookies = checked) } }
                },
                id = "browser_block_3p_cookies",
                highlightId = highlightId
            )
        }

        item(key = "browser_dnt") {
            SettingsSwitchItem(
                icon = AppIcons.VisibilityOff,
                title = "发送请勿追踪 (DNT)",
                subtitle = "在网页请求头中附加 DNT: 1 标识",
                checked = settings.doNotTrack,
                onCheckedChange = { checked ->
                    scope.launch { storage.updateSettings { it.copy(doNotTrack = checked) } }
                },
                id = "browser_dnt",
                highlightId = highlightId
            )
        }

        item(key = "browser_clear_data") {
            SettingsItem(
                icon = AppIcons.Delete,
                title = "清除缓存与 Cookie",
                subtitle = "清理内置浏览器缓存、Cookie 与本地存储数据",
                isDestructive = true,
                isBottom = true,
                id = "browser_clear_data",
                highlightId = highlightId,
                onClick = { showClearDataDialog = true }
            )
        }
    }

    if (showClearDataDialog) {
        ClearBrowserDataDialog(
            onDismiss = { showClearDataDialog = false },
            onConfirm = {
                showClearDataDialog = false
                scope.launch {
                    storage.clearBrowserCacheAndCookies()
                    Toast.makeText(context, "已清除内置浏览器缓存与 Cookie", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}

/**
 * 第 17 页：内置浏览器 - 广告拦截（AdGuard / Via，最高支持 10MB 规则文件）
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BrowserAdBlockControl(
    highlightId: String? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp)
) {
    val context = LocalContext.current
    val storage = remember(context.applicationContext) {
        BrowserStorage.getInstance(context.applicationContext)
    }
    val scope = rememberCoroutineScope()

    val settings by storage.settings.collectAsStateWithLifecycle()
    val subscriptions by storage.subscriptions.collectAsStateWithLifecycle()
    val customRules by storage.customRules.collectAsStateWithLifecycle()
    val adBlockStats by BrowserAdBlockEngine.stats.collectAsStateWithLifecycle()

    var showImportAdBlockDialog by remember { mutableStateOf(false) }
    var showCustomRulesDialog by remember { mutableStateOf(false) }
    var isImportingAdBlock by remember { mutableStateOf(false) }
    var isRefreshingAllSubs by remember { mutableStateOf(false) }
    var busySubId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        BrowserAdBlockEngine.ensureInitialized(context.applicationContext)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("browser_adblock_settings_list"),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        )
    ) {
        item(key = "header_adblock") { SettingsGroupHeader("广告拦截（AdGuard / Via）") }

        item(key = "browser_adblock_enable") {
            SettingsSwitchItem(
                icon = AppIcons.Shield,
                title = "启用广告拦截",
                subtitle = "拦截网络广告请求并隐藏页面广告元素",
                checked = settings.adBlockEnabled,
                onCheckedChange = { checked ->
                    scope.launch { storage.updateSettings { it.copy(adBlockEnabled = checked) } }
                },
                isTop = true,
                id = "browser_adblock_enable",
                highlightId = highlightId
            )
        }

        item(key = "browser_adblock_summary") {
            SettingsGroupSurface {
                CustomItemCell {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "已加载 ${adBlockStats.totalRuleCount} 条生效规则",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "网络 ${adBlockStats.networkRuleCount} · 元素隐藏 ${adBlockStats.cosmeticRuleCount} · 白名单 ${adBlockStats.exceptionRuleCount}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "单个规则文件最高支持 10MB（网络订阅与本地导入）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                                )
                            }
                            if (subscriptions.isNotEmpty()) {
                                FilledTonalButton(
                                    onClick = {
                                        if (isRefreshingAllSubs) return@FilledTonalButton
                                        isRefreshingAllSubs = true
                                        scope.launch {
                                            val (ok, fail) = storage.refreshAllSubscriptions()
                                            isRefreshingAllSubs = false
                                            val msg = if (fail == 0) {
                                                "已更新全部 $ok 条订阅"
                                            } else {
                                                "更新完成：成功 $ok，失败 $fail"
                                            }
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    enabled = !isRefreshingAllSubs,
                                    modifier = Modifier.testTag("adblock_refresh_all_button")
                                ) {
                                    if (isRefreshingAllSubs) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(AppIcons.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text("更新全部")
                                }
                            }
                        }

                        Text(
                            text = "一键导入常用网络规则：",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            DefaultAdBlockPresets.forEach { preset ->
                                val alreadyAdded = subscriptions.any {
                                    it.url.equals(preset.url, ignoreCase = true)
                                }
                                AssistChip(
                                    onClick = {
                                        if (isImportingAdBlock) return@AssistChip
                                        isImportingAdBlock = true
                                        scope.launch {
                                            val res = storage.addOrUpdateSubscriptionFromUrl(
                                                rawUrl = preset.url,
                                                preferredName = preset.name
                                            )
                                            isImportingAdBlock = false
                                            res.onSuccess { sub ->
                                                Toast.makeText(
                                                    context,
                                                    "已导入 ${sub.name}（${sub.ruleCount} 条规则）",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }.onFailure { err ->
                                                Toast.makeText(
                                                    context,
                                                    err.message ?: "导入规则失败",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        }
                                    },
                                    enabled = !isImportingAdBlock,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (alreadyAdded) AppIcons.Check else AppIcons.CloudDownload,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = { Text(preset.name) },
                                    modifier = Modifier.testTag("adblock_preset_${preset.id}")
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "browser_adblock_import") {
            SettingsItem(
                icon = AppIcons.Add,
                title = "从网络链接导入 AdGuard 规则",
                subtitle = "粘贴 AdGuard / EasyList / Hosts 链接（最高 10MB）",
                id = "browser_adblock_import",
                highlightId = highlightId,
                onClick = { showImportAdBlockDialog = true }
            )
        }

        item(key = "browser_adblock_custom") {
            val customCount = remember(customRules) {
                BrowserAdBlockEngine.countEffectiveRules(customRules)
            }
            SettingsItem(
                icon = AppIcons.Edit,
                title = "编辑自定义拦截规则",
                subtitle = if (customCount > 0) "已编写 $customCount 条自定义规则" else "手动编写或导入本地文件（≤10MB）",
                isBottom = subscriptions.isEmpty(),
                onClick = { showCustomRulesDialog = true }
            )
        }

        if (subscriptions.isNotEmpty()) {
            item(key = "header_subs") { SettingsGroupHeader("已订阅规则 (${subscriptions.size})") }
        }

        itemsIndexed(
            items = subscriptions,
            key = { _, sub -> "adblock_sub_${sub.id}" }
        ) { index, sub ->
            val isUpdating = busySubId == sub.id
            SettingsGroupSurface(
                isTop = index == 0,
                isBottom = index == subscriptions.lastIndex
            ) {
                CustomItemCell {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = sub.name,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${sub.ruleCount} 条规则 · 更新于 ${formatShortTime(sub.lastUpdatedAt)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = sub.url,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = {
                            if (isUpdating) return@IconButton
                            busySubId = sub.id
                            scope.launch {
                                val res = storage.refreshSubscription(sub.id)
                                busySubId = null
                                res.onSuccess { updated ->
                                    Toast.makeText(
                                        context,
                                        "已更新 ${updated.name}（${updated.ruleCount} 条规则）",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, err.message ?: "更新失败", Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                        enabled = !isUpdating,
                        modifier = Modifier.testTag("adblock_sub_refresh_${sub.id}")
                    ) {
                        if (isUpdating) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(AppIcons.Refresh, contentDescription = "更新订阅")
                        }
                    }
                    IconButton(
                        onClick = {
                            scope.launch {
                                storage.deleteSubscription(sub.id)
                                Toast.makeText(context, "已删除规则订阅", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.testTag("adblock_sub_delete_${sub.id}")
                    ) {
                        Icon(
                            AppIcons.Delete,
                            contentDescription = "删除订阅",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                    StyledSwitch(
                        checked = sub.enabled,
                        onCheckedChange = { enabled ->
                            scope.launch { storage.setSubscriptionEnabled(sub.id, enabled) }
                        }
                    )
                }
            }
        }
    }

    if (showImportAdBlockDialog) {
        ImportAdBlockUrlDialog(
            isBusy = isImportingAdBlock,
            onDismiss = { showImportAdBlockDialog = false },
            onConfirm = { url, name ->
                isImportingAdBlock = true
                scope.launch {
                    val res = storage.addOrUpdateSubscriptionFromUrl(url, name.ifBlank { null })
                    isImportingAdBlock = false
                    res.onSuccess { sub ->
                        showImportAdBlockDialog = false
                        Toast.makeText(
                            context,
                            "已导入 ${sub.name}（${sub.ruleCount} 条规则）",
                            Toast.LENGTH_SHORT
                        ).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "导入失败", Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
    }

    if (showCustomRulesDialog) {
        CustomAdBlockRulesDialog(
            initialRules = customRules,
            onDismiss = { showCustomRulesDialog = false },
            onSave = { updated ->
                showCustomRulesDialog = false
                scope.launch {
                    storage.saveCustomRules(updated)
                    Toast.makeText(context, "自定义拦截规则已保存", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}

/**
 * 第 18 页：内置浏览器 - 油猴脚本（UserScript）管理与远程源设置
 */
@Composable
fun BrowserUserScriptsControl(
    highlightId: String? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onOpenStore: () -> Unit = {}
) {
    val context = LocalContext.current
    val storage = remember(context.applicationContext) {
        BrowserStorage.getInstance(context.applicationContext)
    }
    val scope = rememberCoroutineScope()

    val settings by storage.settings.collectAsStateWithLifecycle()
    val userScripts by storage.userScripts.collectAsStateWithLifecycle()

    var showImportScriptDialog by remember { mutableStateOf(false) }
    var showCustomMirrorDialog by remember { mutableStateOf(false) }
    var editingScript by remember { mutableStateOf<UserScriptItem?>(null) }
    var showCreateScriptDialog by remember { mutableStateOf(false) }
    var isImportingScript by remember { mutableStateOf(false) }
    var busyScriptId by remember { mutableStateOf<String?>(null) }
    var pendingSaveScript by remember { mutableStateOf<UserScriptItem?>(null) }

    val saveScriptLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/javascript")
    ) { uri: Uri? ->
        val script = pendingSaveScript
        pendingSaveScript = null
        if (uri == null || script == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = writeScriptToUri(context, uri, script.code)
            if (saved.isSuccess) {
                Toast.makeText(context, "已另存为 ${script.name}.user.js", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, saved.exceptionOrNull()?.message ?: "保存失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val sourceOptions = remember {
        listOf(
            BrowserSettings.SCRIPT_SOURCE_OFFICIAL to "官方源直连",
            BrowserSettings.SCRIPT_SOURCE_MIRROR_GHFAST to "国内镜像 (ghfast.top)",
            BrowserSettings.SCRIPT_SOURCE_MIRROR_GHPROXY to "国内镜像 (gh-proxy.com)",
            BrowserSettings.SCRIPT_SOURCE_CUSTOM to "自定义镜像源"
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("browser_userscripts_settings_list"),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        )
    ) {
        item(key = "header_scripts_store") { SettingsGroupHeader("在线发现") }

        item(key = "browser_userscript_store_card") {
            UserScriptStoreEntryCard(
                onClick = onOpenStore,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("userscript_open_store_card")
            )
        }

        item(key = "header_userscripts") { SettingsGroupHeader("运行与拉取源") }

        item(key = "browser_userscript_enable") {
            SettingsSwitchItem(
                icon = AppIcons.Code,
                title = "启用油猴脚本",
                subtitle = "在匹配的网页自动注入并执行 .user.js 脚本",
                checked = settings.userScriptsEnabled,
                onCheckedChange = { checked ->
                    scope.launch { storage.updateSettings { it.copy(userScriptsEnabled = checked) } }
                },
                isTop = true,
                id = "browser_userscript_enable",
                highlightId = highlightId
            )
        }

        item(key = "browser_userscript_source") {
            SettingsDropdownItem(
                icon = AppIcons.CloudDownload,
                title = "远程脚本拉取源",
                subtitle = when (settings.remoteScriptSourceMode) {
                    BrowserSettings.SCRIPT_SOURCE_OFFICIAL -> "直接请求官方脚本源，失败不走镜像"
                    BrowserSettings.SCRIPT_SOURCE_CUSTOM -> settings.customScriptMirrorPrefix.ifBlank { "未填写自定义镜像地址" }
                    else -> "优先使用镜像加速拉取，失败自动回退官方源"
                },
                options = sourceOptions,
                selectedValue = settings.remoteScriptSourceMode,
                onOptionSelected = { mode ->
                    scope.launch {
                        storage.updateSettings { it.copy(remoteScriptSourceMode = mode) }
                        if (mode == BrowserSettings.SCRIPT_SOURCE_CUSTOM) {
                            showCustomMirrorDialog = true
                        }
                    }
                },
                isBottom = settings.remoteScriptSourceMode != BrowserSettings.SCRIPT_SOURCE_CUSTOM,
                id = "browser_userscript_source",
                highlightId = highlightId
            )
        }

        if (settings.remoteScriptSourceMode == BrowserSettings.SCRIPT_SOURCE_CUSTOM) {
            item(key = "browser_userscript_custom_mirror") {
                SettingsItem(
                    icon = AppIcons.Edit,
                    title = "编辑自定义脚本镜像前缀",
                    subtitle = settings.customScriptMirrorPrefix.ifBlank { "点击填写 https:// 开头的镜像前缀" },
                    isBottom = true,
                    id = "browser_edit_custom_script_mirror",
                    onClick = { showCustomMirrorDialog = true }
                )
            }
        }

        item(key = "header_import") { SettingsGroupHeader("导入与编写") }

        item(key = "browser_userscript_import") {
            SettingsItem(
                icon = AppIcons.CloudDownload,
                title = "从网络链接导入 .user.js",
                subtitle = "支持 GreasyFork、脚本猫、GitHub Raw 直链",
                isTop = true,
                id = "browser_userscript_import",
                highlightId = highlightId,
                onClick = { showImportScriptDialog = true }
            )
        }

        item(key = "browser_userscript_new") {
            SettingsItem(
                icon = AppIcons.Add,
                title = "新建 / 从本地导入油猴脚本",
                subtitle = "编写脚本代码或从设备选择 .user.js 文件",
                isBottom = true,
                onClick = { showCreateScriptDialog = true }
            )
        }

        item(key = "header_installed") { SettingsGroupHeader("已安装脚本 (${userScripts.size})") }

        if (userScripts.isEmpty()) {
            item(key = "userscripts_empty") {
                SettingsGroupSurface(isTop = true, isBottom = true) {
                    CustomItemCell {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "还没有安装任何油猴脚本",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "前往上方「在线油猴脚本商店」逛逛，或通过链接/本地文件导入",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                            )
                        }
                    }
                }
            }
        } else {
            itemsIndexed(
                items = userScripts,
                key = { _, script -> "userscript_${script.id}" }
            ) { index, script ->
                val isUpdating = busyScriptId == script.id
                var menuExpanded by remember(script.id) { mutableStateOf(false) }
                val matchSummary = remember(script.matches, script.includes) {
                    val combined = (script.matches + script.includes).take(2)
                    if (combined.isEmpty()) "*://*/*" else combined.joinToString(", ")
                }
                SettingsGroupSurface(
                    isTop = index == 0,
                    isBottom = index == userScripts.lastIndex,
                    onClick = { editingScript = script }
                ) {
                    CustomItemCell {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${script.name}  v${script.version}",
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (script.description.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = script.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "${script.runAt} · $matchSummary",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isUpdating) {
                            CircularProgressIndicator(
                                modifier = Modifier
                                    .padding(horizontal = 12.dp)
                                    .size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.testTag("userscript_more_${script.id}")
                            ) {
                                Icon(AppIcons.MoreVert, contentDescription = "脚本操作")
                                DropdownMenu(
                                    expanded = menuExpanded,
                                    onDismissRequest = { menuExpanded = false }
                                ) {
                                    if (script.sourceUrl.isNotBlank()) {
                                        DropdownMenuItem(
                                            leadingIcon = { Icon(AppIcons.Refresh, contentDescription = null) },
                                            text = { Text("从源更新") },
                                            onClick = {
                                                menuExpanded = false
                                                busyScriptId = script.id
                                                scope.launch {
                                                    val res = storage.updateUserScriptFromSource(script.id)
                                                    busyScriptId = null
                                                    res.onSuccess { updated ->
                                                        Toast.makeText(
                                                            context,
                                                            "已更新 ${updated.name} v${updated.version}",
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    }.onFailure { err ->
                                                        Toast.makeText(
                                                            context,
                                                            err.message ?: "更新脚本失败",
                                                            Toast.LENGTH_LONG
                                                        ).show()
                                                    }
                                                }
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        leadingIcon = { Icon(AppIcons.Edit, contentDescription = null) },
                                        text = { Text("编辑代码") },
                                        onClick = {
                                            menuExpanded = false
                                            editingScript = script
                                        }
                                    )
                                    DropdownMenuItem(
                                        leadingIcon = { Icon(AppIcons.SaveAlt, contentDescription = null) },
                                        text = { Text("另存为 .user.js") },
                                        onClick = {
                                            menuExpanded = false
                                            pendingSaveScript = script
                                            saveScriptLauncher.launch(sanitizeUserScriptFileName(script.name))
                                        }
                                    )
                                    DropdownMenuItem(
                                        leadingIcon = { Icon(AppIcons.Share, contentDescription = null) },
                                        text = { Text("分享脚本") },
                                        onClick = {
                                            menuExpanded = false
                                            shareInstalledUserScript(context, script)
                                        }
                                    )
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(
                                                AppIcons.Delete,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        },
                                        text = {
                                            Text("删除脚本", color = MaterialTheme.colorScheme.error)
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            scope.launch {
                                                storage.deleteUserScript(script.id)
                                                Toast.makeText(context, "已删除脚本", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    )
                                }
                            }
                        }
                        StyledSwitch(
                            checked = script.enabled,
                            onCheckedChange = { enabled ->
                                scope.launch { storage.setUserScriptEnabled(script.id, enabled) }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showImportScriptDialog) {
        ImportUserScriptUrlDialog(
            initialSourceMode = settings.remoteScriptSourceMode,
            isBusy = isImportingScript,
            onDismiss = { showImportScriptDialog = false },
            onConfirm = { url, sourceMode ->
                isImportingScript = true
                scope.launch {
                    val res = storage.importUserScriptFromUrl(
                        rawUrl = url,
                        sourceModeOverride = sourceMode
                    )
                    isImportingScript = false
                    res.onSuccess { script ->
                        showImportScriptDialog = false
                        Toast.makeText(
                            context,
                            "已安装脚本：${script.name} v${script.version}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "导入脚本失败", Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
    }

    if (showCustomMirrorDialog) {
        CustomScriptMirrorDialog(
            currentPrefix = settings.customScriptMirrorPrefix,
            onDismiss = { showCustomMirrorDialog = false },
            onSave = { prefix ->
                showCustomMirrorDialog = false
                scope.launch {
                    storage.updateSettings {
                        it.copy(
                            remoteScriptSourceMode = BrowserSettings.SCRIPT_SOURCE_CUSTOM,
                            customScriptMirrorPrefix = prefix
                        )
                    }
                    Toast.makeText(context, "已保存自定义脚本镜像源", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    if (showCreateScriptDialog || editingScript != null) {
        UserScriptEditorDialog(
            editingScript = editingScript,
            onDismiss = {
                showCreateScriptDialog = false
                editingScript = null
            },
            onSave = { code, existingId, sourceUrl, enabled ->
                scope.launch {
                    val res = storage.saveUserScriptFromCode(
                        rawCode = code,
                        existingId = existingId,
                        sourceUrl = sourceUrl,
                        enabled = enabled
                    )
                    res.onSuccess { saved ->
                        showCreateScriptDialog = false
                        editingScript = null
                        Toast.makeText(context, "已保存脚本：${saved.name}", Toast.LENGTH_SHORT).show()
                    }.onFailure { err ->
                        Toast.makeText(context, err.message ?: "保存脚本失败", Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
    }
}

@Composable
private fun UserScriptStoreEntryCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    ElevatedCard(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = AppIcons.Category,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(10.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "在线油猴脚本商店",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "原生浏览脚本猫 / GreasyFork，支持搜索、安装、另存为与分享",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = AppIcons.ChevronRight,
                contentDescription = "进入在线油猴脚本商店",
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

internal fun sanitizeUserScriptFileName(rawName: String): String {
    val cleaned = rawName
        .replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_")
        .trim()
        .trim('.')
        .take(64)
        .ifBlank { "userscript" }
    return if (cleaned.endsWith(".user.js", ignoreCase = true)) cleaned else "$cleaned.user.js"
}

internal suspend fun writeScriptToUri(
    context: android.content.Context,
    uri: Uri,
    content: String
): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        val stream = context.contentResolver.openOutputStream(uri, "wt")
            ?: throw IllegalStateException("无法写入目标文件")
        stream.use { it.write(content.toByteArray(Charsets.UTF_8)) }
    }
}

private fun shareInstalledUserScript(context: android.content.Context, script: UserScriptItem) {
    val text = buildString {
        appendLine("${script.name} v${script.version}")
        if (script.description.isNotBlank()) appendLine(script.description)
        if (script.sourceUrl.isNotBlank()) {
            appendLine("安装地址：${script.sourceUrl}")
        } else {
            appendLine()
            append(script.code.take(4000))
            if (script.code.length > 4000) append("\n...(代码过长已截断)")
        }
    }.trim()
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "${script.name}.user.js")
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching {
        context.startActivity(Intent.createChooser(intent, "分享油猴脚本"))
    }.onFailure {
        Toast.makeText(context, "未找到可用于分享的应用", Toast.LENGTH_SHORT).show()
    }
}

private fun scriptSourceShortLabel(mode: String): String = when (mode) {
    BrowserSettings.SCRIPT_SOURCE_MIRROR_GHFAST -> "ghfast 镜像"
    BrowserSettings.SCRIPT_SOURCE_MIRROR_GHPROXY -> "gh-proxy 镜像"
    BrowserSettings.SCRIPT_SOURCE_CUSTOM -> "自定义镜像"
    else -> "官方源"
}

private fun formatShortTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return "未更新"
    return runCatching {
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(timestampMs))
    }.getOrDefault("已更新")
}
