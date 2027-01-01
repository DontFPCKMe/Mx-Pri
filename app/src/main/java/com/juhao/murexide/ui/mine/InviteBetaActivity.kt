package com.juhao.murexide.ui.mine

import android.content.Context
import android.content.Intent
import android.os.Build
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.juhao.murexide.datastore.AccountStorage
import com.juhao.murexide.repository.BetaInfoData
import com.juhao.murexide.repository.InviteProgressInfo
import com.juhao.murexide.repository.InviteRankBundle
import com.juhao.murexide.repository.InviteRecordItem
import com.juhao.murexide.repository.UserAccountExtrasRepository
import com.juhao.murexide.ui.components.AppLoadingIndicator
import com.juhao.murexide.ui.components.Avatar
import com.juhao.murexide.ui.components.CapsuleTabBar
import com.juhao.murexide.ui.components.SettingsGroupHeader
import com.juhao.murexide.ui.components.SettingsGroupSurface
import com.juhao.murexide.ui.components.StyledScaffold
import com.juhao.murexide.ui.icons.AppIcons
import com.juhao.murexide.ui.icons.AutoMirroredIcon
import com.juhao.murexide.ui.theme.MurexideTheme
import kotlinx.coroutines.launch

class InviteBetaActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val token = intent.getStringExtra(EXTRA_TOKEN).orEmpty()
        val myInviteCode = intent.getStringExtra(EXTRA_INVITE_CODE).orEmpty()

        setContent {
            MurexideTheme {
                InviteBetaScreen(
                    initialToken = token,
                    myInviteCode = myInviteCode,
                    onBack = { finish() }
                )
            }
        }
    }

    companion object {
        private const val EXTRA_TOKEN = "extra_token"
        private const val EXTRA_INVITE_CODE = "extra_invite_code"

        fun start(context: Context, token: String, myInviteCode: String = "") {
            context.startActivity(
                Intent(context, InviteBetaActivity::class.java).apply {
                    putExtra(EXTRA_TOKEN, token)
                    putExtra(EXTRA_INVITE_CODE, myInviteCode)
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InviteBetaScreen(
    initialToken: String,
    myInviteCode: String,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { UserAccountExtrasRepository() }
    val accountStorage = remember(context.applicationContext) {
        AccountStorage.getInstance(context.applicationContext)
    }

    var token by remember { mutableStateOf(initialToken) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0-邀请与进度, 1-内测申请
    var rankPeriod by remember { mutableIntStateOf(0) } // 0-周, 1-月, 2-总

    var isLoading by remember { mutableStateOf(true) }
    var isRefreshing by remember { mutableStateOf(false) }

    var progress by remember { mutableStateOf<InviteProgressInfo?>(null) }
    var rankBundle by remember { mutableStateOf(InviteRankBundle()) }
    var inviteList by remember { mutableStateOf<List<InviteRecordItem>>(emptyList()) }
    var inviteTotal by remember { mutableIntStateOf(0) }
    var betaInfo by remember { mutableStateOf<BetaInfoData?>(null) }

    var bindCodeInput by remember { mutableStateOf("") }
    var isBinding by remember { mutableStateOf(false) }

    var betaAge by remember { mutableStateOf("") }
    var betaDevice by remember { mutableStateOf("${Build.MANUFACTURER} ${Build.MODEL}") }
    var betaWhy by remember { mutableStateOf("") }
    var isApplyingBeta by remember { mutableStateOf(false) }

    suspend fun resolveToken(): String {
        if (token.isNotBlank()) return token
        token = accountStorage.getCurrentToken().orEmpty()
        return token
    }

    suspend fun loadData(refresh: Boolean = false) {
        val activeToken = resolveToken()
        if (activeToken.isBlank()) {
            isLoading = false
            isRefreshing = false
            return
        }
        if (refresh) isRefreshing = true else isLoading = true
        if (selectedTab == 0) {
            repository.getInviteProgress(activeToken).onSuccess { progress = it }
            repository.getInviteRank(activeToken).onSuccess { rankBundle = it }
            repository.getInviteList(activeToken).onSuccess { (list, total) ->
                inviteList = list
                inviteTotal = total
            }
        } else {
            repository.getBetaInfo(activeToken).onSuccess { betaInfo = it }
        }
        isLoading = false
        isRefreshing = false
    }

    LaunchedEffect(selectedTab) { loadData() }

    StyledScaffold(
        title = { Text("邀请与内测") },
        navigationIcon = {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("invite_beta_back_button")
            ) {
                AutoMirroredIcon(AppIcons.ArrowBack, contentDescription = "返回")
            }
        },
        extraContent = {
            CapsuleTabBar(
                tabs = listOf("邀请裂变", "内测计划"),
                selectedTabIndex = selectedTab,
                onTabSelected = { selectedTab = it },
                modifier = Modifier.padding(vertical = 8.dp)
            )
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { scope.launch { loadData(refresh = true) } },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (isLoading && progress == null && betaInfo == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AppLoadingIndicator()
                }
            } else if (selectedTab == 0) {
                val activeRank = when (rankPeriod) {
                    0 -> rankBundle.week
                    1 -> rankBundle.month
                    else -> rankBundle.total
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 32.dp)
                ) {
                    progress?.let { p ->
                        item {
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                shape = RoundedCornerShape(24.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                )
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = "全站公测邀请进度",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    val totalFrac = if (p.targetNumberTotal > 0L) {
                                        (p.currentNumberTotal.toFloat() / p.targetNumberTotal.toFloat()).coerceIn(0f, 1f)
                                    } else 0f
                                    Text(
                                        text = "累计进度：${p.currentNumberTotal} / ${p.targetNumberTotal}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    LinearProgressIndicator(
                                        progress = { totalFrac },
                                        modifier = Modifier.fillMaxWidth(),
                                        strokeCap = StrokeCap.Round
                                    )
                                    val dayFrac = if (p.targetNumberDay > 0L) {
                                        (p.currentNumberDay.toFloat() / p.targetNumberDay.toFloat()).coerceIn(0f, 1f)
                                    } else 0f
                                    Text(
                                        text = "今日进度：${p.currentNumberDay} / ${p.targetNumberDay}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    LinearProgressIndicator(
                                        progress = { dayFrac },
                                        modifier = Modifier.fillMaxWidth(),
                                        strokeCap = StrokeCap.Round
                                    )
                                }
                            }
                        }
                    }

                    item { SettingsGroupHeader("绑定好友邀请码") }
                    item {
                        SettingsGroupSurface(isTop = true, isBottom = true) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (myInviteCode.isNotBlank()) {
                                    Text(
                                        text = "我的邀请码：$myInviteCode",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                OutlinedTextField(
                                    value = bindCodeInput,
                                    onValueChange = { bindCodeInput = it },
                                    label = { Text("输入好友邀请码") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("invite_bind_code_input")
                                )
                                Button(
                                    onClick = {
                                        scope.launch {
                                            isBinding = true
                                            repository.bindInviteCode(resolveToken(), bindCodeInput)
                                                .onSuccess {
                                                    bindCodeInput = ""
                                                    Toast.makeText(context, "绑定邀请码成功", Toast.LENGTH_SHORT).show()
                                                    loadData(refresh = true)
                                                }
                                                .onFailure { e ->
                                                    Toast.makeText(context, e.message ?: "绑定失败", Toast.LENGTH_SHORT).show()
                                                }
                                            isBinding = false
                                        }
                                    },
                                    enabled = !isBinding && bindCodeInput.isNotBlank(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("invite_bind_confirm_button")
                                ) {
                                    Text(if (isBinding) "提交中..." else "确认绑定")
                                }
                            }
                        }
                    }

                    item { SettingsGroupHeader("邀请排行榜") }
                    item {
                        CapsuleTabBar(
                            tabs = listOf("周榜", "月榜", "总榜"),
                            selectedTabIndex = rankPeriod,
                            onTabSelected = { rankPeriod = it },
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }
                    if (activeRank.isEmpty()) {
                        item {
                            Text(
                                text = "暂无排行数据",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                            )
                        }
                    } else {
                        itemsIndexed(activeRank.take(20), key = { i, r -> "rk_${rankPeriod}_${r.userId}_$i" }) { idx, item ->
                            SettingsGroupSurface(
                                isTop = idx == 0,
                                isBottom = idx == activeRank.take(20).lastIndex
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "#${idx + 1}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.width(34.dp)
                                    )
                                    Avatar(url = item.avatarUrl, size = 38.dp)
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = item.nickname,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${item.count} 人",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    item { SettingsGroupHeader("我的邀请记录 ($inviteTotal)") }
                    if (inviteList.isEmpty()) {
                        item {
                            Text(
                                text = "你还没有成功邀请好友",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                            )
                        }
                    } else {
                        itemsIndexed(inviteList, key = { i, r -> "inv_${r.userId}_$i" }) { idx, item ->
                            SettingsGroupSurface(
                                isTop = idx == 0,
                                isBottom = idx == inviteList.lastIndex
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Avatar(url = item.avatarUrl, size = 40.dp)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(item.nickname, style = MaterialTheme.typography.bodyMedium)
                                        if (item.statusText.isNotBlank()) {
                                            Text(
                                                text = item.statusText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 32.dp)
                ) {
                    item {
                        val b = betaInfo
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            shape = RoundedCornerShape(24.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "内测资格状态",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = when {
                                        b == null -> "暂未获取内测状态"
                                        b.isBetaUser -> "你已是云湖内测成员"
                                        b.statusText.isNotBlank() -> b.statusText
                                        b.isQualified -> "已满足内测申请条件（连续在线 ${b.continuousOnlineDays} / ${b.requiredDays} 天）"
                                        else -> "连续在线 ${b.continuousOnlineDays} / ${b.requiredDays} 天后可获得更佳审核优先级"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    item { SettingsGroupHeader("提交内测申请") }
                    item {
                        SettingsGroupSurface(isTop = true, isBottom = true) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OutlinedTextField(
                                    value = betaAge,
                                    onValueChange = { betaAge = it },
                                    label = { Text("年龄") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("beta_age_input")
                                )
                                OutlinedTextField(
                                    value = betaDevice,
                                    onValueChange = { betaDevice = it },
                                    label = { Text("常用设备型号") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("beta_device_input")
                                )
                                OutlinedTextField(
                                    value = betaWhy,
                                    onValueChange = { betaWhy = it },
                                    label = { Text("申请理由") },
                                    minLines = 3,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("beta_why_input")
                                )
                                Button(
                                    onClick = {
                                        scope.launch {
                                            isApplyingBeta = true
                                            repository.applyBeta(resolveToken(), betaAge, betaDevice, betaWhy)
                                                .onSuccess {
                                                    Toast.makeText(context, "内测申请已提交", Toast.LENGTH_SHORT).show()
                                                    loadData(refresh = true)
                                                }
                                                .onFailure { e ->
                                                    Toast.makeText(context, e.message ?: "提交失败", Toast.LENGTH_SHORT).show()
                                                }
                                            isApplyingBeta = false
                                        }
                                    },
                                    enabled = !isApplyingBeta && betaAge.isNotBlank() && betaDevice.isNotBlank() && betaWhy.isNotBlank(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("beta_apply_submit_button")
                                ) {
                                    Text(if (isApplyingBeta) "提交中..." else "提交内测申请")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
