package com.vanta.ffrecorder
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.hardware.display.*
import android.media.*
import android.media.projection.*
import android.os.*
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import java.io.File
class ScreenRecordService:Service(){
 private var p:MediaProjection?=null
 private var d:VirtualDisplay?=null
 private var r:MediaRecorder?=null
 private var audio:PlaybackAudio?=null
 private var f:File?=null
 private var started=false
 private var ending=false
 private val cb=object:MediaProjection.Callback(){override fun onStop(){if(!ending) finish()}}
 override fun onBind(i:Intent?):IBinder?=null
 override fun onStartCommand(i:Intent?,flags:Int,startId:Int):Int{
  when(i?.action){
   ACTION_START -> if(!started&&!ending) try{foreground();start(i)}catch(e:Exception){RecorderState.message="Gagal: ${e.message}";finish(false)}
   ACTION_STOP -> finish()
   else -> stopSelf()
  };return START_NOT_STICKY
 }
 private fun foreground(){
  val ch="recording"
  if(Build.VERSION.SDK_INT>=26)getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(ch,"Perekaman",2))
  val stop=PendingIntent.getService(this,1,Intent(this,javaClass).setAction(ACTION_STOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  val n=NotificationCompat.Builder(this,ch).setSmallIcon(android.R.drawable.ic_menu_camera).setContentTitle("JX Recorder").setContentText("Perekaman aktif").setOngoing(true).addAction(0,"Stop",stop).build()
  if(Build.VERSION.SDK_INT>=29)startForeground(1,n,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) else startForeground(1,n)
 }
 @Suppress("DEPRECATION")
 private fun start(i:Intent){
  val data=i.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)?:error("Izin layar tidak tersedia")
  val code=i.getIntExtra(EXTRA_RESULT_CODE,0);require(code==Activity.RESULT_OK)
  val proj=(getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager).getMediaProjection(code,data)?:error("Izin ditolak")
  p=proj;proj.registerCallback(cb,Handler(Looper.getMainLooper()))
  val m=DisplayMetrics();(getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(m)
  val scale=minOf(1.0,RecorderState.resolution.toDouble()/minOf(m.widthPixels,m.heightPixels))
  val w=(m.widthPixels*scale).toInt()/2*2;val h=(m.heightPixels*scale).toInt()/2*2
  val file=File(cacheDir,"video_${System.currentTimeMillis()}.mp4");f=file
  val rec=if(Build.VERSION.SDK_INT>=31)MediaRecorder(this) else MediaRecorder()
  r=rec;rec.setVideoSource(MediaRecorder.VideoSource.SURFACE);rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
  rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264);rec.setVideoSize(w,h);rec.setVideoFrameRate(RecorderState.fps)
  rec.setVideoEncodingBitRate(RecorderState.bitrate.coerceIn(1000000, 24000000));rec.setOutputFile(file.absolutePath);rec.prepare()
  d=proj.createVirtualDisplay("FFRecorder",w,h,m.densityDpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,rec.surface,null,null)
  rec.start();started=true;RecorderState.recording=true;RecorderState.message="Sedang merekam"
  if(RecorderState.audioEnabled&&Build.VERSION.SDK_INT>=29)try{audio=PlaybackAudio(this,proj).also{it.start()}}catch(e:Exception){RecorderState.message="Audio internal tidak tersedia"}
 }
 private fun finish(save:Boolean=true){
  if(ending)return
  ending=true;var valid=started
  try{if(started)r?.stop()}catch(e:Exception){valid=false}
  try{r?.release()}catch(_:Exception){};r=null
  try{d?.release()}catch(_:Exception){};d=null
  val a=audio;try{a?.stop()}catch(_:Exception){}
  try{p?.unregisterCallback(cb);p?.stop()}catch(_:Exception){};p=null
  RecorderState.recording=false
  val file=f
  if(save&&valid&&file!=null){
   RecorderState.busy=true;RecorderState.message="Menyimpan..."
   Thread{
    try{
     val merged=if(a!=null)try{a.merge(file)}catch(e:Exception){file} else file
     publish(merged)
     RecorderState.message=if(RecorderState.audioEnabled&&merged==file)"Tersimpan tanpa audio internal" else "Tersimpan di Movies/FFRecorder"
     if(merged!=file)merged.delete()\n     file.delete();a?.file?.delete()
    }catch(e:Exception){RecorderState.message="Gagal menyimpan: ${e.message}"}
    finally{if(!file.exists()) a?.file?.delete();RecorderState.busy=false}
   }.start()
  }else{file?.delete();a?.file?.delete();if(save)RecorderState.message="Rekaman gagal"}
  stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()
 }
 private fun publish(file:File){
  val name="FF_${System.currentTimeMillis()}.mp4"
  if(Build.VERSION.SDK_INT>=29){
   val v=ContentValues().apply{put(MediaStore.Video.Media.DISPLAY_NAME,name);put(MediaStore.Video.Media.MIME_TYPE,"video/mp4");put(MediaStore.Video.Media.RELATIVE_PATH,"Movies/FFRecorder");put(MediaStore.Video.Media.IS_PENDING,1)}
   val uri=contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,v)?:error("MediaStore")
   try{contentResolver.openOutputStream(uri)?.use{out->file.inputStream().use{it.copyTo(out)}}?:error("Output")
    contentResolver.update(uri,ContentValues().apply{put(MediaStore.Video.Media.IS_PENDING,0)},null,null)
   }catch(e:Exception){contentResolver.delete(uri,null,null);throw e}
  }else{
   @Suppress("DEPRECATION") val dir=File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),"FFRecorder")
   check(dir.exists()||dir.mkdirs());file.copyTo(File(dir,name))
  }
 }
 override fun onDestroy(){if(!ending)finish(false);super.onDestroy()}
 companion object{
  const val ACTION_START="com.vanta.ffrecorder.START";const val ACTION_STOP="com.vanta.ffrecorder.STOP"
  const val EXTRA_RESULT_CODE="rc";const val EXTRA_RESULT_DATA="rd"
 }
}
