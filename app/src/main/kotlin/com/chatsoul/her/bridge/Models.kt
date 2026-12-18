package com.chatsoul.her.bridge

import org.json.JSONArray
import org.json.JSONObject

data class ActionResult(
    val ok: Boolean = false,
    val error: String = "",
    val message: String = "",
    val raw: JSONObject = JSONObject()
) {
    companion object {
        fun fromJson(json: String): ActionResult {
            return try {
                val o = JSONObject(json)
                val msg = o.optString("message", "").ifBlank {
                    o.optString("summary", "").ifBlank {
                        o.optString("reply", "")
                    }
                }
                ActionResult(
                    ok = o.optBoolean("ok", false),
                    error = o.optString("error", ""),
                    message = msg,
                    raw = o
                )
            } catch (e: Exception) {
                ActionResult(ok = false, error = e.message ?: "JSON 解析失败")
            }
        }
    }
}

data class EngineStatus(
    val running: Boolean = false,
    val mode: String = "stopped",
    val cardSummary: String = "（尚未初始化人格）",
    val cardName: String = "chat-soul",
    val oneLine: String = "",
    val qqConnected: Boolean = false,
    val tgConnected: Boolean = false,
    val paused: Boolean = false,
    val pendingCount: Int = 0,
    val activity: String = "",
    val energy: Double = 0.6,
    val mood: String = "",
    val model: String = "mimo-v2.6-pro",
    val visionModel: String = "主模型直看（未单配）",
    val mock: Boolean = false,
    val dbPath: String = "",
    val dataDir: String = "",
    val banner: String = "",
    val error: String = ""
) {
    companion object {
        fun fromJson(o: JSONObject): EngineStatus = EngineStatus(
            running = o.optBoolean("running", false),
            mode = o.optString("mode", "stopped"),
            cardSummary = o.optString("card_summary", "（尚未初始化人格）"),
            cardName = o.optString("card_name", "chat-soul"),
            oneLine = o.optString("one_line", ""),
            qqConnected = o.optBoolean("qq_connected", false),
            tgConnected = o.optBoolean("tg_connected", false),
            paused = o.optBoolean("paused", false),
            pendingCount = o.optInt("pending_count", 0),
            activity = o.optString("activity", ""),
            energy = o.optDouble("energy", 0.6),
            mood = o.optString("mood", ""),
            model = o.optString("model", ""),
            visionModel = o.optString("vision_model", ""),
            mock = o.optBoolean("mock", false),
            dbPath = o.optString("db_path", ""),
            dataDir = o.optString("data_dir", ""),
            banner = o.optString("banner", ""),
            error = o.optString("error", "")
        )
    }
}

data class FeelState(
    val label: String = "",
    val valence: Double = 0.0,
    val intensity: Double = 0.0,
    val cause: String = ""
) {
    companion object {
        fun fromAny(raw: Any?): FeelState {
            val o = raw as? JSONObject ?: return FeelState()
            return FeelState(
                label = o.optString("label", ""),
                valence = o.optDouble("valence", 0.0),
                intensity = o.optDouble("intensity", 0.0),
                cause = o.optString("cause", "")
            )
        }
    }
}

data class SentBubble(
    val ts: Double = 0.0,
    val text: String = "",
    val src: String = ""
) {
    companion object {
        fun fromJson(o: JSONObject): SentBubble = SentBubble(
            ts = o.optDouble("ts", 0.0),
            text = o.optString("text", ""),
            src = o.optString("src", "")
        )
    }
}

