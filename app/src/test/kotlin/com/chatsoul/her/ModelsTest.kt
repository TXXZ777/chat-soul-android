package com.chatsoul.her

import com.chatsoul.her.bridge.EngineStatus
import com.chatsoul.her.bridge.LocalMessage
import com.chatsoul.her.bridge.LogEntry
import com.chatsoul.her.bridge.MemorySnapshot
import com.chatsoul.her.bridge.MindCard
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsTest {

    @Test
    fun parseEngineStatus() {
        val raw = JSONObject(
            """
            {
              "running": true,
              "mode": "qq",
              "card_summary": "林小满｜嘴上说随便，其实心里每件事都标着尺码。",
              "card_name": "林小满",
              "qq_connected": true,
              "tg_connected": false,
              "paused": false,
              "pending_count": 2,
              "activity": "在书桌前写东西",
              "energy": 0.78,
              "mood": "平静",
              "model": "mimo-v2.6-pro",
              "vision_model": "qwen3.5:9b",
              "mock": false,
              "db_path": "/data/user/0/com.chatsoul.her/files/her_data/engine.db",
              "data_dir": "/data/user/0/com.chatsoul.her/files/her_data",
              "banner": "chat-soul 在线了"
            }
            """.trimIndent()
        )
        val st = EngineStatus.fromJson(raw)
        assertTrue(st.running)
        assertEquals("qq", st.mode)
        assertEquals("林小满", st.cardName)
        assertTrue(st.qqConnected)
        assertFalse(st.tgConnected)
        assertEquals(2, st.pendingCount)
        assertEquals(0.78, st.energy, 0.001)
    }

    @Test
    fun parseMindCardAndBubbles() {
        val json = """
            [
              {
                "turn_id": "t_101",
                "trigger": "user",
                "heard": "他说今天下雨懒得出门",
                "feel": {"label": "有点想笑", "valence": 0.4, "intensity": 0.6, "cause": "他老拖延"},
                "want": "顺着逗他一句",
                "guard": "别说太多说教",
                "open_loop": "周末约饭",
                "topic": "天气",
                "action": "reply",
                "ts": 1700000100.0,
                "bubbles": [
                  {"ts": 1700000102.0, "text": "你哪天不懒得动", "src": "qq"}
                ]
              }
            ]
        """.trimIndent()
        val cards = MindCard.listFromJson(json)
        assertEquals(1, cards.size)
        val c = cards[0]
        assertEquals("t_101", c.turnId)
        assertEquals("有点想笑", c.feel.label)
        assertEquals("顺着逗他一句", c.want)
        assertEquals(1, c.bubbles.size)
        assertEquals("你哪天不懒得动", c.bubbles[0].text)
    }

    @Test
    fun parseLogsAndMemorySnapshot() {
        val logs = LogEntry.listFromJson(
            """[{"ts": 1700000000.0, "level": "INFO", "logger": "engine.onebot", "text": "QQ 已连上"}]"""
        )
        assertEquals(1, logs.size)
        assertEquals("engine.onebot", logs[0].logger)

        val mem = MemorySnapshot.fromJson(
            """
            {
              "data_dir": "/data/user/0/com.chatsoul.her/files/her_data",
              "db_path": "/data/user/0/com.chatsoul.her/files/her_data/engine.db",
              "day": "2026-12-18",
              "schedule": {"blocks": [{"start": "09:00", "end": "11:30", "activity": "整理笔记", "place": "图书馆"}]},
              "relationship": {"closeness": 0.7, "trust": 0.8, "comfort": 0.75, "curiosity": 0.65, "熟悉": 0.82},
              "stuck": {"days": ["2026-12-10"], "batches": [], "arcs": []},
              "facts": [{"id": 1, "kind": "fact", "topic": "咖啡", "text": "晚上常喝热美式", "salience": 0.8}],
              "open_questions": [{"id": 2, "kind": "open_question", "text": "周五几点下班", "importance": 0.6}],
              "highlights": ["上次雨夜聊得很晚"],
              "style_notes": ["少用感叹号"],
              "message_count": 42
            }
            """.trimIndent()
        )
        assertEquals("2026-12-18", mem.day)
        assertEquals(1, mem.scheduleBlocks.size)
        assertEquals("整理笔记", mem.scheduleBlocks[0].activity)
        assertEquals(1, mem.totalStuck)
        assertEquals(0.7, mem.relationship.closeness, 0.001)
        assertEquals(0.82, mem.relationship.familiarity, 0.001)
        assertEquals("咖啡", mem.facts[0].topic)
        assertEquals(0.8, mem.facts[0].score, 0.001)
        assertEquals(42, mem.messageCount)
    }

    @Test
    fun parseLocalMessageWithImages() {
        val msgs = LocalMessage.listFromJson(
            """
            [
              {
                "id": 42,
                "role": "user",
                "text": "[图片：1. 人物：无 2. 文字：生煎4只] 刚买的生煎",
                "caption": "刚买的生煎",
                "images": ["/data/user/0/com.chatsoul.her/files/her_data/media/local_1_0.png"],
                "ts": 1700000200.0
              }
            ]
            """.trimIndent()
        )
        assertEquals(1, msgs.size)
        assertEquals("刚买的生煎", msgs[0].caption)
        assertEquals(1, msgs[0].images.size)
        assertEquals("/data/user/0/com.chatsoul.her/files/her_data/media/local_1_0.png", msgs[0].images[0])
    }
}
