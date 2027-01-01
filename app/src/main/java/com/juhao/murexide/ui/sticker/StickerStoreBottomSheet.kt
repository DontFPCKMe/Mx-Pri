package com.juhao.murexide.ui.sticker

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.juhao.murexide.data.StickerPack
import com.juhao.murexide.data.resolveStickerUrl
import com.juhao.murexide.repository.ExpressionRepository
import com.juhao.murexide.ui.components.AppLoadingIndicator
import com.juhao.murexide.ui.components.EmptyPlaceholder
import com.juhao.murexide.ui.icons.AppIcons
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StickerStoreBottomSheet(
    token: String,
    currentUserId: String = "",
    collectedPackIds: Set<Long>,
    onDismiss: () -> Unit,
    onPackAdded: (StickerPack) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { ExpressionRepository() }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var packs by remember { mutableStateOf<List<StickerPack>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var localAddedIds by remember(collectedPackIds) { mutableStateOf(collectedPackIds) }
    var addingPackIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

    fun fetchStore() {
        scope.launch {
            isLoading = true
            errorMessage = null
            repository.getRecommendedStickerPacks(token = token, page = 1, size = 30)
                .onSuccess { list ->
                    packs = list
                    isLoading = false
                }
                .onFailure { err ->
                    errorMessage = err.message ?: "加载表情商店失败"
                    isLoading = false
                }
        }
    }

    LaunchedEffect(token) {
        fetchStore()
    }

    val filteredPacks = remember(packs, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) packs else packs.filter { it.name.contains(q, ignoreCase = true) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "表情商店推荐",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "发现热门表情包并一键添加到面板",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { fetchStore() }, enabled = !isLoading) {
                    Icon(AppIcons.Refresh, contentDescription = "刷新推荐")
                }
            }

            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("筛选推荐表情包…") },
                leadingIcon = { Icon(AppIcons.Search, contentDescription = null) },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(AppIcons.Close, contentDescription = "清空")
                        }
                    }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(14.dp))

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        AppLoadingIndicator()
                    }
                }

                errorMessage != null && packs.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyPlaceholder(
                            icon = AppIcons.Mood,
                            title = "获取推荐失败",
                            subtitle = errorMessage,
                            primaryButton = {
                                Button(onClick = { fetchStore() }) { Text("重试") }
                            }
                        )
                    }
                }

                filteredPacks.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyPlaceholder(
                            icon = AppIcons.Mood,
                            title = if (searchQuery.isNotBlank()) "没有匹配的表情包" else "暂无推荐表情包"
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 480.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(filteredPacks, key = { it.id }) { pack ->
                            val isAdded = pack.id in localAddedIds
                            val isAdding = pack.id in addingPackIds

                            StickerStorePackCard(
                                pack = pack,
                                isAdded = isAdded,
                                isAdding = isAdding,
                                onCardClick = {
                                    StickerDetailActivity.start(
                                        context = context,
                                        packId = pack.id,
                                        token = token,
                                        currentUserId = currentUserId
                                    )
                                },
                                onAddClick = {
                                    if (isAdded || isAdding) return@StickerStorePackCard
                                    addingPackIds = addingPackIds + pack.id
                                    scope.launch {
                                        repository.addStickerPack(token, pack.id)
                                            .onSuccess {
                                                addingPackIds = addingPackIds - pack.id
                                                localAddedIds = localAddedIds + pack.id
                                                Toast.makeText(
                                                    context,
                                                    "已添加「${pack.name}」",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                                onPackAdded(pack)
                                            }
                                            .onFailure { err ->
                                                addingPackIds = addingPackIds - pack.id
                                                Toast.makeText(
                                                    context,
                                                    err.message ?: "添加失败",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                    }
                                },
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StickerStorePackCard(
    pack: StickerPack,
    isAdded: Boolean,
    isAdding: Boolean,
    onCardClick: () -> Unit,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onCardClick)
            .testTag("sticker_store_pack_${pack.id}"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pack.name.ifBlank { "未命名表情包" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val metaParts = buildList {
                        if (pack.stickerItems.isNotEmpty()) add("${pack.stickerItems.size} 个表情")
                        if (pack.userCount > 0) add("${pack.userCount} 人添加")
                    }
                    if (metaParts.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (isAdded) {
                    FilledTonalButton(
                        onClick = {},
                        enabled = false
                    ) {
                        Icon(AppIcons.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("已添加")
                    }
                } else {
                    Button(
                        onClick = onAddClick,
                        enabled = !isAdding,
                        modifier = Modifier.testTag("add_store_pack_btn_${pack.id}")
                    ) {
                        if (isAdding) {
                            AppLoadingIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("添加")
                        }
                    }
                }
            }

            if (pack.stickerItems.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pack.stickerItems.take(6).forEach { sticker ->
                        val resolvedUrl = resolveStickerUrl(sticker.url)
                        val request = remember(resolvedUrl) {
                            ImageRequest.Builder(context)
                                .data(resolvedUrl)
                                .apply {
                                    if (resolvedUrl.contains("jwznb.com")) {
                                        setHeader("Referer", "https://myapp.jwznb.com")
                                    }
                                }
                                .crossfade(true)
                                .build()
                        }
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            AsyncImage(
                                model = request,
                                contentDescription = sticker.name.ifBlank { pack.name },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(4.dp),
                                contentScale = ContentScale.Fit
                            )
                        }
                    }
                }
            }
        }
    }
}
