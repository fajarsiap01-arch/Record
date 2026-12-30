package com.vanta.ffrecorder
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.*
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private var view: View? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() { super.onCreate(); startForegroundNotif(); addOverlay() }
    private fun addOverlay() {
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val inflater = getSystemService(Context.LAYOUT_INFLATER_SERVICE) as LayoutInflater
        val v = inflater.inflate(R.layout.overlay_button, null)
        view = v
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
        params.gravity = Gravity.TOP or Gravity.START
        params.x = 40; params.y = 200
        val btn = v.findViewById<ImageView>(R.id.overlayBtn)
        var dx = 0f; var dy = 0f; var initX = 0; var initY = 0; var moved = false
        btn.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> { dx = ev.rawX; dy = ev.rawY; initX = params.x; initY = params.y; moved = false; false }
                MotionEvent.ACTION_MOVE -> {
                    val mx = (ev.rawX - dx).toInt(); val my = (ev.rawY - dy).toInt()
                    if (Math.abs(mx) > 8 || Math.abs(my) > 8) moved = true
                    params.x = initX + mx; params.y = initY + my; wm.updateViewLayout(v, params); true
                }
                MotionEvent.ACTION_UP -> { if (!moved) toggleRecording(); true }
                else -> false
            }
        }
        wm.addView(v, params)
    }
    private fun toggleRecording() {
        if (RecorderState.recording) startService(Intent(this, ScreenRecordService::class.java).apply { action = ScreenRecordService.ACTION_STOP })
        else {
            val code = RecorderState.resultCode; val data = RecorderState.resultData
            if (code != -1 && data != null) {
                val i = Intent(this, ScreenRecordService::class.java).apply {
                    action = ScreenRecordService.ACTION_START
                    putExtra(ScreenRecordService.EXTRA_RESULT_CODE, code); putExtra(ScreenRecordService.EXTRA_RESULT_DATA, data)
                }
                ContextCompat.startForegroundService(this, i)
            }
        }
    }
    private fun startForegroundNotif() {
        val chId = "ffrec_overlay"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(chId) == null) nm.createNotificationChannel(NotificationChannel(chId, "Overlay", NotificationManager.IMPORTANCE_LOW))
        }
        val notif = NotificationCompat.Builder(this, chId).setContentTitle("Overlay aktif").setContentText("Tombol floating siap")
            .setSmallIcon(android.R.drawable.ic_menu_manage).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(2, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(2, notif)
    }
    override fun onDestroy() { view?.let { try { wm.removeView(it) } catch (_: Exception) {} }; super.onDestroy() }
}
