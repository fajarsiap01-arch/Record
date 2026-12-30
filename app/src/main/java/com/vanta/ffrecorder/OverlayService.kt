package com.vanta.ffrecorder

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.widget.*
import androidx.core.app.NotificationCompat
import kotlin.math.abs

class OverlayService:Service(){
 private lateinit var wm:WindowManager
 private var view:LinearLayout?=null
 private lateinit var p:WindowManager.LayoutParams
 private var expanded=false
 private val handler=Handler(Looper.getMainLooper())
 private var last=""
 private val tick=object:Runnable{
  override fun run(){
   val state="${RecorderState.recording}:${RecorderState.busy}"
   if(state!=last){last=state;render()}
   handler.postDelayed(this,1000)
  }
 }
 override fun onBind(i:Intent?):IBinder?=null
 override fun onCreate(){
  super.onCreate()
  val ch="overlay"
  if(Build.VERSION.SDK_INT>=26)getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(ch,"Overlay",NotificationManager.IMPORTANCE_LOW))
  val close=PendingIntent.getService(this,2,Intent(this,javaClass).setAction("close"),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  val n=NotificationCompat.Builder(this,ch).setSmallIcon(android.R.drawable.ic_menu_manage).setContentTitle("FF Recorder • Overlay").setOngoing(true).addAction(0,"Tutup overlay",close).build()
  if(Build.VERSION.SDK_INT>=34)startForeground(2,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(2,n)
  try{
   wm=getSystemService(WINDOW_SERVICE) as WindowManager
   val type=if(Build.VERSION.SDK_INT>=26)WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
   p=WindowManager.LayoutParams(-2,-2,type,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT)
   p.gravity=Gravity.TOP or Gravity.START;p.x=dp(16);p.y=dp(160)
   val v=LinearLayout(this);view=v;v.orientation=LinearLayout.HORIZONTAL;v.gravity=Gravity.CENTER_VERTICAL
   wm.addView(v,p);render();RecorderState.overlay=true
   handler.post(tick)
  }catch(e:Exception){RecorderState.message="Overlay gagal: ${e.message}";stopSelf()}
 }
 private fun dp(n:Int)=(n*resources.displayMetrics.density).toInt()
 private fun bg(color:Int,r:Int)=GradientDrawable().apply{setColor(color);cornerRadius=dp(r).toFloat()}
 private fun button(label:String,color:Int,action:()->Unit)=TextView(this).apply{
  text=label;textSize=14f;setTextColor(Color.WHITE);gravity=Gravity.CENTER
  setPadding(dp(12),0,dp(12),0);background=bg(color,24)
  layoutParams=LinearLayout.LayoutParams(-2,dp(42)).apply{marginStart=dp(3)}
  setOnClickListener{action()}
 }
 private fun render(){
  val v=view?:return
  v.removeAllViews()
  v.background=bg(0xff111827.toInt(),28);v.setPadding(dp(4),dp(4),dp(4),dp(4))
  val handle=button(if(RecorderState.recording)"●" else "FF",if(RecorderState.recording)0xffdc3545.toInt() else 0xff3478ef.toInt()){expanded=!expanded;render()}
  handle.contentDescription="Buka kontrol rekaman"
  v.addView(handle)
  var x=0f;var y=0f;var ix=0;var iy=0;var moved=false
  handle.setOnTouchListener{_,e->
   when(e.actionMasked){
    MotionEvent.ACTION_DOWN->{x=e.rawX;y=e.rawY;ix=p.x;iy=p.y;moved=false;true}
    MotionEvent.ACTION_MOVE->{val dx=(e.rawX-x).toInt();val dy=(e.rawY-y).toInt()
     if(abs(dx)>dp(8)||abs(dy)>dp(8))moved=true
     if(moved){p.x=(ix+dx).coerceAtLeast(0);p.y=(iy+dy).coerceAtLeast(0);try{wm.updateViewLayout(v,p)}catch(_:Exception){}};true}
    MotionEvent.ACTION_UP->{if(!moved)handle.performClick();true}
    else->true
   }
  }
  if(expanded){
   v.addView(button(if(RecorderState.recording)"■ Stop" else "● Rekam",0xff26344b.toInt()){
    if(RecorderState.recording)startService(Intent(this,ScreenRecordService::class.java).setAction(ScreenRecordService.ACTION_STOP))
    else if(!RecorderState.busy){
     expanded=false;render()
     startActivity(Intent(this,MainActivity::class.java).setAction("record").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }
   })
   v.addView(button("×",0xff26344b.toInt()){expanded=false;render()})
  }
 }
 override fun onStartCommand(i:Intent?,flags:Int,startId:Int):Int{if(i?.action=="close")stopSelf();return START_NOT_STICKY}
 override fun onDestroy(){handler.removeCallbacks(tick);view?.let{try{wm.removeView(it)}catch(_:Exception){}};RecorderState.overlay=false;super.onDestroy()}
}
