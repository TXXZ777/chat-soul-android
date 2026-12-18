package com.chatsoul.her.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.chatsoul.her.bridge.MemorySnapshot
import com.chatsoul.her.bridge.MetricsSnapshot
import com.chatsoul.her.bridge.PythonRuntime
import com.chatsoul.her.data.BackupManager
import kotlinx.coroutines.launch
import org.json.JSONObject

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoryScreen(onShowMessage: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var snapshot by remember { mutableStateOf(MemorySnapshot()) }
    var metricsSnap by remember { mutableStateOf(MetricsSnapshot()) }
    var subTab by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }

    var resetPreviewText by remember { mutableStateOf<String?>(null) }
    var resetPurgePersona by remember { mutableStateOf(false) }

    suspend fun reloadMemory() {
        snapshot = PythonRuntime.getMemorySnapshot()
        metricsSnap = PythonRuntime.getMetricsSnapshot()
    }

    LaunchedEffect(Unit) {
        reloadMemory()
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    val res = BackupManager.exportToUri(context, uri)
                    onShowMessage(res.message.ifBlank { res.error })
                } finally {
                    busy = false
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    val res = BackupManager.importFromUri(context, uri)
                    if (res.ok) reloadMemory()
                    onShowMessage(res.message.ifBlank { res.error })
                } finally {
                    busy = false
                }
            }
        }
    }

    val tabs = listOf("今日日程", "画像与关系", "记忆金字塔", "事实与笔记", "体检趋势")

    Column(modifier = Modifier.fillMaxSize()) {
        // 顶部快捷操作栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f)
            ) {
                AssistChip(
                    enabled = !busy,
                    onClick = { exportLauncher.launch("chat-soul-backup-${snapshot.day.ifBlank { "data" }}.zip") },
                    label = { Text("导出备份") },
                    leadingIcon = { Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
                AssistChip(
                    enabled = !busy,
                    onClick = { importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "application/json", "*/*")) },
                    label = { Text("导入旧库") },
                    leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
                AssistChip(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                val r = PythonRuntime.compactMemory(context)
                                if (r.ok) reloadMemory()
                                onShowMessage(r.message.ifBlank { r.error })
                            } finally {
                                busy = false
                            }
                        }
                    },
                    label = { Text("离线整理压缩") },
                    leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
                AssistChip(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        resetPurgePersona = false
                        scope.launch {
                            try {
                                val r = PythonRuntime.resetMemory(dryRun = true, purge = false)
                                if (!r.ok) {
                                    onShowMessage(r.error.ifBlank { "当前不可重置记忆" })
                                } else {
                                    val targetCount = r.raw.optJSONArray("targets")?.length() ?: 0
                                    val msgCount = r.raw.optInt("message_count", snapshot.messageCount)
                                    val cardDesc = r.raw.optString("persona", "")
                                    resetPreviewText = buildString {
                                        if (cardDesc.isNotBlank()) append("角色：$cardDesc\n")
                                        append("将清除消息：$msgCount 条\n")
                                        if (targetCount > 0) append("清理文件：$targetCount 项")
                                    }
                                }
                            } finally {
                                busy = false
                            }
                        }
                    },
                    label = { Text("清空记忆") },
                    leadingIcon = { Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
            }
            IconButton(
                enabled = !busy,
                onClick = { scope.launch { reloadMemory() } }
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = "刷新记忆")
            }
        }

        PrimaryScrollableTabRow(selectedTabIndex = subTab, edgePadding = 12.dp) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = subTab == index,
                    onClick = { subTab = index },
                    text = { Text(title) }
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (snapshot.totalStuck > 0) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "检测到 ${snapshot.totalStuck} 项日记/记忆归档卡在隔离状态（${(snapshot.stuckDays + snapshot.stuckBatches + snapshot.stuckArcs).joinToString("、")}）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            scope.launch {
                                val res = PythonRuntime.unstickJournals()
                                reloadMemory()
                                onShowMessage(res.message.ifBlank { res.error })
                            }
                        }) { Text("解除隔离") }
                    }
                }
            }

            when (subTab) {
                0 -> ScheduleTabContent(snapshot)
                1 -> RelationshipTabContent(snapshot)
                2 -> PyramidTabContent(snapshot)
                3 -> FactsTabContent(snapshot)
                4 -> MetricsTabContent(snapshot, metricsSnap)
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            // 记忆目录与数据库路径（低调非醒目呈现，点击复制）
            if (snapshot.dataDir.isNotBlank() || snapshot.dbPath.isNotBlank()) {
                val muted = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            copyToClipboard(
                                context,
                                "记忆目录路径",
                                snapshot.dbPath.ifBlank { snapshot.dataDir }
                            )
                        }
                        .padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (snapshot.dataDir.isNotBlank()) {
                        Text(
                            text = "记忆目录：${snapshot.dataDir}",
                            style = MaterialTheme.typography.labelSmall,
                            color = muted
                        )
                    }
                    if (snapshot.dbPath.isNotBlank()) {
                        Text(
                            text = "数据库位置：${snapshot.dbPath}（轻触复制）",
                            style = MaterialTheme.typography.labelSmall,
                            color = muted
                        )
                    }
                }
            }
        }
    }

    resetPreviewText?.let { preview ->
        fun updateResetPreview(nextPurge: Boolean) {
            resetPurgePersona = nextPurge
            scope.launch {
                val r = PythonRuntime.resetMemory(dryRun = true, purge = nextPurge)
                if (r.ok) {
                    val targetCount = r.raw.optJSONArray("targets")?.length() ?: 0
                    val msgCount = r.raw.optInt("message_count", snapshot.messageCount)
                    val cardDesc = r.raw.optString("persona", "")
                    resetPreviewText = buildString {
                        if (cardDesc.isNotBlank()) append("角色：$cardDesc\n")
                        append("将清除消息：$msgCount 条\n")
                        if (targetCount > 0) append("清理文件：$targetCount 项")
                    }
                }
            }
        }
        AlertDialog(
            onDismissRequest = { resetPreviewText = null },
            title = { Text("确认安全清空记忆？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(preview, style = MaterialTheme.typography.bodySmall)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { updateResetPreview(!resetPurgePersona) }
                    ) {
                        Checkbox(checked = resetPurgePersona, onCheckedChange = { updateResetPreview(it) })
                        Text("同时清理历史数据库副本 (--purge，保留人格卡)", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val purge = resetPurgePersona
                    resetPreviewText = null
                    busy = true
                    scope.launch {
                        try {
                            val res = PythonRuntime.resetMemory(dryRun = false, purge = purge)
                            reloadMemory()
                            onShowMessage(res.message.ifBlank { res.error })
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("确认清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { resetPreviewText = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ScheduleTabContent(snapshot: MemorySnapshot) {
    Text("日期：${snapshot.day.ifBlank { "尚未排表" }}", style = MaterialTheme.typography.titleSmall)
    if (snapshot.scheduleBlocks.isEmpty()) {
        Text(
            text = snapshot.scheduleRaw.ifBlank { "今日尚未生成日程，启动引擎后会自动规划。" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    } else {
        snapshot.scheduleBlocks.forEach { blk ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${blk.start} - ${blk.end}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(blk.activity, style = MaterialTheme.typography.bodyMedium)
                    if (blk.place.isNotBlank()) {
                        Text("地点：${blk.place}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (snapshot.events.isNotEmpty()) {
        Text("今日事件", style = MaterialTheme.typography.titleSmall)
        snapshot.events.forEach { ev ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(ev, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
            }
        }
    }
}

@Composable
private fun RelationshipTabContent(snapshot: MemorySnapshot) {
    val rel = snapshot.relationship
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("五维关系状态", style = MaterialTheme.typography.titleSmall)
            DimensionBar("亲近", rel.closeness)
            DimensionBar("信任", rel.trust)
            DimensionBar("舒服", rel.comfort)
            DimensionBar("好奇", rel.curiosity)
            DimensionBar("熟悉", rel.familiarity)
            if (rel.stageNote.isNotBlank()) {
                Text(rel.stageNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("chat-soul 对你的当前印象 (User Model)", style = MaterialTheme.typography.titleSmall)
            if (snapshot.userModelJson.length() == 0) {
                Text("暂无画像，聊过几轮后会自动更新。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(snapshot.userModelJson.toString(2), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun DimensionBar(label: String, value: Double) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(0.18f))
        LinearProgressIndicator(
            progress = { value.toFloat().coerceIn(0f, 1f) },
            gapSize = 0.dp,
            drawStopIndicator = {},
            modifier = Modifier
                .weight(0.65f)
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
        )
        Text("${(value * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(0.17f))
    }
}

@Composable
private fun PyramidTabContent(snapshot: MemorySnapshot) {
    JournalGroupCard("弧光记忆 (Arcs)", snapshot.arcs)
    JournalGroupCard("周记总结 (Weekly)", snapshot.weekly)
    JournalGroupCard("每日日记 (Diaries)", snapshot.diaries)
}

@Composable
private fun JournalGroupCard(title: String, items: List<JSONObject>) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("$title (${items.size})", style = MaterialTheme.typography.titleSmall)
            if (items.isEmpty()) {
                Text("暂无记录", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                items.forEach { obj ->
                    val spanStart = obj.optString("span_start", "")
                    val spanEnd = obj.optString("span_end", "")
                    val heading = when {
                        spanStart.isNotBlank() && spanEnd.isNotBlank() && spanStart != spanEnd -> "$spanStart ~ $spanEnd"
                        spanStart.isNotBlank() -> spanStart
                        else -> obj.optString("day", obj.optString("week", obj.optString("title", "")))
                    }
                    val body = obj.optString(
                        "content",
                        obj.optString("summary", obj.optString("text", obj.toString(2)))
                    )
                    if (heading.isNotBlank()) {
                        Text(heading, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Text(body, style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                }
            }
        }
    }
}

@Composable
private fun FactsTabContent(snapshot: MemorySnapshot) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("长期事实 (${snapshot.facts.size})", style = MaterialTheme.typography.titleSmall)
            if (snapshot.facts.isEmpty()) Text("暂无记录", style = MaterialTheme.typography.bodySmall)
            snapshot.facts.forEach { f ->
                val label = f.topic.ifBlank { f.kind }
                Text("• [$label] ${f.content}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("悬而未决 (${snapshot.openQuestions.size})", style = MaterialTheme.typography.titleSmall)
            if (snapshot.openQuestions.isEmpty()) Text("暂无记录", style = MaterialTheme.typography.bodySmall)
            snapshot.openQuestions.forEach { q ->
                Text("• ${q.content}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("高光片段 & 风格笔记", style = MaterialTheme.typography.titleSmall)
            snapshot.highlights.forEach { Text("★ $it", style = MaterialTheme.typography.bodySmall) }
            snapshot.styleNotes.forEach { Text("✍ $it", style = MaterialTheme.typography.bodySmall) }
            if (snapshot.highlights.isEmpty() && snapshot.styleNotes.isEmpty()) {
                Text("暂无记录", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun MetricsTabContent(snapshot: MemorySnapshot, metricsSnap: MetricsSnapshot) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("历史消息总计：${snapshot.messageCount} 条", style = MaterialTheme.typography.titleSmall)
            if (metricsSnap.overall.length() > 0) {
                val o = metricsSnap.overall
                val rows = listOf(
                    "chat-soul 发言总句数" to "${o.optInt("n", 0)} 条",
                    "统计回合数" to "${o.optInt("turns", 0)} 轮",
                    "单轮均发泡" to "${String.format("%.2f", o.optDouble("bubbles", 0.0))} 条",
                    "中位句长" to "${o.opt("median_len") ?: "-"} 字",
                    "提问率" to "${((o.optDouble("ask_rate", 0.0)) * 100).toInt()}%",
                    "句号率" to "${((o.optDouble("period_rate", 0.0)) * 100).toInt()}%",
                    "重复率" to "${String.format("%.1f", o.optDouble("repeat", 0.0) * 100)}%"
                )
                rows.forEach { (k, v) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(k, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(v, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    }
                }
            } else {
                Text("暂无说话特征统计数据。", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (metricsSnap.audits.isNotEmpty()) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("记忆写入审计统计", style = MaterialTheme.typography.titleSmall)
                metricsSnap.audits.forEach { (k, v) ->
                    Text("$k：$v 次", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
