"""Android 桥接层：在 Chaquopy 单线程 asyncio 事件循环中托管完整的 chat-soul 引擎。"""

from __future__ import annotations

import asyncio
import concurrent.futures
import json
import logging
import logging.handlers
import os
import shutil
import threading
import time
import uuid
import zipfile
from collections import deque
from pathlib import Path
from typing import Any
from zoneinfo import ZoneInfo

# 在导入任何 httpx/ssl 模块前，强制使用 certifi CA 证书包，解决 Android Python SSL 找不到系统 CA 的问题
try:
    import certifi
    _ca = certifi.where()
    if _ca:
        os.environ.setdefault("SSL_CERT_FILE", _ca)
        os.environ.setdefault("REQUESTS_CA_BUNDLE", _ca)
except Exception:
    pass

from engine import cleanup, config, console, memory, metrics, onebot, persona, responder, telegram, util, vision, weight
from engine.config import Settings, describe
from engine.engine import Engine
from engine.llm import build_llm
from engine.store import Store, normalize_relationship

log = logging.getLogger("android.bridge")


def _json(obj: Any) -> str:
    return json.dumps(obj, ensure_ascii=False, default=str)


def _err_text(exc: BaseException, timeout_msg: str = "操作超时，请检查网络或模型响应速度") -> str:
    if isinstance(exc, (concurrent.futures.TimeoutError, asyncio.TimeoutError, TimeoutError)):
        return timeout_msg
    return str(exc) or type(exc).__name__


class _BridgeLogHandler(logging.Handler):
    """拦截 root logger 并实时转发给 Kotlin 终端日志流。"""

    def __init__(self, runtime: "HerRuntime"):
        super().__init__()
        self.runtime = runtime
        self.setFormatter(
            logging.Formatter("%(asctime)s %(levelname)-7s %(name)s | %(message)s", "%m-%d %H:%M:%S")
        )

    def emit(self, record: logging.LogRecord) -> None:
        try:
            text = self.format(record)
            item = {
                "type": "log",
                "ts": float(record.created or time.time()),
                "level": str(record.levelname or "INFO"),
                "logger": str(record.name or ""),
                "text": text,
            }
            self.runtime.append_log(item)
            self.runtime.emit_event(item)
        except Exception:
            pass


class _AndroidLocalTransport:
    def __init__(self, runtime: "HerRuntime"):
        self.runtime = runtime
        self._active_turn_id = ""

    def set_active_turn_id(self, tid: str) -> None:
        self._active_turn_id = str(tid or "")

    def stop_typing(self) -> None:
        self.runtime.emit_event({"type": "her_typing", "active": False})

    async def typing(self) -> None:
        self.runtime.emit_event({"type": "her_typing", "active": True})

    async def send(self, text: str) -> util.SendResult:
        self.runtime.emit_event({"type": "her_typing", "active": False})
        self.runtime.emit_event({
            "type": "bubble_sent",
            "ts": time.time(),
            "text": text,
            "channel": "local",
            "turn_id": self._active_turn_id,
        })
        return util.SendResult(delivered_text=text, complete=True)

    def show_inner_thought(self, response) -> None:
        if not response:
            return
        tlog = logging.getLogger("engine.local")
        parts = []
        if getattr(response, "heard", ""):
            parts.append(f"💬 听到：{response.heard}")
        feel = getattr(response, "feel", None)
        if feel and isinstance(feel, dict):
            fl = feel.get("label", "")
            fc = feel.get("cause", "")
            if fl:
                parts.append(f"❤️  感受：{fl}" + (f" ({fc})" if fc else ""))
        if getattr(response, "want", ""):
            parts.append(f"💭 想法：{response.want}")
        if getattr(response, "guard", ""):
            parts.append(f"⚠️  顾虑：{response.guard}")
        if getattr(response, "open_loop", ""):
            parts.append(f"🔄 未完：{response.open_loop}")
        if parts:
            tlog.info("=" * 60)
            for p in parts:
                tlog.info("  %s", p)
            tlog.info("=" * 60)


class _AndroidOneBotTransport(onebot.OneBotTransport):
    def __init__(self, client, engine, runtime: "HerRuntime"):
        super().__init__(client, engine)
        self.runtime = runtime
        self._active_turn_id = ""

    def set_active_turn_id(self, tid: str) -> None:
        self._active_turn_id = str(tid or "")

    def stop_typing(self) -> None:
        self.runtime.emit_event({"type": "her_typing", "active": False})

    async def typing(self) -> None:
        self.runtime.emit_event({"type": "her_typing", "active": True})
        await super().typing()

    async def send(self, text: str) -> util.SendResult:
        self.runtime.emit_event({"type": "her_typing", "active": False})
        res = await super().send(text)
        delivered = res.delivered_text if res else text
        if delivered:
            self.runtime.emit_event({
                "type": "bubble_sent",
                "ts": time.time(),
                "text": delivered,
                "channel": "qq",
                "turn_id": self._active_turn_id,
            })
        return res


class _AndroidTelegramTransport(telegram.TelegramTransport):
    def __init__(self, api, engine, runtime: "HerRuntime"):
        super().__init__(api, engine)
        self.runtime = runtime
        self._active_turn_id = ""

    def set_active_turn_id(self, tid: str) -> None:
        self._active_turn_id = str(tid or "")

    def stop_typing(self) -> None:
        self.runtime.emit_event({"type": "her_typing", "active": False})

    async def typing(self) -> None:
        self.runtime.emit_event({"type": "her_typing", "active": True})
        await super().typing()

    async def send(self, text: str):
        self.runtime.emit_event({"type": "her_typing", "active": False})
        res = await super().send(text)
        delivered = res.delivered_text if res else text
        if delivered:
            self.runtime.emit_event({
                "type": "bubble_sent",
                "ts": time.time(),
                "text": delivered,
                "channel": "telegram",
                "turn_id": self._active_turn_id,
            })
        return res


class _CompositeTransport:
    """QQ + Telegram 双通道共存时按最近活跃输入通道路由，保持唯一 SendResult 记账。"""

    def __init__(self, qq_tr: _AndroidOneBotTransport | None,
                 tg_tr: _AndroidTelegramTransport | None,
                 runtime: "HerRuntime",
                 store: Store | None = None):
        self.qq = qq_tr
        self.tg = tg_tr
        self.runtime = runtime
        saved = None
        if store is not None:
            try:
                saved = str(store.kv_get("android_active_channel") or "").strip().lower()
            except Exception:
                saved = None
        if saved == "telegram" and tg_tr is not None:
            self.active_channel = "telegram"
        elif saved == "qq" and qq_tr is not None:
            self.active_channel = "qq"
        else:
            self.active_channel = "qq" if qq_tr is not None else "telegram"

    def set_active_turn_id(self, tid: str) -> None:
        if self.qq is not None:
            self.qq.set_active_turn_id(tid)
        if self.tg is not None:
            self.tg.set_active_turn_id(tid)

    def stop_typing(self) -> None:
        self.runtime.emit_event({"type": "her_typing", "active": False})

    def _qq_bound(self) -> bool:
        if self.qq is None or self.qq.engine is None:
            return False
        return bool(self.qq._uid())

    def _tg_bound(self) -> bool:
        if self.tg is None or self.tg.engine is None:
            return False
        return bool(self.tg._chat_id())

    def _current(self):
        # 仅当当前活跃通道从未绑定账号时才回退到另一已绑定通道；
        # 避免 QQ/TG 偶发 2 秒断线重连时把气泡串发到另一通道（应留给 outbox 原地重试）。
        if self.active_channel == "telegram" and self.tg is not None:
            if self._tg_bound() or not self._qq_bound():
                return self.tg
            return self.qq
        if self.qq is not None:
            if self._qq_bound() or not self._tg_bound():
                return self.qq
            return self.tg
        return self.tg

    async def typing(self) -> None:
        tr = self._current()
        if tr is not None:
            await tr.typing()

    async def send(self, text: str):
        tr = self._current()
        if tr is None:
            raise RuntimeError("没有可用的发送通道")
        return await tr.send(text)

    def show_inner_thought(self, response) -> None:
        tr = self._current()
        if tr is not None and hasattr(tr, "show_inner_thought"):
            tr.show_inner_thought(response)


