package com.chatsoul.her.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chatsoul.her.bridge.PythonRuntime
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersonaScreen(onShowMessage: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var subTab by remember { mutableIntStateOf(0) } // 0 = 结构化编辑, 1 = JSON, 2 = persona.md
    var busy by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var cardPath by remember { mutableStateOf("") }
    var confirmNewPersona by remember { mutableStateOf(false) }

    // 真实 persona.json 核心字段（其余如 tastes / edges / rules 通过 JSON merge 保留）
    var rawJson by remember { mutableStateOf("{}") }
    var lastValidJson by remember { mutableStateOf("{}") }
    var name by remember { mutableStateOf("") }
    var ageText by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var oneLine by remember { mutableStateOf("") }
    var selfDesc by remember { mutableStateOf("") }
    var voiceDesc by remember { mutableStateOf("") }
    var dayShape by remember { mutableStateOf("") }
    var openingStance by remember { mutableStateOf("") }
    var selfDeception by remember { mutableStateOf("") }
    var hiddenDesc by remember { mutableStateOf("") }
    var rulesText by remember { mutableStateOf("") }
    var personaMd by remember { mutableStateOf("") }

    fun syncFormFromJson(jsonStr: String) {
        runCatching {
            val o = JSONObject(jsonStr)
            name = o.optString("name", "")
            ageText = o.opt("age")?.takeIf { it != JSONObject.NULL }?.toString().orEmpty()
            city = o.optString("city", "")
            oneLine = o.optString("one_line", "")
            selfDesc = o.optString("self", "")
            voiceDesc = o.optString("voice", "")
            dayShape = o.optString("day_shape", "")
            openingStance = o.optString("opening_stance", "")
            selfDeception = o.optString("self_deception", "")
            hiddenDesc = o.optString("hidden", "")
            val rulesArr = o.optJSONArray("rules")
            rulesText = if (rulesArr != null) {
                buildList {
                    for (i in 0 until rulesArr.length()) {
                        val s = rulesArr.optString(i, "").trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }.joinToString("\n")
            } else ""
        }
    }

    fun buildMergedJson(): String {
        val o = runCatching { JSONObject(rawJson) }.getOrElse {
            runCatching { JSONObject(lastValidJson) }.getOrElse { JSONObject() }
        }
        o.put("name", name.trim())
        val parsedAge = ageText.trim().toIntOrNull()
        if (parsedAge != null) o.put("age", parsedAge) else o.remove("age")
        if (city.isNotBlank()) o.put("city", city.trim()) else o.remove("city")
        o.put("one_line", oneLine.trim())
        o.put("self", selfDesc.trim())
        if (voiceDesc.isNotBlank()) o.put("voice", voiceDesc.trim()) else o.remove("voice")
        if (dayShape.isNotBlank()) o.put("day_shape", dayShape.trim()) else o.remove("day_shape")
        if (openingStance.isNotBlank()) o.put("opening_stance", openingStance.trim()) else o.remove("opening_stance")
        if (selfDeception.isNotBlank()) o.put("self_deception", selfDeception.trim()) else o.remove("self_deception")
        if (hiddenDesc.isNotBlank()) o.put("hidden", hiddenDesc.trim()) else o.remove("hidden")
        val ruleLines = rulesText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        o.put("rules", JSONArray(ruleLines))
        return o.toString(1)
    }

    suspend fun reloadAll() {
        val p = PythonRuntime.getPersona()
        rawJson = p.rawJson
        if (runCatching { JSONObject(p.rawJson) }.isSuccess) {
            lastValidJson = p.rawJson
        }
        cardPath = p.cardPath
        syncFormFromJson(p.rawJson)
        personaMd = PythonRuntime.getPersonaMd()
    }

    LaunchedEffect(Unit) {
        reloadAll()
        loaded = true
    }

    fun switchTab(target: Int) {
        if (target == subTab) return
        if (subTab == 0) {
            rawJson = buildMergedJson()
            lastValidJson = rawJson
        } else if (subTab == 1) {
            val valid = runCatching { JSONObject(rawJson) }.isSuccess
            if (!valid) {
                onShowMessage("JSON 格式有误，请先修正再切换")
                return
            }
            lastValidJson = rawJson
            syncFormFromJson(rawJson)
        }
        subTab = target
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = subTab == 0,
                onClick = { switchTab(0) },
                shape = SegmentedButtonDefaults.itemShape(0, 3)
            ) { Text("结构化编辑") }
            SegmentedButton(
                selected = subTab == 1,
                onClick = { switchTab(1) },
                shape = SegmentedButtonDefaults.itemShape(1, 3)
            ) { Text("JSON 源码") }
            SegmentedButton(
                selected = subTab == 2,
                onClick = { switchTab(2) },
                shape = SegmentedButtonDefaults.itemShape(2, 3)
            ) { Text("底稿 MD") }
        }

        if (cardPath.isNotBlank()) {
            Text(
                text = "当前人格卡：$cardPath",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // 快捷操作栏置顶，避免长表单需要滚到底部才能点导入/热重载
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (subTab != 2) {
                Button(
                    enabled = loaded && !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                val jsonToSave = if (subTab == 0) buildMergedJson() else rawJson
                                val res = PythonRuntime.savePersonaJson(jsonToSave, reloadLive = true)
                                if (res.ok) reloadAll()
                                onShowMessage(res.message.ifBlank { res.error })
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) {
                    if (busy) CircularProgressIndicator(modifier = Modifier.height(16.dp).width(16.dp), strokeWidth = 2.dp)
                    else Text("保存并热重载 (reload)")
                }
                OutlinedButton(
                    enabled = loaded && !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                val res = PythonRuntime.importExamplePersona()
                                if (res.ok) reloadAll()
                                onShowMessage(res.message.ifBlank { res.error })
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) {
                    Text("导入示例角色")
                }
            } else {
                OutlinedButton(
                    enabled = loaded && !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                val res = PythonRuntime.savePersonaMd(personaMd)
                                onShowMessage(res.message.ifBlank { res.error })
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text("仅保存底稿") }
                Button(
                    enabled = loaded && !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            try {
                                PythonRuntime.savePersonaMd(personaMd)
                                val res = PythonRuntime.initPersona(context, isNew = false)
                                if (res.ok) reloadAll()
                                onShowMessage(res.message.ifBlank { res.error })
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text("从底稿生成 (init)") }
                OutlinedButton(
                    enabled = loaded && !busy,
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    onClick = { confirmNewPersona = true }
                ) { Text("明确换人 (init --new)") }
            }
        }

        when (subTab) {
            0 -> {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = name,
                                onValueChange = { name = it },
                                label = { Text("名字 (name)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = ageText,
                                onValueChange = { ageText = it },
                                label = { Text("年龄 (age)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(0.6f)
                            )
                            OutlinedTextField(
                                value = city,
                                onValueChange = { city = it },
                                label = { Text("城市 (city)") },
                                singleLine = true,
                                modifier = Modifier.weight(0.8f)
                            )
                        }
                        OutlinedTextField(
                            value = oneLine,
                            onValueChange = { oneLine = it },
                            label = { Text("一句话定位 (one_line)") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = selfDesc,
                            onValueChange = { selfDesc = it },
                            label = { Text("第一人称自述 (self，至少 4 字)") },
                            minLines = 5,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = voiceDesc,
                            onValueChange = { voiceDesc = it },
                            label = { Text("说话习惯 / 拆条节奏 (voice)") },
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = dayShape,
                            onValueChange = { dayShape = it },
                            label = { Text("作息轮廓 (day_shape)") },
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = openingStance,
                            onValueChange = { openingStance = it },
                            label = { Text("初见分寸感 (opening_stance)") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = selfDeception,
                            onValueChange = { selfDeception = it },
                            label = { Text("口是心非 / 心理防线 (self_deception)") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = hiddenDesc,
                            onValueChange = { hiddenDesc = it },
                            label = { Text("藏在心底的事 (hidden)") },
                            minLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = rulesText,
                            onValueChange = { rulesText = it },
                            label = { Text("行为规则 (rules，每行一条)") },
                            minLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            1 -> {
                OutlinedTextField(
                    value = rawJson,
                    onValueChange = { rawJson = it },
                    label = { Text("persona.json") },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    minLines = 18,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            2 -> {
                Text(
                    text = "编写人物底稿（persona.md），保存后可用大模型直接整理生成结构化人格卡。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = personaMd,
                    onValueChange = { personaMd = it },
                    label = { Text("persona.md") },
                    textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    minLines = 16,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    if (confirmNewPersona) {
        AlertDialog(
            onDismissRequest = { confirmNewPersona = false },
            title = { Text("确认更换为新人物？") },
            text = { Text("init --new 会用新底稿替换当前角色卡并重新对齐人格设定，建议先到「记忆」导出备份。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmNewPersona = false
                    busy = true
                    scope.launch {
                        try {
                            PythonRuntime.savePersonaMd(personaMd)
                            val res = PythonRuntime.initPersona(context, isNew = true)
                            if (res.ok) reloadAll()
                            onShowMessage(res.message.ifBlank { res.error })
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("确认换人", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmNewPersona = false }) { Text("取消") }
            }
        )
    }
}
