package com.vanta.ffrecorder

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.MediaCodecList
import android.media.MediaCodecInfo
import android.media.MediaFormat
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
    private var videoTemp: File? = null
    private var audio: PlaybackAudio? = null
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
                    Log.e("FFRecorder", "Start recording failed", e)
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
        val metrics = DisplayMetrics()
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        // Resolution is the short edge; preserve the screen aspect ratio.
        val shortEdge = minOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(2)
        val scale = RecorderState.resolution.coerceIn(240, 2160).coerceAtMost(shortEdge).toFloat() / shortEdge
        val requestedWidth = ((metrics.widthPixels * scale).toInt() / 2 * 2).coerceAtLeast(2)
        val requestedHeight = ((metrics.heightPixels * scale).toInt() / 2 * 2).coerceAtLeast(2)
        val requestedFps = RecorderState.fps.coerceIn(15, 120)
        val mode = chooseMode(requestedWidth, requestedHeight, requestedFps)
        val width = mode.first
        val height = mode.second
        val fps = mode.third
        val requestedBitrate = RecorderState.bitrate.coerceIn(2_000_000, 30_000_000)
        val pixelRatio = (width.toDouble() * height * fps) / (requestedWidth.toDouble() * requestedHeight * requestedFps)
        val bitrate = (requestedBitrate * pixelRatio.coerceIn(0.1, 1.0)).toInt().coerceAtLeast(1_000_000)
        if (width != requestedWidth || height != requestedHeight || fps != requestedFps) {
            Toast.makeText(this, "Mode encoder: ${width}x${height} / $fps FPS", Toast.LENGTH_LONG).show()
        }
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
        val temp = File(cacheDir, "video_${System.currentTimeMillis()}.mp4")
        videoTemp = temp
        mr.setOutputFile(temp.absolutePath)
        mr.prepare()
        display = mp.createVirtualDisplay("FFRecorder", width, height, metrics.densityDpi.coerceAtLeast(1),
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, mr.surface, null, handler)
        mr.start()
        started = true
        if (RecorderState.audioEnabled && Build.VERSION.SDK_INT >= 29) {
            try { audio = PlaybackAudio(this, mp).also { it.start() } }
            catch (e: Exception) { Log.w("FFRecorder", "Audio capture unavailable", e); Toast.makeText(this, "Audio internal tidak tersedia", Toast.LENGTH_LONG).show() }
        }
        RecorderState.recording = true
        RecorderState.busy = false
        RecorderState.message = ""
        RecorderState.outputPath = outputUri?.toString() ?: outputFile?.absolutePath
    }

    // Prefer the requested mode; fall back only when AVC reports it unsupported.
    // Capability checks are done once at start, not in the frame path.
    private fun chooseMode(w: Int, h: Int, fps: Int): Triple<Int, Int, Int> {
        val caps = try {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { it.isEncoder && it.supportedTypes.any { t -> t.equals("video/avc", true) } }
                .mapNotNull { try { it.getCapabilitiesForType("video/avc").videoCapabilities } catch (_: Exception) { null } }
        } catch (_: Exception) { emptyList<android.media.MediaCodecInfo.VideoCapabilities>() }
        if (caps.isEmpty()) return Triple(w, h, fps)
        val rates = (listOf(fps, 60, 30, 24, 15).filter { it <= fps }).distinct().sortedDescending()
        for (percent in listOf(100, 90, 80, 70, 60, 50, 40, 30)) {
            for (rate in rates) {
                for (cap in caps) {
                    try {
                        val wa = cap.widthAlignment.coerceAtLeast(2)
                        val ha = cap.heightAlignment.coerceAtLeast(2)
                        val x = ((w * percent / 100) / wa * wa).coerceAtLeast(wa)
                        val y = ((h * percent / 100) / ha * ha).coerceAtLeast(ha)
                        if (cap.areSizeAndRateSupported(x, y, rate.toDouble())) return Triple(x, y, rate)
                    } catch (_: Exception) {}
                }
            }
        }
        return Triple(w, h, fps)
    }

    private fun stopRecording() {
        if (stopping) return
        stopping = true
        var valid = false
        if (started) {
            try { recorder?.stop(); valid = true } catch (e: Exception) { Log.w("FFRecorder", "Stop failed", e) }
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
        val capture = audio
        audio = null
        try { capture?.stop() } catch (_: Exception) {}
        val temp = videoTemp
        val uri = outputUri
        val destination = outputFile
        videoTemp = null
        outputUri = null
        outputFile = null
        RecorderState.recording = false
        RecorderState.busy = true
        if (!valid || temp == null) {
            try { if (uri != null) contentResolver.delete(uri, null, null) } catch (_: Exception) {}
            temp?.delete()
            destination?.delete()
            capture?.file?.delete()
            RecorderState.outputPath = null
            RecorderState.busy = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        // Keep the foreground service alive until the video has been published.
        Thread {
            var merged: File? = null
            try {
                if (capture != null && capture.file.length() > 0) {
                    try { merged = capture.merge(temp) }
                    catch (e: Exception) { Log.w("FFRecorder", "Audio merge failed; saving video only", e) }
                }
                val source = merged ?: temp
                if (uri != null) {
                    contentResolver.openOutputStream(uri, "w")!!.use { out -> source.inputStream().use { it.copyTo(out) } }
                    if (Build.VERSION.SDK_INT >= 29) contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                } else if (destination != null) {
                    source.copyTo(destination, overwrite = true)
                } else error("Missing output")
                handler.post {
                    if (capture != null && merged == null) Toast.makeText(this, "Video tersimpan tanpa audio internal", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                Log.e("FFRecorder", "Save failed", e)
                try { if (uri != null) contentResolver.delete(uri, null, null) } catch (_: Exception) {}
                handler.post { RecorderState.outputPath = null; Toast.makeText(this, "Gagal menyimpan rekaman", Toast.LENGTH_LONG).show() }
            } finally {
                merged?.delete(); temp.delete(); capture?.file?.delete()
                handler.post {
                    RecorderState.busy = false
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }.start()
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
