package com.juhao.murexide.ui.settings

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.juhao.murexide.browser.BrowserSettings
import com.juhao.murexide.browser.BrowserStorage
import com.juhao.murexide.browser.UserScriptItem
import com.juhao.murexide.ui.icons.AppIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ImportAdBlockUrlDialog(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (url: String, name: String) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text("导入网络 AdGuard 规则") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "支持 AdGuard、Adblock Plus、EasyList 及 Hosts 格式的网络订阅链接（最高支持 10MB 规则文件，仅限 http/https）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("规则订阅地址 (URL)") },
                    placeholder = { Text("https://.../easylist.txt") },
                    singleLine = true,
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adblock_import_url_input")
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("规则名称（可选，留空自动识别）") },
                    singleLine = true,
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adblock_import_name_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(url.trim(), name.trim()) },
                enabled = !isBusy && url.isNotBlank(),
                modifier = Modifier.testTag("adblock_import_confirm_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (isBusy) "导入中..." else "导入")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("取消")
            }
        }
    )
}

@Composable
internal fun CustomAdBlockRulesDialog(
    initialRules: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by remember(initialRules) { mutableStateOf(initialRules) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = readLocalTextFile(context, uri, BrowserStorage.MAX_FILTER_BYTES)
            loaded.onSuccess { content ->
                text = if (text.isBlank()) content else "$text\n$content"
                Toast.makeText(context, "已追加本地规则文件", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "读取文件失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义广告拦截规则") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "每行一条规则，支持 ||ad.example.com^、##.ad-banner、example.com##.popup、@@||allow.com^ 与 ! 注释（本地导入最高支持 10MB）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("! 示例：\n||ads.example.com^\n##.ad-banner") },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    minLines = 8,
                    maxLines = 14,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp)
                        .testTag("adblock_custom_rules_input")
                )
                OutlinedButton(
                    onClick = { filePicker.launch(arrayOf("text/*", "application/octet-stream")) },
                    modifier = Modifier.testTag("adblock_pick_local_file_button")
                ) {
                    Icon(AppIcons.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("从本地规则文件导入（≤10MB）")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(text) },
                modifier = Modifier.testTag("adblock_custom_rules_save_button")
            ) {
                Text("保存规则")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
internal fun ImportUserScriptUrlDialog(
    initialSourceMode: String,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (url: String, sourceMode: String) -> Unit
) {
    var url by remember { mutableStateOf("") }
    var selectedMode by remember(initialSourceMode) {
        mutableStateOf(
            if (initialSourceMode == BrowserSettings.SCRIPT_SOURCE_OFFICIAL) {
                BrowserSettings.SCRIPT_SOURCE_OFFICIAL
            } else {
                initialSourceMode
            }
        )
    }

    val isMirrorSelected = selectedMode != BrowserSettings.SCRIPT_SOURCE_OFFICIAL

    AlertDialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        title = { Text("从网络导入油猴脚本") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "输入 .user.js 直链（如 GreasyFork、ScriptCat、GitHub Raw 链接），支持选择官方源直连或镜像源加速拉取。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !isMirrorSelected,
                        onClick = { selectedMode = BrowserSettings.SCRIPT_SOURCE_OFFICIAL },
                        label = { Text("官方源直连") },
                        enabled = !isBusy,
                        modifier = Modifier.testTag("userscript_import_source_official")
                    )
                    FilterChip(
                        selected = isMirrorSelected,
                        onClick = {
                            selectedMode = if (initialSourceMode != BrowserSettings.SCRIPT_SOURCE_OFFICIAL) {
                                initialSourceMode
                            } else {
                                BrowserSettings.SCRIPT_SOURCE_MIRROR_GHFAST
                            }
                        },
                        label = { Text("镜像源加速") },
                        enabled = !isBusy,
                        modifier = Modifier.testTag("userscript_import_source_mirror")
                    )
                }
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("脚本直链 (URL)") },
                    placeholder = { Text("https://.../example.user.js") },
                    singleLine = true,
                    enabled = !isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("userscript_import_url_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(url.trim(), selectedMode) },
                enabled = !isBusy && url.isNotBlank(),
                modifier = Modifier.testTag("userscript_import_confirm_button")
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (isBusy) "导入中..." else "导入")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isBusy) {
                Text("取消")
            }
        }
    )
}

