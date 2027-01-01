package com.juhao.murexide.ui.conversationdetail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.juhao.murexide.data.ContactItem
import com.juhao.murexide.repository.FriendRepository
import com.juhao.murexide.ui.components.AppLoadingIndicator
import com.juhao.murexide.ui.components.AppSearchBar
import com.juhao.murexide.ui.components.Avatar

@Composable
fun ShareCardRecipientsDialog(
    token: String,
    targetName: String,
    isSending: Boolean,
    onDismiss: () -> Unit,
    onSend: (List<Pair<String, Int>>) -> Unit
) {
    val friendRepo = remember { FriendRepository() }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var contacts by remember { mutableStateOf<List<ContactItem>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var manualChatId by remember { mutableStateOf("") }
    var manualChatType by remember { mutableIntStateOf(1) }

    LaunchedEffect(token) {
        isLoading = true
        loadError = null
        friendRepo.getAddressBook(token)
            .onSuccess { groups ->
                contacts = groups.flatMap { it.contacts }
                    .filter { it.chatType in 1..2 && it.chatId.isNotBlank() }
                    .distinctBy { "${it.chatType}_${it.chatId}" }
                isLoading = false
            }
            .onFailure { err ->
                loadError = err.message ?: "加载通讯录失败"
                isLoading = false
            }
    }

    val filtered = remember(contacts, query) {
        val kw = query.trim()
        if (kw.isEmpty()) contacts
        else contacts.filter {
            it.name.contains(kw, ignoreCase = true) ||
                it.remark.orEmpty().contains(kw, ignoreCase = true) ||
                it.chatId.contains(kw)
        }
    }

    val totalCount = selected.size + if (manualChatId.trim().isNotBlank()) 1 else 0

    AlertDialog(
        onDismissRequest = { if (!isSending) onDismiss() },
        title = { Text("发送「$targetName」名片") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "最多可同时选择 10 个好友或群聊（已选 ${selected.size}/10）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                AppSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    placeholder = "搜索好友或群聊",
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isSending
                )
                when {
                    isLoading -> Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppLoadingIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("加载会话列表…")
                    }

                    loadError != null -> Text(
                        text = loadError.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )

                    filtered.isEmpty() -> Text(
                        text = "未找到匹配的会话，可在下方手动输入会话 ID",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    else -> LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                    ) {
                        items(filtered, key = { "${it.chatType}_${it.chatId}" }) { item ->
                            val isChecked = selected.containsKey(item.chatId)
                            val displayName = item.remark.orEmpty().ifBlank { item.name.ifBlank { item.chatId } }
                            val typeTag = if (item.chatType == 2) "群聊" else "好友"
                            ListItem(
                                modifier = Modifier
                                    .clickable(enabled = !isSending) {
                                        selected = if (isChecked) {
                                            selected - item.chatId
                                        } else if (selected.size < 10) {
                                            selected + (item.chatId to item.chatType)
                                        } else {
                                            selected
                                        }
                                    }
                                    .testTag("share_card_item_${item.chatId}"),
                                leadingContent = { Avatar(url = item.avatarUrl, size = 36.dp) },
                                headlineContent = {
                                    Text(displayName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                supportingContent = {
                                    Text("$typeTag · ${item.chatId}", maxLines = 1)
                                },
                                trailingContent = {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = null
                                    )
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = manualChatId,
                    onValueChange = { manualChatId = it },
                    label = { Text("或手动输入接收 ID（可选）") },
                    singleLine = true,
                    enabled = !isSending,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("share_card_manual_id_input")
                )
                if (manualChatId.isNotBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = manualChatType == 1,
                            onClick = { manualChatType = 1 },
                            label = { Text("用户") }
                        )
                        FilterChip(
                            selected = manualChatType == 2,
                            onClick = { manualChatType = 2 },
                            label = { Text("群聊") }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isSending && totalCount > 0,
                onClick = {
                    val recipients = buildList {
                        selected.forEach { (id, type) -> add(id to type) }
                        val manual = manualChatId.trim()
                        if (manual.isNotBlank() && selected.none { it.key == manual }) {
                            add(manual to manualChatType)
                        }
                    }.take(10)
                    onSend(recipients)
                },
                modifier = Modifier.testTag("share_card_confirm_button")
            ) {
                Text(if (isSending) "发送中…" else "发送 ($totalCount)")
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isSending,
                onClick = onDismiss
            ) { Text("取消") }
        }
    )
}
