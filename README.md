# BandLyric

在 **小米手环 9 Pro**（Xiaomi Vela 快应用，336×480）上实时显示手机端任意音乐播放器正在播放的 **专辑封面、氛围暗调背景与同步歌词**，并支持手环端 **播放/暂停、上一首/下一首、收藏红心、快退/快进（±15s）、音量调节与手动同步**。

- **开源协议**：[MIT License](./LICENSE)
- **分发渠道**：
  - 手环端（`.rpk`）：**AstroBox**
  - 手机端（`.apk`）：[**GitHub Releases**](https://github.com/JingWen983/bandlyric/releases)
- **包名**：`com.bandlyric.app`（双端使用同一固定签名证书）

---

## 核心特性

- **通用多播放器支持**：通过系统 `NotificationListenerService` + `MediaSessionManager` 监听任意音乐播放器（优先跟随正在播放的会话，避免被后台暂停应用抢占），支持在设置中切换「监听全部播放器」或自定义常用播放器白名单。
- **多源同步歌词（免 Root / 免 LSPosed 也能用）**：
  1. 优先读取 [limczhh/LyricInfo](https://github.com/limczhh/LyricInfo) 提供的本地时间轴歌词；
  2. 其次解析媒体元数据 `android.media.metadata.LYRIC`；
  3. 均缺失时自动通过在线源按自定义优先级回退匹配：**网易云音乐**（含中文翻译 `tlyric`）→ **QQ 音乐**（含翻译 `trans`）→ **酷狗音乐** → **汽水音乐** → **LRCLIB** → **LrcApi**，支持自行调整顺序与开关，并在首页提供「重新匹配在线歌词」按钮。
- **Miuix `0.9.5-rc06` + Glass 柔光玻璃**：参考 [Capsulyric](https://github.com/FrancoGiudans/Capsulyric) 采用「首页 / 设置」双页底部悬浮导航，Android 13+ 默认启用 `GlassTopAppBar` / `GlassNavigationBar` / `GlassDropdownPreference` 实时背景模糊（可在设置中一键切换普通 Miuix 外观）。
- **后台保活与稳定传输**：`mediaPlayback` 前台服务 + 传输期间限时 `PARTIAL_WAKE_LOCK` + 单帧失败重试 + 断连退避自动重连；封面分片写入手环 `internal://cache/`，支持圆角 JPG 与 RGB565 量化透明 PNG。
- **手环端三页空间交互与多设备自适应**：支持 **小米手环 9 / 10 / 11**（跑道屏双行大按钮排版）、**小米手环 9 Pro / 10 Pro**（方屏基准）、**Redmi Watch 5 / 6**（大屏方表自适应）；封面页（原点）← 左滑进入左对齐歌词页、↑ 上滑进入更多控制页、→ 右滑退出（含返回后 `520ms` 防误退出冷却），搭配流畅滑动过渡与共享播放按钮动效。

---

## 安装步骤（AstroBox + GitHub Releases）

> [!IMPORTANT]
> **签名一致性警告**：小米穿戴 Interconnect 通信要求手机端 `.apk` 与手环端 `.rpk` **包名相同（`com.bandlyric.app`）且签名证书完全一致**。请务必直接安装 AstroBox 与 GitHub Releases 提供的**同一固定签名官方原包，切勿自行重签名或混装不同来源的安装包**。

1. **安装小米运动健康**：确保手机已安装「小米运动健康」并已连接小米手环 9 Pro。
2. **安装手环端（AstroBox）**：打开 AstroBox，搜索并安装同版本 **BandLyric**（`com.bandlyric.app`）`.rpk`。
3. **安装手机端（GitHub Releases）**：前往 [GitHub Releases](https://github.com/JingWen983/bandlyric/releases) 下载对应版本的 `BandLyric-com.bandlyric.app.apk` 并安装（可与 `fingerprints.txt` 核对证书指纹）。
4. **完成新手引导**：打开手机端 BandLyric，根据首页「快速开始」卡片依次完成：
   - 开启**通知使用权**（HyperOS 若开关已开仍提示等待绑定，可关闭后重开一次）；
   - 点击**连接小米手环 9 Pro**，在弹出的权限窗口中允许授权；
   - 开启**后台保活（忽略电池优化）**，并建议在多任务界面加锁、开启自启动；
   - 打开任意音乐播放器即可自动同步（如已安装 LSPosed + `LyricInfo`，将自动优先使用本地歌词）。

---

## 常见问题（FAQ）

**Q：提示「签名不一致」怎么办？**
请检查手机端 `.apk` 与手环端 `.rpk` 是否均为同一次发布的官方原包，卸载重签名或旧版临时签名包后重新安装。

**Q：提示「未安装手环端 RPK」？**
请先在 AstroBox 安装 `com.bandlyric.app`，再回到手机端点击连接。

**Q：没有安装 LSPosed / LyricInfo 可以用吗？**
可以。软件默认开启「在线歌词补全」，当本地无歌词时会自动通过网易云 / LRCLIB / LrcApi 匹配时间轴歌词。

**Q：切后台或熄屏后不再同步歌词？**
请确认已允许「忽略电池优化」，并在 HyperOS 中将 BandLyric 加入后台无限制 / 自启动 / 多任务加锁。

**Q：手环端点击收藏提示「当前播放器不支持收藏」？**
部分播放器未通过 `MediaSession` `CustomAction` 或媒体通知提供收藏按钮。网易云音乐优先支持 `com.netease.cloudmusic.STAR`，其他播放器按通用关键词及 `USER_RATING` 自动兼容。

---

## 隐私说明

- **本地优先**：媒体信息、封面缩略图与播控指令仅在手机与已配对手环之间通过小米穿戴本地通道传输，不上传任何个人数据。
- **在线歌词请求**：仅在开启「在线歌词补全」且本地无歌词（或你手动点击「重新匹配在线歌词」）时，向网易云音乐、`lrclib.net` 或 `api.lrc.cx` 发送当前歌曲的**歌名、歌手、专辑（可选）与时长**用于匹配歌词，不包含账号、设备标识或播放历史。
- **无统计与无广告**：不包含任何第三方分析 SDK、追踪器或广告组件。

---

## 目录结构与云端构建

```text
bandlyric/
├── android-app/              # Android 伴侣 App（Kotlin + Compose + Miuix 0.9.5-rc06 + Glass）
├── vela-band-app/            # 小米手环 9 Pro 快应用（Xiaomi Vela JS/UX，336×480）
├── scripts/                  # 本地辅助脚本（generate-keystore.sh 仅本地生成密钥）
├── docs/protocol.md          # 双端通信 JSON 协议
└── .github/workflows/        # GitHub Actions 云端统一构建与 Release 自动发布
```

推送 `v*` 标签（如 `v1.0.0`）时，GitHub Actions（[build-all.yml](./.github/workflows/build-all.yml)）会自动使用仓库 Secrets 中的固定签名证书编译并发布：
- `BandLyric-com.bandlyric.app.apk`
- `BandLyric-com.bandlyric.app.rpk`
- `fingerprints.txt`

---

## AstroBox 商店页简介（可直接复制）

> **BandLyric — 小米手环 9 Pro 实时歌词与封面同步**
>
> 在手环上实时显示手机播放器的专辑封面、氛围暗调背景与同步歌词，支持播放/暂停、切歌、红心收藏、±15s 进度调节与音量控制。支持任意音乐播放器；内置多源在线歌词回退（无需 Root/LSPosed），如已安装 LyricInfo 自动优先使用。三页空间手势（左滑歌词 / 上滑更多 / 右滑返回与退出），搭配流畅过渡与切行滑动动画。
>
> **使用提示**：需配合同版本手机端 APK（请前往 GitHub Releases `JingWen983/bandlyric/releases` 下载），双端须保持同一官方签名原包，切勿重签名。

---

## 开源致谢

- [limczhh/LyricInfo](https://github.com/limczhh/LyricInfo) — 本地时间轴歌词接口灵感与兼容支持
- [FrancoGiudans/Capsulyric](https://github.com/FrancoGiudans/Capsulyric) — 在线歌词源策略与 Miuix 首页/设置布局参考
- [compose-miuix-ui/miuix](https://github.com/compose-miuix-ui/miuix) — 手机端 Miuix `0.9.5-rc06` 与 Glass 柔光玻璃组件库
