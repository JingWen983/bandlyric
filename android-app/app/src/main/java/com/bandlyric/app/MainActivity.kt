package com.bandlyric.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import com.bandlyric.app.model.NowPlayingSnapshot
import com.bandlyric.app.model.WearStatus
import com.bandlyric.app.service.MediaMonitorService

class MainActivity : AppCompatActivity() {

    private lateinit var tvPermissionStatus: TextView
    private lateinit var tvWearStatus: TextView
    private lateinit var tvSongInfo: TextView
    private lateinit var tvLyricPreview: TextView
    private lateinit var tvLikeStatus: TextView
    private lateinit var tvDiagnostic: TextView
    private lateinit var switchSendCover: Switch
    private lateinit var switchUsePng: Switch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvPermissionStatus = findViewById(R.id.tvPermissionStatus)
        tvWearStatus = findViewById(R.id.tvWearStatus)
        tvSongInfo = findViewById(R.id.tvSongInfo)
        tvLyricPreview = findViewById(R.id.tvLyricPreview)
        tvLikeStatus = findViewById(R.id.tvLikeStatus)
        tvDiagnostic = findViewById(R.id.tvDiagnostic)
        switchSendCover = findViewById(R.id.switchSendCover)
        switchUsePng = findViewById(R.id.switchUsePng)

        val prefs = getSharedPreferences("bandlyric_prefs", Context.MODE_PRIVATE)
        switchSendCover.isChecked = prefs.getBoolean("send_cover", true)
        switchSendCover.setOnCheckedChangeListener { _, isChecked ->
            val svc = MediaMonitorService.instance
            if (svc != null) {
                svc.setSendCoverEnabled(isChecked)
            } else {
                prefs.edit().putBoolean("send_cover", isChecked).apply()
            }
        }
        switchUsePng.isChecked = prefs.getBoolean("use_png_cover", false)
        switchUsePng.setOnCheckedChangeListener { _, isChecked ->
            val svc = MediaMonitorService.instance
            if (svc != null) {
                svc.setUsePngCover(isChecked)
            } else {
                prefs.edit().putBoolean("use_png_cover", isChecked).apply()
            }
        }

        findViewById<Button>(R.id.btnOpenPermission).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        findViewById<Button>(R.id.btnConnectBand).setOnClickListener {
            MediaMonitorService.instance?.connectBand(launchApp = true)
                ?: Toast.makeText(this, "请先开启通知使用权", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btnResendSong).setOnClickListener {
            MediaMonitorService.instance?.resendCurrentSong()
                ?: Toast.makeText(this, "请先开启通知使用权", Toast.LENGTH_SHORT).show()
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
        findViewById<Button>(R.id.btnRefreshDiag).setOnClickListener {
            refreshDiagnostic()
        }
        findViewById<Button>(R.id.btnCopyDiag).setOnClickListener {
            val report = MediaMonitorService.instance?.buildDiagnosticReport()
                ?: tvDiagnostic.text.toString()
            tvDiagnostic.text = report
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("BandLyricDiag", report))
            Toast.makeText(this, "已复制诊断信息", Toast.LENGTH_SHORT).show()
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
        MediaMonitorService.wearStatusListener = { status ->
            runOnUiThread { renderWearStatus(status) }
        }
        MediaMonitorService.instance?.let { svc ->
            svc.getLatestSnapshot()?.let { renderSnapshot(it) }
            renderWearStatus(svc.getWearStatus())
            refreshDiagnostic()
        }
    }

    override fun onPause() {
        MediaMonitorService.snapshotListener = null
        MediaMonitorService.wearStatusListener = null
        super.onPause()
    }

    private fun refreshDiagnostic() {
        val report = MediaMonitorService.instance?.buildDiagnosticReport()
            ?: "服务未连接，请确认已开启通知使用权"
        tvDiagnostic.text = report
    }

    private fun renderWearStatus(status: WearStatus) {
        val node = if (status.nodeId.isNotBlank()) status.nodeId else "（无）"
        val rx = if (status.lastRx.isNotBlank()) " (${status.lastRx})" else ""
        val rawLine = if (status.lastRxRaw.isNotBlank()) "\n最近原始RX：${status.lastRxRaw}" else ""
        val err = if (status.lastError.isNotBlank()) "\n错误：${status.lastError}" else ""
        tvWearStatus.text = "手环互联：${status.state}\n" +
            "节点：$node | 监听：${status.listenerState}\n" +
            "已发/成功：${status.sentCount}/${status.okCount} | 已收指令：${status.rxCount}$rx$rawLine$err"
    }

    private fun renderSnapshot(snapshot: NowPlayingSnapshot) {
        val stateLabel = if (snapshot.isPlaying) "播放中" else "已暂停"
        val coverText = if (snapshot.coverSummary.isNotBlank()) snapshot.coverSummary else if (snapshot.hasCover) "已获取" else "无"
        tvSongInfo.text = "当前歌曲：${snapshot.title} - ${snapshot.artist} ($stateLabel)\n" +
            "songId: ${snapshot.songId}\n封面：$coverText | 背景：${snapshot.bgColor}"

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
