package com.bandlyric.app

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import com.bandlyric.app.model.NowPlayingSnapshot
import com.bandlyric.app.service.MediaMonitorService

class MainActivity : AppCompatActivity() {

    private lateinit var tvPermissionStatus: TextView
    private lateinit var tvSongInfo: TextView
    private lateinit var tvLyricPreview: TextView
    private lateinit var tvLikeStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvPermissionStatus = findViewById(R.id.tvPermissionStatus)
        tvSongInfo = findViewById(R.id.tvSongInfo)
        tvLyricPreview = findViewById(R.id.tvLyricPreview)
        tvLikeStatus = findViewById(R.id.tvLikeStatus)

        findViewById<Button>(R.id.btnOpenPermission).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        findViewById<Button>(R.id.btnPrev).setOnClickListener {
            MediaMonitorService.instance?.handleRemoteCommand("prev")
        }
        findViewById<Button>(R.id.btnPlayPause).setOnClickListener {
            MediaMonitorService.instance?.handleRemoteCommand("play_pause")
        }
        findViewById<Button>(R.id.btnNext).setOnClickListener {
            MediaMonitorService.instance?.handleRemoteCommand("next")
        }
        findViewById<Button>(R.id.btnToggleLike).setOnClickListener {
            MediaMonitorService.instance?.handleRemoteCommand("toggle_like")
        }
    }

    override fun onResume() {
        super.onResume()
        val granted = NotificationManagerCompat.getEnabledListenerPackages(this)
            .contains(packageName)
        tvPermissionStatus.text = if (granted) {
            "通知使用权：已开启"
        } else {
            "通知使用权：未开启（请先授权）"
        }

        MediaMonitorService.snapshotListener = { snapshot ->
            runOnUiThread { renderSnapshot(snapshot) }
        }
        MediaMonitorService.instance?.getLatestSnapshot()?.let { renderSnapshot(it) }
    }

    override fun onPause() {
        MediaMonitorService.snapshotListener = null
        super.onPause()
    }

    private fun renderSnapshot(snapshot: NowPlayingSnapshot) {
        val stateLabel = if (snapshot.isPlaying) "播放中" else "已暂停"
        tvSongInfo.text = "当前歌曲：${snapshot.title} - ${snapshot.artist} ($stateLabel)\n" +
            "songId: ${snapshot.songId}\n封面：${if (snapshot.hasCover) "已获取" else "无"}"

        tvLyricPreview.text = if (snapshot.lyricCount > 0) {
            "LyricInfo 状态：已读取 ${snapshot.lyricCount} 行歌词\n首句：${snapshot.firstLyricPreview}"
        } else {
            "LyricInfo 状态：未检测到有效歌词（请确认 LyricInfo 模块已启用）"
        }

        tvLikeStatus.text = if (snapshot.canLike) {
            "收藏按钮状态：已识别（当前${if (snapshot.isLiked) "已收藏" else "未收藏"}）"
        } else {
            "收藏按钮状态：未在通知栏/CustomAction 中识别到"
        }
    }
}