class HerRuntime:
    def __init__(self):
        self.data_dir: Path = Path(".")
        self.defaults_dir: Path = Path(".")
        self.event_callback = None
        self.logs: deque[dict] = deque(maxlen=600)
        self._log_lock = threading.Lock()
        self._loop: asyncio.AbstractEventLoop | None = None
        self._thread: threading.Thread | None = None
        self._started_evt = threading.Event()

        self.engine: Engine | None = None
        self.store: Store | None = None
        self.llm = None
        self.qq_client: onebot.OneBotClient | None = None
        self.tg_api: telegram.TelegramAPI | None = None
        self.composite: _CompositeTransport | None = None
        self._channel_tasks: list[asyncio.Task] = []
        self._wake_tasks: set[asyncio.Task] = set()
        self._mode: str = "stopped"
        self._qq_connected: bool = False
        self._tg_connected: bool = False
        self._is_fg: bool = True
        self._last_banner: str = ""
        self._state_lock = threading.RLock()
        self._secret_presence: dict[str, bool] = {"api_key": False, "qq_token": False, "bot_token": False}
        self._pending_local_messages: list[dict] = []

    def init(self, data_dir: str, defaults_dir: str, event_callback) -> str:
        self.data_dir = Path(data_dir)
        self.defaults_dir = Path(defaults_dir)
        self.event_callback = event_callback
        os.environ["SHE_DATA_DIR"] = str(self.data_dir)
        (self.data_dir / "data").mkdir(parents=True, exist_ok=True)
        (self.data_dir / "media").mkdir(parents=True, exist_ok=True)

        for name in ("persona.md",):
            dst = self.data_dir / name
            src = self.defaults_dir / name
            if not dst.exists() and src.exists():
                shutil.copy2(src, dst)

        cfg_file = self.data_dir / "config.json"
        if not cfg_file.exists():
            # 移动端默认关闭 PC 端口扫描代理；其余保持与 config.Settings 一致
            cfg_file.write_text(
                json.dumps({"telegram_auto_proxy": False}, ensure_ascii=False, indent=2),
                encoding="utf-8",
            )

        self._preload_log_tail()
        self._setup_logging()
        self._ensure_loop()
        log.info("Android 运行时初始化完成，数据目录：%s", self.data_dir)
        return _json({"ok": True, "data_dir": str(self.data_dir)})

    def _preload_log_tail(self, max_lines: int = 250) -> None:
        log_file = self.data_dir / "data" / "engine.log"
        if not log_file.is_file():
            return
        try:
            lines = log_file.read_text(encoding="utf-8", errors="replace").splitlines()[-max_lines:]
            with self._log_lock:
                self.logs.clear()
                for ln in lines:
                    if not ln.strip():
                        continue
                    lvl = "INFO"
                    if " ERROR " in ln or " CRITICAL " in ln:
                        lvl = "ERROR"
                    elif " WARNING " in ln or " WARN " in ln:
                        lvl = "WARNING"
                    self.logs.append({
                        "type": "log",
                        "ts": 0.0,
                        "level": lvl,
                        "logger": "",
                        "text": ln,
                    })
        except Exception:
            pass

    def _setup_logging(self) -> None:
        root = logging.getLogger()
        root.setLevel(logging.INFO)
        log_file = self.data_dir / "data" / "engine.log"
        log_file.parent.mkdir(parents=True, exist_ok=True)
        for h in list(root.handlers):
            if isinstance(h, _BridgeLogHandler):
                root.removeHandler(h)
            elif isinstance(h, logging.handlers.RotatingFileHandler):
                try:
                    if Path(getattr(h, "baseFilename", "")) == log_file:
                        root.removeHandler(h)
                        h.close()
                except Exception:
                    pass
        handler = _BridgeLogHandler(self)
        root.addHandler(handler)
        try:
            fh = logging.handlers.RotatingFileHandler(
                str(log_file), maxBytes=2 * 1024 * 1024, backupCount=3, encoding="utf-8"
            )
            fh.setFormatter(logging.Formatter(
                "%(asctime)s %(levelname)-7s %(name)s | %(message)s", "%m-%d %H:%M:%S"
            ))
            root.addHandler(fh)
        except Exception:
            pass
        for noisy in ("httpx", "httpcore", "websockets", "asyncio"):
            logging.getLogger(noisy).setLevel(logging.WARNING)

    def _ensure_loop(self) -> asyncio.AbstractEventLoop:
        if self._loop is not None and self._thread is not None and self._thread.is_alive():
            return self._loop
        self._started_evt.clear()

        def _runner():
            loop = asyncio.new_event_loop()
            asyncio.set_event_loop(loop)
            self._loop = loop
            self._started_evt.set()
            loop.run_forever()

        self._thread = threading.Thread(target=_runner, daemon=True, name="her-asyncio")
        self._thread.start()
        self._started_evt.wait(timeout=10.0)
        assert self._loop is not None
        return self._loop

    def append_log(self, item: dict) -> None:
        with self._log_lock:
            self.logs.append(item)

    def emit_event(self, payload: dict) -> None:
        cb = self.event_callback
        if cb is None:
            return
        try:
            cb.onEvent(_json(payload))
        except Exception:
            pass

    def _run_coro(self, coro, *, wait: bool = False, timeout: float = 120.0,
                  cancel_on_timeout: bool = True):
        loop = self._ensure_loop()
        fut = asyncio.run_coroutine_threadsafe(coro, loop)
        if not wait:
            return None
        try:
            return fut.result(timeout=timeout)
        except concurrent.futures.TimeoutError:
            if cancel_on_timeout:
                fut.cancel()
            raise

    def _run_on_loop(self, fn, *, timeout: float = 15.0):
        if self._thread is not None and threading.current_thread() is self._thread:
            return fn()
        return self._run_coro(self._coro_wrap(fn), wait=True, timeout=timeout)

    def _load_settings(self, secrets_json: str = "") -> Settings:
        secrets: dict[str, Any] = {}
        if secrets_json:
            try:
                raw = json.loads(secrets_json)
                if isinstance(raw, dict):
                    secrets = raw
                    for k in ("api_key", "qq_token", "bot_token"):
                        self._secret_presence[k] = bool(str(raw.get(k) or "").strip())
            except Exception:
                pass
        # 临时注入内存字典对应的密钥到环境变量供 config.load 统一校验
        restore: dict[str, str | None] = {}
        mapping = {
            "api_key": "DEEPSEEK_API_KEY",
            "qq_token": "QQ_TOKEN",
            "bot_token": "TELEGRAM_BOT_TOKEN",
        }
        with self._state_lock:
            for field_key, env_key in mapping.items():
                restore[env_key] = os.environ.get(env_key)
                val = str(secrets.get(field_key) or "").strip()
                if val:
                    os.environ[env_key] = val
                else:
                    os.environ.pop(env_key, None)
            try:
                settings = config.load()
            finally:
                for env_key, old_val in restore.items():
                    if old_val is None:
                        os.environ.pop(env_key, None)
                    else:
                        os.environ[env_key] = old_val
        return settings

    def _open_store(self, settings: Settings, *, readonly: bool = False) -> tuple[Store, Any]:
        db_path = settings.db_path
        if readonly and db_path != ":memory:":
            p = Path(db_path)
            if not p.exists() or p.stat().st_size == 0:
                db_path = ":memory:"
        store = Store(db_path, readonly=readonly)
        try:
            store.caps["style_note"] = int(settings.style_note_cap)
            store.caps["life_event"] = int(settings.life_event_cap)
            store.caps["turn_log"] = int(settings.turn_log_cap)
            store.caps["fact"] = int(getattr(settings, "fact_cap", 150))
        except Exception:
            pass
        tzi = util.tz(settings)
        try:
            store.set_timezone(tzi, getattr(settings, "day_rollover_hour", 4.0))
        except Exception:
            pass
        return store, tzi

    # ---------------- 生命周期 ---------------- #
    def start_engine(self, mode: str, secrets_json: str = "") -> str:
        mode = str(mode or "local").strip().lower()
        if mode not in {"qq", "telegram", "both", "local"}:
            mode = "local"
        try:
            res = self._run_coro(self._async_start(mode, secrets_json), wait=True, timeout=420.0)
            return _json(res)
        except concurrent.futures.TimeoutError:
            err = "启动超时：首次排今日日程耗时过长，请检查网络或模型响应速度"
            log.error(err)
            self._emit_status(error=err)
            return _json({"ok": False, "error": err})
        except Exception as exc:
            log.exception("启动引擎失败")
            err = f"{type(exc).__name__}: {exc}"
            self._emit_status(error=err)
            return _json({"ok": False, "error": err})

    async def _async_start(self, mode: str, secrets_json: str) -> dict:
        await self._async_stop()
        settings = self._load_settings(secrets_json)
        if mode in {"qq", "telegram", "both"} and (settings.mock or not settings.api_key):
            err = "QQ / Telegram 真实通道需要填写 API Key 且不能开启 mock"
            self._emit_status(error=err)
            return {"ok": False, "error": err}
        if mode in {"telegram", "both"} and not settings.bot_token:
            err = "缺少 TELEGRAM_BOT_TOKEN，请先在配置页填写"
            self._emit_status(error=err)
            return {"ok": False, "error": err}
        if mode == "local" and (not settings.api_key and not settings.mock):
            log.warning("尚未填写 API Key，本地试聊自动启用离线假模型（mock）")
            settings.mock = True
        if settings.mock and settings.db_path != ":memory:":
            log.warning("[mock] 离线假模型不写持久库：本次使用内存库运行")
            settings.db_path = ":memory:"

        store = None
        llm = None
        qq_client = None
        tg_api = None
        try:
            store, tzi = self._open_store(settings)
            llm = build_llm(settings)

            transport: Any
            if mode == "local":
                transport = _AndroidLocalTransport(self)
            elif mode == "qq":
                qq_client = onebot.OneBotClient(settings.qq_ws, settings.qq_token, settings.qq_self_id)
                transport = _AndroidOneBotTransport(qq_client, None, self)
            elif mode == "telegram":
                tg_api = telegram.TelegramAPI(
                    settings.bot_token,
                    proxy=settings.telegram_proxy,
                    auto_proxy=getattr(settings, "telegram_auto_proxy", False),
                )
                transport = _AndroidTelegramTransport(tg_api, None, self)
            else:
                qq_client = onebot.OneBotClient(settings.qq_ws, settings.qq_token, settings.qq_self_id)
                tg_api = telegram.TelegramAPI(
                    settings.bot_token,
                    proxy=settings.telegram_proxy,
                    auto_proxy=getattr(settings, "telegram_auto_proxy", False),
                )
                qq_tr = _AndroidOneBotTransport(qq_client, None, self)
                tg_tr = _AndroidTelegramTransport(tg_api, None, self)
                transport = _CompositeTransport(qq_tr, tg_tr, self, store=store)
                self.composite = transport

            engine = Engine(settings, store, llm, transport, tzi)
            engine.set_background_mode(not self._is_fg)

            if hasattr(transport, "engine"):
                transport.engine = engine
            if isinstance(transport, _CompositeTransport):
                if transport.qq:
                    transport.qq.engine = engine
                if transport.tg:
                    transport.tg.engine = engine

            # 挂载内心独白 & 唤醒调度钩子
            def _on_thought(response, turn_id: str = "", proactive: bool = False):
                self.emit_event({
                    "type": "inner_thought",
                    "turn_id": turn_id,
                    "ts": time.time(),
                    "action": getattr(response, "action", "reply"),
                    "wait_seconds": float(getattr(response, "wait_seconds", 0.0) or 0.0),
                    "n": len(getattr(response, "messages", []) or []),
                    "heard": getattr(response, "heard", "") or "",
                    "feel": getattr(response, "feel", {}) or {},
                    "want": getattr(response, "want", "") or "",
                    "guard": getattr(response, "guard", "") or "",
                    "open_loop": getattr(response, "open_loop", "") or "",
                    "topic": getattr(response, "topic", "") or "",
                    "proactive": bool(proactive),
                })
                self._emit_status()

            def _on_wake(target_ts: float, reason: str = ""):
                self.emit_event({
                    "type": "schedule_wake",
                    "target_ts": float(target_ts),
                    "reason": reason,
                })

            engine.on_inner_thought = _on_thought
            engine.on_schedule_wake = _on_wake
            engine.on_status_tick = self._emit_status

            orig_handle_command = engine.handle_command

            async def _wrapped_handle_command(text: str, chat_id: int | None):
                try:
                    return await orig_handle_command(text, chat_id)
                finally:
                    self._emit_status()

            engine.handle_command = _wrapped_handle_command  # type: ignore[method-assign]

            # 包一层 on_user_text 记录用户发言到实时流（不破坏原语义）
            orig_on_user_text = engine.on_user_text

            async def _wrapped_on_user_text(text: str, *, ts: float | None = None,
                                            mid: int = 0, meta: dict | None = None):
                if isinstance(transport, _CompositeTransport):
                    ch_hint = str(getattr(engine, "_last_input_channel", "") or "")
                    engine._last_input_channel = ""
                    prev_ch = transport.active_channel
                    if ch_hint in ("qq", "telegram"):
                        transport.active_channel = ch_hint
                    elif mid:
                        transport.active_channel = "qq"
                    ch = transport.active_channel
                    if ch != prev_ch:
                        try:
                            store.kv_set("android_active_channel", ch)
                        except Exception:
                            pass
                else:
                    ch = "local" if mode == "local" else ("qq" if mode == "qq" else "telegram")
                if not (isinstance(meta, dict) and meta.get("_ui_emitted")):
                    self.emit_event({
                        "type": "user_message",
                        "ts": float(ts or time.time()),
                        "text": str(text or ""),
                        "channel": ch,
                    })
                clean_meta = None
                if isinstance(meta, dict):
                    clean_meta = {k: v for k, v in meta.items() if k != "_ui_emitted"}
                return await orig_on_user_text(text, ts=ts, mid=mid, meta=clean_meta)

            engine.on_user_text = _wrapped_on_user_text  # type: ignore[method-assign]

            self.engine = engine
            self.store = store
            self.llm = llm
            self.qq_client = qq_client
            self.tg_api = tg_api
            self._mode = mode

            log.info("正在启动……chat-soul 得先给自己排今天的事，第一次大概二三十秒，别关窗口。")
            if mode in {"qq", "both"} and settings.qq_owner_id:
                onebot.apply_owner_preset(store, settings.qq_owner_id)
            if mode in {"telegram", "both"} and settings.owner_chat_id:
                if int(store.kv_get("owner_chat_id") or 0) != int(settings.owner_chat_id):
                    store.kv_set("owner_chat_id", int(settings.owner_chat_id))
                    log.info("按预设 OWNER_CHAT_ID 绑定主人 chat_id=%s", settings.owner_chat_id)
            await engine.boot(settings.seed, settings.hint)
        except BaseException:
            if self.engine is None:
                for res_obj, close_coro in (
                    (qq_client, qq_client.close() if qq_client is not None else None),
                    (tg_api, tg_api.aclose() if tg_api is not None else None),
                    (llm, llm.aclose() if llm is not None else None),
                ):
                    if res_obj is not None and close_coro is not None:
                        try:
                            await close_coro
                        except BaseException:
                            pass
                if store is not None:
                    try:
                        store.close()
                    except BaseException:
                        pass
            await self._async_stop()
            raise

        banner = self._format_banner(settings, engine.card, mode)
        self._last_banner = banner
        for line in banner.splitlines():
            log.info("%s", line)

        if mode in {"qq", "both"} and qq_client is not None:
            self._channel_tasks.append(
                asyncio.create_task(self._qq_supervisor(engine, qq_client), name="qq-loop")
            )
        if mode in {"telegram", "both"} and tg_api is not None:
            self._tg_connected = False
            self._channel_tasks.append(
                asyncio.create_task(self._tg_supervisor(engine, tg_api), name="tg-loop")
            )

        self._emit_status()
        return {"ok": True, "mode": mode, "banner": banner,
                "card_summary": persona.summary_line(engine.card)}

    async def _tg_supervisor(self, engine: Engine, api: telegram.TelegramAPI) -> None:
        orig_get_updates = api.get_updates

        async def _guarded_get_updates(*args, **kwargs):
            try:
                updates = await orig_get_updates(*args, **kwargs)
            except asyncio.CancelledError:
                raise
            except Exception:
                if self._tg_connected:
                    self._tg_connected = False
                    self._emit_status()
                raise
            if not self._tg_connected:
                self._tg_connected = True
                self._emit_status()
            return updates

        api.get_updates = _guarded_get_updates  # type: ignore[method-assign]
        try:
            try:
                me = await api.call("getMe")
                if not self._tg_connected:
                    self._tg_connected = True
                    log.info("Telegram 已连上：@%s", me.get("username") or me.get("id") or "")
                    self._emit_status()
            except asyncio.CancelledError:
                raise
            except Exception as exc:
                log.warning("Telegram 首次连通检查失败（将继续长轮询重试）：%s", exc)
            await telegram.poll_loop(engine, api)
        finally:
            if self._tg_connected:
                self._tg_connected = False
                self._emit_status()

    async def _qq_supervisor(self, engine: Engine, client: onebot.OneBotClient) -> None:
        # 复用原版 onebot.run_loop，同时探测连接状态供状态栏展示
        orig_connect = client.connect
        orig_close = client.close

        async def _conn():
            await orig_connect()
            self._qq_connected = True
            self._emit_status()
            engine.outbox.notify()

        async def _cls():
            self._qq_connected = False
            self._emit_status()
            await orig_close()

        client.connect = _conn  # type: ignore[method-assign]
        client.close = _cls  # type: ignore[method-assign]
        await onebot.run_loop(engine, client)

    def _format_banner(self, settings: Settings, card: dict, mode: str) -> str:
        lines = [
            "=" * 62,
            f"chat-soul 在线了：{persona.summary_line(card)}",
            describe(settings),
        ]
        if mode in {"qq", "both"}:
            lines.append(f"  QQ 通道：{settings.qq_ws}")
            lines.append("  去 QQ 找 chat-soul 发消息。没有预设或既有绑定时，首条符合条件的私聊会绑定账号。")
        if mode in {"telegram", "both"}:
            lines.append("  Telegram 通道：已开启长轮询")
        if mode == "local":
            lines.append("  本地试聊模式：直接在 App 内测试对话与心声")
        lines.append("=" * 62)
        return "\n".join(lines)

    def stop_engine(self) -> str:
        try:
            self._run_coro(self._async_stop(), wait=True, timeout=30.0)
            return _json({"ok": True})
        except Exception as exc:
            return _json({"ok": False, "error": _err_text(exc, "停止引擎超时，请稍候重试")})

    async def _async_stop(self) -> None:
        stop_tasks = list(self._channel_tasks) + list(self._wake_tasks)
        for t in stop_tasks:
            t.cancel()
        if stop_tasks:
            await asyncio.gather(*stop_tasks, return_exceptions=True)
        self._channel_tasks.clear()
        self._wake_tasks.clear()
        if self.qq_client is not None:
            try:
                await self.qq_client.close()
            except Exception:
                pass
            self.qq_client = None
        if self.tg_api is not None:
            try:
                await self.tg_api.aclose()
            except Exception:
                pass
            self.tg_api = None
        if self.engine is not None:
            try:
                await self.engine.shutdown()
            except Exception:
                pass
            self.engine = None
        self.store = None
        self.llm = None
        self.composite = None
        self._qq_connected = False
        self._tg_connected = False
        self._mode = "stopped"
        self._last_banner = ""
        self.emit_event({"type": "her_typing", "active": False})
        self._emit_status()

    # ---------------- 交互与调度钩子 ---------------- #
    def send_local_text(self, text: str) -> str:
        if self.engine is None or not self.engine.running:
            return _json({"ok": False, "error": "引擎未启动"})
        self._run_coro(self.engine.on_user_text(str(text or "")), wait=False)
        return _json({"ok": True})

    def _persist_local_images(self, paths: list[str]) -> list[str]:
        media_dir = self.data_dir / "media"
        media_dir.mkdir(parents=True, exist_ok=True)
        saved: list[str] = []
        stamp = int(time.time() * 1000)
        for idx, raw_p in enumerate(paths[:4]):
            src = Path(str(raw_p))
            if not src.is_file():
                continue
            try:
                if src.resolve().parent == media_dir.resolve():
                    saved.append(str(src))
                    continue
                ext = src.suffix.lower()
                if ext not in {".png", ".jpg", ".jpeg", ".webp", ".gif"}:
                    ext = ".jpg"
                dst = media_dir / f"local_{stamp}_{idx}{ext}"
                shutil.copy2(src, dst)
                saved.append(str(dst))
            except Exception:
                saved.append(str(src))
        return saved

    def send_local_images(self, text: str, image_paths_json: str) -> str:
        eng = self.engine
        if eng is None or not eng.running:
            return _json({"ok": False, "error": "引擎未启动"})
        try:
            paths = json.loads(image_paths_json or "[]")
        except Exception:
            paths = []

        saved_paths = self._persist_local_images([str(p) for p in (paths or []) if p])
        caption = str(text or "").strip()
        if not saved_paths and not caption:
            return _json({"ok": False, "error": "未找到可发送的图片"})

        now = time.time()
        pending_entry = {
            "id": -int(now * 1000),
            "role": "user",
            "text": caption,
            "caption": caption,
            "images": saved_paths,
            "ts": now,
            "weight": 0.0,
            "weight_src": "local",
        }
        with self._state_lock:
            self._pending_local_messages.append(pending_entry)

        # 立即把原图气泡推给前端，就像 QQ/微信发图一样；看图转写放后台给模型
        self.emit_event({
            "type": "user_message",
            "ts": now,
            "text": caption,
            "caption": caption,
            "images": saved_paths,
            "channel": "local",
        })

        async def _go():
            try:
                if not eng.running:
                    return
                raws: list[bytes] = []
                for p in saved_paths:
                    try:
                        raws.append(Path(p).read_bytes())
                    except Exception:
                        raws.append(b"")
                eng.hold_debounce(65.0)
                log.info("正在后台看图转述给模型（共 %d 张）…", len(raws))
                descs: list[str] = ["" for _ in raws]
                try:
                    has_local = bool((getattr(eng.settings, "vision_model", "") or "").strip())
                    if has_local:
                        descs = await vision.describe(eng.settings, raws)
                    else:
                        descs = await vision.describe_main(eng.llm, eng.settings, raws)
                    log.info("看图完成（%d/%d 张识别出内容）", sum(1 for d in descs if d), len(descs))
                except asyncio.CancelledError:
                    raise
                except Exception as exc:
                    log.warning("看图识别异常，降级为图片占位继续发送：%s", exc)
                if not eng.running:
                    return
                parts = []
                for d in descs:
                    parts.append(f"[图片：{util.squash(d, 4000)}]" if d else "[图片]")
                body = " ".join(parts)
                if caption:
                    body = f"{body} {caption}".strip()
                await eng.on_user_text(
                    body,
                    ts=time.time(),
                    meta={"local_images": saved_paths, "caption": caption, "_ui_emitted": True},
                )
            finally:
                with self._state_lock:
                    if pending_entry in self._pending_local_messages:
                        self._pending_local_messages.remove(pending_entry)

        async def _spawn_in_engine():
            eng.spawn(_go())

        self._run_coro(_spawn_in_engine(), wait=False)
        return _json({"ok": True})

    def note_local_typing(self, is_typing: bool) -> None:
        if self.engine is not None and self.engine.running:
            self._run_coro(self._set_typing(bool(is_typing)), wait=False)

    async def _set_typing(self, is_typing: bool) -> None:
        if self.engine is not None:
            self.engine.note_typing(is_typing)

    async def _force_proactive_android(self, engine: Engine) -> None:
        """与 PC /force 同语义，但统一 turn_id 确保 MindCard 气泡关联与回滚一致。"""
        scene = memory.assemble(engine, trigger="heartbeat")
        if str(getattr(engine.settings, "pipeline", "legacy")).lower() == "unified":
            response = await responder.respond(engine, scene, proactive=True)
            if response is None:
                log.info("（模型没有回应）")
                return
            tid = uuid.uuid4().hex[:12]
            responder.apply(engine, scene, response, turn_id=tid)
            if response.is_silent:
                log.info("（她选择不说话：%s）", response.want or response.heard)
                return
            if response.is_wait:
                log.info("（她说等 %.0f 秒：%s）", response.wait_seconds, response.want or response.heard)
                return
            if not response.messages:
                log.info("（她决定开口，但没有写出内容）")
                return
            engine.outbox.enqueue_bubbles(
                response.messages, kind="proactive", ttl=1500.0, turn_id=tid,
            )
            engine.note_turn()
            engine.maybe_consolidate()
            return
        await console._force_proactive(engine)

    def run_silent_command(self, cmd: str) -> str:
        if self.engine is None or not self.engine.running:
            return _json({"ok": False, "error": "引擎未启动"})

        clean = (cmd or "").strip()
        verb = clean.split()[0].lower() if clean else ""
        res_msg = f"已执行 {verb}"

        async def _go():
            nonlocal res_msg
            assert self.engine is not None
            if verb == "/tick":
                await self.engine.heartbeat.tick()
                res_msg = "已跑完一次心跳"
            elif verb == "/force":
                if self._mode != "local":
                    res_msg = "当前仅支持在「本地试聊」模式手动触发主动思考"
                else:
                    self.engine.spawn(self._force_proactive_android(self.engine))
                    res_msg = "已触发一次主动思考，请到「心声」或「本地试聊」查看"
            else:
                await self.engine.handle_command(clean, None)
            self._emit_status()

        try:
            self._run_coro(_go(), wait=True, timeout=30.0)
            return _json({"ok": True, "message": res_msg})
        except Exception as exc:
            return _json({"ok": False, "error": _err_text(exc, "执行指令超时")})

    def trigger_wake_tick(self, reason: str = "alarm") -> str:
        if self.engine is None or not self.engine.running:
            return _json({"ok": False, "error": "引擎未运行"})

        async def _wake():
            cur = asyncio.current_task()
            if cur is not None:
                self._wake_tasks.add(cur)
            try:
                eng = self.engine
                if eng is None or not eng.running:
                    return
                log.debug("系统唤醒执行发信泵与心跳（原因：%s）", reason)
                await eng.outbox.pump()
                if reason != "outbox" and eng.running:
                    await eng.heartbeat.tick()
                    if eng.running:
                        await eng.outbox.pump()
                self._emit_status()
            finally:
                if cur is not None:
                    self._wake_tasks.discard(cur)

        try:
            self._run_coro(_wake(), wait=True, timeout=75.0, cancel_on_timeout=False)
            return _json({"ok": True})
        except concurrent.futures.TimeoutError:
            return _json({"ok": True, "timeout": True})
        except Exception as exc:
            return _json({"ok": False, "error": _err_text(exc, "唤醒执行超时")})

    def on_network_restored(self) -> None:
        if self.engine is None or not self.engine.running:
            return

        async def _go():
            if self.llm is not None and hasattr(self.llm, "reset_connections"):
                await self.llm.reset_connections()
            if self.tg_api is not None and hasattr(self.tg_api, "reset_connections"):
                await self.tg_api.reset_connections()
            if self.qq_client is not None:
                if hasattr(self.qq_client, "notify_network"):
                    self.qq_client.notify_network()
                if self.qq_client.ws is not None:
                    try:
                        await self.qq_client.close()
                    except Exception:
                        pass
            if self.engine is not None:
                qq_active = self._mode == "qq" or (
                    self.composite is not None and self.composite._current() is self.composite.qq
                )
                if (not qq_active) or self._qq_connected:
                    self.engine.outbox.notify()
                    await self.engine.outbox.pump()

        self._run_coro(_go(), wait=False)

    def set_foreground(self, is_fg: bool) -> None:
        self._is_fg = bool(is_fg)
        if self.engine is not None:
            self.engine.set_background_mode(not self._is_fg)
            if self._is_fg and hasattr(self.engine.heartbeat, "notify_wake"):
                loop = self._loop
                if loop is not None and loop.is_running():
                    try:
                        loop.call_soon_threadsafe(self.engine.heartbeat.notify_wake)
                    except Exception:
                        pass

    # ---------------- 状态 & 只读查询 ---------------- #
    def _emit_status(self, *, error: str = "") -> None:
        if (
            self._thread is not None
            and threading.current_thread() is not self._thread
        ):
            self._run_coro(
                self._coro_wrap(
                    lambda: self.emit_event({"type": "status_changed", **self.get_dashboard_dict(error=error)})
                ),
                wait=False,
            )
            return
        self.emit_event({"type": "status_changed", **self.get_dashboard_dict(error=error)})

    def get_dashboard_dict(self, *, error: str = "", secrets_json: str = "") -> dict:
        if self.engine is not None and self.store is not None:
            st = self.store.state()
            card = self.engine.card or self.store.persona() or {}
            settings = self.engine.settings
            db_path = self.store.path
            running = self.engine.running
            day = self.engine.schedule.day()
            plan = self.store.schedule(day) or {}
            cur_blk, _ = self.engine.schedule.locate(plan) if plan else (None, None)
            activity = (cur_blk or {}).get("activity") or st.get("focus") or ""
            pending = self.store.pending_count()
        else:
            disp_secrets = secrets_json
            if not disp_secrets and any(self._secret_presence.values()):
                disp_secrets = json.dumps({
                    k: ("***" if v else "") for k, v in self._secret_presence.items()
                })
            settings = self._load_settings(disp_secrets)
            db_path = settings.db_path
            running = False
            card = persona.read_fixed(settings) or {}
            st = {}
            activity = ""
            pending = 0
            if Path(db_path).exists() and Path(db_path).stat().st_size > 0:
                try:
                    ro = Store(db_path, readonly=True)
                    try:
                        card = card or ro.persona() or {}
                        st = ro.state()
                    finally:
                        ro.close()
                except Exception:
                    pass

        return {
            "running": running,
            "mode": self._mode if running else "stopped",
            "card_summary": persona.summary_line(card) if card else "（尚未初始化人格）",
            "card_name": str(card.get("name") or "chat-soul"),
            "one_line": str(card.get("one_line") or ""),
            "qq_connected": self._qq_connected,
            "tg_connected": self._tg_connected,
            "paused": bool(st.get("paused")),
            "pending_count": int(pending or 0),
            "activity": str(activity or ""),
            "energy": round(util.clamp(util.safe_float(st.get("energy"), 0.6)), 2),
            "mood": str((st.get("affect") or {}).get("label") or st.get("mood") or ""),
            "model": settings.model,
            "vision_model": settings.vision_model or "主模型直看（未单配）",
            "mock": bool(settings.mock),
            "db_path": str(db_path),
            "data_dir": str(self.data_dir),
            "banner": self._last_banner or describe(settings),
            "error": error,
        }

    def get_dashboard_snapshot(self, secrets_json: str = "") -> str:
        data = self._run_on_loop(
            lambda: self.get_dashboard_dict(secrets_json=secrets_json),
            timeout=10.0,
        )
        return _json(data)

    def get_recent_logs(self) -> str:
        with self._log_lock:
            return _json(list(self.logs))

    def get_mind_history(self, limit: int = 40) -> str:
        def _query():
            if self.store is not None:
                return self.store.recent_appraisals(limit)
            settings = self._load_settings("")
            ro, _ = self._open_store(settings, readonly=True)
            try:
                return ro.recent_appraisals(limit)
            finally:
                ro.close()

        items = self._run_on_loop(_query, timeout=10.0)
        return _json(items)

    def _enrich_local_messages(self, rows: list[dict]) -> list[dict]:
        media_dir = self.data_dir / "media"
        out: list[dict] = []
        for row in rows:
            item = dict(row)
            meta = item.get("meta")
            if isinstance(meta, str) and meta.strip():
                try:
                    meta = json.loads(meta)
                except Exception:
                    meta = {}
            elif not isinstance(meta, dict):
                meta = {}
            imgs: list[str] = []
            for raw_p in (meta.get("local_images") or []):
                p_str = str(raw_p or "").strip()
                if not p_str:
                    continue
                p_obj = Path(p_str)
                if p_obj.is_file():
                    imgs.append(str(p_obj))
                else:
                    alt = media_dir / p_obj.name
                    if alt.is_file():
                        imgs.append(str(alt))
            if imgs:
                item["images"] = imgs
            if "caption" in meta:
                item["caption"] = str(meta.get("caption") or "")
            out.append(item)
        return out

    def get_local_messages(self, limit: int = 80) -> str:
        def _query():
            if self.store is not None:
                return self._enrich_local_messages(self.store.recent_messages(limit))
            settings = self._load_settings("")
            ro, _ = self._open_store(settings, readonly=True)
            try:
                return self._enrich_local_messages(ro.recent_messages(limit))
            finally:
                ro.close()

        items = self._run_on_loop(_query, timeout=10.0)
        with self._state_lock:
            if self._pending_local_messages:
                items = list(items) + list(self._pending_local_messages)
        return _json(items)

    async def _coro_wrap(self, fn):
        return fn()

    # ---------------- 配置 ---------------- #
    def get_config(self) -> str:
        settings = self._load_settings("")
        cfg_file = self.data_dir / "config.json"
        raw_cfg = {}
        if cfg_file.exists():
            try:
                raw_cfg = json.loads(cfg_file.read_text(encoding="utf-8-sig"))
            except Exception:
                raw_cfg = {}
        return _json({
            "base_url": settings.base_url,
            "model": settings.model,
            "vision_model": settings.vision_model,
            "vision_base": settings.vision_base,
            "qq_ws": settings.qq_ws,
            "qq_self_id": settings.qq_self_id,
            "qq_owner_id": settings.qq_owner_id,
            "owner_chat_id": settings.owner_chat_id or 0,
            "telegram_proxy": settings.telegram_proxy,
            "telegram_auto_proxy": getattr(settings, "telegram_auto_proxy", False),
            "tz_name": settings.tz_name,
            "day_rollover_hour": settings.day_rollover_hour,
            "debounce_min": settings.debounce_min,
            "debounce_max": settings.debounce_max,
            "max_bubbles": settings.max_bubbles,
            "max_tokens": settings.max_tokens,
            "max_wait_seconds": settings.max_wait_seconds,
            "heartbeat_tick": settings.heartbeat_tick,
            "char_per_second": settings.char_per_second,
            "quiet_window": (
                f"{settings.quiet_window[0]:g},{settings.quiet_window[1]:g}"
                if settings.quiet_window else ""
            ),
            "mock": bool(settings.mock),
            "debug_trace": bool(settings.debug_trace),
            "raw_config": raw_cfg,
        })

    def save_config(self, cfg_json: str) -> str:
        try:
            incoming = json.loads(cfg_json)
            if not isinstance(incoming, dict):
                return _json({"ok": False, "error": "配置必须是 JSON 对象"})
            # 密钥只存 Android Keystore，不落明文 config.json
            for secret_key in ("api_key", "qq_token", "bot_token",
                               "DEEPSEEK_API_KEY", "QQ_TOKEN", "TELEGRAM_BOT_TOKEN"):
                incoming.pop(secret_key, None)
            cfg_file = self.data_dir / "config.json"
            had_prev = cfg_file.exists()
            prev_text = cfg_file.read_text(encoding="utf-8") if had_prev else None
            existing = {}
            if had_prev and prev_text:
                try:
                    existing = json.loads(prev_text.lstrip("\ufeff"))
                except Exception:
                    existing = {}
            existing.update(incoming)
            cfg_file.write_text(json.dumps(existing, ensure_ascii=False, indent=2), encoding="utf-8")
            # 用 Settings 与解析器校验合法性，不合法则立即回滚
            try:
                if "quiet_window" in incoming:
                    qw_raw = incoming.get("quiet_window")
                    if qw_raw is not None and str(qw_raw).strip() and str(qw_raw).strip().lower() not in {"none", "null", "off", "-"}:
                        try:
                            pair = config._as_opt_pair(qw_raw)
                        except Exception as exc:
                            raise ValueError("免打扰时段格式无效，请填如 0,7 或留空") from exc
                        if not pair or not (0.0 <= pair[0] <= 24.0 and 0.0 <= pair[1] <= 24.0):
                            raise ValueError("免打扰时段小时数必须在 0~24 之间（如 0,7）")
                if "tz_name" in incoming and str(incoming.get("tz_name") or "").strip():
                    tz_raw = str(incoming.get("tz_name")).strip()
                    try:
                        ZoneInfo(tz_raw)
                    except Exception as exc:
                        raise ValueError(f"时区名称无效：{tz_raw}（建议填 Asia/Shanghai）") from exc
                self._load_settings("")
            except Exception as exc:
                if had_prev and prev_text is not None:
                    cfg_file.write_text(prev_text, encoding="utf-8")
                else:
                    cfg_file.unlink(missing_ok=True)
                return _json({"ok": False, "error": str(exc)})
            self._emit_status()
            return _json({"ok": True})
        except Exception as exc:
            return _json({"ok": False, "error": str(exc)})

    # ---------------- 人格 ---------------- #
    def get_persona(self) -> str:
        def _query():
            settings = self._load_settings("")
            path = persona.card_path(settings)
            fixed = persona.read_fixed(settings)
            raw_text = ""
            if path.exists():
                try:
                    raw_text = path.read_text(encoding="utf-8-sig")
                except Exception:
                    pass
            db_card = None
            if self.store is not None:
                db_card = self.store.persona()
            else:
                ro, _ = self._open_store(settings, readonly=True)
                try:
                    db_card = ro.persona()
                finally:
                    ro.close()
            card = fixed or db_card or {}
            return {
                "card": card,
                "raw_json": raw_text or (json.dumps(card, ensure_ascii=False, indent=1) if card else ""),
                "card_path": str(path),
                "valid": bool(persona._looks_valid(card)) if card else False,
            }

        return _json(self._run_on_loop(_query, timeout=10.0))

    def save_persona_json(self, json_str: str, reload_live: bool = True) -> str:
        try:
            data = json.loads(json_str)
            if not persona._looks_valid(data):
                return _json({"ok": False, "error": "人格卡不完整（需要有效 name 且不能为默认占位名，self 至少 4 字）"})
            card = persona._normalize(data)
            settings = self._load_settings("")
            if not persona.write_fixed(settings, card):
                return _json({"ok": False, "error": "写入 persona.json 失败"})
            if reload_live:
                def _write_db():
                    if self.store is not None:
                        self.store.save_persona(card, version=int(card.get("version") or 2))
                        if self.engine is not None:
                            self.engine.card = card
                        return
                    st = Store(settings.db_path)
                    try:
                        st.save_persona(card, version=int(card.get("version") or 2))
                    finally:
                        st.close()
                    if self.engine is not None:
                        self.engine.card = card

                self._run_on_loop(_write_db, timeout=10.0)
            self._emit_status()
            return _json({"ok": True, "summary": persona.summary_line(card)})
        except Exception as exc:
            return _json({"ok": False, "error": str(exc)})

    def import_example_persona(self) -> str:
        ex = self.defaults_dir / "persona.example.json"
        if not ex.exists():
            return _json({"ok": False, "error": "未找到内置示例角色"})
        return self.save_persona_json(ex.read_text(encoding="utf-8-sig"), reload_live=True)

    def get_persona_md(self) -> str:
        settings = self._load_settings("")
        pf = Path(settings.persona_file or "persona.md")
        p = pf if pf.is_absolute() else (self.data_dir / pf)
        if not p.exists() and (self.defaults_dir / "persona.md").exists():
            p = self.defaults_dir / "persona.md"
        try:
            return p.read_text(encoding="utf-8-sig")
        except Exception:
            return ""

    def save_persona_md(self, md_str: str) -> str:
        try:
            settings = self._load_settings("")
            pf = Path(settings.persona_file or "persona.md")
            p = pf if pf.is_absolute() else (self.data_dir / pf)
            p.write_text(md_str, encoding="utf-8")
            return _json({"ok": True, "message": "底稿已保存"})
        except Exception as exc:
            return _json({"ok": False, "error": str(exc)})

    def init_persona(self, is_new: bool, secrets_json: str = "") -> str:
        if self.engine is not None and self.engine.running:
            return _json({"ok": False, "error": "请先停止运行中的引擎再生成/换人"})

        async def _do():
            settings = self._load_settings(secrets_json)
            if settings.mock or not settings.api_key:
                return {"ok": False, "error": "生成人格需要真实 API Key（不能使用 mock）"}
            had_card = not persona.missing(settings)
            card_file = persona.card_path(settings)
            bak: Path | None = None
            if is_new and had_card:
                bak = card_file.with_name(f"persona.bak_{int(time.time())}.json")
                shutil.move(str(card_file), str(bak))
            store, _ = self._open_store(settings)
            llm = build_llm(settings)
            try:
                card = await persona.ensure(
                    llm, store, settings.seed, settings.hint,
                    force=is_new, settings=settings,
                )
                out = {"ok": True, "summary": persona.summary_line(card), "card": card}
                if (not is_new) and had_card:
                    out["message"] = (
                        f"已保留现有人格「{persona.summary_line(card)}」；"
                        "如需按新底稿重塑角色请点「明确换人」"
                    )
                return out
            except BaseException:
                if bak is not None and bak.exists() and not card_file.exists():
                    try:
                        shutil.move(str(bak), str(card_file))
                    except Exception:
                        pass
                raise
            finally:
                await llm.aclose()
                store.close()

        try:
            res = self._run_coro(_do(), wait=True, timeout=180.0)
            self._emit_status()
            return _json(res)
        except Exception as exc:
            return _json({"ok": False, "error": _err_text(exc, "生成人格超时，请检查网络或模型响应速度")})

    # ---------------- 连通测试 & 记忆档案 & 体检 & 重置 ---------------- #
    def run_check(self, secrets_json: str = "", target: str = "all") -> str:
        async def _do():
            settings = self._load_settings(secrets_json)
            results: list[dict] = []
            llm_ok = True
            tg_ok = True
            qq_ok = True
            if target in {"all", "llm"}:
                if settings.mock:
                    results.append({"item": "主模型", "ok": True, "detail": "mock 模式跳过远端检查"})
                elif not settings.api_key:
                    llm_ok = False
                    results.append({"item": "主模型", "ok": False, "detail": "缺少 API Key"})
                else:
                    # 连通测试避免 4 次长重试卡满超时
                    settings.retries = 0
                    llm = build_llm(settings)
                    try:
                        reply = await llm.complete(
                            system="只回一个字，不要别的。", user="ping",
                            temperature=0.0,
                            max_tokens=max(2000, int(getattr(settings, "max_tokens", 900))),
                        )
                        results.append({"item": "主模型", "ok": True, "detail": f"{settings.model}: {reply[:40]}"})
                    except Exception as exc:
                        llm_ok = False
                        results.append({"item": "主模型", "ok": False, "detail": _err_text(exc, "主模型请求超时")})
                    finally:
                        await llm.aclose()

            if target in {"all", "qq"}:
                client = onebot.OneBotClient(settings.qq_ws, settings.qq_token, settings.qq_self_id)
                reader: asyncio.Task | None = None

                async def _pump_echo():
                    assert client.ws is not None
                    async for raw in client.ws:
                        try:
                            msg = json.loads(raw)
                        except Exception:
                            continue
                        if isinstance(msg, dict) and msg.get("echo"):
                            client._resolve(msg)

                try:
                    await asyncio.wait_for(client.connect(), 8.0)
                    reader = asyncio.create_task(_pump_echo())
                    info = await client.call("get_login_info", timeout=8.0)
                    data = info.get("data") or {}
                    results.append({
                        "item": "QQ (OneBot 11)",
                        "ok": True,
                        "detail": f"已连接：{data.get('nickname', '')}（{data.get('user_id', '')}）",
                    })
                except Exception as exc:
                    qq_ok = False
                    suffix = "（仅 QQ 通道需要）" if target == "all" else ""
                    results.append({
                        "item": "QQ (OneBot 11)",
                        "ok": False,
                        "detail": f"未通{suffix}（{_err_text(exc, '连接超时')}）",
                    })
                finally:
                    if reader is not None:
                        reader.cancel()
                        try:
                            await reader
                        except BaseException:
                            pass
                    await client.close()

            if target in {"all", "telegram"}:
                if not settings.bot_token:
                    if target == "all":
                        results.append({"item": "Telegram", "ok": True, "detail": "未配置（跳过，仅 Telegram 通道需要）"})
                    else:
                        tg_ok = False
                        results.append({"item": "Telegram", "ok": False, "detail": "未配置 Bot Token"})
                else:
                    api = telegram.TelegramAPI(
                        settings.bot_token,
                        proxy=settings.telegram_proxy,
                        auto_proxy=getattr(settings, "telegram_auto_proxy", False),
                    )
                    try:
                        me = await api.call("getMe")
                        results.append({
                            "item": "Telegram",
                            "ok": True,
                            "detail": f"@{me.get('username')}（{me.get('first_name', '')}）",
                        })
                    except Exception as exc:
                        tg_ok = False
                        results.append({"item": "Telegram", "ok": False, "detail": _err_text(exc, "Telegram 连接超时")})
                    finally:
                        await api.aclose()

            if target == "all":
                results.append({"item": "数据库路径", "ok": True, "detail": settings.db_path})
                # 与电脑正式版 check 一致：QQ 未开仅作提示，不把纯本地/TG 用户的总诊断判红
                overall_ok = llm_ok and tg_ok
            elif target == "qq":
                overall_ok = qq_ok
            elif target == "telegram":
                overall_ok = tg_ok
            else:
                overall_ok = llm_ok
            return {"ok": bool(results) and overall_ok, "items": results}

        try:
            res = self._run_coro(_do(), wait=True, timeout=90.0)
            return _json(res)
        except Exception as exc:
            return _json({"ok": False, "error": _err_text(exc, "连通性测试超时，请检查网络或代理设置")})

    def get_memory_snapshot(self) -> str:
        def _query():
            settings = self._load_settings("")
            st_obj = self.store
            close_after = False
            if st_obj is None:
                st_obj, tzi = self._open_store(settings, readonly=True)
                close_after = True
            else:
                tzi = self.engine.tzi if self.engine is not None else util.tz(settings)
            try:
                now = time.time()
                rollover = float(getattr(settings, "day_rollover_hour", 4.0))
                day = util.day_key(now, tzi, rollover)
                plan = st_obj.schedule(day) or {}
                events = st_obj.events_today(day)
                jp = st_obj.prompt_journals()
                facts = st_obj.recent_facts(60)
                stuck_days = st_obj.kv_get("journal_stuck_days", []) or []
                stuck_batches = st_obj.kv_get("journal_stuck_batches", []) or []
                stuck_arcs = st_obj.kv_get("journal_stuck_arcs", []) or []
                return {
                    "data_dir": str(self.data_dir),
                    "db_path": str(settings.db_path),
                    "day": day,
                    "schedule": plan,
                    "events": events,
                    "user_model": st_obj.user_model() or {},
                    "user_model_prev": st_obj.user_model_prev(),
                    "relationship": st_obj.relationship() or normalize_relationship({}),
                    "journals": jp,
                    "stuck": {"days": stuck_days, "batches": stuck_batches, "arcs": stuck_arcs},
                    "facts": [f for f in facts if f.get("kind") not in ("open_question", "retired")],
                    "open_questions": [f for f in facts if f.get("kind") == "open_question"],
                    "highlights": st_obj.prompt_highlights(6),
                    "style_notes": st_obj.style_notes(20),
                    "message_count": st_obj.message_count(),
                    "logs": st_obj.recent_logs(40),
                }
            finally:
                if close_after:
                    st_obj.close()

        data = self._run_on_loop(_query, timeout=15.0)
        return _json(data)

    def get_metrics_snapshot(self) -> str:
        def _query():
            settings = self._load_settings("")
            st_obj = self.store
            close_after = False
            if st_obj is None:
                st_obj, tzi = self._open_store(settings, readonly=True)
                close_after = True
            else:
                tzi = self.engine.tzi if self.engine is not None else util.tz(settings)
            try:
                rows = st_obj.db.execute(
                    "SELECT ts, text, weight_src FROM message WHERE role='her' ORDER BY id ASC"
                ).fetchall()
                her_msgs = [{"ts": float(r["ts"] or 0), "text": str(r["text"] or "")} for r in rows]
                weeks = metrics.weekly(her_msgs, weeks=4, tzi=tzi)
                overall = metrics.summarize(her_msgs)
                delta = {}
                if len(weeks) >= 2 and weeks[-1][1] and weeks[-2][1]:
                    delta = metrics.diff(weeks[-1][1], weeks[-2][1])
                audit_rows = st_obj.db.execute(
                    "SELECT kind, COUNT(*) AS c FROM turn_log "
                    "WHERE kind IN ('journal_rejected','fact_rejected','impression_rejected',"
                    "'style_note_rejected','mem_field_truncated','journal_day_stuck',"
                    "'journal_batch_stuck','journal_arc_stuck') GROUP BY kind"
                ).fetchall()
                audits = {str(r["kind"]): int(r["c"]) for r in audit_rows}
                return {"overall": overall, "weeks": weeks, "diff": delta, "audits": audits}
            finally:
                if close_after:
                    st_obj.close()

        data = self._run_on_loop(_query, timeout=15.0)
        return _json(data)

    def unstick_journals(self) -> str:
        def _do():
            settings = self._load_settings("")
            st_obj = self.store
            close_after = False
            if st_obj is None:
                st_obj = Store(settings.db_path)
                close_after = True
            try:
                for key in ("journal_stuck_days", "journal_stuck_batches", "journal_stuck_arcs"):
                    st_obj.kv_set(key, [])
                for key in ("journal_day_fails", "journal_batch_fails",
                            "journal_arc_fails", "journal_day_none_fails"):
                    st_obj.kv_set(key, {})
                st_obj.kv_set("journal_fail_streak", 0)
                st_obj.kv_set("journal_next_try", 0)
                st_obj.log("journal_unstick", {"source": "android"})
                return {"ok": True, "message": "已解除卡住的日记重试锁"}
            finally:
                if close_after:
                    st_obj.close()

        try:
            return _json(self._run_on_loop(_do, timeout=10.0))
        except Exception as exc:
            return _json({"ok": False, "error": _err_text(exc, "解除日记隔离超时")})

    def reset_memory(self, dry_run: bool = True, purge: bool = False) -> str:
        if self.engine is not None and self.engine.running:
            return _json({"ok": False, "error": "请先停止运行中的引擎再重置记忆"})
        try:
            settings = self._load_settings("")
            db = Path(settings.db_path)
            if not db.is_file():
                return _json({"ok": False, "error": f"找不到数据库：{db}"})
            def _prepare_reset():
                ro = Store(str(db), readonly=True)
                try:
                    current = ro.persona()
                    fixed = persona.read_fixed(settings)
                    c = current or fixed
                    if not c:
                        return None, None, None, "数据库和角色卡均无有效人格，拒绝清理"
                    if current and fixed and persona._normalize(current) != fixed:
                        return None, None, None, "数据库与角色卡不一致，请先核对并用热重载同步"
                    mc = ro.message_count()
                    pf = cleanup.plan(settings, purge)
                    tgts = [str(p) for p in pf.targets]
                    return c, mc, tgts, ""
                finally:
                    ro.close()

            card, msg_count, targets, err_msg = self._run_on_loop(_prepare_reset, timeout=15.0)
            if err_msg:
                return _json({"ok": False, "error": err_msg})

            if dry_run:
                return _json({
                    "ok": True,
                    "dry_run": True,
                    "db_path": str(db),
                    "message_count": msg_count,
                    "persona": persona.summary_line(card),
                    "targets": targets,
                })

            def _do_wipe():
                st_obj = Store(str(db))
                try:
                    st_obj.wipe_memory(expected_card=card)
                    v_ok = bool(st_obj._vacuum_ok)
                finally:
                    st_obj.close()
                # 先释放指向 engine.log 的文件句柄再生成清理清单，避免 wipe/close 刷盘改变 mtime/size 导致 cleanup 跳过删日志
                root_logger = logging.getLogger()
                log_file = self.data_dir / "data" / "engine.log"
                for h in list(root_logger.handlers):
                    if isinstance(h, logging.handlers.RotatingFileHandler):
                        try:
                            if Path(getattr(h, "baseFilename", "")) == log_file:
                                root_logger.removeHandler(h)
                                h.close()
                        except Exception:
                            pass
                fls = cleanup.plan(settings, purge)
                fls.apply()
                with self._log_lock:
                    self.logs.clear()
                self._setup_logging()
                return v_ok, bool(fls.incomplete)

            vacuum_ok, incomplete_logs = self._run_on_loop(_do_wipe, timeout=30.0)
            media_dir = self.data_dir / "media"
            if media_dir.is_dir():
                for mf in list(media_dir.iterdir()):
                    try:
                        if mf.is_dir():
                            shutil.rmtree(mf, ignore_errors=True)
                        else:
                            mf.unlink(missing_ok=True)
                    except Exception:
                        pass
            self._emit_status()
            notes = []
            if not vacuum_ok:
                notes.append("库压缩未完全完成")
            if incomplete_logs:
                notes.append("部分旧日志/副本未删尽")
            msg = (
                f"记忆已重置（人格设定已保留；注意：{'、'.join(notes)}）"
                if notes else "记忆已重置（人格设定已保留）"
            )
            return _json({
                "ok": True,
                "dry_run": False,
                "vacuum_ok": vacuum_ok,
                "incomplete": incomplete_logs,
                "message": msg,
            })
        except Exception as exc:
            return _json({"ok": False, "error": _err_text(exc, "清空记忆超时")})

    def compact_memory(self, secrets_json: str = "") -> str:
        if self.engine is not None and self.engine.running:
            return _json({"ok": False, "error": "请先停止运行中的引擎再执行离线记忆整理压缩"})

        async def _do():
            settings = self._load_settings(secrets_json)
            if settings.mock or not settings.api_key:
                return {"ok": False, "error": "需要有效 API Key 且不能开启离线 Mock 模式才能执行离线记忆整理压缩"}
            st_obj, tzi = self._open_store(settings)
            llm = build_llm(settings)
            try:
                eng = Engine(settings, st_obj, llm, _AndroidLocalTransport(self), tzi)
                weighed = 0
                while True:
                    n = await weight.backfill(eng)
                    if not n:
                        break
                    weighed += n
                ok = await memory.compact(eng)
                msg = (
                    f"已完成离线整理压缩（复称 {weighed} 条旧原话）"
                    if ok else "当前没有需要压缩的旧对话"
                )
                return {"ok": True, "compacted": bool(ok), "weighed": weighed, "message": msg}
            finally:
                await llm.aclose()
                st_obj.close()

        try:
            res = self._run_coro(_do(), wait=True, timeout=180.0)
            return _json(res)
        except Exception as exc:
            return _json({"ok": False, "error": _err_text(exc, "离线记忆整理超时，请稍后重试")})

    # ---------------- 备份与电脑迁移 ---------------- #
    def export_backup(self, dest_zip_path: str) -> str:
        tmp_db = self.data_dir / f".backup_{int(time.time())}.db"
        try:
            settings = self._load_settings("")

            def _dump():
                if self.store is not None and self.store.persistent:
                    self.store.backup_to(str(tmp_db))
                elif Path(settings.db_path).exists():
                    st_obj = Store(settings.db_path, readonly=True)
                    try:
                        st_obj.backup_to(str(tmp_db))
                    finally:
                        st_obj.close()

            self._run_on_loop(_dump, timeout=30.0)

            with zipfile.ZipFile(dest_zip_path, "w", compression=zipfile.ZIP_DEFLATED) as zf:
                if tmp_db.exists():
                    zf.write(tmp_db, arcname="data/engine.db")
                for rel in ("persona.json", "persona.md", "config.json"):
                    fp = self.data_dir / rel
                    if fp.exists():
                        zf.write(fp, arcname=rel)
                media_dir = self.data_dir / "media"
                if media_dir.exists():
                    for mf in media_dir.rglob("*"):
                        if mf.is_file():
                            zf.write(mf, arcname=str(mf.relative_to(self.data_dir)).replace("\\", "/"))
            return _json({"ok": True, "path": dest_zip_path})
        except Exception as exc:
            return _json({"ok": False, "error": _err_text(exc, "导出备份超时")})
        finally:
            tmp_db.unlink(missing_ok=True)

    def _sync_persona_from_imported_db(self, settings: Settings, db_target: Path) -> None:
        """导入整库后把库内人格同步到本地 persona.json，防止旧示例角色在下次启动时反向覆盖导入库。"""
        db_card = None
        try:
            ro = Store(str(db_target), readonly=True)
            try:
                db_card = ro.persona()
            finally:
                ro.close()
        except Exception:
            db_card = None
        card_file = persona.card_path(settings)
        if db_card and persona._looks_valid(db_card):
            persona.write_fixed(settings, persona._normalize(db_card))
        elif card_file.exists():
            card_file.unlink(missing_ok=True)

    def import_backup(self, src_path: str) -> str:
        if self.engine is not None and self.engine.running:
            return _json({"ok": False, "error": "导入前请先停止引擎"})
        p = Path(src_path)
        if not p.is_file():
            return _json({"ok": False, "error": "导入文件不存在"})
        try:
            settings = self._load_settings("")
            db_target = Path(settings.db_path)
            db_target.parent.mkdir(parents=True, exist_ok=True)

            with open(p, "rb") as f:
                head = f.read(16)
            is_sqlite = head.startswith(b"SQLite format 3\x00")
            is_zip = zipfile.is_zipfile(p)
            text_sample = "" if (is_sqlite or is_zip) else p.read_text(encoding="utf-8-sig", errors="replace")
            is_json = (not is_sqlite and not is_zip) and (
                p.suffix.lower() == ".json" or text_sample.lstrip().startswith("{")
            )

            if is_json:
                return self.save_persona_json(text_sample, reload_live=True)

            def _replace_db(src_db: Path | None, *, sync_card: dict | None = None, sync_from_db: bool = False) -> None:
                if src_db is not None:
                    staging = db_target.with_name(f".{db_target.name}.importing")
                    try:
                        shutil.copy2(src_db, staging)
                        for ext in ("-wal", "-shm", "-journal"):
                            Path(str(db_target) + ext).unlink(missing_ok=True)
                        os.replace(str(staging), str(db_target))
                    finally:
                        staging.unlink(missing_ok=True)
                if sync_card is not None:
                    persona.write_fixed(settings, sync_card)
                    if db_target.is_file():
                        try:
                            sync_st = Store(str(db_target))
                            try:
                                sync_st.save_persona(
                                    sync_card, version=int(sync_card.get("version") or 2)
                                )
                            finally:
                                sync_st.close()
                        except Exception:
                            pass
                elif sync_from_db and db_target.is_file():
                    self._sync_persona_from_imported_db(settings, db_target)

            if is_sqlite or p.suffix.lower() in {".db", ".sqlite", ".sqlite3"}:
                if not cleanup.is_engine_db(p, snapshot=True):
                    return _json({"ok": False, "error": "这不是有效的 chat-soul engine.db 数据库"})
                self._run_on_loop(lambda: _replace_db(p, sync_from_db=True), timeout=30.0)
                self._emit_status()
                return _json({"ok": True, "imported": "database", "message": "数据库已导入，人格已同步"})

            if is_zip:
                tmp_dir = self.data_dir / f".import_{int(time.time())}"
                tmp_dir.mkdir(parents=True, exist_ok=True)
                tmp_root = tmp_dir.resolve()
                max_bytes = 200 * 1024 * 1024
                total_bytes = 0
                try:
                    with zipfile.ZipFile(p, "r") as zf:
                        for info in zf.infolist():
                            # 过滤符号链接与 zip-slip 路径逃逸，按真实读取字节统计防伪造头体积炸弹
                            is_symlink = ((info.external_attr >> 16) & 0o170000) == 0o120000
                            if is_symlink:
                                continue
                            dest_member = (tmp_root / info.filename).resolve()
                            if not dest_member.is_relative_to(tmp_root):
                                continue
                            if info.is_dir():
                                dest_member.mkdir(parents=True, exist_ok=True)
                                continue
                            dest_member.parent.mkdir(parents=True, exist_ok=True)
                            with zf.open(info, "r") as src_f, open(dest_member, "wb") as dst_f:
                                while True:
                                    chunk = src_f.read(65536)
                                    if not chunk:
                                        break
                                    total_bytes += len(chunk)
                                    if total_bytes > max_bytes:
                                        return _json({"ok": False, "error": "备份压缩包解压体积超过 200MB 上限"})
                                    dst_f.write(chunk)
                    # 支持根目录 engine.db 或 data/engine.db；先全量校验再覆写目标文件，防止半途失败损坏现库
                    imported_any = False
                    db_imported = False
                    persona_json_imported = False
                    cand_db = next(
                        (x for x in (tmp_dir / "data" / "engine.db", tmp_dir / "engine.db") if x.is_file()),
                        None,
                    )
                    if cand_db is not None and not cleanup.is_engine_db(cand_db, snapshot=True):
                        return _json({"ok": False, "error": "压缩包里的 engine.db 表结构无效"})

                    src_pjson = tmp_dir / "persona.json"
                    parsed_pcard: dict | None = None
                    if src_pjson.is_file():
                        try:
                            pdata = json.loads(src_pjson.read_text(encoding="utf-8-sig"))
                        except Exception:
                            return _json({"ok": False, "error": "压缩包内的 persona.json 格式无效"})
                        if not persona._looks_valid(pdata):
                            return _json({"ok": False, "error": "压缩包内的 persona.json 缺少有效人格字段"})
                        parsed_pcard = persona._normalize(pdata)

                    # 所有必要校验通过后，在事件循环线程原子落盘，避免与只读快照线程撞库
                    if cand_db is not None or parsed_pcard is not None:
                        self._run_on_loop(
                            lambda: _replace_db(
                                cand_db,
                                sync_card=parsed_pcard,
                                sync_from_db=(cand_db is not None and parsed_pcard is None),
                            ),
                            timeout=30.0,
                        )
                        imported_any = True
                    src_pmd = tmp_dir / "persona.md"
                    if src_pmd.is_file():
                        shutil.copy2(src_pmd, self.data_dir / "persona.md")
                        imported_any = True
                    src_cfg = tmp_dir / "config.json"
                    if src_cfg.is_file():
                        try:
                            imported_cfg = json.loads(src_cfg.read_text(encoding="utf-8-sig"))
                            if isinstance(imported_cfg, dict):
                                sanitized = config._canon(imported_cfg)
                                for k in (
                                    "api_key", "qq_token", "bot_token",
                                    "db_path", "persona_file", "persona_json",
                                ):
                                    sanitized.pop(k, None)
                                sanitized.setdefault("telegram_auto_proxy", False)
                                cfg_file = self.data_dir / "config.json"
                                had_prev = cfg_file.exists()
                                prev_cfg = cfg_file.read_text(encoding="utf-8") if had_prev else None
                                cfg_file.write_text(
                                    json.dumps(sanitized, ensure_ascii=False, indent=2),
                                    encoding="utf-8",
                                )
                                try:
                                    self._load_settings("")
                                    imported_any = True
                                except Exception:
                                    if had_prev and prev_cfg is not None:
                                        cfg_file.write_text(prev_cfg, encoding="utf-8")
                                    else:
                                        cfg_file.unlink(missing_ok=True)
                        except Exception:
                            pass
                    src_media = tmp_dir / "media"
                    if src_media.is_dir():
                        dst_media = self.data_dir / "media"
                        dst_media.mkdir(parents=True, exist_ok=True)
                        for mf in src_media.rglob("*"):
                            if mf.is_file():
                                rel_m = mf.relative_to(src_media)
                                (dst_media / rel_m).parent.mkdir(parents=True, exist_ok=True)
                                shutil.copy2(mf, dst_media / rel_m)
                                imported_any = True
                finally:
                    shutil.rmtree(tmp_dir, ignore_errors=True)
                if not imported_any:
                    return _json({"ok": False, "error": "压缩包中未找到可导入的数据库、人格卡、配置或媒体文件"})
                self._emit_status()
                return _json({"ok": True, "imported": "archive", "message": "备份包已导入"})

            return _json({"ok": False, "error": "仅支持导入 .zip 备份包、.db 数据库或 .json 人格卡"})
        except Exception as exc:
            return _json({"ok": False, "error": _err_text(exc, "导入备份超时")})


