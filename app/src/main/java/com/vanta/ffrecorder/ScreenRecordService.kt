package com.vanta.ffrecorder

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.provider.MediaStore
import android.net.Uri
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import java.io.File

class ScreenRecordService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null
    private var descriptor: ParcelFileDescriptor? = null
    private var outputUri: Uri? = null
    private var outputFile: File? = null
    private var stopping = false
    private var started = false
    private val handler = Handler(Looper.getMainLooper())
    private val callback = object : MediaProjection.Callback() {
        override fun onStop() { if (!stopping) stopRecording() }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (RecorderState.recording || RecorderState.busy) return START_NOT_STICKY
                val code = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data = intent.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
                if (code != Activity.RESULT_OK || data == null) { stopSelf(); return START_NOT_STICKY }
                RecorderState.busy = true
                stopping = false
                try { startRecording(code, data) } catch (e: Exception) {
                    Log.e("JXRecorder", "Start recording failed", e)
                    RecorderState.message = e.message ?: "Gagal merekam"
                    Toast.makeText(this, "Gagal merekam: ${RecorderState.message}", Toast.LENGTH_LONG).show()
                    stopRecording()
                }
            }
            ACTION_STOP -> stopRecording()
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun startRecording(code: Int, data: Intent) {
        val profile = RecorderState.profile ?: DeviceProfiler.detect(this)
        val metrics = DisplayMetrics()
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        // Resolution is the short edge; preserve the screen aspect ratio.
        val shortEdge = minOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(2)
        val scale = RecorderState.resolution.coerceIn(240, 2160).coerceAtMost(shortEdge).toFloat() / shortEdge
        val width = ((metrics.widthPixels * scale).toInt() / 2 * 2).coerceAtLeast(2)
        val height = ((metrics.heightPixels * scale).toInt() / 2 * 2).coerceAtLeast(2)
        val fps = RecorderState.fps.coerceIn(15, 120)
        val bitrate = RecorderState.bitrate.coerceIn(2_000_000, 30_000_000)
        RecorderState.actualWidth = width
        RecorderState.actualHeight = height

        // Android 14+ requires the foreground service before obtaining a projection.
        startForegroundNotif(fps, bitrate)
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = manager.getMediaProjection(code, data)
        projection = mp
        mp.registerCallback(callback, handler)

        val name = "rec_${System.currentTimeMillis()}.mp4"
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/FFRecorder")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            outputUri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Tidak bisa membuat file video")
            descriptor = contentResolver.openFileDescriptor(outputUri!!, "w")
                ?: error("Tidak bisa membuka file video")
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "FFRecorder")
            if (!dir.exists() && !dir.mkdirs()) error("Tidak bisa membuat folder")
            outputFile = File(dir, name)
        }

        val mr = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
        recorder = mr
        mr.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        mr.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        mr.setVideoSize(width, height)
        mr.setVideoFrameRate(fps)
        mr.setVideoEncodingBitRate(bitrate)
        // REMOTE_SUBMIX requires system privileges. Do not request it in a normal APK.
        // Playback capture needs a separate audio encoder and muxer.
        if (descriptor != null) mr.setOutputFile(descriptor!!.fileDescriptor)
        else mr.setOutputFile(outputFile!!.absolutePath)
        mr.prepare()
        display = mp.createVirtualDisplay("JXRecorder", width, height, metrics.densityDpi.coerceAtLeast(1),
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, mr.surface, null, handler)
        mr.start()
        started = true
        RecorderState.recording = true
        RecorderState.busy = false
        RecorderState.message = ""
        RecorderState.outputPath = outputUri?.toString() ?: outputFile?.absolutePath
    }

    private fun stopRecording() {
        if (stopping) return
        stopping = true
        var valid = false
        if (started) {
            try { recorder?.stop(); valid = true } catch (e: Exception) { Log.w("JXRecorder", "Stop failed", e) }
        }
        started = false
        try { display?.release() } catch (_: Exception) {}
        display = null
        try { recorder?.release() } catch (_: Exception) {}
        recorder = null
        try { projection?.unregisterCallback(callback) } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
        try { descriptor?.close() } catch (_: Exception) {}
        descriptor = null
        outputUri?.let { uri ->
            try {
                if (valid && Build.VERSION.SDK_INT >= 29) {
                    contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                } else contentResolver.delete(uri, null, null)
            } catch (e: Exception) { Log.w("JXRecorder", "Output cleanup failed", e) }
        }
        if (!valid) { outputFile?.delete(); RecorderState.outputPath = null }
        outputUri = null
        outputFile = null
        RecorderState.recording = false
        RecorderState.busy = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (!stopping) stopRecording()
        super.onDestroy()
    }

    private fun startForegroundNotif(fps: Int, bitrate: Int) {
        val ch = "ffrec_channel"
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(ch, "Screen Recorder", NotificationManager.IMPORTANCE_LOW))
        }
        val stop = PendingIntent.getService(this, 3, Intent(this, ScreenRecordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notif = NotificationCompat.Builder(this, ch)
            .setContentTitle("Merekam layar")
            .setContentText("$fps FPS • ${bitrate / 1_000_000} Mbps • ${RecorderState.actualWidth}x${RecorderState.actualHeight}")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true).addAction(0, "Stop", stop).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, notif)
    }

    companion object {
        const val ACTION_START = "com.vanta.ffrecorder.START"
        const val ACTION_STOP = "com.vanta.ffrecorder.STOP"
        const val EXTRA_RESULT_CODE = "rc"
        const val EXTRA_RESULT_DATA = "rd"
    }
}