@Composable
internal fun CustomScriptMirrorDialog(
    currentPrefix: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val context = LocalContext.current
    var prefix by remember(currentPrefix) {
        mutableStateOf(currentPrefix.ifBlank { BrowserSettings.DEFAULT_SCRIPT_MIRROR_GHFAST })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义远程脚本镜像源") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "请输入 https:// 开头的镜像加速前缀（例如 https://ghfast.top/），拉取 GitHub / GreasyFork 脚本失败时会自动回退至官方源。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = prefix,
                    onValueChange = { prefix = it },
                    label = { Text("镜像前缀 URL") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("browser_custom_script_mirror_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = prefix.trim()
                    if (!trimmed.startsWith("https://")) {
                        Toast.makeText(context, "请输入有效的 https:// 镜像地址", Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    onSave(trimmed)
                },
                modifier = Modifier.testTag("browser_custom_script_mirror_save_button")
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
internal fun UserScriptEditorDialog(
    editingScript: UserScriptItem?,
    onDismiss: () -> Unit,
    onSave: (code: String, existingId: String?, sourceUrl: String, enabled: Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember(editingScript?.id) {
        mutableStateOf(editingScript?.code?.ifBlank { UserScriptItem.SAMPLE_SCRIPT_TEMPLATE }
            ?: UserScriptItem.SAMPLE_SCRIPT_TEMPLATE)
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = readLocalTextFile(context, uri, BrowserStorage.MAX_SCRIPT_BYTES)
            loaded.onSuccess { content ->
                code = content
                Toast.makeText(context, "已载入本地脚本文件", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(context, err.message ?: "读取脚本失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editingScript == null) "新建油猴脚本" else "编辑油猴脚本") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "支持标准 ==UserScript== 元数据（@name、@match、@include、@exclude、@run-at）及 GM_addStyle / GM_getValue / GM_setValue。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    minLines = 10,
                    maxLines = 16,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 220.dp)
                        .testTag("userscript_editor_code_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            filePicker.launch(
                                arrayOf("text/*", "application/javascript", "application/x-javascript", "application/octet-stream")
                            )
                        },
                        modifier = Modifier.testTag("userscript_pick_local_file_button")
                    ) {
                        Icon(AppIcons.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("从本地导入 .js")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        code,
                        editingScript?.id,
                        editingScript?.sourceUrl.orEmpty(),
                        editingScript?.enabled ?: true
                    )
                },
                enabled = code.isNotBlank(),
                modifier = Modifier.testTag("userscript_editor_save_button")
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
internal fun CustomUserAgentDialog(
    currentUa: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var ua by remember(currentUa) { mutableStateOf(currentUa) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义 User-Agent") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "留空则回退至系统默认标识。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = ua,
                    onValueChange = { ua = it },
                    label = { Text("User-Agent") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("browser_custom_ua_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(ua.trim()) },
                modifier = Modifier.testTag("browser_custom_ua_save_button")
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
internal fun ClearBrowserDataDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("清除浏览器数据") },
        text = { Text("将清除内置浏览器的网页缓存、Cookie、本地存储与历史记录，网站登录状态需要重新登录。是否继续？") },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("browser_clear_data_confirm_button")
            ) {
                Text("清除")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

private suspend fun readLocalTextFile(
    context: android.content.Context,
    uri: Uri,
    maxBytes: Int
): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("无法打开所选文件")
        stream.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw IllegalArgumentException("文件体积超过 ${maxBytes / (1024 * 1024)}MB 限制")
                }
                out.write(buffer, 0, read)
            }
            out.toByteArray().toString(Charsets.UTF_8)
        }
    }
}