_RUNTIME = HerRuntime()


def init_runtime(data_dir: str, defaults_dir: str, event_callback) -> str:
    return _RUNTIME.init(data_dir, defaults_dir, event_callback)


def start_engine(mode: str, secrets_json: str = "") -> str:
    return _RUNTIME.start_engine(mode, secrets_json)


def stop_engine() -> str:
    return _RUNTIME.stop_engine()


def send_local_text(text: str) -> str:
    return _RUNTIME.send_local_text(text)


def send_local_images(text: str, image_paths_json: str) -> str:
    return _RUNTIME.send_local_images(text, image_paths_json)


def note_local_typing(is_typing: bool) -> None:
    _RUNTIME.note_local_typing(is_typing)


def run_silent_command(cmd: str) -> str:
    return _RUNTIME.run_silent_command(cmd)


def trigger_wake_tick(reason: str = "alarm") -> str:
    return _RUNTIME.trigger_wake_tick(reason)


def on_network_restored() -> None:
    _RUNTIME.on_network_restored()


def set_foreground(is_fg: bool) -> None:
    _RUNTIME.set_foreground(is_fg)


def get_dashboard_snapshot(secrets_json: str = "") -> str:
    return _RUNTIME.get_dashboard_snapshot(secrets_json)


def get_recent_logs() -> str:
    return _RUNTIME.get_recent_logs()


