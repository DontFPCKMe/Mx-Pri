package com.juhao.murexide.ui.oauth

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import com.juhao.murexide.datastore.AccountStorage
import com.juhao.murexide.repository.OAuthRepository
import com.juhao.murexide.repository.OAuthRequestInfo
import com.juhao.murexide.ui.components.AppLoadingIndicator
import com.juhao.murexide.ui.components.EmptyPlaceholder
import com.juhao.murexide.ui.components.StyledScaffold
import com.juhao.murexide.ui.icons.AppIcons
import com.juhao.murexide.ui.icons.AutoMirroredIcon
import com.juhao.murexide.ui.theme.MurexideTheme
import kotlinx.coroutines.launch

class OAuthAuthorizeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val rawInput = intent.getStringExtra(EXTRA_REQUEST_ID)
            ?: intent.data?.toString()
            ?: ""
        val requestId = OAuthRepository.extractRequestId(rawInput)

        setContent {
            MurexideTheme {
                OAuthAuthorizeScreen(
                    requestId = requestId,
                    onClose = { finish() }
                )
            }
        }
    }

    companion object {
        private const val EXTRA_REQUEST_ID = "extra_oauth_request_id"

        fun start(context: Context, requestIdOrUrl: String) {
            val intent = Intent(context, OAuthAuthorizeActivity::class.java).apply {
                putExtra(EXTRA_REQUEST_ID, requestIdOrUrl)
                if (context !is ComponentActivity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OAuthAuthorizeScreen(
    requestId: String?,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { OAuthRepository() }
    val accountStorage = remember(context.applicationContext) {
        AccountStorage.getInstance(context.applicationContext)
    }

    var isLoading by remember { mutableStateOf(true) }
    var isSubmitting by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<OAuthRequestInfo?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var resultMessage by remember { mutableStateOf<String?>(null) }

    suspend fun loadRequest() {
        if (requestId.isNullOrBlank()) {
            isLoading = false
            error = "授权链接无效或缺少 27 位 request_id"
            return
        }
        isLoading = true
        error = null
        repository.getRequestInfo(requestId)
            .onSuccess {
                info = it
                isLoading = false
            }
            .onFailure { e ->
                error = e.message ?: "获取授权详情失败"
                isLoading = false
            }
    }

    LaunchedEffect(requestId) {
        loadRequest()
    }

    StyledScaffold(
        title = { Text("第三方应用授权") },
        navigationIcon = {
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("oauth_back_button")
            ) {
                AutoMirroredIcon(AppIcons.ArrowBack, contentDescription = "返回")
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            when {
                isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        AppLoadingIndicator()
                    }
                }

                resultMessage != null -> {
                    EmptyPlaceholder(
                        modifier = Modifier.fillMaxSize(),
                        icon = AppIcons.CheckCircle,
                        title = resultMessage.orEmpty(),
                        subtitle = "你可以返回发起授权的应用继续操作",
                        primaryButton = {
                            Button(
                                onClick = onClose,
                                modifier = Modifier.testTag("oauth_done_button")
                            ) {
                                Text("完成")
                            }
                        }
                    )
                }

                error != null -> {
                    EmptyPlaceholder(
                        modifier = Modifier.fillMaxSize(),
                        icon = AppIcons.Warning,
                        title = "无法完成授权",
                        subtitle = error,
                        primaryButton = {
                            Button(
                                onClick = { scope.launch { loadRequest() } },
                                modifier = Modifier.testTag("oauth_retry_button")
                            ) {
                                Text("重试")
                            }
                        }
                    )
                }

                else -> {
                    val req = info ?: return@Box
                    val isPending = req.status.isBlank() || req.status.equals("pending", ignoreCase = true)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 600.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Card(
                            shape = RoundedCornerShape(24.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.size(52.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = AppIcons.Verified,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(28.dp)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = req.clientName.ifBlank { "第三方云湖应用" },
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (req.clientDomain.isNotBlank()) {
                                            Text(
                                                text = req.clientDomain,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                if (req.status.isNotBlank() && !isPending) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.errorContainer
                                    ) {
                                        Text(
                                            text = "当前请求状态：${req.status}，可能已处理或过期",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                        )
                                    }
                                }
                            }
                        }

                        Card(
                            shape = RoundedCornerShape(24.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "该应用申请获取以下权限",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                val scopes = req.scopeItems.ifEmpty { listOf("openid", "profile") }
                                scopes.forEach { scopeName ->
                                    val (title, desc) = OAuthRepository.describeScope(scopeName)
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = AppIcons.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .padding(top = 2.dp)
                                                .size(18.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Text(
                                                text = desc,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Text(
                            text = "授权确认将直接提交至官方服务 oauth2.jwzhd.com，请核对应用名称与域名后再操作。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )

                        Spacer(Modifier.height(4.dp))

                        Button(
                            onClick = {
                                scope.launch {
                                    val token = accountStorage.getCurrentToken().orEmpty()
                                    if (token.isBlank()) {
                                        Toast.makeText(context, "请先登录云湖账号", Toast.LENGTH_SHORT).show()
                                        return@launch
                                    }
                                    isSubmitting = true
                                    repository.approve(req.requestId, token)
                                        .onSuccess {
                                            isSubmitting = false
                                            resultMessage = "已同意授权"
                                        }
                                        .onFailure { e ->
                                            isSubmitting = false
                                            Toast.makeText(context, e.message ?: "授权失败", Toast.LENGTH_LONG).show()
                                        }
                                }
                            },
                            enabled = !isSubmitting && isPending,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("oauth_approve_button")
                        ) {
                            if (isSubmitting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("确认授权")
                        }

                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val token = accountStorage.getCurrentToken().orEmpty()
                                    if (token.isBlank()) {
                                        onClose()
                                        return@launch
                                    }
                                    isSubmitting = true
                                    repository.deny(req.requestId, token)
                                        .onSuccess {
                                            isSubmitting = false
                                            resultMessage = "已拒绝该授权请求"
                                        }
                                        .onFailure { e ->
                                            isSubmitting = false
                                            Toast.makeText(context, e.message ?: "操作失败", Toast.LENGTH_LONG).show()
                                        }
                                }
                            },
                            enabled = !isSubmitting && isPending,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("oauth_deny_button")
                        ) {
                            Text("拒绝授权")
                        }
                    }
                }
            }
        }
    }
}
