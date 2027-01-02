package com.juhao.murexide.ui.chat.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.juhao.murexide.repository.LinkPreviewData
import com.juhao.murexide.repository.LinkPreviewRepository
import com.juhao.murexide.ui.icons.AppIcons
import com.juhao.murexide.ui.theme.UiState
import com.juhao.murexide.utils.BrowserLauncher

@Composable
internal fun MessageLinkPreviewSection(
    content: String,
    isMarkdown: Boolean,
    isMine: Boolean,
    hideImages: Boolean,
    isSelectionMode: Boolean,
    onSelectionClick: () -> Unit,
    bottomClearance: Dp = 16.dp,
    modifier: Modifier = Modifier
) {
    val enabled by UiState.linkPreviewEnabled
    if (!enabled) return

    val urls = remember(content, isMarkdown) {
        LinkPreviewRepository.extractPreviewableLinks(
            text = content,
            isMarkdown = isMarkdown,
            maxLinks = 2
        )
    }
    if (urls.isEmpty()) return

    val context = LocalContext.current
    val resolvedPreviews = remember(urls) {
        mutableStateMapOf<String, LinkPreviewData?>().apply {
            urls.forEach { url ->
                if (LinkPreviewRepository.isCached(url)) {
                    put(url, LinkPreviewRepository.getCached(url))
                }
            }
        }
    }

    urls.forEach { url ->
        LaunchedEffect(url) {
            if (!resolvedPreviews.containsKey(url)) {
                resolvedPreviews[url] = LinkPreviewRepository.resolvePreview(context, url)
            }
        }
    }

    val visiblePreviews = urls.mapNotNull { url -> resolvedPreviews[url] }

    AnimatedVisibility(
        visible = visiblePreviews.isNotEmpty(),
        enter = fadeIn(tween(180)) + expandVertically(tween(200)),
        exit = fadeOut(tween(120)) + shrinkVertically(tween(150))
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(top = 6.dp, bottom = bottomClearance),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            visiblePreviews.forEach { data ->
                LinkPreviewCard(
                    data = data,
                    isMine = isMine,
                    hideImages = hideImages,
                    onClick = {
                        if (isSelectionMode) {
                            onSelectionClick()
                        } else {
                            BrowserLauncher.open(context, data.resolvedUrl)
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun LinkPreviewCard(
    data: LinkPreviewData,
    isMine: Boolean,
    hideImages: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val accentColor = if (data.isYunhuNative) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.tertiary
    }
    val containerColor = if (isMine) {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.62f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.68f)
    }
    val borderColor = if (data.isYunhuNative) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(0.75.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .testTag("link_preview_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .fillMaxHeight()
                    .background(accentColor)
            )

            Row(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    // Site header row
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (!hideImages && !data.faviconUrl.isNullOrBlank() && !data.isYunhuNative) {
                            AsyncImage(
                                model = remember(data.faviconUrl) {
                                    ImageRequest.Builder(context)
                                        .data(data.faviconUrl)
                                        .crossfade(true)
                                        .build()
                                },
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        } else {
                            Icon(
                                imageVector = if (data.isYunhuNative) AppIcons.Explore else AppIcons.Link,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(14.dp)
                            )
                        }

                        Text(
                            text = data.siteName.ifBlank { "外部链接" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )

                        if (!data.badgeLabel.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = accentColor.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = data.badgeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accentColor,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = data.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (data.description.isNotBlank()) {
                        Text(
                            text = data.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!hideImages && !data.imageUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = remember(data.imageUrl) {
                            ImageRequest.Builder(context)
                                .data(data.imageUrl)
                                .crossfade(true)
                                .build()
                        },
                        contentDescription = data.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainer)
                    )
                }
            }
        }
    }
}
