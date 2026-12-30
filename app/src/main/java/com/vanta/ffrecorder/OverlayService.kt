package com.vanta.ffrecorder

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.widget.*
import androidx.core.app.NotificationCompat
import kotlin.math.abs

class OverlayService : Service() {
 private lateinit var wm: WindowManager
 private lateinit var p: WindowManager.LayoutParams
 private var root: LinearLayout? = null
 private var expanded = false
 private val handler = Handler(Looper.getMainLooper())
 private var last = ""\n private var startedAt=0L
 private val tick = object : Runnable {
  override fun run() {
   if(RecorderState.recording && startedAt==0L) startedAt=SystemClock.elapsedRealtime()\n   if(!RecorderState.recording) startedAt=0L\n   val state = "${RecorderState.recording}:${RecorderState.busy}"
   if (state != last) { last = state; render(false) }\n   if(RecorderState.recording) root?.getChildAt(0)?.let { v -> if(v is TextView){ val sec=(SystemClock.elapsedRealtime()-startedAt)/1000; v.text=String.format(java.util.Locale.US,"%02d:%02d",sec/60,sec%60) } }
   handler.postDelayed(this, 1000)
  }
 }
 override fun onBind(i: Intent?): IBinder? = null
 override fun onCreate() {
  super.onCreate()
  val ch = "overlay"
  if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(ch,"Overlay",NotificationManager.IMPORTANCE_LOW))
  val close = PendingIntent.getService(this,2,Intent(this,javaClass).setAction("close"),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  val n = NotificationCompat.Builder(this,ch).setSmallIcon(android.R.drawable.ic_menu_manage).setContentTitle("JX Recorder • Overlay").setOngoing(true).addAction(0,"Tutup overlay",close).build()
  if (Build.VERSION.SDK_INT >= 34) startForeground(2,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(2,n)
  try {
   wm = getSystemService(WINDOW_SERVICE) as WindowManager
   val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
   p = WindowManager.LayoutParams(-2,-2,type,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT)
   p.gravity = Gravity.TOP or Gravity.START; p.x = dp(16); p.y = dp(160)
   root = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
   wm.addView(root,p); render(false); RecorderState.overlay = true
   handler.post(tick)
  } catch (e: Exception) { RecorderState.message = "Overlay gagal: ${e.message}"; stopSelf() }
 }
 private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
 private fun circle(color: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color); setStroke(dp(1),0xff526581.toInt()) }
 private fun control(label: String, desc: String, size: Int, color: Int, action: () -> Unit): TextView =
  TextView(this).apply {
   text = label; contentDescription = desc; textSize = 13f; gravity = Gravity.CENTER
   setTextColor(Color.WHITE); background = circle(color)
   layoutParams = LinearLayout.LayoutParams(dp(size),dp(size)).apply { marginStart = dp(4) }
   setOnClickListener { action() }
  }
 private fun render(animate: Boolean) {
  val v = root ?: return
  v.removeAllViews()
  val size = RecorderState.overlaySize.coerceIn(36,80)
  val handle = control(if (RecorderState.recording) "●" else "JX","Buka atau tutup kontrol",size,if (RecorderState.recording) 0xffdc3545.toInt() else 0xff3478ef.toInt()) {
   expanded = !expanded; render(true)
  }
  v.addView(handle)
  var x = 0f; var y = 0f; var ix = 0; var iy = 0; var moved = false
  handle.setOnTouchListener { _, e ->
   when (e.actionMasked) {
    MotionEvent.ACTION_DOWN -> { x=e.rawX; y=e.rawY; ix=p.x; iy=p.y; moved=false; true }
    MotionEvent.ACTION_MOVE -> {
     val dx=(e.rawX-x).toInt(); val dy=(e.rawY-y).toInt()
     if (abs(dx)>dp(8)||abs(dy)>dp(8)) moved=true
     if (moved) {
      val metrics=resources.displayMetrics
      p.x=(ix+dx).coerceIn(0,(metrics.widthPixels-v.width).coerceAtLeast(0))
      p.y=(iy+dy).coerceIn(0,(metrics.heightPixels-v.height).coerceAtLeast(0))
      try { wm.updateViewLayout(v,p) } catch (_:Exception) {}
     }; true
    }
    MotionEvent.ACTION_UP -> { if (!moved) handle.performClick(); true }
    else -> true
   }
  }
  if (!expanded) return
  val dark=0xff26344b.toInt()
  val items=listOf(
   control("▶","Start",40,0xff21834a.toInt()) {
    if (!RecorderState.recording && !RecorderState.busy) {
     expanded=false; render(false)
     startActivity(Intent(this,MainActivity::class.java).setAction("record").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }
   },
   control("■","Stop",40,0xffc53543.toInt()) {
    if (RecorderState.recording) startService(Intent(this,ScreenRecordService::class.java).setAction(ScreenRecordService.ACTION_STOP))
   },
   control("+","Perbesar tombol",40,dark) { resize(4) },
   control("−","Perkecil tombol",40,dark) { resize(-4) }
  )
  v.post {
   val m=resources.displayMetrics
   val nx=p.x.coerceIn(0,(m.widthPixels-v.width).coerceAtLeast(0))
   val ny=p.y.coerceIn(0,(m.heightPixels-v.height).coerceAtLeast(0))
   if(nx!=p.x || ny!=p.y){p.x=nx;p.y=ny;try{wm.updateViewLayout(v,p)}catch(_:Exception){}}
  }
  items.forEachIndexed { index, item ->
   v.addView(item)
   if (animate && android.provider.Settings.Global.getFloat(contentResolver,android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,1f)>0f) {
    item.alpha=0f; item.translationX=dp(10).toFloat()
    item.animate().alpha(1f).translationX(0f).setStartDelay(index*35L).setDuration(160).start()
   }
  }
 }
 private fun resize(delta: Int) {
  RecorderState.overlaySize=(RecorderState.overlaySize+delta).coerceIn(36,80)
  RecorderState.save(this); render(false)
 }
 override fun onStartCommand(i: Intent?,flags: Int,startId: Int): Int { if (i?.action=="close") stopSelf(); return START_NOT_STICKY }
 override fun onDestroy() {
  handler.removeCallbacks(tick)
  root?.let { try { wm.removeView(it) } catch (_:Exception) {} }; root=null
  RecorderState.overlay=false; super.onDestroy()
 }
}
