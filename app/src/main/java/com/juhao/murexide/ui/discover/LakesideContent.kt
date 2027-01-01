package com.juhao.murexide.ui.discover

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.juhao.murexide.repository.LakesideBlockedPublisher
import com.juhao.murexide.repository.LakesideCard
import com.juhao.murexide.repository.LakesidePublishInput
import com.juhao.murexide.repository.LakesideRepository
import com.juhao.murexide.repository.LakesideSourceOption
import com.juhao.murexide.ui.community.ba.BaDetailActivity
import com.juhao.murexide.ui.community.detail.PostDetailActivity
import com.juhao.murexide.ui.components.AppLoadingIndicator
import com.juhao.murexide.ui.components.Avatar
import com.juhao.murexide.ui.components.CapsuleTabBar
import com.juhao.murexide.ui.components.EmptyPlaceholder
import com.juhao.murexide.ui.components.SettingsGroupSurface
import com.juhao.murexide.ui.conversationdetail.ConversationDetailActivity
import com.juhao.murexide.ui.icons.AppIcons
import com.juhao.murexide.utils.BrowserLauncher
import com.juhao.murexide.utils.UrlSchemeHandler
import com.juhao.murexide.utils.isYunhuImageUrl
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LakesideTabContent(
    token: String,
    contentPadding: PaddingValues
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { LakesideRepository() }

    var cards by remember { mutableStateOf<List<LakesideCard>>(emptyList()) }
    var nextCursor by remember { mutableStateOf("") }
    var hasMore by remember { mutableStateOf(false) }
    var keyword by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(true) }
    var isRefreshing by remember { mutableStateOf(false) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    var selectedCard by remember { mutableStateOf<LakesideCard?>(null) }
    var showMineSheet by remember { mutableStateOf(false) }
    var showComposeSheet by remember { mutableStateOf(false) }
    var editingCard by remember { mutableStateOf<LakesideCard?>(null) }
    var showBlacklistDialog by remember { mutableStateOf(false) }

    suspend fun loadFeed(refresh: Boolean = false, loadMore: Boolean = false) {
        if (token.isBlank()) {
            isLoading = false
            return
        }
        when {
            loadMore -> isLoadingMore = true
            refresh -> isRefreshing = true
            else -> isLoading = true
        }
        error = null
        val cursorArg = if (loadMore) nextCursor else ""
        repository.listCards(token = token, cursor = cursorArg, keyword = keyword.trim())
            .onSuccess { page ->
                cards = if (loadMore) {
                    (cards + page.list).distinctBy { it.id }
                } else {
                    page.list
                }
                nextCursor = page.nextCursor
                hasMore = page.hasMore && page.nextCursor.isNotBlank()
            }
            .onFailure { e ->
                error = e.message ?: "加载湖畔动态失败"
            }
        isLoading = false
        isRefreshing = false
        isLoadingMore = false
    }

    LaunchedEffect(token) { loadFeed() }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { scope.launch { loadFeed(refresh = true) } },
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = contentPadding
        ) {
            item(key = "lakeside_toolbar") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = keyword,
                            onValueChange = { keyword = it },
                            placeholder = { Text("搜索湖畔内容") },
                            singleLine = true,
                            trailingIcon = {
                                IconButton(
                                    onClick = { scope.launch { loadFeed(refresh = true) } },
                                    modifier = Modifier.testTag("lakeside_search_button")
                                ) {
                                    Icon(AppIcons.Search, contentDescription = "搜索")
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("lakeside_search_input")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = {
                                editingCard = null
                                showComposeSheet = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("lakeside_publish_button")
                        ) {
                            Icon(AppIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("发布")
                        }
                        OutlinedButton(
                            onClick = { showMineSheet = true },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("lakeside_mine_button")
                        ) { Text("我的湖畔") }
                        OutlinedButton(
                            onClick = { showBlacklistDialog = true },
                            modifier = Modifier.testTag("lakeside_blacklist_button")
                        ) { Text("屏蔽名单") }
                    }
                }
            }

            when {
                isLoading && cards.isEmpty() -> {
                    item(key = "lakeside_loading") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(260.dp),
                            contentAlignment = Alignment.Center
                        ) { AppLoadingIndicator() }
                    }
                }

                error != null && cards.isEmpty() -> {
                    item(key = "lakeside_error") {
                        EmptyPlaceholder(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            icon = AppIcons.Warning,
                            title = "加载失败",
                            subtitle = error,
                            primaryButton = {
                                Button(onClick = { scope.launch { loadFeed() } }) { Text("重试") }
                            }
                        )
                    }
                }

                cards.isEmpty() -> {
                    item(key = "lakeside_empty") {
                        EmptyPlaceholder(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            icon = AppIcons.Explore,
                            title = "暂无湖畔内容",
                            subtitle = "点击上方「发布」推荐你的群聊、吧、文章或应用"
                        )
                    }
                }

                else -> {
                    itemsIndexed(cards, key = { i, c -> "lk_${c.id}_$i" }) { _, card ->
                        LakesideCardItem(
                            card = card,
                            onClick = {
                                selectedCard = card
                                scope.launch {
                                    repository.getCardDetail(token, card.id)
                                        .onSuccess { detailed -> selectedCard = detailed }
                                }
                            }
                        )
                    }
                    if (hasMore) {
                        item(key = "lakeside_load_more") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                OutlinedButton(
                                    enabled = !isLoadingMore,
                                    onClick = { scope.launch { loadFeed(loadMore = true) } }
                                ) {
                                    Text(if (isLoadingMore) "加载中..." else "加载更多")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedCard?.let { card ->
        ModalBottomSheet(onDismissRequest = { selectedCard = null }) {
            LakesideDetailSheet(
                card = card,
                onOpenTarget = {
                    selectedCard = null
                    openLakesideTarget(context, card)
                },
                onBlockPublisher = {
                    val pid = card.publisherId
                    if (pid.isBlank()) {
                        Toast.makeText(context, "缺少发布者信息", Toast.LENGTH_SHORT).show()
                        return@LakesideDetailSheet
                    }
                    scope.launch {
                        repository.blockPublisher(token, pid, card.id)
                            .onSuccess {
                                cards = cards.filterNot { it.publisherId == pid }
                                selectedCard = null
                                Toast.makeText(context, "已屏蔽该发布者", Toast.LENGTH_SHORT).show()
                            }
                            .onFailure { e ->
                                Toast.makeText(context, e.message ?: "屏蔽失败", Toast.LENGTH_SHORT).show()
                            }
                    }
                }
            )
        }
    }

    if (showMineSheet) {
        ModalBottomSheet(onDismissRequest = { showMineSheet = false }) {
            LakesideMineSheet(
                token = token,
                repository = repository,
                onEditCard = { card ->
                    showMineSheet = false
                    editingCard = card
                    showComposeSheet = true
                },
                onOpenCard = { card ->
                    showMineSheet = false
                    openLakesideTarget(context, card)
                }
            )
        }
    }

    if (showComposeSheet) {
        ModalBottomSheet(onDismissRequest = { showComposeSheet = false }) {
            LakesideComposeSheet(
                token = token,
                repository = repository,
                initialCard = editingCard,
                onDone = {
                    showComposeSheet = false
                    editingCard = null
                    scope.launch { loadFeed(refresh = true) }
                }
            )
        }
    }

    if (showBlacklistDialog) {
        LakesideBlacklistDialog(
            token = token,
            repository = repository,
            onDismiss = { showBlacklistDialog = false }
        )
    }
}

@Composable
private fun LakesideCardItem(
    card: LakesideCard,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (card.bannerUrl.isNotBlank()) {
                AsyncImage(
                    model = lakesideImageRequest(context, card.bannerUrl),
                    contentDescription = card.displayTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .clip(RoundedCornerShape(16.dp))
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (card.iconUrl.isNotBlank()) {
                    Avatar(url = card.iconUrl, size = 44.dp)
                    Spacer(Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = card.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val typeLabel = lakesideTypeLabel(card.type)
                    val meta = buildString {
                        append(typeLabel)
                        if (card.publisherName.isNotBlank()) append(" · ${card.publisherName}")
                        if (card.memberCount > 0L) append(" · ${card.memberCount}")
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            val desc = card.caption.ifBlank { card.introduction }.ifBlank { card.description }
            if (desc.isNotBlank()) {
                Text(
                    text = desc,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun LakesideDetailSheet(
    card: LakesideCard,
    onOpenTarget: () -> Unit,
    onBlockPublisher: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (card.bannerUrl.isNotBlank()) {
            AsyncImage(
                model = lakesideImageRequest(context, card.bannerUrl),
                contentDescription = card.displayTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp)
                    .clip(RoundedCornerShape(18.dp))
            )
        }
        Text(
            text = card.displayTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "${lakesideTypeLabel(card.type)}${if (card.publisherName.isNotBlank()) " · 发布者：${card.publisherName}" else ""}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary
        )
        if (card.caption.isNotBlank()) {
            Text(card.caption, style = MaterialTheme.typography.bodyMedium)
        }
        if (card.introduction.isNotBlank() && card.introduction != card.caption) {
            Text(
                card.introduction,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (card.url.isNotBlank()) {
            Text(
                text = card.url,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onOpenTarget,
                modifier = Modifier.weight(1f)
            ) { Text("查看目标") }
            if (card.publisherId.isNotBlank()) {
                OutlinedButton(onClick = onBlockPublisher) { Text("屏蔽发布者") }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun LakesideMineSheet(
    token: String,
    repository: LakesideRepository,
    onEditCard: (LakesideCard) -> Unit,
    onOpenCard: (LakesideCard) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) } // 0-已发布, 1-审核中, 2-草稿
    var items by remember { mutableStateOf<List<LakesideCard>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }

    suspend fun loadMine() {
        isLoading = true
        repository.getMyCards(token, tab = tab)
            .onSuccess { items = it.list }
            .onFailure { Toast.makeText(context, it.message ?: "加载失败", Toast.LENGTH_SHORT).show() }
        isLoading = false
    }

    LaunchedEffect(tab) { loadMine() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 520.dp)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = "我的湖畔内容",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        CapsuleTabBar(
            tabs = listOf("已发布", "审核中", "草稿箱"),
            selectedTabIndex = tab,
            onTabSelected = { tab = it }
        )
        if (isLoading) {
            Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                AppLoadingIndicator()
            }
        } else if (items.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                Text("暂无内容", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f, fill = false),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(items, key = { i, c -> "mine_${tab}_${c.id}_$i" }) { idx, card ->
                    SettingsGroupSurface(isTop = idx == 0, isBottom = idx == items.lastIndex) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = card.displayTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (card.caption.isNotBlank()) {
                                Text(
                                    text = card.caption,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (card.rejectReason.isNotBlank()) {
                                Text(
                                    text = "驳回原因：${card.rejectReason}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { onEditCard(card) }) { Text("编辑") }
                                if (tab == 0) {
                                    TextButton(onClick = { onOpenCard(card) }) { Text("查看") }
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                repository.withdrawCard(token, card.id)
                                                    .onSuccess {
                                                        Toast.makeText(context, "已下架", Toast.LENGTH_SHORT).show()
                                                        loadMine()
                                                    }
                                                    .onFailure { Toast.makeText(context, it.message ?: "下架失败", Toast.LENGTH_SHORT).show() }
                                            }
                                        }
                                    ) { Text("下架", color = MaterialTheme.colorScheme.error) }
                                } else if (tab == 1) {
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                repository.cancelReview(token, card.id, card.reviewId)
                                                    .onSuccess {
                                                        Toast.makeText(context, "已取消审核", Toast.LENGTH_SHORT).show()
                                                        loadMine()
                                                    }
                                                    .onFailure { Toast.makeText(context, it.message ?: "取消失败", Toast.LENGTH_SHORT).show() }
                                            }
                                        }
                                    ) { Text("撤回审核", color = MaterialTheme.colorScheme.error) }
                                } else {
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                repository.deleteDraft(token, card.id)
                                                    .onSuccess {
                                                        Toast.makeText(context, "草稿已删除", Toast.LENGTH_SHORT).show()
                                                        loadMine()
                                                    }
                                                    .onFailure { Toast.makeText(context, it.message ?: "删除失败", Toast.LENGTH_SHORT).show() }
                                            }
                                        }
                                    ) { Text("删除草稿", color = MaterialTheme.colorScheme.error) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LakesideComposeSheet(
    token: String,
    repository: LakesideRepository,
    initialCard: LakesideCard?,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var type by remember { mutableIntStateOf(initialCard?.type ?: 1) } // 1-群,2-吧,3-文章,4-外部链接/应用
    var sourceId by remember { mutableStateOf(initialCard?.sourceId.orEmpty()) }
    var name by remember { mutableStateOf(initialCard?.title.orEmpty()) }
    var caption by remember { mutableStateOf(initialCard?.caption.orEmpty()) }
    var introduction by remember { mutableStateOf(initialCard?.introduction.orEmpty()) }
    var url by remember { mutableStateOf(initialCard?.url.orEmpty()) }
    var isSubmitting by remember { mutableStateOf(false) }

    var sourceOptions by remember { mutableStateOf<List<LakesideSourceOption>>(emptyList()) }
    var isLoadingSources by remember { mutableStateOf(false) }

    LaunchedEffect(type) {
        if (type in 1..3) {
            isLoadingSources = true
            val res = when (type) {
                1 -> repository.getOwnedGroups(token)
                2 -> repository.getOwnedBas(token)
                else -> repository.getOwnedPosts(token)
            }
            sourceOptions = res.getOrDefault(emptyList())
            isLoadingSources = false
        } else {
            sourceOptions = emptyList()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = if (initialCard == null) "发布湖畔推荐卡片" else "编辑湖畔卡片",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        CapsuleTabBar(
            tabs = listOf("群聊", "社区吧", "文章", "应用/网页"),
            selectedTabIndex = (type - 1).coerceIn(0, 3),
            onTabSelected = { type = it + 1 }
        )

        if (type in 1..3) {
            if (isLoadingSources) {
                Text("正在加载可选来源...", style = MaterialTheme.typography.bodySmall)
            } else if (sourceOptions.isNotEmpty()) {
                Text("选择来源：", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    sourceOptions.take(3).forEach { opt ->
                        AssistChip(
                            onClick = {
                                sourceId = opt.id
                                if (name.isBlank()) name = opt.name
                            },
                            label = {
                                Text(
                                    text = opt.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            }
            OutlinedTextField(
                value = sourceId,
                onValueChange = { sourceId = it },
                label = { Text("关联 ID (群ID / 吧ID / 文章ID)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("标题 / 名称") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = caption,
            onValueChange = { caption = it },
            label = { Text("推荐语 (Caption)") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = introduction,
            onValueChange = { introduction = it },
            label = { Text("详细介绍（可选）") },
            minLines = 2,
            modifier = Modifier.fillMaxWidth()
        )
        if (type == 4) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("目标链接 (https://...)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        val buildInput = {
            LakesidePublishInput(
                id = initialCard?.id.orEmpty(),
                type = type,
                sourceId = sourceId.trim(),
                caption = caption.trim(),
                name = name.trim(),
                introduction = introduction.trim(),
                url = url.trim()
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                enabled = !isSubmitting,
                onClick = {
                    scope.launch {
                        isSubmitting = true
                        repository.saveDraft(token, buildInput())
                            .onSuccess {
                                Toast.makeText(context, "草稿已保存", Toast.LENGTH_SHORT).show()
                                onDone()
                            }
                            .onFailure { Toast.makeText(context, it.message ?: "保存失败", Toast.LENGTH_SHORT).show() }
                        isSubmitting = false
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text("存为草稿") }

            Button(
                enabled = !isSubmitting && (caption.isNotBlank() || name.isNotBlank()),
                onClick = {
                    scope.launch {
                        isSubmitting = true
                        repository.publishCard(token, buildInput())
                            .onSuccess {
                                Toast.makeText(context, "已提交发布审核", Toast.LENGTH_SHORT).show()
                                onDone()
                            }
                            .onFailure { Toast.makeText(context, it.message ?: "发布失败", Toast.LENGTH_SHORT).show() }
                        isSubmitting = false
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text(if (isSubmitting) "提交中..." else "提交发布") }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun LakesideBlacklistDialog(
    token: String,
    repository: LakesideRepository,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<LakesideBlockedPublisher>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        repository.getBlackList(token)
            .onSuccess { list = it }
            .onFailure { Toast.makeText(context, it.message ?: "加载失败", Toast.LENGTH_SHORT).show() }
        isLoading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("湖畔已屏蔽发布者") },
        text = {
            if (isLoading) {
                Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                    AppLoadingIndicator()
                }
            } else if (list.isEmpty()) {
                Text("暂无已屏蔽的湖畔发布者", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(list, key = { it.publisherId }) { user ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Avatar(url = user.avatarUrl, size = 36.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = user.name,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        repository.unblockPublisher(token, user.publisherId)
                                            .onSuccess {
                                                list = list.filterNot { it.publisherId == user.publisherId }
                                                Toast.makeText(context, "已取消屏蔽", Toast.LENGTH_SHORT).show()
                                            }
                                            .onFailure { Toast.makeText(context, it.message ?: "操作失败", Toast.LENGTH_SHORT).show() }
                                    }
                                }
                            ) { Text("解除") }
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

private fun lakesideTypeLabel(type: Int): String = when (type) {
    1 -> "推荐群聊"
    2 -> "社区吧"
    3 -> "精选文章"
    4 -> "应用 / 网页"
    else -> "湖畔推荐"
}

private fun openLakesideTarget(context: Context, card: LakesideCard) {
    if (card.intent.isNotBlank() && UrlSchemeHandler.handle(context, card.intent)) return
    when (card.type) {
        1 -> if (card.sourceId.isNotBlank()) {
            ConversationDetailActivity.start(
                context = context,
                chatId = card.sourceId,
                chatType = 2,
                chatName = card.displayTitle,
                chatAvatar = card.iconUrl
            )
            return
        }
        2 -> card.sourceId.toIntOrNull()?.takeIf { it > 0 }?.let { baId ->
            BaDetailActivity.start(context, baId)
            return
        }
        3 -> card.sourceId.toIntOrNull()?.takeIf { it > 0 }?.let { postId ->
            PostDetailActivity.start(context, postId)
            return
        }
    }
    if (card.url.isNotBlank()) {
        if (!UrlSchemeHandler.handle(context, card.url)) {
            BrowserLauncher.open(context, card.url)
        }
    } else {
        Toast.makeText(context, "该卡片未提供可跳转目标", Toast.LENGTH_SHORT).show()
    }
}

private fun lakesideImageRequest(context: Context, url: String): ImageRequest {
    return ImageRequest.Builder(context)
        .data(url)
        .apply {
            if (isYunhuImageUrl(url)) {
                setHeader("Referer", "https://myapp.jwznb.com")
            }
        }
        .build()
}
