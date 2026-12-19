# BandLyric

在 **小米手环 9 Pro**（Xiaomi Vela 快应用）上实时显示手机（**HyperOS + LSPosed + LyricInfo**）正在播放的 **网易云音乐** 专辑封面与带时间轴歌词，并支持手环端 **播放/暂停、上一首/下一首、点击收藏**。

## 目录结构

```text
bandlyric/
├── android-app/              # HyperOS 伴侣 App（Kotlin + Compose/XML）
├── vela-band-app/            # 小米手环 9 Pro 快应用（Xiaomi Vela JS/UX）
├── docs/protocol.md          # 双端通信 JSON 协议
└── .github/workflows/        # GitHub Actions 云端自动构建
```

## 核心特性

- **直接接入 LyricInfo**：监听 `MediaMetadata.extras.lyricInfo`（兼容 [limczhh/LyricInfo](https://github.com/limczhh/LyricInfo)），获取标准 `songId`、逐行 LRC 歌词与可选翻译歌词。
- **零 Hook 优先**：第一版手机端 App 本身无需作为 Xposed 模块安装，通过 `NotificationListenerService` + `MediaSessionManager` 获取播放信息、封面、控制播放，并优先识别网易云音乐媒体通知/CustomAction 中的红心收藏按钮。
- **轻量蓝牙同步**：切歌时一次性推送压缩封面（分片 Base64）与精简时间轴歌词；播放期间由手环本地插值滚动歌词，定时校准进度。
- **云端编译**：通过 GitHub Actions 在云端构建 Android APK 与手环端快应用 `.rpk`，无需在本地搭建重型编译环境。

## 云端编译（GitHub Actions）

将仓库推送到 GitHub 后，可在 Actions 页面自动触发或手动触发：
- **Build Android APK** (`.github/workflows/build-android.yml`)：产出 `bandlyric-android-debug` APK artifact。
- **Build Vela Band RPK** (`.github/workflows/build-vela.yml`)：在 Node.js 环境中构建并产出 `.rpk` artifact。

## 使用说明

1. 确保手机已安装并启用 [LyricInfo](https://github.com/limczhh/LyricInfo)（作用域勾选网易云音乐）。
2. 安装本项目的 Android 伴侣 App，授予**通知使用权**。
3. 在手机端接入小米穿戴 Interconnect SDK（详见 `android-app/app/src/main/java/com/bandlyric/app/wear/InterconnectBridge.kt` 中的说明，需要替换为你在小米开放平台注册的包名/签名/SDK 依赖）。
4. 使用 AIoT IDE 打开 `vela-band-app/` 或直接下载 GitHub Actions 产出的 `.rpk` 安装到小米手环 9 Pro。
