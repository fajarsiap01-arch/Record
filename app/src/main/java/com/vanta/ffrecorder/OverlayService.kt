package com.vanta.ffrecorder
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.*
import android.view.*
import android.widget.ImageView
import androidx.core.app.NotificationCompat
class OverlayService:Service(){
 private lateinit var wm:WindowManager
 private var view:View?=null
 override fun onBind(i:Intent?):IBinder?=null
 override fun onCreate(){super.onCreate();foreground();try{addOverlay();RecorderState.overlay=true}catch(e:Exception){RecorderState.message="Overlay gagal";stopSelf()}}
 private fun foreground(){
  val ch="overlay"
  if(Build.VERSION.SDK_INT>=26)getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(ch,"Overlay",2))
  val close=PendingIntent.getService(this,2,Intent(this,javaClass).setAction("close"),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  val n=NotificationCompat.Builder(this,ch).setSmallIcon(android.R.drawable.ic_menu_manage).setContentTitle("FF Recorder • Overlay").setOngoing(true).addAction(0,"Tutup overlay",close).build()
  if(Build.VERSION.SDK_INT>=34)startForeground(2,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(2,n)
 }
 override fun onStartCommand(i:Intent?,flags:Int,startId:Int):Int{if(i?.action=="close")stopSelf();return START_NOT_STICKY}
 @Suppress("DEPRECATION")
 private fun addOverlay(){
  wm=getSystemService(WINDOW_SERVICE) as WindowManager
  val v=LayoutInflater.from(this).inflate(R.layout.overlay_button,null)
  val type=if(Build.VERSION.SDK_INT>=26)WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
  val p=WindowManager.LayoutParams(-2,-2,type,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT)
  p.gravity=Gravity.TOP or Gravity.START;p.x=40;p.y=200
  var x=0f;var y=0f;var ix=0;var iy=0;var moved=false
  v.findViewById<ImageView>(R.id.overlayBtn).setOnTouchListener{_,e->
   when(e.actionMasked){
    MotionEvent.ACTION_DOWN->{x=e.rawX;y=e.rawY;ix=p.x;iy=p.y;moved=false;true}
    MotionEvent.ACTION_MOVE->{val dx=(e.rawX-x).toInt();val dy=(e.rawY-y).toInt();if(kotlin.math.abs(dx)>8||kotlin.math.abs(dy)>8)moved=true
     if(moved){p.x=ix+dx;p.y=iy+dy;wm.updateViewLayout(v,p)};true}
    MotionEvent.ACTION_UP->{if(!moved){
     if(RecorderState.recording)startService(Intent(this,ScreenRecordService::class.java).setAction(ScreenRecordService.ACTION_STOP))
     else if(!RecorderState.busy)startActivity(Intent(this,MainActivity::class.java).setAction("record").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    };true}
    else->true
   }
  }
  wm.addView(v,p);view=v
 }
 override fun onDestroy(){view?.let{try{wm.removeView(it)}catch(_:Exception){}};RecorderState.overlay=false;super.onDestroy()}
}
