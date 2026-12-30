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
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import java.io.File
class ScreenRecordService : Service() {
    private var projection: MediaProjection? = null
    private var vDisplay: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRecording(intent.getIntExtra(EXTRA_RESULT_CODE, -1), intent.getParcelableExtra(EXTRA_RESULT_DATA))
            ACTION_STOP -> stopRecording()
        }
        return START_NOT_STICKY
    }
    private fun startRecording(resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK || data == null) { stopSelf(); return }
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mpm.getMediaProjection(resultCode, data)
        val metrics = DisplayMetrics()
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val dpi = metrics.densityDpi
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "FFRecorder")
        if (!dir.exists()) dir.mkdirs()
        outputFile = File(dir, "rec_${System.currentTimeMillis()}.mp4")
        recorder = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(this) else @Suppress("DEPRECATION") MediaRecorder()).apply {
            setVideoSource(MediaRecorder.VideoSource.SURFACE)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            setVideoSize(width, height)
            setVideoFrameRate(RecorderState.fps)
            setVideoEncodingBitRate(RecorderState.bitrate)
            setOutputFile(outputFile!!.absolutePath)
            if (RecorderState.audioEnabled) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) setAudioSource(MediaRecorder.AudioSource.REMOTE_SUBMIX)
                else setAudioSource(MediaRecorder.AudioSource.MIC)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioSamplingRate(48000)
                setAudioEncodingBitRate(192_000)
                setAudioChannels(2)
            }
            prepare()
        }
        val surf = recorder!!.surface
        vDisplay = projection!!.createVirtualDisplay("FFRecorderDisplay", width, height, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surf, null, null)
        if (RecorderState.audioEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val config = AudioPlaybackCaptureConfiguration.Builder(projection!!)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
                val audioFormat = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build()
                AudioRecord.Builder().setAudioFormat(audioFormat).setBufferSizeInBytes(48000 * 2 * 2)
                    .setAudioPlaybackCaptureConfig(config).build()
            } catch (_: Exception) {}
        }
        recorder!!.start()
        RecorderState.recording = true
        RecorderState.outputPath = outputFile!!.absolutePath
        startForegroundNotif()
    }
    private fun stopRecording() {
        try { recorder?.stop() } catch (_: Exception) {}
        recorder?.reset(); recorder?.release(); recorder = null
        vDisplay?.release(); vDisplay = null
        projection?.stop(); projection = null
        RecorderState.recording = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    private fun startForegroundNotif() {
        val chId = "ffrec_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(chId) == null) nm.createNotificationChannel(NotificationChannel(chId, "Screen Recorder", NotificationManager.IMPORTANCE_LOW))
        }
        val notif = NotificationCompat.Builder(this, chId).setContentTitle("Merekam layar")
            .setContentText("${RecorderState.fps} FPS • ${RecorderState.bitrate / 1_000_000} Mbps")
            .setSmallIcon(android.R.drawable.ic_menu_camera).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        else startForeground(1, notif)
    }
    companion object {
        const val ACTION_START = "com.vanta.ffrecorder.START"
        const val ACTION_STOP = "com.vanta.ffrecorder.STOP"
        const val EXTRA_RESULT_CODE = "rc"
        const val EXTRA_RESULT_DATA = "rd"
    }
}
