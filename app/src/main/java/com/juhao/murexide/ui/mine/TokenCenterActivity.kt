package com.juhao.murexide.ui.mine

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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.juhao.murexide.datastore.AccountStorage
import com.juhao.murexide.repository.CoinShopOrderItem
import com.juhao.murexide.repository.TokenAndVipRepository
import com.juhao.murexide.repository.TokenProductItem
import com.juhao.murexide.repository.TokenRecordItem
import com.juhao.murexide.repository.VipBenefitItem
import com.juhao.murexide.repository.VipProductItem
import com.juhao.murexide.ui.components.AppLoadingIndicator
import com.juhao.murexide.ui.components.Avatar
import com.juhao.murexide.ui.components.CapsuleTabBar
import com.juhao.murexide.ui.components.EmptyPlaceholder
import com.juhao.murexide.ui.components.SettingsGroupHeader
import com.juhao.murexide.ui.components.SettingsGroupSurface
import com.juhao.murexide.ui.components.StyledScaffold
import com.juhao.murexide.ui.icons.AppIcons
import com.juhao.murexide.ui.icons.AutoMirroredIcon
import com.juhao.murexide.ui.theme.MurexideTheme
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TokenCenterActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val token = intent.getStringExtra(EXTRA_TOKEN).orEmpty()
        val tokenCount = intent.getDoubleExtra(EXTRA_TOKEN_COUNT, 0.0)
        val isVip = intent.getBooleanExtra(EXTRA_IS_VIP, false)
        val initialTab = intent.getIntExtra(EXTRA_INITIAL_TAB, 0)

        setContent {
            MurexideTheme {
                TokenCenterScreen(
                    initialToken = token,
                    tokenCount = tokenCount,
                    isVip = isVip,
                    initialTab = initialTab,
                    onBack = { finish() }
                )
            }
        }
    }

    companion object {
        private const val EXTRA_TOKEN = "extra_token"
        private const val EXTRA_TOKEN_COUNT = "extra_token_count"
        private const val EXTRA_IS_VIP = "extra_is_vip"
        private const val EXTRA_INITIAL_TAB = "extra_initial_tab"

        fun start(
            context: Context,
            token: String,
            tokenCount: Double = 0.0,
            isVip: Boolean = false,
            initialTab: Int = 0
        ) {
            context.startActivity(
                Intent(context, TokenCenterActivity::class.java).apply {
                    putExtra(EXTRA_TOKEN, token)
                    putExtra(EXTRA_TOKEN_COUNT, tokenCount)
                    putExtra(EXTRA_IS_VIP, isVip)
                    putExtra(EXTRA_INITIAL_TAB, initialTab)
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TokenCenterScreen(
    initialToken: String,
    tokenCount: Double,
    isVip: Boolean,
    initialTab: Int,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val repository = remember { TokenAndVipRepository() }
    val accountStorage = remember(context.applicationContext) {
        AccountStorage.getInstance(context.applicationContext)
    }

    var token by remember { mutableStateOf(initialToken) }
    var selectedTab by remember { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var isLoading by remember { mutableStateOf(true) }
    var isRefreshing by remember { mutableStateOf(false) }

    var tokenProducts by remember { mutableStateOf<List<TokenProductItem>>(emptyList()) }
    var tokenRecords by remember { mutableStateOf<List<TokenRecordItem>>(emptyList()) }
    var vipBenefits by remember { mutableStateOf<List<VipBenefitItem>>(emptyList()) }
    var vipProducts by remember { mutableStateOf<List<VipProductItem>>(emptyList()) }
    var coinOrders by remember { mutableStateOf<List<CoinShopOrderItem>>(emptyList()) }

    var orderResultDialog by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingOrderSummary by remember { mutableStateOf<String?>(null) }

    suspend fun resolveToken(): String {
        if (token.isNotBlank()) return token
        token = accountStorage.getCurrentToken().orEmpty()
        return token
    }

    suspend fun loadCurrentTab(refresh: Boolean = false) {
        val activeToken = resolveToken()
        if (activeToken.isBlank()) {
            isLoading = false
            isRefreshing = false
            return
        }
        if (refresh) isRefreshing = true else isLoading = true
        when (selectedTab) {
            0 -> {
                repository.getTokenProducts(activeToken).onSuccess { tokenProducts = it }
                repository.getTokenRecords(activeToken).onSuccess { tokenRecords = it }
            }
            1 -> {
                repository.getVipBenefits(activeToken).onSuccess { vipBenefits = it }
                repository.getVipProducts(activeToken).onSuccess { vipProducts = it }
            }
            2 -> {
                repository.getCoinShopOrderList(activeToken).onSuccess { coinOrders = it }
            }
        }
        isLoading = false
        isRefreshing = false
    }

    LaunchedEffect(selectedTab) { loadCurrentTab() }

    val formattedTokens = remember(tokenCount) {
        NumberFormat.getNumberInstance().apply {
            minimumFractionDigits = 0
            maximumFractionDigits = 2
        }.format(tokenCount)
    }

    StyledScaffold(
        title = { Text("算力与会员中心") },
        navigationIcon = {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("token_center_back_button")
            ) {
                AutoMirroredIcon(AppIcons.ArrowBack, contentDescription = "返回")
            }
        },
        extraContent = {
            CapsuleTabBar(
                tabs = listOf("AI Token", "VIP 会员", "金币订单"),
                selectedTabIndex = selectedTab,
                onTabSelected = { selectedTab = it },
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { scope.launch { loadCurrentTab(refresh = true) } },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (isLoading && tokenProducts.isEmpty() && vipProducts.isEmpty() && coinOrders.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AppLoadingIndicator()
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 32.dp)
                ) {
                    when (selectedTab) {
                        0 -> {
                            item {
                                BalanceHeaderCard(
                                    title = "当前 AI Token 余额",
                                    value = formattedTokens,
                                    subtitle = "用于大模型机器人对话与智能能力消耗"
                                )
                            }
                            if (tokenProducts.isNotEmpty()) {
                                item { SettingsGroupHeader("算力套餐") }
                                itemsIndexed(tokenProducts, key = { _, p -> "tp_${p.id}" }) { idx, item ->
                                    SettingsGroupSurface(
                                        isTop = idx == 0,
                                        isBottom = idx == tokenProducts.lastIndex
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 20.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = item.name,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                if (item.description.isNotBlank()) {
                                                    Text(
                                                        text = item.description,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                if (item.count > 0L) {
                                                    Text(
                                                        text = "+${item.count} Token",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.width(12.dp))
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(
                                                    text = "¥${formatPrice(item.price)}",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                                if (item.priceOriginal > item.price) {
                                                    Text(
                                                        text = "¥${formatPrice(item.priceOriginal)}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        textDecoration = TextDecoration.LineThrough
                                                    )
                                                }
                                                Spacer(Modifier.height(6.dp))
                                                FilledTonalButton(
                                                    onClick = {
                                                        scope.launch {
                                                            val t = resolveToken()
                                                            repository.createTokenOrder(t, item.id)
                                                                .onSuccess { orderNo ->
                                                                    val payRes = repository.getTokenWeixinPayParams(
                                                                        t,
                                                                        orderNo,
                                                                        item.price,
                                                                        item.name
                                                                    )
                                                                    val detail = payRes.fold(
                                                                        onSuccess = { p ->
                                                                            "订单号：$orderNo\n商品：${item.name}\n金额：¥${formatPrice(item.price)}\n微信预付单：${p.prepayId.ifBlank { "已生成" }}"
                                                                        },
                                                                        onFailure = {
                                                                            "订单已创建：$orderNo\n请前往官方客户端完成支付。"
                                                                        }
                                                                    )
                                                                    pendingOrderSummary = orderNo
                                                                    orderResultDialog = "Token 订单已创建" to detail
                                                                }
                                                                .onFailure { e ->
                                                                    Toast.makeText(context, e.message ?: "下单失败", Toast.LENGTH_SHORT).show()
                                                                }
                                                        }
                                                    },
                                                    modifier = Modifier.testTag("token_order_btn_${item.id}")
                                                ) { Text("创建订单") }
                                            }
                                        }
                                    }
                                }
                            }

                            item { SettingsGroupHeader("Token 流水明细") }
                            if (tokenRecords.isEmpty()) {
                                item {
                                    EmptySectionHint("暂无 Token 消耗或充值记录")
                                }
                            } else {
                                itemsIndexed(tokenRecords, key = { i, _ -> "tr_$i" }) { idx, rec ->
                                    SettingsGroupSurface(
                                        isTop = idx == 0,
                                        isBottom = idx == tokenRecords.lastIndex
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 20.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = rec.reason,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                if (rec.createTime > 0L) {
                                                    Text(
                                                        text = formatCenterTime(rec.createTime),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                            val sign = if (rec.changeCount >= 0) "+" else ""
                                            Text(
                                                text = "$sign${rec.changeCount}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (rec.changeCount >= 0) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.error
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        1 -> {
                            item {
                                BalanceHeaderCard(
                                    title = "会员状态",
                                    value = if (isVip) "云湖 VIP 会员" else "普通用户",
                                    subtitle = "支持查询 VIP 权益、套餐及创建订单"
                                )
                            }
                            if (vipBenefits.isNotEmpty()) {
                                item { SettingsGroupHeader("VIP 专属权益") }
                                itemsIndexed(vipBenefits, key = { i, _ -> "vb_$i" }) { idx, b ->
                                    SettingsGroupSurface(
                                        isTop = idx == 0,
                                        isBottom = idx == vipBenefits.lastIndex
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 20.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = AppIcons.WorkspacePremium,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                            Spacer(Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = b.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                if (b.description.isNotBlank()) {
                                                    Text(
                                                        text = b.description,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            item { SettingsGroupHeader("VIP 套餐") }
                            if (vipProducts.isEmpty()) {
                                item { EmptySectionHint("暂未获取到 VIP 套餐") }
                            } else {
                                itemsIndexed(vipProducts, key = { _, p -> "vp_${p.id}" }) { idx, item ->
                                    SettingsGroupSurface(
                                        isTop = idx == 0,
                                        isBottom = idx == vipProducts.lastIndex
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 20.dp, vertical = 14.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = item.name,
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    if (item.description.isNotBlank()) {
                                                        Text(
                                                            text = item.description,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = "¥${formatPrice(item.price)}",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                FilledTonalButton(
                                                    onClick = {
                                                        scope.launch {
                                                            val t = resolveToken()
                                                            repository.createVipOrder(t, item.id, "alipay")
                                                                .onSuccess { orderNo ->
                                                                    val ali = repository.getVipAlipayParams(
                                                                        t, orderNo, item.price, item.name
                                                                    ).getOrNull()
                                                                    pendingOrderSummary = orderNo
                                                                    orderResultDialog = "VIP 支付宝订单已创建" to
                                                                        "订单号：$orderNo\n套餐：${item.name}\n金额：¥${formatPrice(item.price)}\n${if (!ali.isNullOrBlank()) "已拉取支付宝支付签名参数" else "请前往官方端完成支付"}"
                                                                }
                                                                .onFailure { e ->
                                                                    Toast.makeText(context, e.message ?: "下单失败", Toast.LENGTH_SHORT).show()
                                                                }
                                                        }
                                                    },
                                                    modifier = Modifier.weight(1f)
                                                ) { Text("支付宝下单") }
                                                OutlinedButton(
                                                    onClick = {
                                                        scope.launch {
                                                            val t = resolveToken()
                                                            repository.createVipOrder(t, item.id, "weixin")
                                                                .onSuccess { orderNo ->
                                                                    val wx = repository.getVipWeixinPayParams(
                                                                        t, orderNo, item.price, item.name
                                                                    ).getOrNull()
                                                                    pendingOrderSummary = orderNo
                                                                    orderResultDialog = "VIP 微信订单已创建" to
                                                                        "订单号：$orderNo\n套餐：${item.name}\n金额：¥${formatPrice(item.price)}\n预付单：${wx?.prepayId?.ifBlank { "已生成" } ?: "已创建"}"
                                                                }
                                                                .onFailure { e ->
                                                                    Toast.makeText(context, e.message ?: "下单失败", Toast.LENGTH_SHORT).show()
                                                                }
                                                        }
                                                    },
                                                    modifier = Modifier.weight(1f)
                                                ) { Text("微信下单") }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        2 -> {
                            item { SettingsGroupHeader("金币商城兑换记录") }
                            if (coinOrders.isEmpty()) {
                                item {
                                    EmptyPlaceholder(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 48.dp),
                                        icon = AppIcons.CardGiftcard,
                                        title = "暂无金币兑换记录",
                                        subtitle = "在金币商城兑换商品后会在这里显示订单明细"
                                    )
                                }
                            } else {
                                itemsIndexed(coinOrders, key = { i, o -> "co_${o.id}_$i" }) { idx, order ->
                                    SettingsGroupSurface(
                                        isTop = idx == 0,
                                        isBottom = idx == coinOrders.lastIndex
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 20.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (order.productImage.isNotBlank()) {
                                                Avatar(url = order.productImage, size = 46.dp)
                                                Spacer(Modifier.width(12.dp))
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = order.productName,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                val meta = buildString {
                                                    if (order.payTime > 0L) append(formatCenterTime(order.payTime))
                                                    if (order.statusText.isNotBlank()) {
                                                        if (isNotEmpty()) append(" · ")
                                                        append(order.statusText)
                                                    }
                                                }
                                                if (meta.isNotEmpty()) {
                                                    Text(
                                                        text = meta,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "${formatPrice(order.price)} 金币",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold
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

    orderResultDialog?.let { (title, message) ->
        AlertDialog(
            onDismissRequest = { orderResultDialog = null },
            title = { Text(title) },
            text = { Text(message) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val copyText = pendingOrderSummary.orEmpty().ifBlank { message }
                        scope.launch {
                            clipboard.setClipEntry(
                                ClipEntry(ClipData.newPlainText("order_no", copyText))
                            )
                        }
                        Toast.makeText(context, "已复制订单号", Toast.LENGTH_SHORT).show()
                        orderResultDialog = null
                    }
                ) { Text("复制订单号") }
            },
            dismissButton = {
                TextButton(onClick = { orderResultDialog = null }) { Text("关闭") }
            }
        )
    }
}

@Composable
private fun BalanceHeaderCard(title: String, value: String, subtitle: String) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
            )
        }
    }
}

@Composable
private fun EmptySectionHint(text: String) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(20.dp)
        )
    }
}

private fun formatPrice(price: Double): String =
    if (price % 1.0 == 0.0) price.toLong().toString() else String.format(Locale.US, "%.2f", price)

private fun formatCenterTime(ts: Long): String {
    val millis = if (ts < 10_000_000_000L) ts * 1000L else ts
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
}
