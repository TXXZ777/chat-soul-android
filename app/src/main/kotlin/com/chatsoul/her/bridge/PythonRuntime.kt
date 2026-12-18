package com.chatsoul.her.bridge

import android.content.Context
import android.os.PowerManager
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.chatsoul.her.data.SecretStore
import com.chatsoul.her.service.HerEngineService
import com.chatsoul.her.service.NotificationHelper
import com.chatsoul.her.service.WakeAlarmReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

interface PyEventCallback {
    fun onEvent(json: String)
}

/**
 * Thread-safe Kotlin <-> Chaquopy singleton owning Python 3.12 engine lifecycle,
 * live event streaming, and StateFlows consumed by UI and ForegroundService.
 */
object PythonRuntime {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()
    private val initLock = Any()
    private val wakeLockGuard = Any()
    private var sharedWakeLock: PowerManager.WakeLock? = null
    private var wakeLockHolders: Int = 0

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var bridgeMod: PyObject? = null

    @Volatile
    private var isForeground: Boolean = false

    private val _initialized = MutableStateFlow(false)
    val initialized: StateFlow<Boolean> = _initialized.asStateFlow()

    private val _starting = MutableStateFlow(false)
    val starting: StateFlow<Boolean> = _starting.asStateFlow()

    private val _stopping = MutableStateFlow(false)
    val stopping: StateFlow<Boolean> = _stopping.asStateFlow()

    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status.asStateFlow()

    private val _mindCards = MutableStateFlow<List<MindCard>>(emptyList())
    val mindCards: StateFlow<List<MindCard>> = _mindCards.asStateFlow()

    private val _rawLogs = MutableStateFlow<List<LogEntry>>(emptyList())
    val rawLogs: StateFlow<List<LogEntry>> = _rawLogs.asStateFlow()

    private val _localMessages = MutableStateFlow<List<LocalMessage>>(emptyList())
    val localMessages: StateFlow<List<LocalMessage>> = _localMessages.asStateFlow()

    private val _herTyping = MutableStateFlow(false)
    val herTyping: StateFlow<Boolean> = _herTyping.asStateFlow()

    private val eventCallback = object : PyEventCallback {
        override fun onEvent(json: String) {
            handleBridgeEvent(json)
        }
    }

    fun attachContext(context: Context) {
        appContext = context.applicationContext
    }