def get_mind_history(limit: int = 40) -> str:
    return _RUNTIME.get_mind_history(limit)


def get_local_messages(limit: int = 80) -> str:
    return _RUNTIME.get_local_messages(limit)


def get_config() -> str:
    return _RUNTIME.get_config()


def save_config(cfg_json: str) -> str:
    return _RUNTIME.save_config(cfg_json)


def get_persona() -> str:
    return _RUNTIME.get_persona()


def save_persona_json(json_str: str, reload_live: bool = True) -> str:
    return _RUNTIME.save_persona_json(json_str, reload_live)


def import_example_persona() -> str:
    return _RUNTIME.import_example_persona()


def get_persona_md() -> str:
    return _RUNTIME.get_persona_md()


def save_persona_md(md_str: str) -> str:
    return _RUNTIME.save_persona_md(md_str)


def init_persona(is_new: bool, secrets_json: str = "") -> str:
    return _RUNTIME.init_persona(is_new, secrets_json)


def run_check(secrets_json: str = "", target: str = "all") -> str:
    return _RUNTIME.run_check(secrets_json, target)


def get_memory_snapshot() -> str:
    return _RUNTIME.get_memory_snapshot()


def get_metrics_snapshot() -> str:
    return _RUNTIME.get_metrics_snapshot()


def unstick_journals() -> str:
    return _RUNTIME.unstick_journals()


def reset_memory(dry_run: bool = True, purge: bool = False) -> str:
    return _RUNTIME.reset_memory(dry_run, purge)


def compact_memory(secrets_json: str = "") -> str:
    return _RUNTIME.compact_memory(secrets_json)


def export_backup(dest_zip_path: str) -> str:
    return _RUNTIME.export_backup(dest_zip_path)


def import_backup(src_path: str) -> str:
    return _RUNTIME.import_backup(src_path)
