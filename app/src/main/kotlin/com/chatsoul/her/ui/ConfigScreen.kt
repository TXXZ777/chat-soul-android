package com.chatsoul.her.ui

import android.app.AlarmManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.chatsoul.her.bridge.AppConfig
import com.chatsoul.her.bridge.CheckResult
import com.chatsoul.her.bridge.PythonRuntime
import com.chatsoul.her.data.SecretStore
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConfigScreen(onShowMessage: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val secretStore = remember { SecretStore(context) }

    var cfg by remember { mutableStateOf(AppConfig()) }
    var apiKey by remember { mutableStateOf(secretStore.apiKey) }
    var qqToken by remember { mutableStateOf(secretStore.qqToken) }
    var botToken by remember { mutableStateOf(secretStore.botToken) }
    var bootAutostart by remember { mutableStateOf(secretStore.bootAutostart) }

    var showApiKey by remember { mutableStateOf(false) }
    var showQqToken by remember { mutableStateOf(false) }
    var showBotToken by remember { mutableStateOf(false) }

    var ownerChatIdText by remember { mutableStateOf("0") }
    var rolloverText by remember { mutableStateOf("4.0") }
    var debounceMinText by remember { mutableStateOf("5.5") }
    var debounceMaxText by remember { mutableStateOf("6.5") }
    var maxBubblesText by remember { mutableStateOf("99") }
    var maxTokensText by remember { mutableStateOf("3000") }

    var busy by remember { mutableStateOf(false) }
    var configLoaded by remember { mutableStateOf(false) }
    var checkResult by remember { mutableStateOf<CheckResult?>(null) }
    var showQqGuide by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val loaded = PythonRuntime.getConfig()
        cfg = loaded
        ownerChatIdText = loaded.ownerChatId.toString()
        rolloverText = loaded.dayRolloverHour.toString()
        debounceMinText = loaded.debounceMin.toString()
        debounceMaxText = loaded.debounceMax.toString()
        maxBubblesText = loaded.maxBubbles.toString()
        maxTokensText = (if (loaded.maxTokens > 0) loaded.maxTokens else 3000).toString()
        configLoaded = true
    }

    suspend fun persistCurrentConfig(): Boolean {
        val qqSelfTrim = cfg.qqSelfId.trim()
        val qqOwnerTrim = cfg.qqOwnerId.trim()
        if ((qqSelfTrim.isNotEmpty() && qqSelfTrim.toLongOrNull() == null) ||
            (qqOwnerTrim.isNotEmpty() && qqOwnerTrim.toLongOrNull() == null)
        ) {
            onShowMessage("QQ 号必须为纯数字")
            return false
        }
        val rawMaxTokens = maxTokensText.trim().toIntOrNull()
        val resolvedMaxTokens = when {
            rawMaxTokens == null || rawMaxTokens <= 0 -> {
                maxTokensText = "3000"
                3000
            }
            rawMaxTokens < 100 -> {
                onShowMessage("最大输出 Token 不能小于 100")
                return false
            }
            else -> rawMaxTokens
        }
        val ownerChatIdStr = ownerChatIdText.trim()
        val parsedOwnerChatId = if (ownerChatIdStr.isEmpty()) 0L else ownerChatIdStr.toLongOrNull()
        if (parsedOwnerChatId == null) {
            onShowMessage("主人 Chat ID 必须为纯数字（或留空填 0）")
            return false
        }
        val parsedRollover = rolloverText.trim().toDoubleOrNull()
        if (parsedRollover == null || parsedRollover !in 0.0..12.0) {
            onShowMessage("跨日时刻请输入 0~12 之间的数字（如 4.0）")
            return false
        }
        val parsedDebMin = debounceMinText.trim().toDoubleOrNull()
        val parsedDebMax = debounceMaxText.trim().toDoubleOrNull()
        if (parsedDebMin == null || parsedDebMax == null || parsedDebMin < 0.0 || parsedDebMax < parsedDebMin) {
            onShowMessage("合批窗口格式无效，需满足 0 ≤ 最短 ≤ 最长")
            return false
        }
        val parsedMaxBubbles = maxBubblesText.trim().toIntOrNull()
        if (parsedMaxBubbles == null || parsedMaxBubbles !in 1..999) {
            onShowMessage("最多拆条请输入 1~999 之间的整数")
            return false
        }
        if (!secretStore.saveAllSecrets(apiKey, qqToken, botToken)) {
            onShowMessage("系统密钥库加密失败，API Key / Token 未能保存，请重试或重启手机")
            return false
        }
        secretStore.bootAutostart = bootAutostart
        val updated = cfg.copy(
            qqSelfId = qqSelfTrim,
            qqOwnerId = qqOwnerTrim,
            ownerChatId = parsedOwnerChatId,
            dayRolloverHour = parsedRollover,
            debounceMin = parsedDebMin,
            debounceMax = parsedDebMax,
            maxBubbles = parsedMaxBubbles,
            maxTokens = resolvedMaxTokens
        )
        cfg = updated
        val res = PythonRuntime.saveConfig(updated)
        if (res.ok) {
            val parts = mutableListOf(res.message.ifBlank { "配置已保存" })
            if (PythonRuntime.status.value.running) {
                parts.add("（重启引擎后生效）")
            }
            val baseLower = updated.baseUrl.trim().lowercase()
            if (baseLower.startsWith("http://")) {
                val host = runCatching { Uri.parse(baseLower).host.orEmpty() }.getOrDefault("")
                val isLocal = host == "localhost" ||
                    host == "127.0.0.1" ||
                    host.startsWith("10.") ||
                    host.startsWith("192.168.") ||
                    host.matches(Regex("^172\\.(1[6-9]|2\\d|3[0-1])\\..*"))
                if (!isLocal) {
                    parts.add("；提示：当前 Base URL 使用明文 HTTP，建议改用 HTTPS")
                }
            }
            onShowMessage(parts.joinToString(""))
        } else {
            onShowMessage(res.message.ifBlank { res.error })
        }
        return res.ok
    }

    fun runCheckTarget(target: String) {
        busy = true
        scope.launch {
            try {
                if (persistCurrentConfig()) {
                    checkResult = PythonRuntime.runCheck(context, target)
                }
            } finally {
                busy = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (secretStore.decryptFailed) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "检测到已保存的 API Key / Token 无法解密（可能是恢复备份、更换设备或系统密钥失效），请重新填写并点「保存全部配置」。",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // 大模型 API
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("大模型与视觉 API", style = MaterialTheme.typography.titleMedium)

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key（Keystore 硬件加密保存）") },
                    singleLine = true,
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showApiKey = !showApiKey }) {
                            Icon(
                                if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "显示/隐藏"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = cfg.baseUrl,
                    onValueChange = { cfg = cfg.copy(baseUrl = it) },
                    label = { Text("API Base URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = {
                            val nextMax = maxOf(cfg.maxTokens, 3000)
                            cfg = cfg.copy(
                                baseUrl = "https://api.xiaomimimo.com/v1",
                                model = "mimo-v2.6-flash",
                                maxTokens = nextMax
                            )
                            maxTokensText = nextMax.toString()
                        },
                        label = { Text("小米 MiMo") }
                    )
                    AssistChip(
                        onClick = { cfg = cfg.copy(baseUrl = "https://api.deepseek.com", model = "deepseek-chat") },
                        label = { Text("DeepSeek 官方") }
                    )
                    AssistChip(
                        onClick = { cfg = cfg.copy(baseUrl = "https://api.openai.com/v1") },
                        label = { Text("OpenAI 格式") }
                    )
                }

                OutlinedTextField(
                    value = cfg.model,
                    onValueChange = { cfg = cfg.copy(model = it) },
                    label = { Text("主对话模型 (MODEL)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = cfg.visionModel,
                    onValueChange = { cfg = cfg.copy(visionModel = it) },
                    label = { Text("视觉模型 (VISION_MODEL，可留空)") },
                    supportingText = { Text("留空 = 直接用主模型看图") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = cfg.visionBase,
                    onValueChange = { cfg = cfg.copy(visionBase = it) },
                    label = { Text("视觉模型 Base URL (可选，可填本地局域网地址)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = configLoaded && !busy,
                        onClick = { runCheckTarget("llm") }
                    ) { Text("测试 LLM 连通性") }
                }
            }
        }

        // QQ OneBot 11
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("QQ 通道 (OneBot 11)", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { showQqGuide = !showQqGuide }) {
                        Text("Termux+NapCat 指南")
                        Icon(
                            if (showQqGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null
                        )
                    }
                }

                AnimatedVisibility(visible = showQqGuide) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "手机端零电脑连 QQ 步骤：\n" +
                                "1. 安装 Termux（F-Droid / GitHub 版），在 Termux 内安装并启动 NapCat 或 Lagrange.OneBot。\n" +
                                "2. 在 NapCat / Lagrange 中开启正向 WebSocket 服务端，监听 ws://127.0.0.1:3001（如有 Token 请与下方保持一致）。\n" +
                                "3. 用 QQ 小号扫码登录 NapCat，并在下方填好「chat-soul 的 QQ 号」和「你的 QQ 号」。\n" +
                                "4. 把 Termux 和 chat-soul 都加入系统电池白名单并允许后台运行，回到控制台点「启动引擎」。",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = cfg.qqWs,
                    onValueChange = { cfg = cfg.copy(qqWs = it) },
                    label = { Text("OneBot WebSocket 地址") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = qqToken,
                    onValueChange = { qqToken = it },
                    label = { Text("OneBot Access Token（可选）") },
                    singleLine = true,
                    visualTransformation = if (showQqToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showQqToken = !showQqToken }) {
                            Icon(
                                if (showQqToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "显示/隐藏"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = cfg.qqSelfId,
                        onValueChange = { cfg = cfg.copy(qqSelfId = it) },
                        label = { Text("chat-soul 的 QQ 号") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = cfg.qqOwnerId,
                        onValueChange = { cfg = cfg.copy(qqOwnerId = it) },
                        label = { Text("你的 QQ 号") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedButton(
                    enabled = configLoaded && !busy,
                    onClick = { runCheckTarget("qq") }
                ) { Text("测试 QQ WebSocket") }
            }
        }

        // Telegram
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Telegram 通道", style = MaterialTheme.typography.titleMedium)

                OutlinedTextField(
                    value = botToken,
                    onValueChange = { botToken = it },
                    label = { Text("Bot Token") },
                    singleLine = true,
                    visualTransformation = if (showBotToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showBotToken = !showBotToken }) {
                            Icon(
                                if (showBotToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "显示/隐藏"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = ownerChatIdText,
                    onValueChange = { ownerChatIdText = it },
                    label = { Text("主人 Chat ID（0 = 首条消息自动绑定）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cfg.telegramProxy,
                    onValueChange = { cfg = cfg.copy(telegramProxy = it) },
                    label = { Text("Telegram 代理（如 http://127.0.0.1:7897）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    enabled = configLoaded && !busy,
                    onClick = { runCheckTarget("telegram") }
                ) { Text("测试 Telegram") }
            }
        }

        // 节拍、模拟开关与保活
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("节拍、离线 Mock 与保活", style = MaterialTheme.typography.titleMedium)
                    IconButton(
                        onClick = { showAdvanced = !showAdvanced },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = "高级节拍参数"
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("离线 Mock 模式", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "不消耗 API 额度，用内置模拟响应测试完整流程",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = cfg.mock,
                        onCheckedChange = { cfg = cfg.copy(mock = it) }
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("开机后自动恢复引擎", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "仅在手机重启完成解锁广播后按上次通道拉起",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = bootAutostart,
                        onCheckedChange = { bootAutostart = it }
                    )
                }

                val pm = context.getSystemService(PowerManager::class.java)
                val am = context.getSystemService(AlarmManager::class.java)
                val lifecycleOwner = LocalLifecycleOwner.current
                var ignoring by remember {
                    mutableStateOf(pm?.isIgnoringBatteryOptimizations(context.packageName) == true)
                }
                var canExactAlarm by remember {
                    mutableStateOf(
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am?.canScheduleExactAlarms() == true
                    )
                }
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            ignoring = pm?.isIgnoringBatteryOptimizations(context.packageName) == true
                            canExactAlarm = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                                am?.canScheduleExactAlarms() == true
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                }
                OutlinedButton(
                    onClick = {
                        runCatching {
                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                data = Uri.parse("package:${context.packageName}")
                            }
                            context.startActivity(intent)
                        }.onFailure {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }.onFailure {
                                onShowMessage("当前系统不支持直接打开电池设置，请在系统设置中手动放行")
                            }
                        }
                    }
                ) {
                    Text(if (ignoring) "已加入电池优化白名单 ✓" else "申请忽略电池优化（防杀后台）")
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                context.startActivity(intent)
                            }.onFailure {
                                onShowMessage("请在系统设置 → 闹钟和提醒中手动放行")
                            }
                        }
                    ) {
                        Text(if (canExactAlarm) "已允许精确闹钟唤醒 ✓" else "授权精确闹钟（防止息屏延迟）")
                    }
                }

                AnimatedVisibility(visible = showAdvanced) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = cfg.tzName,
                            onValueChange = { cfg = cfg.copy(tzName = it) },
                            label = { Text("时区 (TZ)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = rolloverText,
                                onValueChange = { rolloverText = it },
                                label = { Text("跨日时刻 (h)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = maxBubblesText,
                                onValueChange = { maxBubblesText = it },
                                label = { Text("最多拆条") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = maxTokensText,
                            onValueChange = { maxTokensText = it },
                            label = { Text("最大输出 Token (MAX_TOKENS，思考模型建议 ≥3000)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = debounceMinText,
                                onValueChange = { debounceMinText = it },
                                label = { Text("合批最短 (s)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = debounceMaxText,
                                onValueChange = { debounceMaxText = it },
                                label = { Text("合批最长 (s)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = cfg.quietWindow,
                            onValueChange = { cfg = cfg.copy(quietWindow = it) },
                            label = { Text("免打扰时段（如 0,7，留空不设）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("输出 Debug 详细日志")
                            Switch(
                                checked = cfg.debugTrace,
                                onCheckedChange = { cfg = cfg.copy(debugTrace = it) }
                            )
                        }
                    }
                }
            }
        }

        // 检查结果展示
        checkResult?.let { res ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = if (res.ok) "诊断通过" else "诊断发现异常",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (res.ok) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error
                    )
                    res.items.forEach { item ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                if (item.ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = if (item.ok) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "${item.item}: ${item.detail}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    if (res.error.isNotBlank()) {
                        Text(res.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        // 底部保存与全量测试按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                enabled = configLoaded && !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            persistCurrentConfig()
                        } finally {
                            busy = false
                        }
                    }
                },
                modifier = Modifier.weight(1f)
            ) {
                if (busy) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                else Text("保存全部配置")
            }
            OutlinedButton(
                enabled = configLoaded && !busy,
                onClick = { runCheckTarget("all") }
            ) {
                Text("全部测试")
            }
        }
    }
}
