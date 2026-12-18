# chat-soul-android 隐私与数据说明

**记忆与运行数据都保存在你手机本地的应用私有目录中；数据是否离开手机，取决于你配置的模型与聊天通道服务。** 使用远程大模型 API 时，服务商可能收到聊天原文、历史记忆、人物设定以及你发送的图片。填写 API Key 前，请先确认对应服务商的数据保留、训练使用与删除政策，不要发送你不愿交给第三方服务的内容。

---

## 一、手机本地保存的内容

| 位置 | 内容与说明 |
|---|---|
| Android KeyStore（`her_secrets_v1.xml` 加密存储） | API Key、OneBot Access Token、Telegram Bot Token 等敏感凭据，使用 AES-256-GCM 加密（设备支持时由硬件 KeyStore 托管）。不会写入 `config.json`，也不会打进导出的 `.zip` 备份。 |
| `files/her_data/data/engine.db`（及 `-wal` / `-shm`） | 聊天原文、时间、图片描述、回合日志、待发消息、日程、用户画像、关系变化、事实、日记、周记与归档，以及 QQ / Telegram 绑定信息。 |
| `files/her_data/persona.json`、`persona.md` | 当前固定角色卡与角色设定底稿。 |
| `files/her_data/config.json` | 非敏感运行参数（模型名、接口地址、节拍、时区、免打扰时段等）。 |
| `files/her_data/data/engine.log`（及 `.1`~`.3` 轮转文件） | 运行状态、错误堆栈与部分回合信息，可在「心声 → 运行日志」中查看。分享排障日志前请先脱敏。 |
| `files/her_data/media/` | 本地试聊发送或缓存的图片文件。 |

- 应用已配置 `android:allowBackup="false"`，并通过 `data_extraction_rules.xml` 将加密凭据（`her_secrets_v1.xml`）和记忆目录（`files/her_data`）同时排除在系统云备份与换机传输之外。
- 若因换机或系统密钥失效导致 KeyStore 解密失败，应用会跳过无法解密的旧密文、返回空值，并在「配置」页提示重新填写并保存以覆盖旧密文。
- 导出/导入备份时临时生成的 `her_export_*.zip` 与 `her_import_*` 会在操作结束时立即删除；若因异常崩溃残留，下次初始化时会自动清理修改时间超过 24 小时的 `her_export_*`、`her_import_*` 与 `cache/picked_images/*`。

---

## 二、数据何时会离开手机

- **无 Google 服务依赖**：本项目不集成 Google Play Services（GMS）、Firebase 或任何统计/广告 SDK，不会向 Google 上报遥测数据。
- **远程大模型 API**：生成角色、回复消息、主动开口、排日程、反思与记忆整理时，会向你配置的 `API Base URL` 发送角色卡、近期对话、相关原话、画像、关系、事实及日记片段。即使你没有发消息，后台心跳与记忆整理也可能调用模型并产生费用。
- **看图请求**：若填写了 `VISION_MODEL`（及可选 `VISION_BASE`），图片会发往对应视觉模型接口转为客观文字描述；若留空，主模型会直接收到图片。产生的文字描述可能写入数据库并随后续对话发给主模型。
- **聊天通道与代理**：QQ（OneBot / NapCat）、Telegram 及你自行填写的 HTTP/SOCKS5 代理各自处理经过它们的数据，保留规则由对应平台与工具决定。
- **明文流量策略说明**：`network_security_config.xml` 仅约束 Android/Java 网络栈（默认禁止外部域名明文 `http://`，仅对 `localhost` / `127.0.0.1` / `10.0.2.2` 放行）；Python 引擎底层的 `httpx` / `websockets`（OpenSSL）不受该 XML 拦截。为避免 API Key 明文传输，配置页保存非本地 `http://` 地址时会弹出提示，建议远程 API 始终使用 `https://` / `wss://`。
- **离线 Mock 模式**：在「配置」页开启离线 Mock 时，不联网、不调用远程模型，可用虚构内容安全体验流程。

---

## 三、备份与清理

- **导出备份（「记忆 → 导出备份」）**：生成 `.zip` 压缩包，方便迁移到另一台手机或电脑版 `chat-soul`。备份包包含记忆库、人格与非敏感配置，**不包含 API Key、OneBot Token 和 Telegram Bot Token**；但包含聊天原文与图片，请妥善保管。
- **清空记忆（「记忆 → 清空记忆」）**：执行前会弹出清理范围预览，确认后才会清理当前数据库记忆、本地图片缓存与引擎日志，并解除库内账号绑定（始终保留当前人格卡；可按需勾选 `--purge` 一并清理同目录下的历史数据库副本，如 `backup_*/engine.db`、`engine.db.old_*`）。
- 清理不影响你手机相册里的原图、QQ / Telegram 服务器上的聊天记录、你已手动导出的 `.zip` 备份，以及远程模型服务商已持有的数据，请按各自平台方式处理。
