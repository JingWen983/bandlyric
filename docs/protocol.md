# BandLyric 双端通信协议

手机端（Android / HyperOS）与手环端（小米手环 9 Pro · Xiaomi Vela 快应用）通过 `interconnect` 传输 UTF-8 JSON 字符串消息。

所有消息均为一个顶层 JSON 对象，包含：

```json
{
  "type": "<消息类型>",
  "ts": 1734613550000,
  "data": {}
}
```

---

## 一、手机端 → 手环端

### 1. `song_meta`（切歌或歌曲元信息变化时发送）

```json
{
  "type": "song_meta",
  "ts": 1734613550000,
  "data": {
    "songId": "123456789",
    "title": "歌曲名",
    "artist": "歌手名",
    "album": "专辑名",
    "durationMs": 240000,
    "isPlaying": true,
    "positionMs": 12340,
    "isLiked": false,
    "canLike": true,
    "hasCover": true
  }
}
```

### 2. `cover_data`（压缩后的专辑封面）

- 手机端会将专辑封面缩放至小尺寸（默认 `180×180` JPEG，压缩质量逐步降到目标字节数以内），通过分片 Base64 发送给手环。
- 手环端按 `songId` 缓存并拼接 `chunks`，全部收到后渲染为 `data:image/jpeg;base64,...`。

```json
{
  "type": "cover_data",
  "ts": 1734613550050,
  "data": {
    "songId": "123456789",
    "mime": "image/jpeg",
    "index": 0,
    "total": 3,
    "chunk": "/9j/4AAQSkZJRgABAQ..."
  }
}
```

### 3. `lyric_data`（来自 `MediaMetadata.extras.lyricInfo` 的时间轴歌词）

- 仅保留解析后的精简行数组（时间单位：毫秒），减小蓝牙传输体积。
- 如果 `LyricInfo` 返回了翻译 `translation`，按时间轴对齐放入可选字段 `tr`。

```json
{
  "type": "lyric_data",
  "ts": 1734613550100,
  "data": {
    "songId": "123456789",
    "lines": [
      { "t": 10000, "text": "第一句歌词", "tr": "First line translation" },
      { "t": 15200, "text": "第二句歌词" }
    ]
  }
}
```

### 4. `playback_state`（高频轻量状态同步）

用于播放/暂停切换、拖动进度条、收藏状态更新或定期进度校准。

```json
{
  "type": "playback_state",
  "ts": 1734613552000,
  "data": {
    "songId": "123456789",
    "isPlaying": true,
    "positionMs": 14340,
    "durationMs": 240000,
    "isLiked": true,
    "canLike": true
  }
}
```

### 5. `like_result`（收藏指令执行结果）

```json
{
  "type": "like_result",
  "ts": 1734613552500,
  "data": {
    "songId": "123456789",
    "ok": true,
    "isLiked": true,
    "message": "已收藏"
  }
}
```

---

## 二、手环端 → 手机端

### 1. `command`（播放控制与收藏）

```json
{
  "type": "command",
  "ts": 1734613552400,
  "data": {
    "action": "toggle_like",
    "songId": "123456789"
  }
}
```

支持的 `action`：
- `play_pause`：播放/暂停切换
- `prev`：上一首
- `next`：下一首
- `toggle_like`：收藏/取消收藏当前歌曲
- `request_sync`：手环应用打开或重连时主动请求手机端推送最新状态（`song_meta` + `cover_data` + `lyric_data`）

---

## 三、去重与节流约定

- **按 `songId` 去重**：切歌时才推送完整的 `cover_data` 与 `lyric_data`；同一首歌仅推送轻量的 `playback_state`。
- **本地插值滚动**：手环端以 `positionMs` + `ts` 为锚点，在 `isPlaying == true` 时本地每 `250ms` 推进一次进度并高亮当前歌词；手机端每 `5s` 或状态变更时校准一次。
- **封面分片大小**：单条 `chunk` 默认 `4096` 字符（约 `3KB` 原始字节），避免单包过大导致蓝牙发送失败。
