package com.juhao.murexide.ui.conversationdetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.juhao.murexide.network.BotSubscribeClient
import com.juhao.murexide.network.BotSubscribedEvent
import com.juhao.murexide.repository.BotLlmConfig
import kotlinx.coroutines.flow.collectLatest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BotLlmConfigSheet(
    botId: String,
    initialBigModel: Boolean,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (BotLlmConfig) -> Unit
) {
    var enabled by remember { mutableStateOf(initialBigModel) }
    var llmName by remember { mutableStateOf("自定义") }
    var llmModelName by remember { mutableStateOf("") }
    var llmBaseUrl by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var paramJson by remember { mutableStateOf("{}") }
    var mcpJson by remember { mutableStateOf("{\"mcpServers\":{}}") }
    var isNeedReply by remember { mutableStateOf(false) }
    var historyCount by remember { mutableIntStateOf(6) }

    ModalBottomSheet(
        onDismissRequest = { if (!isSaving) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "大模型与 MCP 配置",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("启用大模型托管模式", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = "由云湖托管调用模型与 MCP 工具",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = enabled, onCheckedChange = { enabled = it })
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("自定义", "DeepSeek", "OpenAI").forEach { provider ->
                    FilterChip(
                        selected = llmName == provider,
                        onClick = { llmName = provider },
                        label = { Text(provider) }
                    )
                }
            }

            OutlinedTextField(
                value = llmModelName,
                onValueChange = { llmModelName = it },
                label = { Text("模型名称 (llmModelName)") },
                placeholder = { Text("例如：deepseek-chat / gpt-4o-mini") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bot_llm_model_input")
            )

            OutlinedTextField(
                value = llmBaseUrl,
                onValueChange = { llmBaseUrl = it },
                label = { Text("Base URL (自定义模型必填)") },
                placeholder = { Text("https://api.openai.com/v1") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("API Key (可选)") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                label = { Text("系统提示词 (System Prompt)") },
                minLines = 2,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth()
            )

            Column {
                Text(
                    text = "上下文历史消息条数：$historyCount（0-20）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = historyCount.toFloat(),
                    onValueChange = { historyCount = it.roundToInt().coerceIn(0, 20) },
                    valueRange = 0f..20f,
                    steps = 19
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("回复时自动引用原消息", modifier = Modifier.weight(1f))
                Switch(checked = isNeedReply, onCheckedChange = { isNeedReply = it })
            }

            OutlinedTextField(
                value = paramJson,
                onValueChange = { paramJson = it },
                label = { Text("采样参数 JSON (paramJson)") },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = mcpJson,
                onValueChange = { mcpJson = it },
                label = { Text("MCP 工具配置 JSON (mcpJson)") },
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            Button(
                enabled = !isSaving,
                onClick = {
                    onSave(
                        BotLlmConfig(
                            botId = botId,
                            isBigModel = if (enabled) 1 else 0,
                            llmId = 0,
                            llmName = llmName,
                            llmModelName = llmModelName.trim(),
                            llmBaseUrl = llmBaseUrl.trim(),
                            key = apiKey.trim(),
                            prompt = prompt.trim(),
                            paramJson = paramJson.trim().ifBlank { "{}" },
                            mcpJson = mcpJson.trim().ifBlank { "{\"mcpServers\":{}}" },
                            isNeedReply = if (isNeedReply) 1 else 0,
                            historyCount = historyCount
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("bot_llm_save_button")
            ) {
                Text(if (isSaving) "保存中..." else "保存大模型配置")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BotWsSubscribeMonitorSheet(
    botToken: String,
    onDismiss: () -> Unit
) {
    val client = remember { BotSubscribeClient() }
    val isConnected by client.isConnected.collectAsStateWithLifecycle()
    val statusMessage by client.statusMessage.collectAsStateWithLifecycle()
    val events = remember { mutableStateListOf<BotSubscribedEvent>() }

    LaunchedEffect(client) {
        client.events.collectLatest { event ->
            events.add(0, event)
            if (events.size > 50) {
                events.removeAt(events.lastIndex)
            }
        }
    }

    DisposableEffect(client) {
        onDispose { client.disconnect() }
    }

    ModalBottomSheet(
        onDismissRequest = {
            client.disconnect()
            onDismiss()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "机器人事件订阅长连接",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "接入 wss://ws.jwzhd.com/subscribe 实时接收机器人推送事件。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isConnected) "已连接" else "未连接",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    if (isConnected) {
                        OutlinedButton(onClick = { client.disconnect() }) { Text("断开") }
                    } else {
                        FilledTonalButton(
                            enabled = botToken.isNotBlank(),
                            onClick = { client.connect(botToken) },
                            modifier = Modifier.testTag("bot_ws_connect_button")
                        ) { Text("连接") }
                    }
                }
            }

            if (events.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isConnected) "等待实时事件推送…" else "点击「连接」开始监听机器人事件",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 8.dp)
                ) {
                    itemsIndexed(events, key = { idx, e -> "${e.timestampMs}_$idx" }) { _, evt ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = evt.eventType,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = formatWsTime(evt.timestampMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = evt.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatWsTime(ms: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(ms))
