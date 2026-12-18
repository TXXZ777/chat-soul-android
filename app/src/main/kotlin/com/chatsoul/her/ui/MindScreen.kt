package com.chatsoul.her.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chatsoul.her.bridge.MindCard
import com.chatsoul.her.bridge.PythonRuntime
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MindScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mindCards by PythonRuntime.mindCards.collectAsState()
    val rawLogs by PythonRuntime.rawLogs.collectAsState()

    var tabIndex by remember { mutableIntStateOf(0) } // 0 = 心声卡片, 1 = 终端黑框
    var levelFilter by remember { mutableStateOf("ALL") }
    var autoScroll by remember { mutableStateOf(true) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                SegmentedButton(
                    selected = tabIndex == 0,
                    onClick = { tabIndex = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) { Text("心声卡片 (${mindCards.size})") }
                SegmentedButton(
                    selected = tabIndex == 1,
                    onClick = { tabIndex = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) { Text("运行日志") }
            }
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = { scope.launch { PythonRuntime.refreshAll(context) } }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "刷新心声与日志")
            }
        }

        if (tabIndex == 0) {
            if (mindCards.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("还没有这一轮的思考记录", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "启动引擎并在 QQ / Telegram / 本地试聊 发消息后，每轮的 💬听到、❤️感受、💭想法、⚠️顾虑、🔄未完 和发出的句子都会实时出现在这里。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            } else {
                val reversedCards = remember(mindCards) { mindCards.asReversed() }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(reversedCards, key = { idx, it -> "${idx}_${it.turnId}_${it.ts}" }) { idx, card ->
                        MindThoughtCard(card, isLatest = (idx == 0))
                    }
                }
            }
        } else {
            val filteredLogs = remember(rawLogs, levelFilter) {
                when (levelFilter) {
                    "WARN+" -> rawLogs.filter { it.level in setOf("WARNING", "WARN", "ERROR", "CRITICAL") }
                    "INFO+" -> rawLogs.filter { it.level != "DEBUG" }
                    else -> rawLogs
                }
            }
            val listState = rememberLazyListState()
            LaunchedEffect(
                filteredLogs.size,
                filteredLogs.lastOrNull()?.ts,
                filteredLogs.lastOrNull()?.text,
                autoScroll
            ) {
                if (autoScroll && filteredLogs.isNotEmpty()) {
                    listState.animateScrollToItem(filteredLogs.lastIndex)
                }
            }

            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("ALL" to "全部", "INFO+" to "INFO+", "WARN+" to "警告/错误").forEach { (k, label) ->
                    FilterChip(
                        selected = levelFilter == k,
                        onClick = { levelFilter = k },
                        label = { Text(label) }
                    )
                }
                FilterChip(
                    selected = autoScroll,
                    onClick = { autoScroll = !autoScroll },
                    label = { Text("自动滚底") }
                )
                IconButton(
                    onClick = {
                        val txt = filteredLogs.joinToString("\n") {
                            if (LOG_TS_REGEX.containsMatchIn(it.text)) it.text
                            else "${formatEpochShort(it.ts)} ${it.level.take(5).padEnd(5)} ${it.logger} | ${it.text}"
                        }
                        copyToClipboard(context, "终端日志", txt)
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = "复制日志", modifier = Modifier.size(18.dp))
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                val dark = isSystemInDarkTheme()
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(filteredLogs) { log ->
                        val isThoughtDetail = listOf("💬 ", "❤️ ", "💭 ", "⚠️ ", "🔄 ").any { log.text.contains(it) }
                        val isTurnLine = log.text.contains("回合：")
                        val isConnectedLine = log.text.contains("QQ 已连上") || log.text.contains("chat-soul 在线了：") || log.text.contains("在线了：")
                        val color = when {
                            log.level in setOf("ERROR", "CRITICAL") -> MaterialTheme.colorScheme.error
                            log.level in setOf("WARNING", "WARN") -> if (dark) Color(0xFFFFB74D) else Color(0xFFB26A00)
                            log.text.contains("| 发出：") || log.text.startsWith("发出：") -> if (dark) Color(0xFF81C784) else Color(0xFF1B5E20)
                            isThoughtDetail || isConnectedLine -> MaterialTheme.colorScheme.primary
                            log.text.contains("====") -> MaterialTheme.colorScheme.outline
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        val displayLine = if (LOG_TS_REGEX.containsMatchIn(log.text)) log.text
                        else "${formatEpochShort(log.ts)} ${log.level.take(5).padEnd(5)} ${log.logger} | ${log.text}"
                        Text(
                            text = displayLine,
                            color = color,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = if (isTurnLine || isConnectedLine) FontWeight.SemiBold else FontWeight.Normal,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
            }
        }
    }
}

private val LOG_TS_REGEX = Regex("""^\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}""")

@Composable
private fun MindThoughtCard(card: MindCard, isLatest: Boolean) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val actionText = when (card.action) {
                    "reply" -> "回复 ${if (card.n > 0) "${card.n} 条" else ""}".trim()
                    "wait" -> if (card.waitSeconds > 0) "等待 ${card.waitSeconds.toInt()}s" else "稍后再回"
                    "silent" -> "保持沉默"
                    else -> card.action
                }
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = when (card.action) {
                        "reply" -> MaterialTheme.colorScheme.primaryContainer
                        "silent" -> MaterialTheme.colorScheme.surfaceVariant
                        else -> MaterialTheme.colorScheme.secondaryContainer
                    }
                ) {
                    Text(
                        text = if (card.proactive) "主动 · $actionText" else "回合 · $actionText",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = formatEpochShort(card.ts),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
            }

            if (card.heard.isNotBlank()) {
                ThoughtRow("💬 听到", card.heard)
            }
            if (card.feel.label.isNotBlank()) {
                val feelDetail = buildString {
                    append(card.feel.label)
                    if (card.feel.cause.isNotBlank()) append(" (${card.feel.cause})")
                }
                ThoughtRow("❤️ 感受", feelDetail)
            }
            if (card.want.isNotBlank()) {
                ThoughtRow("💭 想法", card.want)
            }
            if (card.guard.isNotBlank()) {
                ThoughtRow("⚠️ 顾虑", card.guard)
            }
            if (card.openLoop.isNotBlank()) {
                ThoughtRow("🔄 未完", card.openLoop)
            }

            if (card.bubbles.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    card.bubbles.forEach { b ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "发出：${b.text}",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = formatTimeOnly(b.ts),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 8.dp)
                                )
                            }
                        }
                    }
                }
            } else if (!isLatest && card.action == "reply" && card.n > 0) {
                Text(
                    text = "本轮气泡未发出（可能因新消息插话而作废）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ThoughtRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(64.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f)
        )
    }
}
