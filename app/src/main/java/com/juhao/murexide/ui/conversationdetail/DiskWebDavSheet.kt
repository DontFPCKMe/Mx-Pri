package com.juhao.murexide.ui.conversationdetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.juhao.murexide.repository.WebDavMountSetting
import com.juhao.murexide.ui.components.AppLoadingIndicator
import com.juhao.murexide.ui.icons.AppIcons

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiskWebDavSheet(
    mounts: List<WebDavMountSetting>,
    isLoading: Boolean,
    isSaving: Boolean,
    canManage: Boolean,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onSave: (
        editingId: Long?,
        mountName: String,
        webdavUrl: String,
        userName: String,
        password: String,
        rootPath: String,
        onDone: () -> Unit
    ) -> Unit,
    onDelete: (Long) -> Unit
) {
    var showEditor by remember { mutableStateOf(false) }
    var editingTarget by remember { mutableStateOf<WebDavMountSetting?>(null) }
    var deleteTarget by remember { mutableStateOf<WebDavMountSetting?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "WebDAV 云盘挂载",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (canManage) "支持新建、编辑或移除群 WebDAV 挂载点" else "当前群已配置的 WebDAV 挂载点",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !isLoading,
                    modifier = Modifier.testTag("webdav_refresh_button")
                ) {
                    Icon(AppIcons.Refresh, contentDescription = "刷新挂载列表")
                }
                if (canManage) {
                    IconButton(
                        onClick = {
                            editingTarget = null
                            showEditor = true
                        },
                        enabled = !isSaving,
                        modifier = Modifier.testTag("webdav_add_button")
                    ) {
                        Icon(AppIcons.Add, contentDescription = "新增 WebDAV 挂载")
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            when {
                isLoading && mounts.isEmpty() -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                    contentAlignment = Alignment.Center
                ) {
                    AppLoadingIndicator()
                }

                mounts.isEmpty() -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = AppIcons.Storage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "暂未配置 WebDAV 挂载",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (canManage) {
                        Button(
                            onClick = {
                                editingTarget = null
                                showEditor = true
                            },
                            modifier = Modifier.testTag("webdav_empty_add_button")
                        ) {
                            Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("添加挂载点")
                        }
                    }
                }

                else -> LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(mounts, key = { it.id }) { item ->
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("webdav_item_${item.id}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = AppIcons.Storage,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.mountName.ifBlank { "WebDAV #${item.id}" },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.webdavUrl,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "根目录: ${item.webdavRootPath.ifBlank { "/" }} · 账号: ${item.webdavUserName.ifBlank { "匿名" }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (canManage) {
                                    IconButton(
                                        onClick = {
                                            editingTarget = item
                                            showEditor = true
                                        },
                                        enabled = !isSaving,
                                        modifier = Modifier.testTag("webdav_edit_${item.id}")
                                    ) {
                                        Icon(AppIcons.Edit, contentDescription = "编辑挂载")
                                    }
                                    IconButton(
                                        onClick = { deleteTarget = item },
                                        enabled = !isSaving,
                                        modifier = Modifier.testTag("webdav_delete_${item.id}")
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.Delete,
                                            contentDescription = "删除挂载",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        val editing = editingTarget
        var mountName by remember(editing?.id) { mutableStateOf(editing?.mountName.orEmpty()) }
        var webdavUrl by remember(editing?.id) { mutableStateOf(editing?.webdavUrl.orEmpty()) }
        var userName by remember(editing?.id) { mutableStateOf(editing?.webdavUserName.orEmpty()) }
        var password by remember(editing?.id) { mutableStateOf("") }
        var rootPath by remember(editing?.id) { mutableStateOf(editing?.webdavRootPath?.ifBlank { "/" } ?: "/") }
        var passwordVisible by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { if (!isSaving) showEditor = false },
            title = { Text(if (editing == null) "新增 WebDAV 挂载" else "编辑 WebDAV 挂载") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = mountName,
                        onValueChange = { mountName = it },
                        label = { Text("挂载名称") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("webdav_name_input")
                    )
                    OutlinedTextField(
                        value = webdavUrl,
                        onValueChange = { webdavUrl = it },
                        label = { Text("WebDAV 地址 (https://...)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("webdav_url_input")
                    )
                    OutlinedTextField(
                        value = userName,
                        onValueChange = { userName = it },
                        label = { Text("用户名") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("webdav_user_input")
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(if (editing == null) "密码" else "密码（重新输入以更新）") },
                        singleLine = true,
                        visualTransformation = if (passwordVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    imageVector = if (passwordVisible) AppIcons.VisibilityOff else AppIcons.Visibility,
                                    contentDescription = if (passwordVisible) "隐藏密码" else "显示密码"
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("webdav_password_input")
                    )
                    OutlinedTextField(
                        value = rootPath,
                        onValueChange = { rootPath = it },
                        label = { Text("挂载根路径") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("webdav_root_input")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSave(
                            editing?.id,
                            mountName,
                            webdavUrl,
                            userName,
                            password,
                            rootPath
                        ) { showEditor = false }
                    },
                    enabled = !isSaving && mountName.isNotBlank() && webdavUrl.isNotBlank(),
                    modifier = Modifier.testTag("webdav_save_confirm_button")
                ) {
                    Text(if (isSaving) "保存中…" else "保存")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showEditor = false },
                    enabled = !isSaving
                ) { Text("取消") }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除 WebDAV 挂载") },
            text = { Text("确定移除挂载点「${target.mountName.ifBlank { target.webdavUrl }}」吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(target.id)
                        deleteTarget = null
                    },
                    modifier = Modifier.testTag("webdav_delete_confirm_button")
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            }
        )
    }
}