    fun acquireWakeLock(context: Context, timeoutMs: Long = 90_000L) {
        synchronized(wakeLockGuard) {
            runCatching {
                val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
                val wl = sharedWakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "her:wake_tick").apply {
                    setReferenceCounted(false)
                    sharedWakeLock = this
                }
                wakeLockHolders += 1
                wl.acquire(timeoutMs.coerceIn(5_000L, 120_000L))
            }
        }
    }

    fun releaseWakeLock(force: Boolean = false) {
        synchronized(wakeLockGuard) {
            runCatching {
                wakeLockHolders = if (force) 0 else (wakeLockHolders - 1).coerceAtLeast(0)
                val wl = sharedWakeLock
                if (wakeLockHolders == 0 && wl != null && wl.isHeld) {
                    wl.release()
                }
            }
        }
    }

    fun handleWakeAlarm(context: Context, reason: String, onDispatched: (() -> Unit)? = null) {
        val appCtx = context.applicationContext
        val dispatched = java.util.concurrent.atomic.AtomicBoolean(false)
        fun notifyDispatched() {
            if (dispatched.compareAndSet(false, true)) {
                onDispatched?.let { runCatching { it() } }
            }
        }
        scope.launch {
            var handedOffToService = false
            try {
                if (!_status.value.running && !_starting.value && SecretStore(appCtx).wasRunning) {
                    handedOffToService = HerEngineService.wakeTick(appCtx)
                    notifyDispatched()
                    return@launch
                }
                notifyDispatched()
                ensureInitialized(appCtx)
                if (_status.value.running) {
                    triggerWakeTick(appCtx, reason)
                } else if (!_starting.value && SecretStore(appCtx).wasRunning) {
                    handedOffToService = HerEngineService.wakeTick(appCtx)
                }
            } catch (_: Exception) {
            } finally {
                notifyDispatched()
                if (!handedOffToService) {
                    releaseWakeLock()
                }
            }
        }
    }

    fun ensureInitialized(context: Context): Boolean {
        val ctx = context.applicationContext
        appContext = ctx
        if (_initialized.value && bridgeMod != null) return true
        synchronized(initLock) {
            if (_initialized.value && bridgeMod != null) return true
            if (!Python.isStarted()) {
                Python.start(AndroidPlatform(ctx))
            }
            val dataDir = File(ctx.filesDir, "her_data").apply { mkdirs() }
            val defaultsDir = File(ctx.filesDir, "her_defaults").apply { mkdirs() }
            copyAssetIfPresent(ctx, "defaults/persona.md", File(defaultsDir, "persona.md"))
            copyAssetIfPresent(ctx, "defaults/persona.example.json", File(defaultsDir, "persona.example.json"))

            val py = Python.getInstance()
            val mod = py.getModule("android_bridge")
            bridgeMod = mod
            val initJson = mod.callAttr(
                "init_runtime",
                dataDir.absolutePath,
                defaultsDir.absolutePath,
                eventCallback
            ).toString()
            val res = ActionResult.fromJson(initJson)
            _initialized.value = res.ok
            purgeStaleTempFiles(ctx)
            if (res.ok) {
                runCatching { mod.callAttr("set_foreground", isForeground) }
                refreshSnapshotsSync()
            }
            return res.ok
        }
    }

    private fun purgeStaleTempFiles(context: Context) {
        val cutoff = System.currentTimeMillis() - 24L * 3600L * 1000L
        val dir = File(context.cacheDir, "picked_images")
        if (dir.isDirectory) {
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.lastModified() < cutoff) {
                    runCatching { f.delete() }
                }
            }
        }
        // Clean orphaned backup export/import temp files left behind by a crash
        context.cacheDir.listFiles()?.forEach { f ->
            if (f.isFile && (f.name.startsWith("her_export_") || f.name.startsWith("her_import_"))) {
                if (f.lastModified() < cutoff) {
                    runCatching { f.delete() }
                }
            }
        }
    }

    private fun copyAssetIfPresent(context: Context, assetPath: String, target: File) {
        try {
            context.assets.open(assetPath).use { inp ->
                FileOutputStream(target).use { out -> inp.copyTo(out) }
            }
        } catch (_: Exception) {
            // Optional default asset missing
        }
    }

    private fun mod(context: Context? = appContext): PyObject {
        val c = context ?: appContext ?: error("PythonRuntime not initialized")
        ensureInitialized(c)
        return bridgeMod ?: error("android_bridge module unavailable")
    }

    private fun handleBridgeEvent(json: String) {
        try {
            val o = JSONObject(json)
            when (o.optString("type")) {
                "log" -> {
                    val entry = LogEntry.fromJson(o)
                    _rawLogs.update { cur ->
                        val next = cur + entry
                        if (next.size > MAX_LOGS) next.drop(next.size - MAX_LOGS) else next
                    }
                }
                "inner_thought" -> {
                    val card = MindCard.fromJson(o)
                    _mindCards.update { cur ->
                        val idx = if (card.turnId.isNotBlank()) {
                            cur.indexOfLast { it.turnId == card.turnId }
                        } else -1
                        val updated = if (idx >= 0) {
                            cur.toMutableList().apply {
                                val old = this[idx]
                                this[idx] = card.copy(bubbles = old.bubbles)
                            }
                        } else {
                            cur + card
                        }
                        if (updated.size > MAX_MIND_CARDS) updated.drop(updated.size - MAX_MIND_CARDS) else updated
                    }
                }
                "bubble_sent" -> {
                    val turnId = o.optString("turn_id", "")
                    val src = o.optString("channel", o.optString("src", ""))
                    val bubble = SentBubble(
                        ts = o.optDouble("ts", System.currentTimeMillis() / 1000.0),
                        text = o.optString("text", ""),
                        src = src
                    )
                    if (bubble.text.isNotBlank()) {
                        _mindCards.update { cur ->
                            if (cur.isEmpty()) return@update cur
                            val idx = if (turnId.isNotBlank()) {
                                cur.indexOfLast { it.turnId == turnId }
                            } else {
                                cur.lastIndex
                            }.let { if (it < 0) cur.lastIndex else it }
                            cur.toMutableList().apply {
                                val target = this[idx]
                                this[idx] = target.copy(bubbles = target.bubbles + bubble)
                            }
                        }
                        if (bubble.src == "local") {
                            _localMessages.update { cur ->
                                val msg = LocalMessage(
                                    id = System.nanoTime(),
                                    role = "her",
                                    text = bubble.text,
                                    ts = bubble.ts,
                                    weightSrc = "local"
                                )
                                (cur + msg).takeLast(120)
                            }
                            if (!isForeground) {
                                appContext?.let { ctx ->
                                    NotificationHelper.notifyLocalReply(
                                        ctx,
                                        _status.value.cardName.ifBlank { "chat-soul" },
                                        bubble.text
                                    )
                                }
                            }
                        }
                    }
                }
                "user_message" -> {
                    val src = o.optString("channel", o.optString("src", ""))
                    if (src == "local") {
                        val imgArr = o.optJSONArray("images")
                        val imgs = buildList {
                            if (imgArr != null) {
                                for (i in 0 until imgArr.length()) {
                                    val p = imgArr.optString(i, "").trim()
                                    if (p.isNotEmpty()) add(p)
                                }
                            }
                        }
                        val cap = if (o.has("caption") && !o.isNull("caption")) o.optString("caption", "") else null
                        val msg = LocalMessage(
                            id = System.nanoTime(),
                            role = "user",
                            text = o.optString("text", ""),
                            ts = o.optDouble("ts", System.currentTimeMillis() / 1000.0),
                            weightSrc = src,
                            images = imgs,
                            caption = cap
                        )
                        _localMessages.update { cur ->
                            val dup = cur.lastOrNull()?.let {
                                it.role == "user" &&
                                    it.text == msg.text &&
                                    it.images == msg.images &&
                                    kotlin.math.abs(it.ts - msg.ts) < 2.0
                            } == true
                            if (dup) cur else (cur + msg).takeLast(120)
                        }
                    }
                }
                "her_typing" -> {
                    _herTyping.value = o.optBoolean("active", false)
                }
                "status_changed" -> {
                    _status.value = EngineStatus.fromJson(o)
                }
                "schedule_wake" -> {
                    val targetTs = o.optDouble("target_ts", 0.0)
                    val reason = o.optString("reason", "schedule")
                    appContext?.let { ctx ->
                        if (targetTs > 0.0) {
                            WakeAlarmReceiver.schedule(ctx, targetTs, reason)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Never crash Python bridge callbacks
        }
    }

    private fun refreshSnapshotsSync() {
        try {
            val m = bridgeMod ?: return
            val secretsJson = appContext?.let { SecretStore(it).toSecretsJson() } ?: ""
            val dashJson = m.callAttr("get_dashboard_snapshot", secretsJson).toString()
            _status.value = EngineStatus.fromJson(JSONObject(dashJson))
            val logsJson = m.callAttr("get_recent_logs").toString()
            _rawLogs.value = LogEntry.listFromJson(logsJson)
            val mindJson = m.callAttr("get_mind_history", 40).toString()
            _mindCards.value = MindCard.listFromJson(mindJson)
            val localJson = m.callAttr("get_local_messages", 80).toString()
            _localMessages.value = LocalMessage.listFromJson(localJson)
        } catch (_: Exception) {
        }
    }

    suspend fun refreshAll(context: Context? = appContext) = withContext(Dispatchers.IO) {
        runCatching {
            mod(context)
            refreshSnapshotsSync()
        }
    }

    suspend fun startEngine(context: Context, mode: String): ActionResult = withContext(Dispatchers.IO) {
        if (!lifecycleMutex.tryLock()) {
            return@withContext ActionResult(ok = false, error = "引擎正在切换状态，请稍候…")
        }
        _starting.value = true
        try {
            val res = runCatching {
                val m = mod(context)
                val secretsJson = SecretStore(context).toSecretsJson()
                val raw = m.callAttr("start_engine", mode, secretsJson).toString()
                ActionResult.fromJson(raw)
            }.getOrElse { e ->
                ActionResult(ok = false, error = e.message ?: e.javaClass.simpleName)
            }
            if (res.ok) {
                SecretStore(context).apply {
                    lastMode = mode
                    wasRunning = true
                }
            }
            refreshSnapshotsSync()
            if (!res.ok && res.error.isNotBlank()) {
                _status.update { it.copy(running = false, error = res.error) }
            }
            res
        } finally {
            _starting.value = false
            lifecycleMutex.unlock()
        }
    }

    suspend fun stopEngine(context: Context? = appContext, markStopped: Boolean = true): ActionResult =
        withContext(Dispatchers.IO) {
            lifecycleMutex.withLock {
                _stopping.value = true
                try {
                    val res = runCatching {
                        val m = mod(context)
                        val raw = m.callAttr("stop_engine").toString()
                        ActionResult.fromJson(raw)
                    }.getOrElse { e ->
                        ActionResult(ok = false, error = e.message ?: e.javaClass.simpleName)
                    }
                    if (markStopped) {
                        (context ?: appContext)?.let {
                            SecretStore(it).wasRunning = false
                            WakeAlarmReceiver.cancel(it)
                        }
                    }
                    refreshSnapshotsSync()
                    res
                } finally {
                    _stopping.value = false
                }
            }
        }

    suspend fun sendLocalText(text: String): ActionResult = withContext(Dispatchers.IO) {
        runCatching {
            val raw = mod().callAttr("send_local_text", text).toString()
            ActionResult.fromJson(raw)
        }.getOrElse { e -> ActionResult(ok = false, error = e.message ?: "发送失败") }
    }

    suspend fun sendLocalImages(text: String, imagePaths: List<String>): ActionResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val arr = JSONArray(imagePaths).toString()
                val raw = mod().callAttr("send_local_images", text, arr).toString()
                ActionResult.fromJson(raw)
            }.getOrElse { e -> ActionResult(ok = false, error = e.message ?: "图片发送失败") }
        }

    fun noteLocalTyping(isTyping: Boolean) {
        scope.launch {
            try {
                mod().callAttr("note_local_typing", isTyping)
            } catch (_: Exception) {
            }
        }
    }

    suspend fun runSilentCommand(cmd: String): ActionResult = withContext(Dispatchers.IO) {
        runCatching {
            val raw = mod().callAttr("run_silent_command", cmd).toString()
            refreshSnapshotsSync()
            ActionResult.fromJson(raw)
        }.getOrElse { e -> ActionResult(ok = false, error = e.message ?: "指令执行失败") }
    }

    suspend fun triggerWakeTick(context: Context, reason: String = "alarm"): ActionResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val raw = mod(context).callAttr("trigger_wake_tick", reason).toString()
                ActionResult.fromJson(raw)
            }.getOrElse { e -> ActionResult(ok = false, error = e.message ?: "唤醒失败") }
        }

    fun onNetworkRestored() {
        scope.launch {
            try {
                mod().callAttr("on_network_restored")
            } catch (_: Exception) {
            }
        }
    }

    fun setForeground(isFg: Boolean) {
        isForeground = isFg
        scope.launch {
            try {
                if (_initialized.value) {
                    mod().callAttr("set_foreground", isFg)
                }
            } catch (_: Exception) {
            }
        }
    }

    suspend fun getConfig(): AppConfig = withContext(Dispatchers.IO) {
        runCatching {
            AppConfig.fromJson(mod().callAttr("get_config").toString())
        }.getOrDefault(AppConfig())
    }

    suspend fun saveConfig(config: AppConfig): ActionResult = withContext(Dispatchers.IO) {
        runCatching {
            val raw = mod().callAttr("save_config", config.toJsonString()).toString()
            refreshSnapshotsSync()
            ActionResult.fromJson(raw)
        }.getOrElse { e -> ActionResult(ok = false, error = e.message ?: "保存配置失败") }
    }

    suspend fun getPersona(): PersonaData = withContext(Dispatchers.IO) {
        runCatching {
            PersonaData.fromJson(mod().callAttr("get_persona").toString())
        }.getOrDefault(PersonaData())
    }

    suspend fun savePersonaJson(jsonStr: String, reloadLive: Boolean = true): ActionResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val raw = mod().callAttr("save_persona_json", jsonStr, reloadLive).toString()
                refreshSnapshotsSync()
                ActionResult.fromJson(raw)
            }.getOrElse { e -> ActionResult(ok = false, error = e.message ?: "保存人格失败") }
        }

    suspend fun importExamplePersona(): ActionResult = withContext(Dispatchers.IO) {
        runCatching {
            val raw = mod().callAttr("import_example_persona").toString()
            refreshSnapshotsSync()
            ActionResult.fromJson(raw)
        }.getOrElse { e -> ActionResult(ok = false, error = e.message ?: "导入示例角色失败") }
    }

    suspend fun getPersonaMd(): String = withContext(Dispatchers.IO) {
        runCatching {
            mod().callAttr("get_persona_md").toString()
        }.getOrDefault("")
    }

    suspend fun savePersonaMd(md: String): ActionResult = withContext(Dispatchers.IO) {
        runCatching {
            ActionResult.fromJson(mod().callAttr("save_persona_md", md).toString())
        }.getOrElse { e -> ActionResult(ok = false, error = e.message ?: "保存底稿失败") }
    }

    suspend fun initPersona(context: Context, isNew: Boolean): ActionResult =
        withContext(Dispatchers.IO) {
            if (_starting.value) return@withContext ActionResult(ok = false, error = "引擎正在启动中，请稍候…")
            lifecycleMutex.withLock {
                runCatching {
                    val secretsJson = SecretStore(context).toSecretsJson()
                    val raw = mod(context).callAttr("init_persona", isNew, secretsJson).toString()
                    refreshSnapshotsSync()
                    ActionResult.fromJson(raw)
                }.getOrElse { e -> ActionResult(ok = false, error = e.message ?: "生成人格失败") }
            }
        }

    suspend fun runCheck(context: Context, target: String = "all"): CheckResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val secretsJson = SecretStore(context).toSecretsJson()
                val raw = mod(context).callAttr("run_check", secretsJson, target).toString()
                CheckResult.fromJson(raw)
            }.getOrElse { e -> CheckResult(ok = false, error = e.message ?: "连通测试失败") }
        }

    suspend fun getMemorySnapshot(): MemorySnapshot = withContext(Dispatchers.IO) {
        runCatching {
            MemorySnapshot.fromJson(mod().callAttr("get_memory_snapshot").toString())
        }.getOrDefault(MemorySnapshot())
    }

    suspend fun getMetricsSnapshot(): MetricsSnapshot = withContext(Dispatchers.IO) {
        runCatching {
            MetricsSnapshot.fromJson(mod().callAttr("get_metrics_snapshot").toString())
        }.getOrDefault(MetricsSnapshot())
    }

    suspend fun unstickJournals(): ActionResult = withContext(Dispatchers.IO) {
        runCatching {
            ActionResult.fromJson(mod().callAttr("unstick_journals").toString())
        }.getOrElse { e -> ActionResult(ok = false, error = e.message ?: "解除隔离失败") }
    }

    suspend fun resetMemory(dryRun: Boolean = true, purge: Boolean = false): ActionResult =
        withContext(Dispatchers.IO) {
            if (_starting.value) return@withContext ActionResult(ok = false, error = "引擎正在启动中，请稍候…")
            lifecycleMutex.withLock {
                runCatching {
                    val raw = mod().callAttr("reset_memory", dryRun, purge).toString()
                    if (!dryRun) refreshSnapshotsSync()
                    ActionResult.fromJson(raw)
                }.getOrElse { e -> ActionResult(ok = false, error = e.message ?: "清空记忆失败") }
            }
        }

    suspend fun compactMemory(context: Context): ActionResult =
        withContext(Dispatchers.IO) {
            if (_starting.value) return@withContext ActionResult(ok = false, error = "引擎正在启动中，请稍候…")
            lifecycleMutex.withLock {
                runCatching {
                    val secretsJson = SecretStore(context).toSecretsJson()
                    val raw = mod(context).callAttr("compact_memory", secretsJson).toString()
                    refreshSnapshotsSync()
                    ActionResult.fromJson(raw)
                }.getOrElse { e -> ActionResult(ok = false, error = e.message ?: "离线整理失败") }
            }
        }

    suspend fun exportBackup(destZipPath: String): ActionResult = withContext(Dispatchers.IO) {
        if (_starting.value) return@withContext ActionResult(ok = false, error = "引擎正在启动中，请稍候…")
        lifecycleMutex.withLock {
            runCatching {
                ActionResult.fromJson(mod().callAttr("export_backup", destZipPath).toString())
            }.getOrElse { e -> ActionResult(ok = false, error = e.message ?: "导出备份失败") }
        }
    }

    suspend fun importBackup(srcPath: String): ActionResult = withContext(Dispatchers.IO) {
        if (_starting.value) return@withContext ActionResult(ok = false, error = "引擎正在启动中，请稍候…")
        lifecycleMutex.withLock {
            runCatching {
                val raw = mod().callAttr("import_backup", srcPath).toString()
                refreshSnapshotsSync()
                ActionResult.fromJson(raw)
            }.getOrElse { e -> ActionResult(ok = false, error = e.message ?: "导入备份失败") }
        }
    }

    private const val MAX_LOGS = 400
    private const val MAX_MIND_CARDS = 80
}
