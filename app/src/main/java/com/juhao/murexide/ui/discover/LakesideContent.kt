package com.juhao.murexide.ui.discover

import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlinx.coroutines.delay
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

    var selectedTab by remember { mutableIntStateOf(0) } // 0-推荐, 1-群聊, 2-文章/分区, 3-产品
    var excludeCommunity by remember { mutableStateOf(false) }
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
        repository.listCards(
            token = token,
            tab = selectedTab,
            cursor = cursorArg,
            keyword = keyword.trim(),
            excludeCommunity = excludeCommunity
        )
            .onSuccess { page ->
                cards = if (loadMore) {
                    (cards + page.list).distinctBy { it.id.ifBlank { "${it.type}_${it.sourceId}_${it.title}" } }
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

    LaunchedEffect(token, selectedTab, excludeCommunity) { loadFeed() }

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
                    CapsuleTabBar(
                        tabs = listOf("推荐", "群聊", "文章/分区", "产品"),
                        selectedTabIndex = selectedTab,
                        onTabSelected = { selectedTab = it },
                        modifier = Modifier.testTag("lakeside_category_tabs")
                    )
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
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    AnimatedVisibility(
                                        visible = keyword.isNotEmpty(),
                                        enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.8f),
                                        exit = fadeOut(tween(130)) + scaleOut(tween(130), targetScale = 0.8f)
                                    ) {
                                        IconButton(
                                            onClick = {
                                                keyword = ""
                                                scope.launch { loadFeed(refresh = true) }
                                            },
                                            modifier = Modifier.testTag("lakeside_search_clear_button")
                                        ) {
                                            Icon(AppIcons.Close, contentDescription = "清除搜索")
                                        }
                                    }
                                    IconButton(
                                        onClick = { scope.launch { loadFeed(refresh = true) } },
                                        modifier = Modifier.testTag("lakeside_search_button")
                                    ) {
                                        Icon(AppIcons.Search, contentDescription = "搜索")
                                    }
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("lakeside_search_input")
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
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
                    AnimatedVisibility(
                        visible = selectedTab == 0,
                        enter = expandVertically(spring(dampingRatio = 0.86f, stiffness = 420f)) +
                            fadeIn(tween(180)),
                        exit = shrinkVertically(tween(160)) + fadeOut(tween(140))
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = excludeCommunity,
                                onClick = { excludeCommunity = !excludeCommunity },
                                label = { Text("屏蔽社区内容") },
                                leadingIcon = if (excludeCommunity) {
                                    { Icon(AppIcons.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else null,
                                modifier = Modifier.testTag("lakeside_exclude_community_chip")
                            )
                        }
                    }
                }
            }

            when {
                isLoading && cards.isEmpty() -> {
                    item(key = "lakeside_loading") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(260.dp)
                                .animateItem(fadeInSpec = tween(180), fadeOutSpec = tween(160)),
                            contentAlignment = Alignment.Center
                        ) { AppLoadingIndicator() }
                    }
                }

                error != null && cards.isEmpty() -> {
                    item(key = "lakeside_error") {
                        EmptyPlaceholder(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp)
                                .animateItem(fadeInSpec = tween(220), fadeOutSpec = tween(160)),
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
                                .padding(vertical = 48.dp)
                                .animateItem(fadeInSpec = tween(220), fadeOutSpec = tween(160)),
                            icon = AppIcons.Explore,
                            title = "暂无湖畔内容",
                            subtitle = "点击上方「发布」推荐你的群聊、分区、文章或产品"
                        )
                    }
                }

                else -> {
                    itemsIndexed(cards, key = { i, c -> "lk_${selectedTab}_${c.id}_$i" }) { index, card ->
                        LakesideCardItem(
                            card = card,
                            staggerIndex = index,
                            modifier = Modifier.animateItem(
                                fadeInSpec = tween(220),
                                fadeOutSpec = tween(180),
                                placementSpec = spring(dampingRatio = 0.84f, stiffness = 360f)
                            ),
                            onClick = {
                                selectedCard = card
                                if (card.id.isNotBlank()) {
                                    scope.launch {
                                        repository.getCardDetail(token, card.id)
                                            .onSuccess { detailed -> selectedCard = detailed }
                                    }
                                }
                            },
                            onOpenBoard = { baId -> BaDetailActivity.start(context, baId) }
                        )
                    }
                    if (hasMore) {
                        item(key = "lakeside_load_more") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp)
                                    .animateItem(fadeInSpec = tween(180), fadeOutSpec = tween(160)),
                                contentAlignment = Alignment.Center
                            ) {
                                OutlinedButton(
                                    enabled = !isLoadingMore,
                                    onClick = { scope.launch { loadFeed(loadMore = true) } },
                                    modifier = Modifier.animateContentSize(
                                        animationSpec = spring(dampingRatio = 0.85f, stiffness = 400f)
                                    )
                                ) {
                                    AnimatedContent(
                                        targetState = isLoadingMore,
                                        transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
                                        label = "lakeside_load_more_btn"
                                    ) { loadingMore ->
                                        if (loadingMore) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                AppLoadingIndicator(Modifier.size(16.dp))
                                                Text("加载中...")
                                            }
                                        } else {
                                            Text("加载更多")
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

    selectedCard?.let { card ->
        ModalBottomSheet(onDismissRequest = { selectedCard = null }) {
            LakesideDetailSheet(
                card = card,
                onOpenTarget = {
                    selectedCard = null
                    openLakesideTarget(context, card)
                },
                onOpenBoard = { baId ->
                    selectedCard = null
                    BaDetailActivity.start(context, baId)
                },
                onOpenGroup = { groupId ->
                    selectedCard = null
                    ConversationDetailActivity.start(
                        context = context,
                        chatId = groupId,
                        chatType = 2,
                        chatName = card.displayTitle,
                        chatAvatar = card.iconUrl
                    )
                },
                onBlockPublisher = {
                    if (card.id.isBlank()) {
                        Toast.makeText(context, "该卡片无法屏蔽", Toast.LENGTH_SHORT).show()
                        return@LakesideDetailSheet
                    }
                    scope.launch {
                        repository.blockPublisher(token, card.id)
                            .onSuccess {
                                cards = if (card.publisherId.isNotBlank()) {
                                    cards.filterNot { it.publisherId == card.publisherId }
                                } else {
                                    cards.filterNot { it.id == card.id }
                                }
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
    staggerIndex: Int,
    onClick: () -> Unit,
    onOpenBoard: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.975f else 1f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 520f),
        label = "lakeside_card_press_scale"
    )
    val enterProgress = remember(card.id) { Animatable(0f) }
    LaunchedEffect(card.id) {
        val delayMs = (staggerIndex.coerceAtMost(5) * 32L)
        if (delayMs > 0L) delay(delayMs)
        enterProgress.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.82f, stiffness = 360f)
        )
    }

    Card(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .graphicsLayer {
                val p = enterProgress.value.coerceIn(0f, 1f)
                val combinedScale = (0.95f + 0.05f * p) * pressScale
                scaleX = combinedScale
                scaleY = combinedScale
                translationY = (1f - p) * 18.dp.toPx()
                alpha = p
            }
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (card.bannerUrl.isNotBlank() && card.coverMode != 2) {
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = card.displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (card.mine) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "我的",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    val meta = buildString {
                        append(lakesideTypeLabel(card.type))
                        if (card.type == 4 && card.intent in 1..4) {
                            append(" · ${lakesideIntentLabel(card.intent)}")
                        }
                        if (card.publisherName.isNotBlank()) append(" · ${card.publisherName}")
                        when (card.type) {
                            1 -> if (card.memberCount > 0L) append(" · ${card.memberCount} 人")
                            2 -> {
                                if (card.memberCount > 0L) append(" · ${card.memberCount} 关注")
                                if (card.postCount > 0L) append(" · ${card.postCount} 文章")
                            }
                            3 -> {
                                if (card.likeCount > 0L) append(" · ${card.likeCount} 赞")
                                if (card.commentCount > 0L) append(" · ${card.commentCount} 评")
                            }
                        }
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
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
            if (card.type == 4 && card.boardId > 0 && card.boardName.isNotBlank()) {
                AssistChip(
                    onClick = { onOpenBoard(card.boardId) },
                    label = {
                        Text(
                            text = "关联分区：${card.boardName}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(AppIcons.Forum, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                )
            }
        }
    }
}

@Composable
private fun LakesideDetailSheet(
    card: LakesideCard,
    onOpenTarget: () -> Unit,
    onOpenBoard: (Int) -> Unit,
    onOpenGroup: (String) -> Unit,
    onBlockPublisher: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .animateContentSize(animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f))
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
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (card.iconUrl.isNotBlank()) {
                Avatar(url = card.iconUrl, size = 48.dp)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = card.displayTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                val subtitle = buildString {
                    append(lakesideTypeLabel(card.type))
                    if (card.type == 4 && card.intent in 1..4) append(" · ${lakesideIntentLabel(card.intent)}")
                    if (card.publisherName.isNotBlank()) append(" · 发布者：${card.publisherName}")
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        if (card.caption.isNotBlank()) {
            Text(card.caption, style = MaterialTheme.typography.bodyMedium)
        }
        if (card.introduction.isNotBlank() && card.introduction != card.caption) {
            Text(
                card.introduction,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (card.description.isNotBlank() && card.description != card.introduction && card.description != card.caption) {
            Text(
                card.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (card.about.isNotBlank()) {
            Text(
                card.about,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (card.screenshots.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(card.screenshots) { shotUrl ->
                    AsyncImage(
                        model = lakesideImageRequest(context, shotUrl),
                        contentDescription = "产品截图",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(180.dp)
                            .height(110.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                }
            }
        }
        if (card.url.isNotBlank()) {
            Text(
                text = card.url,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        if (card.type == 4 && (card.boardId > 0 || card.linkedGroupId.isNotBlank())) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (card.boardId > 0) {
                    FilledTonalButton(
                        onClick = { onOpenBoard(card.boardId) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(card.boardName.ifBlank { "查看关联分区" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (card.linkedGroupId.isNotBlank()) {
                    FilledTonalButton(
                        onClick = { onOpenGroup(card.linkedGroupId) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("进入关联群聊", maxLines = 1)
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onOpenTarget,
                modifier = Modifier.weight(1f)
            ) { Text(if (card.type == 4 && card.url.isNotBlank()) "打开链接" else "查看目标") }
            if (!card.mine && card.id.isNotBlank()) {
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
    var selectedTab by remember { mutableIntStateOf(0) } // 0 -> api tab=1 (已发布/审核中), 1 -> api tab=2 (草稿箱)
    var items by remember { mutableStateOf<List<LakesideCard>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }

    suspend fun loadMine() {
        isLoading = true
        val apiTab = if (selectedTab == 0) 1 else 2
        repository.getMyCards(token, tab = apiTab)
            .onSuccess { items = it.list }
            .onFailure { Toast.makeText(context, it.message ?: "加载失败", Toast.LENGTH_SHORT).show() }
        isLoading = false
    }

    LaunchedEffect(selectedTab) { loadMine() }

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
            tabs = listOf("已发布 / 审核", "草稿箱"),
            selectedTabIndex = selectedTab,
            onTabSelected = { selectedTab = it }
        )
        AnimatedContent(
            targetState = Triple(selectedTab, isLoading, items.isEmpty()),
            transitionSpec = {
                val forward = targetState.first >= initialState.first
                if (targetState.first != initialState.first) {
                    val enterOffset: (Int) -> Int = { w -> if (forward) w / 6 else -w / 6 }
                    val exitOffset: (Int) -> Int = { w -> if (forward) -w / 8 else w / 8 }
                    (slideInHorizontally(tween(220, easing = FastOutSlowInEasing), enterOffset) +
                        fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(tween(180, easing = FastOutSlowInEasing), exitOffset) +
                            fadeOut(tween(150)))
                } else {
                    fadeIn(tween(180)) togetherWith fadeOut(tween(150))
                }
            },
            label = "lakeside_mine_content"
        ) { (_, loading, empty) ->
            if (loading) {
                Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                    AppLoadingIndicator()
                }
            } else if (empty) {
                Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    Text("暂无内容", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(items, key = { i, c -> "mine_${selectedTab}_${c.id}_$i" }) { idx, card ->
                        Box(
                            modifier = Modifier.animateItem(
                                fadeInSpec = tween(200),
                                fadeOutSpec = tween(180),
                                placementSpec = spring(dampingRatio = 0.85f, stiffness = 380f)
                            )
                        ) {
                            SettingsGroupSurface(isTop = idx == 0, isBottom = idx == items.lastIndex) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = card.displayTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                val statusBadge = card.reviewStatusText.ifBlank {
                                    when {
                                        selectedTab == 1 -> "草稿"
                                        card.reviewStatus == 1 -> "审核中"
                                        card.reviewStatus == 2 -> "已驳回"
                                        card.isPublished -> "已发布"
                                        else -> lakesideTypeLabel(card.type)
                                    }
                                }
                                Text(
                                    text = statusBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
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
                                if (selectedTab == 0) {
                                    TextButton(onClick = { onOpenCard(card) }) { Text("查看") }
                                    if (card.reviewStatus == 1 || card.reviewId.isNotBlank()) {
                                        TextButton(
                                            onClick = {
                                                scope.launch {
                                                    repository.cancelReview(token, card.id, card.reviewId)
                                                        .onSuccess {
                                                            Toast.makeText(context, "已撤回审核", Toast.LENGTH_SHORT).show()
                                                            loadMine()
                                                        }
                                                        .onFailure { Toast.makeText(context, it.message ?: "撤回失败", Toast.LENGTH_SHORT).show() }
                                                }
                                            }
                                        ) { Text("撤回审核", color = MaterialTheme.colorScheme.error) }
                                    }
                                    if (card.isPublished || card.reviewStatus != 1) {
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
                                    }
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

    var type by remember { mutableIntStateOf(initialCard?.type ?: 1) } // 1-群, 2-分区/吧, 3-文章, 4-产品
    var sourceId by remember { mutableStateOf(initialCard?.sourceId.orEmpty()) }
    var caption by remember { mutableStateOf(initialCard?.caption.orEmpty()) }
    var coverMode by remember { mutableIntStateOf(initialCard?.coverMode?.takeIf { it in 1..2 } ?: 1) }

    // Type 4 (产品) fields
    var name by remember { mutableStateOf(initialCard?.title.orEmpty()) }
    var introduction by remember { mutableStateOf(initialCard?.introduction.orEmpty()) }
    var description by remember { mutableStateOf(initialCard?.description.orEmpty()) }
    var url by remember { mutableStateOf(initialCard?.url.orEmpty()) }
    var intent by remember { mutableIntStateOf(initialCard?.intent?.takeIf { it in 1..4 } ?: 1) }
    var linkedGroupId by remember { mutableStateOf(initialCard?.linkedGroupId.orEmpty()) }
    var linkedBaIdText by remember {
        mutableStateOf(initialCard?.linkedBaId?.takeIf { it > 0 }?.toString().orEmpty())
    }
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
            .animateContentSize(animationSpec = spring(dampingRatio = 0.85f, stiffness = 380f))
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = if (initialCard == null) "发布湖畔推荐卡片" else "编辑湖畔卡片",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        CapsuleTabBar(
            tabs = listOf("群聊", "分区", "文章", "产品"),
            selectedTabIndex = (type - 1).coerceIn(0, 3),
            onTabSelected = { type = it + 1 }
        )

        AnimatedContent(
            targetState = type in 1..3,
            transitionSpec = {
                (fadeIn(tween(200)) + expandVertically(spring(dampingRatio = 0.88f, stiffness = 400f))) togetherWith
                    (fadeOut(tween(150)) + shrinkVertically(tween(160)))
            },
            label = "lakeside_compose_mode"
        ) { isSourceType ->
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isSourceType) {
                    AnimatedVisibility(
                        visible = isLoadingSources || sourceOptions.isNotEmpty(),
                        enter = expandVertically(spring(dampingRatio = 0.86f, stiffness = 420f)) + fadeIn(tween(180)),
                        exit = shrinkVertically(tween(150)) + fadeOut(tween(130))
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (isLoadingSources) {
                                Text("正在加载可选来源...", style = MaterialTheme.typography.bodySmall)
                            } else if (sourceOptions.isNotEmpty()) {
                                Text("选择来源：", style = MaterialTheme.typography.labelMedium)
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(sourceOptions, key = { "${it.type}_${it.id}" }) { opt ->
                                        FilterChip(
                                            selected = sourceId == opt.id,
                                            onClick = {
                                                sourceId = opt.id
                                                if (caption.isBlank() && opt.subtitle.isNotBlank()) {
                                                    caption = opt.subtitle.take(80)
                                                }
                                            },
                                            label = {
                                                Text(
                                                    text = opt.name,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            },
                                            modifier = Modifier.animateItem()
                                        )
                                    }
                                }
                            }
                        }
                    }
            OutlinedTextField(
                value = sourceId,
                onValueChange = { sourceId = it },
                label = {
                    Text(
                        when (type) {
                            1 -> "群聊 ID"
                            2 -> "分区（吧）ID"
                            else -> "文章 ID"
                        }
                    )
                },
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("封面模式：", style = MaterialTheme.typography.labelMedium)
                FilterChip(
                    selected = coverMode == 1,
                    onClick = { coverMode = 1 },
                    label = { Text("图文封面") }
                )
                FilterChip(
                    selected = coverMode == 2,
                    onClick = { coverMode = 2 },
                    label = { Text("无封面标题") }
                )
            }
        } else {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("产品名称") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text("发布意图：", style = MaterialTheme.typography.labelMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(1, 2, 3, 4)) { intentVal ->
                    FilterChip(
                        selected = intent == intentVal,
                        onClick = { intent = intentVal },
                        label = { Text(lakesideIntentLabel(intentVal)) }
                    )
                }
            }
            OutlinedTextField(
                value = introduction,
                onValueChange = { introduction = it },
                label = { Text("一句话简介") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("产品详细介绍") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("产品链接 (https://...，可选)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = linkedGroupId,
                    onValueChange = { linkedGroupId = it },
                    label = { Text("关联群 ID（可选）") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = linkedBaIdText,
                    onValueChange = { linkedBaIdText = it.filter(Char::isDigit) },
                    label = { Text("关联分区 ID（可选）") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }
            }
        }

        val buildInput = {
            LakesidePublishInput(
                id = initialCard?.id.orEmpty(),
                type = type,
                sourceId = if (type in 1..3) sourceId.trim() else "",
                caption = caption.trim(),
                coverMode = coverMode,
                name = name.trim(),
                introduction = introduction.trim(),
                description = description.trim(),
                url = url.trim(),
                intent = intent,
                icon = initialCard?.iconUrl.orEmpty(),
                banner = initialCard?.bannerUrl.orEmpty(),
                screenshots = initialCard?.screenshots.orEmpty(),
                groupId = linkedGroupId.trim(),
                baId = linkedBaIdText.toIntOrNull() ?: 0
            )
        }

        val canPublish = if (type in 1..3) {
            sourceId.isNotBlank()
        } else {
            name.isNotBlank()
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
                enabled = !isSubmitting && canPublish,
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
            AnimatedContent(
                targetState = Pair(isLoading, list.isEmpty()),
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
                label = "lakeside_blacklist_state"
            ) { (loading, empty) ->
                if (loading) {
                    Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                        AppLoadingIndicator()
                    }
                } else if (empty) {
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
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem(
                                        fadeInSpec = tween(180),
                                        fadeOutSpec = tween(160),
                                        placementSpec = spring(dampingRatio = 0.85f, stiffness = 380f)
                                    ),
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
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

private fun lakesideTypeLabel(type: Int): String = when (type) {
    1 -> "推荐群聊"
    2 -> "社区分区"
    3 -> "精选文章"
    4 -> "产品推荐"
    else -> "湖畔推荐"
}

private fun lakesideIntentLabel(intent: Int): String = when (intent) {
    1 -> "分享作品"
    2 -> "招募内测"
    3 -> "寻找合作"
    4 -> "征集反馈"
    else -> "产品推荐"
}

private fun openLakesideTarget(context: Context, card: LakesideCard) {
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
        return
    }
    if (card.linkedGroupId.isNotBlank()) {
        ConversationDetailActivity.start(
            context = context,
            chatId = card.linkedGroupId,
            chatType = 2,
            chatName = card.displayTitle,
            chatAvatar = card.iconUrl
        )
        return
    }
    if (card.boardId > 0) {
        BaDetailActivity.start(context, card.boardId)
        return
    }
    Toast.makeText(context, "该卡片未提供可跳转目标", Toast.LENGTH_SHORT).show()
}

private fun lakesideImageRequest(context: Context, url: String): ImageRequest {
    return ImageRequest.Builder(context)
        .data(url)
        .crossfade(260)
        .apply {
            if (isYunhuImageUrl(url)) {
                setHeader("Referer", "https://myapp.jwznb.com")
            }
        }
        .build()
}
