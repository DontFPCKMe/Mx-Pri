package com.juhao.murexide.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.juhao.murexide.datastore.AccountStorage
import com.juhao.murexide.repository.CloudMsgNoticeConfig
import com.juhao.murexide.repository.GroupBlockedMember
import com.juhao.murexide.repository.GroupRepository
import com.juhao.murexide.repository.OAuthRepository
import com.juhao.murexide.repository.UserAccountExtrasRepository
import com.juhao.murexide.ui.components.Avatar
import com.juhao.murexide.ui.components.CapsuleTabBar
import com.juhao.murexide.ui.icons.AppIcons
import com.juhao.murexide.ui.oauth.OAuthAuthorizeActivity
import com.juhao.murexide.utils.DeviceIdProvider
import kotlinx.coroutines.launch

@Composable
fun TeenageModeDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { UserAccountExtrasRepository() }
    val accountStorage = remember(context.applicationContext) {
        AccountStorage.getInstance(context.applicationContext)
    }

    var modeTab by remember { mutableIntStateOf(0) } // 0-开启/设置密码, 1-验证/关闭
    var pin by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = { Text("青少年模式") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CapsuleTabBar(
                    tabs = listOf("开启 / 设密码", "校验 / 关闭"),
                    selectedTabIndex = modeTab,
                    onTabSelected = {
                        modeTab = it
                        pin = ""
                    }
                )
                Text(
                    text = if (modeTab == 0) {
                        "请设置 4 位纯数字监护密码以开启青少年模式。"
                    } else {
                        "请输入已设置的 4 位数字密码以校验并关闭青少年模式。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { input ->
                        val digits = input.filter(Char::isDigit).take(4)
                        pin = digits
                    },
                    label = { Text("4 位数字密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("teenage_pin_input")
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isSubmitting && UserAccountExtrasRepository.isValidTeenagePin(pin),
                onClick = {
                    scope.launch {
                        val token = accountStorage.getCurrentToken().orEmpty()
                        isSubmitting = true
                        val result = if (modeTab == 0) {
                            repository.enableTeenageMode(token, pin)
                        } else {
                            repository.disableTeenageMode(token, pin)
                        }
                        isSubmitting = false
                        result.onSuccess {
                            val msg = if (modeTab == 0) "已开启青少年模式" else "青少年模式密码校验通过"
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }.onFailure { e ->
                            Toast.makeText(context, e.message ?: "操作失败", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                modifier = Modifier.testTag("teenage_confirm_button")
            ) {
                Text(if (isSubmitting) "提交中..." else if (modeTab == 0) "开启" else "确认关闭")
            }
        },
        dismissButton = {
            TextButton(enabled = !isSubmitting, onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
fun CloudNoticeConfigDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { UserAccountExtrasRepository() }
    val accountStorage = remember(context.applicationContext) {
        AccountStorage.getInstance(context.applicationContext)
    }
    val deviceId = remember(context.applicationContext) {
        "u:${DeviceIdProvider.get(context.applicationContext)}"
    }

    var isLoading by remember { mutableStateOf(true) }
    var isSaving by remember { mutableStateOf(false) }
    var config by remember { mutableStateOf(CloudMsgNoticeConfig()) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val token = accountStorage.getCurrentToken().orEmpty()
        repository.getMsgNoticeConfig(token, deviceId)
            .onSuccess {
                config = it
                isLoading = false
            }
            .onFailure { e ->
                error = e.message
                isLoading = false
            }
    }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text("云端消息通知配置") },
        text = {
            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    error?.let {
                        Text(
                            text = "读取云端配置提示：$it",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    NoticeToggleRow("本地消息通知", config.messageLocalNotice) {
                        config = config.copy(messageLocalNotice = it)
                    }
                    NoticeToggleRow("私聊提示音", config.userSound) {
                        config = config.copy(userSound = it)
                    }
                    NoticeToggleRow("私聊震动", config.userVibrate) {
                        config = config.copy(userVibrate = it)
                    }
                    NoticeToggleRow("群聊提示音", config.groupSound) {
                        config = config.copy(groupSound = it)
                    }
                    NoticeToggleRow("群聊震动", config.groupVibrate) {
                        config = config.copy(groupVibrate = it)
                    }
                    NoticeToggleRow("机器人提示音", config.botSound) {
                        config = config.copy(botSound = it)
                    }
                    NoticeToggleRow("机器人震动", config.botVibrate) {
                        config = config.copy(botVibrate = it)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isLoading && !isSaving,
                onClick = {
                    scope.launch {
                        isSaving = true
                        val token = accountStorage.getCurrentToken().orEmpty()
                        repository.updateMsgNoticeConfig(token, deviceId, config)
                            .onSuccess {
                                Toast.makeText(context, "云端通知配置已同步", Toast.LENGTH_SHORT).show()
                                onDismiss()
                            }
                            .onFailure { e ->
                                Toast.makeText(context, e.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                            }
                        isSaving = false
                    }
                },
                modifier = Modifier.testTag("cloud_notice_save_button")
            ) {
                Text(if (isSaving) "保存中..." else "保存")
            }
        },
        dismissButton = {
            TextButton(enabled = !isSaving, onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun NoticeToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun GroupMessageBlocksDialog(
    filterGroupId: String? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { GroupRepository() }
    val accountStorage = remember(context.applicationContext) {
        AccountStorage.getInstance(context.applicationContext)
    }

    var isLoading by remember { mutableStateOf(true) }
    var items by remember { mutableStateOf<List<GroupBlockedMember>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun loadBlocks() {
        isLoading = true
        error = null
        val token = accountStorage.getCurrentToken().orEmpty()
        repository.getMessageBlocks(token)
            .onSuccess { list ->
                items = list
                isLoading = false
            }
            .onFailure { e ->
                error = e.message ?: "获取屏蔽名单失败"
                isLoading = false
            }
    }

    LaunchedEffect(filterGroupId) { loadBlocks() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("群成员消息屏蔽名单") },
        text = {
            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }

                error != null -> {
                    Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
                }

                items.isEmpty() -> {
                    Text(
                        text = "当前没有已屏蔽群消息的成员",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(items, key = { it.senderId }) { member ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Avatar(url = "", size = 36.dp)
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = member.nickname.ifBlank { member.senderId },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "用户 ID: ${member.senderId}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            val token = accountStorage.getCurrentToken().orEmpty()
                                            repository.setMessageBlock(token, member.senderId, false)
                                                .onSuccess {
                                                    items = items.filterNot {
                                                        it.senderId == member.senderId
                                                    }
                                                    Toast.makeText(context, "已解除消息屏蔽", Toast.LENGTH_SHORT).show()
                                                }
                                                .onFailure { e ->
                                                    Toast.makeText(context, e.message ?: "解除失败", Toast.LENGTH_SHORT).show()
                                                }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Close,
                                        contentDescription = "解除屏蔽",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
fun OAuthLinkInputDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var rawInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("OAuth2 链接授权") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "粘贴 yunhu://oauth/app/open?...、https://oauth2.jwzhd.com/oauth/app/open?... 或 27 位 request_id：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = rawInput,
                    onValueChange = { rawInput = it },
                    label = { Text("授权链接或 request_id") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("oauth_link_input")
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val reqId = OAuthRepository.extractRequestId(rawInput)
                    if (reqId == null) {
                        Toast.makeText(context, "请输入有效的云湖 OAuth2 授权链接或 27 位 ID", Toast.LENGTH_SHORT).show()
                    } else {
                        onDismiss()
                        OAuthAuthorizeActivity.start(context, reqId)
                    }
                },
                modifier = Modifier.testTag("oauth_link_open_button")
            ) { Text("前往授权") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
