# chat-soul-android

> 把 `chat-soul` 装进口袋：零依赖电脑、无需谷歌框架，直接在安卓手机本地运行的 AI 陪伴引擎。

`chat-soul-android` 是 [chat-soul（电脑版）](https://github.com/TXXZ777/chat-soul) 的独立安卓客户端，通过 **Chaquopy 17.2.0 + Python 3.12** 把完整陪伴引擎嵌入手机本地，界面采用 **Kotlin + Jetpack Compose（Material 3）** 构建。你可以直接在手机上捏角色、改 API Key、看她每一轮的思考过程，也可以配合 **Termux + NapCat** 接入 QQ、接入 Telegram，或者直接在 App 内本地试聊。

A standalone Android app that runs the full local `chat-soul` companion engine on-device via Chaquopy (Python 3.12) and Jetpack Compose — with **zero PC dependency** and **zero Google Play Services / GMS / Firebase dependencies**.

- **个人可免费使用和学习，未经授权不得商用。** 本项目采用 [PolyForm Noncommercial License 1.0.0](LICENSE)。
- **填写 API Key 前请先阅读 [隐私与数据说明](PRIVACY.md)**。记忆保存在手机本地；使用远程模型时，聊天原文、画像、日记及图片等会发送给你配置的服务商。
- **作者** · [Xu.xz（@TXXZ777）](https://github.com/TXXZ777)
- **相关仓库** · [chat-soul（电脑版 / 核心引擎）](https://github.com/TXXZ777/chat-soul)

---

## 核心特点

- **零依赖电脑**：引擎完整运行在手机本地，出门不用开电脑（接入 QQ 时可在同机 Termux 中运行 NapCat / Lagrange，也算在手机本地）。
- **零谷歌框架依赖**：不依赖 Google Play Services、Firebase 或任何推送/统计 SDK，国产安卓手机（鸿蒙兼容环境、MIUI / HyperOS、ColorOS、OriginOS、OneUI 等）均可直接安装运行。
- **完整保留电脑版灵魂**：角色日程、连发合并、打字等待、沉默/主动开口、五维关系变化、长期记忆金字塔（日记 → 周记 → 35 记 → 画像）均与 [chat-soul](https://github.com/TXXZ777/chat-soul) 保持一致。
- **实时查看每一轮心声**：内置「心声」时间线，可直观查看她每轮 **听到 / 感受 / 想法 / 顾虑 / 未完** 和实际拆条发出的内容，并可切换查看完整运行日志。
- **多通道与本地试聊**：支持 `QQ (OneBot)`、`Telegram`、`QQ + TG` 双通道以及 App 内 `本地试聊`（支持发送文字、图片与打字等待）。
- **KeyStore 凭据加密**：API Key、OneBot Token、Telegram Bot Token 通过 Android KeyStore（AES-256-GCM，设备支持时由硬件托管）加密保存，不写入 `config.json` 或导出备份，并排除在系统云备份与换机传输之外。
- **与电脑版数据互通**：支持导出 `.zip` 备份，也支持导入旧版 `.zip`、`engine.db` 或 `persona.json`。

---

## 环境要求

| 项目 | 要求 |
|---|---|
| 系统版本 | Android 8.0 及以上（`minSdk = 26`，`targetSdk = 35`） |
| 处理器架构 | `arm64-v8a`（主流真机） / `x86_64`（模拟器） |
| 谷歌框架（GMS） | **不需要** |
| 大模型接口 | 任意兼容 OpenAI Chat Completions 格式的 API（如小米 MiMo、DeepSeek 等）；不填 Key 也可开离线 Mock 体验 |
| QQ 通道（可选） | 另行安装 Termux（F-Droid / GitHub 版）+ NapCat / Lagrange.OneBot |
| Telegram 通道（可选） | Telegram Bot Token（及可选代理，如 `http://127.0.0.1:7897`） |

---

## 手机端快速上手

### 第 1 步：安装并授予通知权限
1. 将编译好的 APK（或后续 Release 包）传到手机安装（通过浏览器、微信、网盘或 GitHub 下载均可）。
2. 首次打开时请允许 **通知权限**，这样前台引擎保活状态和本地试聊回复才能正常提醒。

### 第 2 步：填写模型配置（底部「配置」页）
1. 在「配置」页填写：
   - **API Base URL**：可直接点快捷预设 `小米 MiMo`、`DeepSeek 官方` 或 `OpenAI 格式`，也可手动填写任意兼容地址。
   - **API Key（Keystore 加密保存）**：填入你的密钥（设备支持时由硬件 KeyStore 托管）。
   - **主对话模型 (MODEL)**：填写服务商支持的模型名。
   - **视觉模型 (VISION_MODEL，可留空)**：留空表示让主模型看图一次生成客观文字描述后落库；若填了视觉模型，也可在下方填 `VISION_BASE`（**需为 Ollama 原生 `/api/chat` 地址**，默认 `http://127.0.0.1:11434`，不支持通用 OpenAI `/chat/completions` 接口）。
   - **思考模型提示**：若使用推理/思考型模型，建议把 `最大输出 Token (MAX_TOKENS)` 调到 **≥ 3000**，避免思考内容占满预算导致回复截断。
2. 点击 **测试 LLM 连通性**，确认连通后点底部的 **保存全部配置**。
3. **没有 API Key 也能试**：可在「配置 → 节拍、离线 Mock 与保活」中开启离线 Mock 模式，先用虚构内容体验完整流程（**仅在「本地试聊」模式下可用**，QQ/TG 禁止开启，且使用内存库 `:memory:`，不持久化）。

### 第 3 步：创建或导入角色（底部「人格」页）
App 内提供三种编辑视图：**结构化编辑**、**JSON 源码**、**底稿 MD**。
- **最快体验**：点 **导入示例角色**，修改名字、自述、说话习惯和作息后，点 **保存并热重载 (reload)**。
- **从底稿生成**：切到 `底稿 MD`，按提示写好角色背景并点 **仅保存底稿**，再点 **从底稿生成 (init)** 让模型补全并固化为角色卡（需先停止引擎，且需要真实 API Key，不支持 Mock）。
- **微调 vs 换人**：
  - 修改当前角色的语气、作息、规则等 → 点 **保存并热重载 (reload)**（**保留全部记忆**）。
  - 彻底更换为另一个角色 → 先停止引擎，修改底稿后点 **明确换人 (init --new)**（需要真实 API Key，建议先去「记忆」页导出备份）。

### 第 4 步：选择通道并启动（底部「控制台」页）
1. 在模式中选择：
   - `本地试聊`：不需要 QQ/TG，直接在 App 里对话、发图、看心声。
   - `QQ (OneBot)`：连接手机本地或局域网的 OneBot 11 正向 WebSocket。
   - `Telegram`：使用 Bot Token 长轮询收发消息。
   - `QQ + TG`：同时启用两个通道，共享同一份记忆。
2. 点击 **启动引擎**。首次启动她需要给自己安排当天的日程（普通模型约二三十秒，思考型模型可能需要 **2~3 分钟**），期间请不要强退应用。
3. 启动后可在控制台查看状态、点 **暂停/恢复主动 (/pause / /resume)**、**清空待发 (/clearq)**，或在 `本地试聊` 模式下点 **触发主动 (/force)**，也可直接点 **本地试聊** / **看每轮心声**。如需切换通道，请先停止引擎。

---

## 五大界面一览

| 页面 | 主要用途 |
|---|---|
| **控制台** | 启停引擎、切换通道模式（停机时可选 `QQ (OneBot)` / `Telegram` / `QQ + TG` / `本地试聊`）、展开引擎启动摘要、快捷操作（`/pause`、`/resume`、`/clearq`、本地模式 `/force`、跳本地试聊与心声）。 |
| **心声** | 切换 **心声卡片**（查看每轮听到、感受、想法、顾虑、未完与发出气泡）和 **运行日志**（支持自动滚底与过滤查看）。 |
| **人格** | 支持 `结构化编辑` / `JSON 源码` / `底稿 MD`，可执行 `保存并热重载 (reload)`、`导入示例角色`、`仅保存底稿`、`从底稿生成 (init)`、`明确换人 (init --new)`（后两项需先停机且需真实 API Key）。 |
| **配置** | 填写 API Key 与模型预设、测试连通性（单项测试或 `全部测试`）、配置 QQ OneBot / Telegram 与代理、调整时区/跨日时刻/最多拆条/合批窗口/免打扰时段/Debug 决策追踪（写入 `turn_log`）、管理电池优化与精确闹钟权限。 |
| **记忆** | 分标签查看 `今日日程`、`画像与关系`、`记忆金字塔`（`日记 → 周记 → 弧光记忆 (Arcs) / 35 记 → 画像`）、`事实与笔记`、`体检趋势`；支持 `导出备份`、`导入旧库`（需停机）、`离线整理压缩`（需停机与真实 API Key）、`解除隔离` 和 `清空记忆`；页面底部低调显示 **记忆目录路径**（点击可复制）。 |

> **对话内静默指令**：在 QQ、Telegram 对话内（以及控制台快捷按钮）可使用 `/pause`（别名 `/stop`，暂停主动找你）、`/resume`（别名 `/start`，恢复主动开口）、`/clearq`（清空待发队列）、`/status`（别名 `/state`，把当前内部状态写入数据库 `turn_log` 表）。注意：**本地试聊输入框不会拦截斜杠指令**，请直接使用控制台快捷按钮。

---

## 通道接入指南

### 1. QQ 通道（Termux + NapCat / Lagrange.OneBot）
1. 安装 **Termux**（请从 F-Droid 或 GitHub 获取，不要用已停更的商店旧版），在 Termux 内安装并启动 **NapCat** 或 **Lagrange.OneBot**。
2. 开启 **OneBot 11 正向 WebSocket 服务端**，默认监听 `ws://127.0.0.1:3001`（若设置了 Token，请同步填入 App 配置页的 `OneBot Access Token`）。
3. 用专门给她的 QQ 小号扫码登录 NapCat，然后在 App「配置」页填写：
   - **OneBot WebSocket 地址**（默认 `ws://127.0.0.1:3001`）
   - **chat-soul 的 QQ 号**
   - **你的 QQ 号**（强烈建议提前填好，避免陌生人抢先私聊被绑定为主人）
4. 点 **测试 QQ WebSocket** 确认通畅，并把 **Termux** 和 **chat-soul** 都加入系统电池优化白名单、允许后台运行。
5. 回到「控制台」选择 `QQ (OneBot)` 或 `QQ + TG`，点 **启动引擎**。

> App 内「配置 → Termux+NapCat 指南」也内置了同样步骤，方便对照操作。

### 2. Telegram 通道
1. 找 `@BotFather` 创建 Bot，拿到 `Bot Token` 填入「配置」页。
2. **主人 Chat ID**：填 `0` 表示第一条给 Bot 发私聊的人自动绑定为主人；也可提前填入自己的数字 ID 防止他人误触发。
3. **Telegram 代理**：如所在网络无法直连 Telegram，填写代理地址（例如 `http://127.0.0.1:7897` 或 `socks5://...`）。
4. 点 **测试 Telegram** 验证，然后回「控制台」选 `Telegram` 或 `QQ + TG` 启动。

---

## 后台保活与防杀指南（安卓必读）

安卓系统会比电脑更积极地休眠和清理后台应用。为了尽量减少主动消息延迟或断连，请按下面设置：

1. **忽略电池优化**：在「配置 → 节拍、离线 Mock 与保活」点 **申请忽略电池优化（防杀后台）**。
2. **精确闹钟权限（Android 12+ / 14+）**：点 **授权精确闹钟（防止息屏延迟）**。未授权时系统会降级为非精确闹钟，息屏期间的定时回复和主动消息可能延迟数分钟。
3. **国产系统额外设置**：在最近任务里把 `chat-soul`（以及使用 QQ 时的 `Termux`）**锁定卡片**，并在系统设置中开启 **允许自启动 / 允许后台高耗电 / 禁止休眠冻结**。
4. **后台节拍说明**：App 退到后台时，引擎会自动放慢心跳（清醒状态约 `180s`、睡眠时段约 `600s`）以兼顾省电与响应；切回前台后恢复正常节奏。遇到 Wi-Fi ↔ 5G 切换时，引擎会自动立即触发重连。

---

## 备份、迁移与电脑版互通

- **导出备份**：进入「记忆 → 导出备份」，选择保存位置生成 `.zip` 备份包。里面包含数据库、人格、非敏感配置与本地试聊图片（`media/`），**不包含 API Key、OneBot Token 和 Telegram Bot Token**。
- **导入旧库 / 从电脑版迁移**：**先停止引擎**，进入「记忆 → 导入旧库」，可直接选择以前导出的 `.zip`，或者电脑版 `chat-soul` 目录里的 `engine.db` / `persona.json`。导入后会自动同步角色卡，但**密钥需要你在新手机的「配置」页重新填写**。
- **清空记忆**：进入「记忆 → 清空记忆」，确认弹窗内会先列出清理范围（始终保留人格卡，只清空聊天记忆、图片缓存、日志与账号绑定；可按需勾选 `--purge` 一并清理同目录历史数据库副本）。

---

## 常见问题（FAQ）

**Q：手机没有谷歌框架（GMS）能用吗？**
可以。本项目零 GMS / Play Services / Firebase 依赖，安装 APK 即可运行。

**Q：填写 `http://` 的远程 API 地址安全吗？会被系统拦掉吗？**
Android 的 `network_security_config.xml` 仅约束系统/Java 网络栈（默认禁止外部域名明文 `http://`，仅放行 `localhost` / `127.0.0.1` / `10.0.2.2`）；Python 引擎底层的 `httpx` / `websockets`（OpenSSL）不受该 XML 拦截。配置页在保存非本地 `http://` 地址时会弹出风险提示但不会强行拦截。为避免 API Key 在公网明文传输，**远程模型 API 请务必使用 `https://` 地址**。

**Q：发图片给她是“转文字”还是“直接看图”？**
两条路径最终都会转为客观文字描述（`[图片：…]`）写入数据库供后续回合读取，而非每轮重复携带原图：
- `视觉模型 (VISION_MODEL)` **留空**：把图片直接发给主模型**一次**，生成客观文字描述（需主模型支持多模态）。
- 填写 `VISION_MODEL`：先调用 **Ollama 原生 `/api/chat` 接口**（默认 `http://127.0.0.1:11434`，不支持通用 OpenAI `/chat/completions`）转为客观文字描述再交给主模型。

**Q：为什么我停掉了引擎，还要担心后台偷偷跑吗？**
不需要。停机时引擎会撤销保活任务并取消唤醒闹钟，即使有系统延迟投递的闹钟意图，服务在启动前也会复检 `wasRunning` 与停机状态，已手动停机就不会再静默重启。

**Q：手机版和电脑版能同时用吗？**
不要让两台设备同时登录同一个 QQ Bot 账号或同时轮询同一个 Telegram Bot Token（Telegram 会报 409 冲突）。换设备时建议先导出备份迁移，再关闭旧设备实例。

---

## 从源码构建（开发者）

### 构建依赖
- **JDK 17**
- **Android SDK（API 35）**
- **Python 3.12**（供 Chaquopy 编译 Python 字节码），请在项目根目录 `local.properties`（已被 `.gitignore` 忽略，**切勿提交**）中配置：
  ```properties
  chaquopy.buildPython=C\:/Path/To/Python312/python.exe
  ```
- 可选：在同级目录放置 `../chat-soul` 仓库，用于运行 `sync_engine.ps1` 回归测试。

### 编译与单元测试
```powershell
.\gradlew.bat assembleDebug testDebugUnitTest --no-daemon
```
产物位于 `app/build/outputs/apk/debug/app-debug.apk`。

### 可选：Release 签名打包
通过 `local.properties` 或环境变量配置签名信息（**切勿将 keystore 或密码提交到仓库**）：
- `RELEASE_STORE_FILE`
- `RELEASE_STORE_PASSWORD`
- `RELEASE_KEY_ALIAS`
- `RELEASE_KEY_PASSWORD`

配置后执行：
```powershell
.\gradlew.bat assembleRelease --no-daemon
```

### 运行引擎回归测试
```powershell
.\sync_engine.ps1
```
不加参数时，脚本会严格针对 `app/src/main/python/engine`（断言加载路径）运行 `../chat-soul/修复验证.py` 与 `../chat-soul/自检.py`。仅在你确实想用电脑版引擎文件覆盖安卓端时才传 `-SyncFromPC`（覆盖后需重新检查并打回安卓适配补丁）。

---

## 目录结构

```text
.
├── app/
│   ├── build.gradle.kts              # Android 与 Chaquopy 构建配置（依赖版本已锁定）
│   └── src/main/
│       ├── AndroidManifest.xml       # 前台服务、通知、Receiver 与权限声明
│       ├── assets/defaults/          # 默认 persona.md 与 persona.example.json 模板
│       ├── kotlin/com/chatsoul/her/
│       │   ├── bridge/               # PythonRuntime 与数据模型
│       │   ├── data/                 # SecretStore（KeyStore 加密）与 BackupManager
│       │   ├── service/              # 前台服务、闹钟唤醒、WorkManager 保活、网络监听
│       │   └── ui/                   # 控制台 / 心声 / 人格 / 配置 / 记忆 / 本地试聊
│       ├── python/
│       │   ├── android_bridge.py     # Kotlin <-> Python 单事件循环桥接层
│       │   └── engine/               # 嵌入的 chat-soul 核心引擎（含安卓适配补丁）
│       └── res/xml/                  # Java 层网络安全策略与排除备份规则
├── sync_engine.ps1                   # 针对安卓引擎副本的回归测试脚本
├── PRIVACY.md                        # 安卓端隐私与数据说明
└── LICENSE                           # PolyForm Noncommercial License 1.0.0
```

---

## 协议与免责声明

- 本项目采用 [PolyForm Noncommercial License 1.0.0](LICENSE)。分发时请向接收者提供许可条款或其链接，并保留 `Required Notice: Copyright (c) 2026 Xu.xz` 声明。
- **使用风险自负**：QQ 通道通过第三方 OneBot 协议（如 NapCat / Lagrange）接入个人账号，请遵守对应平台使用规范，注意频率控制与隐私安全；作者不对因接入方式或大模型输出内容产生的任何后果承担责任。