data class MindCard(
    val turnId: String = "",
    val trigger: String = "",
    val heard: String = "",
    val feel: FeelState = FeelState(),
    val want: String = "",
    val guard: String = "",
    val openLoop: String = "",
    val topic: String = "",
    val action: String = "reply",
    val waitSeconds: Double = 0.0,
    val n: Int = 0,
    val proactive: Boolean = false,
    val ts: Double = 0.0,
    val bubbles: List<SentBubble> = emptyList()
) {
    companion object {
        fun fromJson(o: JSONObject): MindCard {
            val bubbleArr = o.optJSONArray("bubbles") ?: JSONArray()
            val bubbleList = buildList {
                for (i in 0 until bubbleArr.length()) {
                    bubbleArr.optJSONObject(i)?.let { add(SentBubble.fromJson(it)) }
                }
            }
            return MindCard(
                turnId = o.optString("turn_id", ""),
                trigger = o.optString("trigger", ""),
                heard = o.optString("heard", ""),
                feel = FeelState.fromAny(o.opt("feel")),
                want = o.optString("want", ""),
                guard = o.optString("guard", ""),
                openLoop = o.optString("open_loop", ""),
                topic = o.optString("topic", ""),
                action = o.optString("action", "reply"),
                waitSeconds = o.optDouble("wait_seconds", 0.0),
                n = o.optInt("n", bubbleList.size),
                proactive = o.optBoolean("proactive", false) || o.optString("trigger", "") == "heartbeat",
                ts = o.optDouble("ts", 0.0),
                bubbles = bubbleList
            )
        }

        fun listFromJson(json: String): List<MindCard> {
            return try {
                val arr = JSONArray(json)
                buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { add(fromJson(it)) }
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}

data class LogEntry(
    val ts: Double = 0.0,
    val level: String = "INFO",
    val logger: String = "",
    val text: String = ""
) {
    companion object {
        fun fromJson(o: JSONObject): LogEntry = LogEntry(
            ts = o.optDouble("ts", 0.0),
            level = o.optString("level", "INFO"),
            logger = o.optString("logger", ""),
            text = o.optString("text", "")
        )

        fun listFromJson(json: String): List<LogEntry> {
            return try {
                val arr = JSONArray(json)
                buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { add(fromJson(it)) }
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}

data class LocalMessage(
    val id: Long = 0L,
    val role: String = "user",
    val text: String = "",
    val ts: Double = 0.0,
    val weight: Double = 0.0,
    val weightSrc: String = "",
    val images: List<String> = emptyList(),
    val caption: String? = null
) {
    companion object {
        fun fromJson(o: JSONObject): LocalMessage {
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
            return LocalMessage(
                id = o.optLong("id", 0L),
                role = o.optString("role", "user"),
                text = o.optString("text", ""),
                ts = o.optDouble("ts", 0.0),
                weight = o.optDouble("weight", 0.0),
                weightSrc = o.optString("weight_src", ""),
                images = imgs,
                caption = cap
            )
        }

        fun listFromJson(json: String): List<LocalMessage> {
            return try {
                val arr = JSONArray(json)
                buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { add(fromJson(it)) }
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}

data class AppConfig(
    val baseUrl: String = "https://api.deepseek.com",
    val model: String = "deepseek-chat",
    val visionModel: String = "",
    val visionBase: String = "",
    val qqWs: String = "ws://127.0.0.1:3001",
    val qqSelfId: String = "",
    val qqOwnerId: String = "",
    val ownerChatId: Long = 0L,
    val telegramProxy: String = "",
    val telegramAutoProxy: Boolean = false,
    val tzName: String = "Asia/Shanghai",
    val dayRolloverHour: Double = 4.0,
    val debounceMin: Double = 5.5,
    val debounceMax: Double = 6.5,
    val maxBubbles: Int = 99,
    val maxTokens: Int = 3000,
    val maxWaitSeconds: Double = 1800.0,
    val heartbeatTick: Double = 40.0,
    val charPerSecond: Double = 8.0,
    val quietWindow: String = "",
    val mock: Boolean = false,
    val debugTrace: Boolean = false
) {
    fun toJsonString(): String = JSONObject().apply {
        put("base_url", baseUrl.trim())
        put("model", model.trim())
        put("vision_model", visionModel.trim())
        put("vision_base", visionBase.trim())
        put("qq_ws", qqWs.trim())
        put("qq_self_id", qqSelfId.trim())
        put("qq_owner_id", qqOwnerId.trim())
        put("owner_chat_id", ownerChatId)
        put("telegram_proxy", telegramProxy.trim())
        put("telegram_auto_proxy", telegramAutoProxy)
        put("tz_name", tzName.trim())
        put("day_rollover_hour", dayRolloverHour)
        put("debounce_min", debounceMin)
        put("debounce_max", debounceMax)
        put("max_bubbles", maxBubbles)
        put("max_tokens", maxTokens)
        put("max_wait_seconds", maxWaitSeconds)
        put("heartbeat_tick", heartbeatTick)
        put("char_per_second", charPerSecond)
        put("quiet_window", quietWindow.trim())
        put("mock", mock)
        put("debug_trace", debugTrace)
    }.toString()

    companion object {
        fun fromJson(json: String): AppConfig {
            return try {
                val o = JSONObject(json)
                AppConfig(
                    baseUrl = o.optString("base_url", "https://api.deepseek.com"),
                    model = o.optString("model", "deepseek-chat"),
                    visionModel = o.optString("vision_model", ""),
                    visionBase = o.optString("vision_base", ""),
                    qqWs = o.optString("qq_ws", "ws://127.0.0.1:3001"),
                    qqSelfId = o.optString("qq_self_id", "").let { if (it == "0") "" else it },
                    qqOwnerId = o.optString("qq_owner_id", "").let { if (it == "0") "" else it },
                    ownerChatId = o.optLong("owner_chat_id", 0L),
                    telegramProxy = o.optString("telegram_proxy", ""),
                    telegramAutoProxy = o.optBoolean("telegram_auto_proxy", false),
                    tzName = o.optString("tz_name", "Asia/Shanghai"),
                    dayRolloverHour = o.optDouble("day_rollover_hour", 4.0),
                    debounceMin = o.optDouble("debounce_min", 5.5),
                    debounceMax = o.optDouble("debounce_max", 6.5),
                    maxBubbles = o.optInt("max_bubbles", 99),
                    maxTokens = o.optInt("max_tokens", 0),
                    maxWaitSeconds = o.optDouble("max_wait_seconds", 1800.0),
                    heartbeatTick = o.optDouble("heartbeat_tick", 40.0),
                    charPerSecond = o.optDouble("char_per_second", 8.0),
                    quietWindow = o.optString("quiet_window", ""),
                    mock = o.optBoolean("mock", false),
                    debugTrace = o.optBoolean("debug_trace", false)
                )
            } catch (_: Exception) {
                AppConfig()
            }
        }
    }
}

data class PersonaData(
    val card: JSONObject = JSONObject(),
    val rawJson: String = "{}",
    val cardPath: String = "",
    val valid: Boolean = false
) {
    companion object {
        fun fromJson(json: String): PersonaData {
            return try {
                val o = JSONObject(json)
                PersonaData(
                    card = o.optJSONObject("card") ?: JSONObject(),
                    rawJson = o.optString("raw_json", "{}"),
                    cardPath = o.optString("card_path", ""),
                    valid = o.optBoolean("valid", false)
                )
            } catch (_: Exception) {
                PersonaData()
            }
        }
    }
}

data class CheckItem(
    val item: String = "",
    val ok: Boolean = false,
    val detail: String = ""
)

data class CheckResult(
    val ok: Boolean = false,
    val items: List<CheckItem> = emptyList(),
    val error: String = ""
) {
    companion object {
        fun fromJson(json: String): CheckResult {
            return try {
                val o = JSONObject(json)
                val arr = o.optJSONArray("items") ?: JSONArray()
                val items = buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { itObj ->
                            add(
                                CheckItem(
                                    item = itObj.optString("item", ""),
                                    ok = itObj.optBoolean("ok", false),
                                    detail = itObj.optString("detail", "")
                                )
                            )
                        }
                    }
                }
                CheckResult(
                    ok = o.optBoolean("ok", false),
                    items = items,
                    error = o.optString("error", "")
                )
            } catch (e: Exception) {
                CheckResult(ok = false, error = e.message ?: "解析失败")
            }
        }
    }
}

data class ScheduleBlockItem(
    val start: String = "",
    val end: String = "",
    val activity: String = "",
    val place: String = ""
)

data class RelationshipDimensions(
    val closeness: Double = 0.0,
    val trust: Double = 0.0,
    val comfort: Double = 0.0,
    val curiosity: Double = 0.0,
    val familiarity: Double = 0.0,
    val stageNote: String = ""
) {
    companion object {
        fun fromJson(o: JSONObject?): RelationshipDimensions {
            if (o == null) return RelationshipDimensions()
            val noteObj = o.optJSONObject("说明")
            val fallbackNote = if (noteObj != null && noteObj.length() > 0) {
                val keys = noteObj.keys()
                buildList {
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = noteObj.optString(k, "").trim()
                        if (v.isNotEmpty()) add("$k：$v")
                    }
                }.joinToString("；")
            } else ""
            return RelationshipDimensions(
                closeness = o.optDouble("closeness", o.optDouble("亲近", 0.0)),
                trust = o.optDouble("trust", o.optDouble("信任", 0.0)),
                comfort = o.optDouble("comfort", o.optDouble("舒服", 0.0)),
                curiosity = o.optDouble("curiosity", o.optDouble("好奇", 0.0)),
                familiarity = o.optDouble(
                    "熟悉",
                    o.optDouble("familiarity", o.optDouble("tension", o.optDouble("别扭", 0.0)))
                ),
                stageNote = o.optString("note", o.optString("stage_note", fallbackNote))
            )
        }
    }
}

data class FactItem(
    val id: Long = 0L,
    val kind: String = "",
    val topic: String = "",
    val content: String = "",
    val score: Double = 0.0
)

data class MemorySnapshot(
    val dataDir: String = "",
    val dbPath: String = "",
    val day: String = "",
    val scheduleBlocks: List<ScheduleBlockItem> = emptyList(),
    val scheduleRaw: String = "",
    val events: List<String> = emptyList(),
    val userModelJson: JSONObject = JSONObject(),
    val userModelPrevJson: JSONObject? = null,
    val relationship: RelationshipDimensions = RelationshipDimensions(),
    val diaries: List<JSONObject> = emptyList(),
    val weekly: List<JSONObject> = emptyList(),
    val arcs: List<JSONObject> = emptyList(),
    val stuckDays: List<String> = emptyList(),
    val stuckBatches: List<String> = emptyList(),
    val stuckArcs: List<String> = emptyList(),
    val facts: List<FactItem> = emptyList(),
    val openQuestions: List<FactItem> = emptyList(),
    val highlights: List<String> = emptyList(),
    val styleNotes: List<String> = emptyList(),
    val messageCount: Int = 0
) {
    val totalStuck: Int
        get() = stuckDays.size + stuckBatches.size + stuckArcs.size

    companion object {
        fun fromJson(json: String): MemorySnapshot {
            return try {
                val o = JSONObject(json)
                val schedObj = o.optJSONObject("schedule") ?: JSONObject()
                val blkArr = schedObj.optJSONArray("blocks")
                    ?: schedObj.optJSONArray("items")
                    ?: schedObj.optJSONArray("timeline")
                    ?: JSONArray()
                val blocks = buildList {
                    for (i in 0 until blkArr.length()) {
                        blkArr.optJSONObject(i)?.let { b ->
                            add(
                                ScheduleBlockItem(
                                    start = b.optString("start", b.optString("from", "")),
                                    end = b.optString("end", b.optString("to", "")),
                                    activity = b.optString("activity", b.optString("what", b.optString("title", ""))),
                                    place = b.optString("place", b.optString("where", ""))
                                )
                            )
                        }
                    }
                }
                val evArr = o.optJSONArray("events") ?: JSONArray()
                val events = buildList {
                    for (i in 0 until evArr.length()) {
                        val item = evArr.opt(i)
                        if (item is JSONObject) {
                            val title = item.optString("summary", item.optString("event", item.optString("text", item.toString())))
                            add(title)
                        } else if (item != null) {
                            add(item.toString())
                        }
                    }
                }
                val journals = o.optJSONObject("journals") ?: JSONObject()
                val stuck = o.optJSONObject("stuck") ?: JSONObject()

                fun toObjList(arr: JSONArray?): List<JSONObject> = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optJSONObject(i)?.let { add(it) }
                        }
                    }
                }

                fun toStringList(arr: JSONArray?): List<String> = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val v = arr.opt(i)
                            if (v is JSONObject) {
                                val text = v.optString("text", v.optString("note", v.optString("summary", v.optString("content", v.toString()))))
                                add(text)
                            } else if (v != null && v != JSONObject.NULL) {
                                add(v.toString())
                            }
                        }
                    }
                }

                fun toFactList(arr: JSONArray?): List<FactItem> = buildList {
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            arr.optJSONObject(i)?.let { f ->
                                add(
                                    FactItem(
                                        id = f.optLong("id", 0L),
                                        kind = f.optString("kind", ""),
                                        topic = f.optString("topic", ""),
                                        content = f.optString("text", f.optString("content", f.optString("fact", f.toString()))),
                                        score = f.optDouble(
                                            "salience",
                                            f.optDouble("confidence", f.optDouble("importance", f.optDouble("score", 0.0)))
                                        )
                                    )
                                )
                            }
                        }
                    }
                }

                MemorySnapshot(
                    dataDir = o.optString("data_dir", ""),
                    dbPath = o.optString("db_path", ""),
                    day = o.optString("day", ""),
                    scheduleBlocks = blocks,
                    scheduleRaw = if (schedObj.length() > 0) schedObj.toString(2) else "",
                    events = events,
                    userModelJson = o.optJSONObject("user_model") ?: JSONObject(),
                    userModelPrevJson = o.optJSONObject("user_model_prev"),
                    relationship = RelationshipDimensions.fromJson(o.optJSONObject("relationship")),
                    diaries = toObjList(journals.optJSONArray("diaries")),
                    weekly = toObjList(journals.optJSONArray("weekly")),
                    arcs = toObjList(journals.optJSONArray("arcs")),
                    stuckDays = toStringList(stuck.optJSONArray("days")),
                    stuckBatches = toStringList(stuck.optJSONArray("batches")),
                    stuckArcs = toStringList(stuck.optJSONArray("arcs")),
                    facts = toFactList(o.optJSONArray("facts")),
                    openQuestions = toFactList(o.optJSONArray("open_questions")),
                    highlights = toStringList(o.optJSONArray("highlights")),
                    styleNotes = toStringList(o.optJSONArray("style_notes")),
                    messageCount = o.optInt("message_count", 0)
                )
            } catch (_: Exception) {
                MemorySnapshot()
            }
        }
    }
}

data class MetricsSnapshot(
    val overall: JSONObject = JSONObject(),
    val weeksJson: JSONArray = JSONArray(),
    val diffJson: JSONObject = JSONObject(),
    val audits: Map<String, Int> = emptyMap()
) {
    companion object {
        fun fromJson(json: String): MetricsSnapshot {
            return try {
                val o = JSONObject(json)
                val auditsObj = o.optJSONObject("audits") ?: JSONObject()
                val auditMap = buildMap {
                    val keys = auditsObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        put(k, auditsObj.optInt(k, 0))
                    }
                }
                MetricsSnapshot(
                    overall = o.optJSONObject("overall") ?: JSONObject(),
                    weeksJson = o.optJSONArray("weeks") ?: JSONArray(),
                    diffJson = o.optJSONObject("diff") ?: JSONObject(),
                    audits = auditMap
                )
            } catch (_: Exception) {
                MetricsSnapshot()
            }
        }
    }
}
