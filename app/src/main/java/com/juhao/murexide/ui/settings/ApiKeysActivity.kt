package com.juhao.murexide.ui.settings

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.juhao.murexide.datastore.AccountStorage
import com.juhao.murexide.repository.ApiKeyRepository
import com.juhao.murexide.repository.UserApiKeyItem
import com.juhao.murexide.ui.components.AppLoadingIndicator
import com.juhao.murexide.ui.components.EmptyPlaceholder
import com.juhao.murexide.ui.components.SettingsGroupHeader
import com.juhao.murexide.ui.components.SettingsGroupSurface
import com.juhao.murexide.ui.components.StyledScaffold
import com.juhao.murexide.ui.icons.AppIcons
import com.juhao.murexide.ui.icons.AutoMirroredIcon
import com.juhao.murexide.ui.theme.MurexideTheme
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ApiKeysActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val initialToken = intent.getStringExtra(EXTRA_TOKEN).orEmpty()

        setContent {
            MurexideTheme {
                ApiKeysScreen(
                    initialToken = initialToken,
                    onBack = { finish() }
                )
            }
        }
    }

    companion object {
        private const val EXTRA_TOKEN = "extra_token"

        fun start(context: Context, token: String = "") {
            context.startActivity(
                Intent(context, ApiKeysActivity::class.java).apply {
                    putExtra(EXTRA_TOKEN, token)
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ApiKeysScreen(
    initialToken: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val repository = remember { ApiKeyRepository() }
    val accountStorage = remember(context.applicationContext) {
        AccountStorage.getInstance(context.applicationContext)
    }

    var token by remember { mutableStateOf(initialToken) }
    var keys by remember { mutableStateOf<List<UserApiKeyItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var isRefreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var showCreateDialog by remember { mutableStateOf(false) }
    var newKeyName by remember { mutableStateOf("") }
    var isCreating by remember { mutableStateOf(false) }
    var createdSecretKey by remember { mutableStateOf<UserApiKeyItem?>(null) }
    var pendingRevoke by remember { mutableStateOf<UserApiKeyItem?>(null) }
    var revokingKeyId by remember { mutableStateOf<String?>(null) }

    suspend fun loadKeys(refresh: Boolean = false) {
        val activeToken = token.ifBlank { accountStorage.getCurrentToken().orEmpty() }
        token = activeToken
        if (activeToken.isBlank()) {
            isLoading = false
            isRefreshing = false
            error = "当前未登录账号"
            return
        }
        if (refresh) isRefreshing = true else isLoading = true
        error = null
        repository.listApiKeys(activeToken)
            .onSuccess {
                keys = it
                isLoading = false
                isRefreshing = false
            }
            .onFailure { e ->
                error = e.message ?: "获取 API 密钥失败"
                isLoading = false
                isRefreshing = false
            }
    }

    LaunchedEffect(Unit) { loadKeys() }

    StyledScaffold(
        title = { Text("个人 API 密钥") },
        navigationIcon = {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("api_keys_back_button")
            ) {
                AutoMirroredIcon(AppIcons.ArrowBack, contentDescription = "返回")
            }
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    newKeyName = ""
                    showCreateDialog = true
                },
                icon = { Icon(AppIcons.Add, contentDescription = null) },
                text = { Text("创建密钥") },
                modifier = Modifier.testTag("api_keys_create_fab")
            )
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { scope.launch { loadKeys(refresh = true) } },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when {
                isLoading && keys.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        AppLoadingIndicator()
                    }
                }

                error != null && keys.isEmpty() -> {
                    EmptyPlaceholder(
                        modifier = Modifier.fillMaxSize(),
                        icon = AppIcons.Warning,
                        title = "加载失败",
                        subtitle = error,
                        primaryButton = {
                            Button(onClick = { scope.launch { loadKeys() } }) {
                                Text("重试")
                            }
                        }
                    )
                }

                keys.isEmpty() -> {
                    EmptyPlaceholder(
                        modifier = Modifier.fillMaxSize(),
                        icon = AppIcons.Key,
                        title = "暂无 API 密钥",
                        subtitle = "创建个人 API Key 后可用于外部工具安全接入云湖能力"
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 96.dp)
                    ) {
                        item { SettingsGroupHeader("已创建的密钥 (${keys.size})") }
                        itemsIndexed(keys, key = { idx, item -> item.keyId.ifBlank { "k_$idx" } }) { index, item ->
                            SettingsGroupSurface(
                                isTop = index == 0,
                                isBottom = index == keys.lastIndex
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = AppIcons.Key,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (item.maskedKey.isNotBlank()) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = item.maskedKey,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        val timeInfo = buildString {
                                            if (item.createdAt > 0L) append("创建于 ${formatApiKeyTime(item.createdAt)}")
                                            if (item.lastUsedAt > 0L) {
                                                if (isNotEmpty()) append(" · ")
                                                append("最近使用 ${formatApiKeyTime(item.lastUsedAt)}")
                                            }
                                        }
                                        if (timeInfo.isNotEmpty()) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = timeInfo,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { pendingRevoke = item },
                                        enabled = revokingKeyId != item.keyId,
                                        modifier = Modifier.testTag("api_key_revoke_${item.keyId}")
                                    ) {
                                        if (revokingKeyId == item.keyId) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp
                                            )
                                        } else {
                                            Icon(
                                                imageVector = AppIcons.Delete,
                                                contentDescription = "撤销密钥",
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
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { if (!isCreating) showCreateDialog = false },
            title = { Text("创建个人 API 密钥") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "明文密钥仅在创建成功后显示一次，请妥善保存。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = newKeyName,
                        onValueChange = { if (it.length <= 64) newKeyName = it },
                        label = { Text("密钥名称") },
                        placeholder = { Text("例如：桌面客户端 / 自动化脚本") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("api_key_name_input")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isCreating && newKeyName.isNotBlank(),
                    onClick = {
                        scope.launch {
                            isCreating = true
                            repository.createApiKey(token, newKeyName)
                                .onSuccess { created ->
                                    isCreating = false
                                    showCreateDialog = false
                                    createdSecretKey = created
                                    loadKeys(refresh = true)
                                }
                                .onFailure { e ->
                                    isCreating = false
                                    Toast.makeText(context, e.message ?: "创建失败", Toast.LENGTH_SHORT).show()
                                }
                        }
                    },
                    modifier = Modifier.testTag("api_key_create_confirm")
                ) {
                    Text(if (isCreating) "创建中..." else "创建")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isCreating,
                    onClick = { showCreateDialog = false }
                ) { Text("取消") }
            }
        )
    }

    createdSecretKey?.let { created ->
        AlertDialog(
            onDismissRequest = { createdSecretKey = null },
            title = { Text("密钥已创建") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "请立即复制保存，关闭弹窗后将无法再次查看完整明文密钥。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = created.apiKey.ifBlank { created.maskedKey },
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val secret = created.apiKey.ifBlank { created.maskedKey }
                        scope.launch {
                            clipboard.setClipEntry(
                                ClipEntry(ClipData.newPlainText("api_key", secret))
                            )
                        }
                        Toast.makeText(context, "已复制 API 密钥", Toast.LENGTH_SHORT).show()
                        createdSecretKey = null
                    },
                    modifier = Modifier.testTag("api_key_copy_secret_button")
                ) { Text("复制并关闭") }
            },
            dismissButton = {
                TextButton(onClick = { createdSecretKey = null }) { Text("关闭") }
            }
        )
    }

    pendingRevoke?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingRevoke = null },
            title = { Text("撤销 API 密钥") },
            text = { Text("确定要撤销「${target.name}」吗？撤销后使用该密钥的请求将立即失效。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = target.keyId
                        pendingRevoke = null
                        scope.launch {
                            revokingKeyId = id
                            repository.revokeApiKey(token, id)
                                .onSuccess {
                                    keys = keys.filterNot { it.keyId == id }
                                    Toast.makeText(context, "密钥已撤销", Toast.LENGTH_SHORT).show()
                                }
                                .onFailure { e ->
                                    Toast.makeText(context, e.message ?: "撤销失败", Toast.LENGTH_SHORT).show()
                                }
                            revokingKeyId = null
                        }
                    }
                ) { Text("撤销", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRevoke = null }) { Text("取消") }
            }
        )
    }
}

private fun formatApiKeyTime(ts: Long): String {
    val millis = if (ts < 10_000_000_000L) ts * 1000L else ts
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
}
