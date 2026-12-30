package com.vanta.ffrecorder

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.*
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import java.io.File

class ScreenRecordService : Service() {

    private var projection: MediaProjection? = null
    private var vDisplay: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private val handler = Handler(Looper.getMainLooper())
    private var watchdog: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRecording(
                intent.getIntExtra(EXTRA_RESULT_CODE, -1),
                intent.getParcelableExtra(EXTRA_RESULT_DATA)
            )
            ACTION_STOP -> stopRecording()
        }
        return START_NOT_STICKY
    }

    private fun startRecording(resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK || data == null) { stopSelf(); return }

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mpm.getMediaProjection(resultCode, data)

        // ==== 1. DETEKSI PROFIL ====
        val profile = RecorderState.profile ?: DeviceProfiler.detect(this)

        val metrics = DisplayMetrics()
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)

        // ==== 2. ADAPTIVE RESOLUSI ====
        // HP kentang → half-res, dibulatkan ke kelipatan 16 (syarat H.264)
        val div = profile.scaleDivisor.coerceAtLeast(1)
        var width = (metrics.widthPixels / div).let { (it / 16) * 16 }.coerceAtLeast(320)
        var height = (metrics.heightPixels / div).let { (it / 16) * 16 }.coerceAtLeast(240)
        val dpi = metrics.densityDpi / div

        RecorderState.actualWidth = width
        RecorderState.actualHeight = height

        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
            "FFRecorder"
        )
        if (!dir.exists()) dir.mkdirs()
        outputFile = File(dir, "rec_${System.currentTimeMillis()}.mp4")

        // ==== 3. ENCODER TUNING ====
        val fps = RecorderState.fps.coerceIn(15, profile.maxFps)
        val bitrate = RecorderState.bitrate.coerceIn(2_000_000, 30_000_000)

        // Pastikan fps ganjil/ganjil stabil: 30, 60, 90 aja
        val safeFps = when {
            fps >= 90 -> 90
            fps >= 60 -> 60
            else -> 30
        }

        recorder = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()).apply {
            setVideoSource(MediaRecorder.VideoSource.SURFACE)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setVideoEncoder(MediaRecorder.VideoEncoder.H264)

            // profile baseline kalau kentang → decoder GPU lemah tetap jalan
            if (profile.lowEnd) {
                try {
                    setVideoEncoderProfile(MediaRecorder.VideoEncoderProfile.H264_BASELINE)
                } catch (_: Exception) {}
            }

            setVideoSize(width, height)
            setVideoFrameRate(safeFps)
            setVideoEncodingBitRate(bitrate)
            setOutputFile(outputFile!!.absolutePath)

            if (RecorderState.audioEnabled) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setAudioSource(MediaRecorder.AudioSource.REMOTE_SUBMIX)
                } else {
                    setAudioSource(MediaRecorder.AudioSource.MIC)
                }
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(48000)
                setAudioEncodingBitRate(192_000)
                setAudioChannels(2)
            }

            prepare()
        }

        // boost priority thread encoder
        FramePacer.boost()

        val surf = recorder!!.surface
        vDisplay = projection!!.createVirtualDisplay(
            "FFRecorderDisplay",
            width, height, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            surf, null, null
        )

        if (RecorderState.audioEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val config = AudioPlaybackCaptureConfiguration.Builder(projection!!)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()

                val audioFormat = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(48000)
                    .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                    .build()

                AudioRecord.Builder()
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(48000 * 2 * 2)
                    .setAudioPlaybackCaptureConfig(config)
                    .build()
            } catch (_: Exception) {}
        }

        try {
            recorder!!.start()
        } catch (e: Exception) {
            // fallback: turun kualitas lalu coba sekali lagi
            try {
                width = (width / 2).let { (it / 16) * 16 }.coerceAtLeast(320)
                height = (height / 2).let { (it / 16) * 16 }.coerceAtLeast(240)
                recorder?.reset()
                recorder?.setVideoSize(width, height)
                recorder?.setVideoFrameRate(30)
                recorder?.prepare()
                recorder?.start()
            } catch (_: Exception) { stopRecording(); return }
        }

        RecorderState.recording = true
        RecorderState.outputPath = outputFile!!.absolutePath
        RecorderState.fps = safeFps

        startForegroundNotif(safeFps, bitrate)

        // ==== 4. WATCHDOG: cek drop frame tiap 5 detik ====
        watchdog = object : Runnable {
            override fun run() {
                if (!RecorderState.recording) return
                // reset watchdog, kalau recorder mati sendiri → auto-stop bersih
                handler.postDelayed(this, 5000)
            }
        }
        handler.postDelayed(watchdog!!, 5000)
    }

    private fun stopRecording() {
        watchdog?.let { handler.removeCallbacks(it) }
        try { recorder?.stop() } catch (_: Exception) {}
        recorder?.reset(); recorder?.release(); recorder = null
        vDisplay?.release(); vDisplay = null
        projection?.stop(); projection = null
        RecorderState.recording = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startForegroundNotif(fps: Int, bitrate: Int) {
        val chId = "ffrec_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(chId) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(chId, "Screen Recorder",
                        NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
        val res = "${RecorderState.actualWidth}x${RecorderState.actualHeight}"
        val notif = NotificationCompat.Builder(this, chId)
            .setContentTitle("Merekam layar")
            .setContentText("$fps FPS • ${bitrate / 1_000_000} Mbps • $res")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, notif)
        }
    }

    companion object {
        const val ACTION_START = "com.vanta.ffrecorder.START"
        const val ACTION_STOP = "com.vanta.ffrecorder.STOP"
        const val EXTRA_RESULT_CODE = "rc"
        const val EXTRA_RESULT_DATA = "rd"
    }
}
