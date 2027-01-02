package com.juhao.murexide.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import com.juhao.murexide.ui.icons.AppIcons

/**
 * 长按首页底部「消息」Tab 弹出的快捷菜单（复用与长按「我的」完全一致的 ExpressiveDropdownMenu 动画与定位）。
 */
@Composable
fun MessagesQuickActionMenu(
    expanded: Boolean,
    unreadCount: Int,
    onMarkAllRead: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier
) {
    ExpressiveDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier
    ) {
        DropdownMenuItem(
            modifier = Modifier.testTag("messages_quick_mark_all_read"),
            text = {
                Column {
                    Text(
                        text = "一键已读",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (unreadCount > 0) "清除 $unreadCount 条未读消息" else "当前暂无未读消息",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            onClick = {
                onDismissRequest()
                onMarkAllRead()
            },
            leadingIcon = {
                Icon(
                    imageVector = AppIcons.CheckCircle,
                    contentDescription = null,
                    tint = if (unreadCount > 0) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        )
    }
}
