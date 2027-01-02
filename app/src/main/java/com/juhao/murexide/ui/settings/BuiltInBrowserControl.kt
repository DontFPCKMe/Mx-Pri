package com.juhao.murexide.ui.settings

import android.widget.Toast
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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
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
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BuiltInBrowserControl(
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
    val userScripts by storage.userScripts.collectAsStateWithLifecycle()
    val adBlockStats by BrowserAdBlockEngine.stats.collectAsStateWithLifecycle()

    var showImportAdBlockDialog by remember { mutableStateOf(false) }
    var showCustomRulesDialog by remember { mutableStateOf(false) }
    var showImportScriptDialog by remember { mutableStateOf(false) }
    var editingScript by remember { mutableStateOf<UserScriptItem?>(null) }
    var showCreateScriptDialog by remember { mutableStateOf(false) }
    var showCustomUaDialog by remember { mutableStateOf(false) }
    var showClearDataDialog by remember { mutableStateOf(false) }

    var isImportingAdBlock by remember { mutableStateOf(false) }
    var isRefreshingAllSubs by remember { mutableStateOf(false) }
    var busySubId by remember { mutableStateOf<String?>(null) }
    var isImportingScript by remember { mutableStateOf(false) }
    var busyScriptId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        BrowserAdBlockEngine.ensureInitialized(context.applicationContext)
    }

    val listState = rememberLazyListState()
    val sectionIds = remember {
        listOf(
            "browser_use_builtin",
            "browser_javascript",
            "browser_ua",
            "browser_text_zoom",
            "browser_block_images",
            "browser_force_dark",
            "browser_block_popups",
            "browser_block_3p_cookies",
            "browser_dnt",
            "browser_clear_data",
            "browser_adblock_enable",
            "browser_adblock_import",
            "browser_userscript_enable",
            "browser_userscript_import"
        )
    }
    LaunchedEffect(highlightId) {
        if (highlightId != null && highlightId in sectionIds) {
            val approxIdx = sectionIds.indexOf(highlightId)
            if (approxIdx >= 0) {
                listState.animateScrollToItem(approxIdx)
            }
        }
    }

    val uaOptions = remember {
        listOf(
            BrowserSettings.UA_MODE_DEFAULT to "默认 (Murexide)",
            BrowserSettings.UA_MODE_MOBILE_CHROME to "Chrome 移动版",
            BrowserSettings.UA_MODE_DESKTOP to "桌面电脑版 (PC)",
            BrowserSettings.UA_MODE_CUSTOM to "自定义 User-Agent"
        )
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("builtin_browser_settings_list"),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding(),
            bottom = contentPadding.calculateBottomPadding() + 24.dp
        )
    ) {
        // 1. 常规浏览设置
        item(key = "header_general") { SettingsGroupHeader("常规浏览") }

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
                id = "browser_use_builtin",
                highlightId = highlightId
            )
        }

        item(key = "browser_javascript") {
            SettingsSwitchItem(
                icon = AppIcons.Code,
                title = "启用 JavaScript",
                subtitle = "大多数现代网页与油猴脚本依赖 JavaScript 运行",
                checked = settings.javaScriptEnabled,
                onCheckedChange = { checked ->
                    scope.launch { storage.updateSettings { it.copy(javaScriptEnabled = checked) } }
                },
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

        // 2. 隐私与安全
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

        // 3. 广告拦截（AdGuard / Via 规则）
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
                                    text = "网络拦截 ${adBlockStats.networkRuleCount} · 元素隐藏 ${adBlockStats.cosmeticRuleCount} · 白名单 ${adBlockStats.exceptionRuleCount}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                subtitle = "粘贴 AdGuard / EasyList / Hosts 规则订阅链接",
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
                subtitle = if (customCount > 0) "已编写 $customCount 条自定义规则" else "手动编写或从本地文件导入规则",
                isBottom = subscriptions.isEmpty(),
                onClick = { showCustomRulesDialog = true }
            )
        }

        itemsIndexed(
            items = subscriptions,
            key = { _, sub -> "adblock_sub_${sub.id}" }
        ) { index, sub ->
            val isUpdating = busySubId == sub.id
            SettingsGroupSurface(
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

        // 4. 油猴脚本（UserScript）
        item(key = "header_userscripts") { SettingsGroupHeader("油猴脚本（UserScript）") }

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

        item(key = "browser_userscript_import") {
            SettingsItem(
                icon = AppIcons.CloudDownload,
                title = "从网络链接导入 .user.js",
                subtitle = "支持 GreasyFork、GitHub Raw 等油猴脚本直链",
                id = "browser_userscript_import",
                highlightId = highlightId,
                onClick = { showImportScriptDialog = true }
            )
        }

        item(key = "browser_userscript_new") {
            SettingsItem(
                icon = AppIcons.Add,
                title = "新建 / 从本地导入油猴脚本",
                subtitle = "编写脚本代码或从设备导入 .user.js 文件",
                isBottom = userScripts.isEmpty(),
                onClick = { showCreateScriptDialog = true }
            )
        }

        itemsIndexed(
            items = userScripts,
            key = { _, script -> "userscript_${script.id}" }
        ) { index, script ->
            val isUpdating = busyScriptId == script.id
            val matchSummary = remember(script.matches, script.includes) {
                val combined = (script.matches + script.includes).take(2)
                if (combined.isEmpty()) "*://*/*" else combined.joinToString(", ")
            }
            SettingsGroupSurface(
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
                    if (script.sourceUrl.isNotBlank()) {
                        IconButton(
                            onClick = {
                                if (isUpdating) return@IconButton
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
                                        Toast.makeText(context, err.message ?: "更新脚本失败", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            enabled = !isUpdating,
                            modifier = Modifier.testTag("userscript_refresh_${script.id}")
                        ) {
                            if (isUpdating) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(AppIcons.Refresh, contentDescription = "更新脚本")
                            }
                        }
                    }
                    IconButton(
                        onClick = { editingScript = script },
                        modifier = Modifier.testTag("userscript_edit_${script.id}")
                    ) {
                        Icon(AppIcons.Edit, contentDescription = "编辑脚本")
                    }
                    IconButton(
                        onClick = {
                            scope.launch {
                                storage.deleteUserScript(script.id)
                                Toast.makeText(context, "已删除脚本", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.testTag("userscript_delete_${script.id}")
                    ) {
                        Icon(
                            AppIcons.Delete,
                            contentDescription = "删除脚本",
                            tint = MaterialTheme.colorScheme.error
                        )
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

    if (showImportScriptDialog) {
        ImportUserScriptUrlDialog(
            isBusy = isImportingScript,
            onDismiss = { showImportScriptDialog = false },
            onConfirm = { url ->
                isImportingScript = true
                scope.launch {
                    val res = storage.importUserScriptFromUrl(url)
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

private fun formatShortTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return "未更新"
    return runCatching {
        SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(timestampMs))
    }.getOrDefault("已更新")
}
