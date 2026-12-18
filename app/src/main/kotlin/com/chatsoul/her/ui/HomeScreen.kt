package com.chatsoul.her.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chatsoul.her.bridge.PythonRuntime
import com.chatsoul.her.data.SecretStore
import com.chatsoul.her.service.HerEngineService
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    onOpenLocalChat: () -> Unit,
    onOpenMind: () -> Unit,
    onOpenConfig: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by PythonRuntime.status.collectAsState()
    val initialized by PythonRuntime.initialized.collectAsState()
    val starting by PythonRuntime.starting.collectAsState()
    val stopping by PythonRuntime.stopping.collectAsState()
    val secretStore = remember { SecretStore(context) }

    var selectedMode by remember { mutableStateOf(secretStore.lastMode) }
    var busy by remember { mutableStateOf(false) }
    var showBanner by remember { mutableStateOf(true) }

    androidx.compose.runtime.LaunchedEffect(status.running, status.mode) {
        if (status.running && status.mode != "stopped") {
            selectedMode = status.mode
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 角色与运行态横幅
        ElevatedCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(
                                    if (status.running) Color(0xFF2E7D32)
                                    else MaterialTheme.colorScheme.outline
                                )
                        )
                        Text(
                            text = status.cardName.ifBlank { "chat-soul" },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Surface(
                            shape = RoundedCornerShape(99.dp),
                            color = if (status.running) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Text(
                                text = if (status.running) {
                                    if (status.paused) "${modeDisplayName(status.mode)} · 已暂停"
                                    else "${modeDisplayName(status.mode)} · 运行中"
                                } else "已停止",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    IconButton(onClick = { scope.launch { PythonRuntime.refreshAll(context) } }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新状态")
                    }
                }

                Text(
                    text = status.cardSummary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // 实时通道与状态药丸
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ChannelBadge("QQ 通道", status.qqConnected)
                    ChannelBadge("Telegram", status.tgConnected)
                    if (status.mock) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Text(
                                "Mock 模拟模式",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    if (status.pendingCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                "待发 ${status.pendingCount} 条",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (status.activity.isNotBlank() || status.mood.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (status.activity.isNotBlank()) {
                            Text(
                                text = "此刻：${status.activity}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "精力 ${(status.energy * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LinearProgressIndicator(
                                progress = { status.energy.toFloat().coerceIn(0f, 1f) },
                                gapSize = 0.dp,
                                drawStopIndicator = {},
                                modifier = Modifier
                                    .weight(1f)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        }
                        if (status.mood.isNotBlank()) {
                            Text(
                                text = "心情：${status.mood}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        if (status.error.isNotBlank()) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = status.error,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onOpenConfig) {
                        Text("去配置")
                    }
                }
            }
        }

        // 启动与通道控制卡片
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("运行通道与控制", style = MaterialTheme.typography.titleMedium)

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val modes = listOf(
                        "qq" to "QQ (OneBot)",
                        "telegram" to "Telegram",
                        "both" to "QQ + TG",
                        "local" to "本地试聊"
                    )
                    modes.forEach { (id, label) ->
                        FilterChip(
                            selected = selectedMode == id,
                            onClick = {
                                selectedMode = id
                                secretStore.lastMode = id
                            },
                            enabled = !status.running && !starting && !stopping && !busy,
                            label = { Text(label) }
                        )
                    }
                }

                if (!status.running) {
                    Text(
                        text = "提示：首次开启当天会先为 chat-soul 排今日日程（普通模型约 20~30 秒，思考型模型如 MiMo 约 2~3 分钟；当天后续重启秒开），请保持在后台或勿强杀。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!status.running) {
                        Button(
                            onClick = {
                                busy = true
                                secretStore.lastMode = selectedMode
                                val started = HerEngineService.start(context, selectedMode)
                                if (!started) {
                                    busy = false
                                    onShowMessage("系统限制后台启动前台服务，请重试或开启电池白名单")
                                } else {
                                    scope.launch {
                                        kotlinx.coroutines.delay(500)
                                        busy = false
                                    }
                                }
                            },
                            enabled = initialized && !starting && !stopping && !busy,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (starting || stopping || busy || !initialized) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    when {
                                        !initialized -> "初始化内核中…"
                                        stopping -> "正在停止…"
                                        starting -> "正在启动与排今日日程…"
                                        else -> "启动中…"
                                    }
                                )
                            } else {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("启动引擎")
                            }
                        }
                    } else {
                        Button(
                            onClick = {
                                busy = true
                                HerEngineService.stop(context)
                                scope.launch {
                                    kotlinx.coroutines.delay(400)
                                    busy = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error
                            ),
                            enabled = !stopping && !busy,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (stopping || busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("正在停止…")
                            } else {
                                Icon(Icons.Rounded.Stop, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("停止引擎")
                            }
                        }
                    }

                    OutlinedButton(onClick = onOpenLocalChat) {
                        Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("本地试聊")
                    }
                }

                if (status.running) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AssistChip(
                            onClick = {
                                scope.launch {
                                    val cmd = if (status.paused) "/resume" else "/pause"
                                    val r = PythonRuntime.runSilentCommand(cmd)
                                    onShowMessage(r.message.ifBlank { r.error.ifBlank { "已执行 $cmd" } })
                                }
                            },
                            label = { Text(if (status.paused) "恢复主动 (/resume)" else "暂停主动 (/pause)") },
                            leadingIcon = {
                                Icon(
                                    if (status.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                        AssistChip(
                            onClick = {
                                scope.launch {
                                    val r = PythonRuntime.runSilentCommand("/clearq")
                                    onShowMessage(r.message.ifBlank { r.error.ifBlank { "已清空待发" } })
                                }
                            },
                            label = { Text("清空待发 (/clearq)") },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.DeleteSweep,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                        if (status.mode == "local") {
                            AssistChip(
                                onClick = {
                                    scope.launch {
                                        val r = PythonRuntime.runSilentCommand("/force")
                                        onShowMessage(r.message.ifBlank { r.error.ifBlank { "已触发主动" } })
                                    }
                                },
                                label = { Text("触发主动 (/force)") },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            )
                        }
                        AssistChip(
                            onClick = onOpenMind,
                            label = { Text("看每轮心声") },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.Psychology,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                    }
                }
            }
        }

        // 启动摘要信息卡片（原生列表排版，无终端黑框）
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("引擎启动摘要", style = MaterialTheme.typography.titleSmall)
                    IconButton(
                        onClick = { showBanner = !showBanner },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            if (showBanner) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = "展开/收起"
                        )
                    }
                }
                AnimatedVisibility(visible = showBanner) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    ) {
                        EngineSummaryCardContent(
                            banner = status.banner,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EngineSummaryCardContent(
    banner: String,
    modifier: Modifier = Modifier
) {
    if (banner.isBlank()) {
        Text(
            text = "等待引擎加载摘要…",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier
        )
        return
    }
    val items = remember(banner) { parseSummaryLines(banner) }
    if (items.isEmpty()) {
        Text(
            text = banner.trim(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = modifier
        )
        return
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items.forEachIndexed { idx, entry ->
            if (idx > 0 && entry.first != null && items[idx - 1].first != null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
            }
            val label = entry.first
            val value = entry.second
            if (label == null) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(88.dp)
                    )
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

private val KNOWN_SUMMARY_KEY_REGEX = Regex(
    """^(模型|视觉模型|API Key|Telegram|主人 Chat ID|时区|数据库|回合管线|连发合并窗口|最多拆条|原话清理|心跳|主动调制|主动软参考|QQ 通道)\s+(.+)$"""
)

private fun parseSummaryLines(banner: String): List<Pair<String?, String>> {
    val out = mutableListOf<Pair<String?, String>>()
    for (raw in banner.lines()) {
        val line = raw.trim()
        if (line.isEmpty()) continue
        if (line.all { it == '=' || it == '-' }) continue

        // 拆开双栏展示的 “模型 xxx    视觉模型 yyy”
        if (line.startsWith("模型") && line.contains("视觉模型")) {
            val idx = line.indexOf("视觉模型")
            val left = line.substring(0, idx).trim()
            val right = line.substring(idx).trim()
            KNOWN_SUMMARY_KEY_REGEX.matchEntire(left)?.let { m ->
                out += m.groupValues[1] to m.groupValues[2].trim()
            }
            KNOWN_SUMMARY_KEY_REGEX.matchEntire(right)?.let { m ->
                out += m.groupValues[1] to m.groupValues[2].trim()
            }
            continue
        }

        val known = KNOWN_SUMMARY_KEY_REGEX.matchEntire(line)
        if (known != null) {
            out += known.groupValues[1] to known.groupValues[2].trim()
            continue
        }

        val colonIdx = line.indexOf('：')
        if (colonIdx in 1..16) {
            val k = line.substring(0, colonIdx).trim()
            val v = line.substring(colonIdx + 1).trim()
            if (v.isNotEmpty()) {
                out += k to v
                continue
            }
        }

        val multiSpace = line.split(Regex("""\s{2,}"""), limit = 2)
        if (multiSpace.size == 2) {
            out += multiSpace[0].trim() to multiSpace[1].trim()
        } else {
            out += null to line
        }
    }
    return out
}

@Composable
private fun ChannelBadge(label: String, connected: Boolean) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (connected) Color(0xFF1B5E20).copy(alpha = 0.14f)
        else MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (connected) Color(0xFF2E7D32) else MaterialTheme.colorScheme.outline)
            )
            Text(
                text = if (connected) "$label 已连" else "$label 未连",
                style = MaterialTheme.typography.labelSmall,
                color = if (connected) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
