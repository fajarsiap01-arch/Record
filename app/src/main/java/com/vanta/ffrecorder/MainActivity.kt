package com.vanta.ffrecorder
import android.Manifest
import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.core.content.ContextCompat

private val bg=Color(0xFF090D16)
private val panel=Color(0xFF151D2C)
private val accent=Color(0xFF438BFF)
private val muted=Color(0xFF9BAAC2)
private val line=Color(0xFF29364C)
class MainActivity:ComponentActivity(){
 private val projection=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){res->
  if(res.resultCode==Activity.RESULT_OK&&res.data!=null){
   val i=Intent(this,ScreenRecordService::class.java).setAction(ScreenRecordService.ACTION_START)
    .putExtra(ScreenRecordService.EXTRA_RESULT_CODE,res.resultCode).putExtra(ScreenRecordService.EXTRA_RESULT_DATA,res.data)
   ContextCompat.startForegroundService(this,i)
  }else RecorderState.message="Izin layar ditolak"
 }
 private val audio=registerForActivityResult(ActivityResultContracts.RequestPermission()){granted->
  if(!granted){RecorderState.audioEnabled=false;RecorderState.save(this);Toast.makeText(this,"Audio dinonaktifkan",Toast.LENGTH_SHORT).show()}
  requestScreen()
 }
 private val storage=registerForActivityResult(ActivityResultContracts.RequestPermission()){if(it)begin() else RecorderState.message="Izin penyimpanan ditolak"}
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);RecorderState.load(this)
  setContent{MaterialTheme(colorScheme=darkColorScheme(primary=accent,background=bg,surface=panel)){
   Screen(onStart={begin()},onStop={stopRec()},onOverlay={overlay()},onSettings={settings()})
  }}
  if(intent.action=="record"&&savedInstanceState==null)begin()
 }
 override fun onNewIntent(intent:Intent){super.onNewIntent(intent);if(intent.action=="record"&&!RecorderState.recording&&!RecorderState.busy)begin()}
 private fun begin(){
  if(RecorderState.recording||RecorderState.busy)return
  if(Build.VERSION.SDK_INT<=28&&ContextCompat.checkSelfPermission(this,Manifest.permission.WRITE_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED){storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE);return}
  if(RecorderState.audioEnabled&&Build.VERSION.SDK_INT>=29&&ContextCompat.checkSelfPermission(this,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)audio.launch(Manifest.permission.RECORD_AUDIO) else requestScreen()
 }
 private fun requestScreen(){projection.launch((getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager).createScreenCaptureIntent())}
 private fun stopRec(){startService(Intent(this,ScreenRecordService::class.java).setAction(ScreenRecordService.ACTION_STOP))}
 private fun settings(){
  val options=arrayOf("Mode HP kentang (480p / 30 FPS)","Ukuran floating default","CREAY BY:FAJAR")
  android.app.AlertDialog.Builder(this).setTitle("Pengaturan").setItems(options){_,which->
   when(which){
    0 -> if(!RecorderState.recording&&!RecorderState.busy){
     RecorderState.resolution=480;RecorderState.fps=30;RecorderState.bitrate=4000000;RecorderState.audioEnabled=false;RecorderState.save(this)
     recreate()
    }
    1 -> {RecorderState.overlaySize=48;RecorderState.save(this);if(RecorderState.overlay){stopService(Intent(this,OverlayService::class.java));Toast.makeText(this,"Aktifkan kembali floating panel",Toast.LENGTH_SHORT).show()}}
    2 -> android.app.AlertDialog.Builder(this).setTitle("CREAY BY:FAJAR").setPositiveButton("OK",null).show()
   }
  }.setNegativeButton("Tutup",null).show()
 }
 private fun overlay(){
  if(RecorderState.overlay){stopService(Intent(this,OverlayService::class.java));return}
  if(!Settings.canDrawOverlays(this)){startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")));Toast.makeText(this,"Izinkan overlay lalu kembali dan tekan lagi",Toast.LENGTH_LONG).show();return}
  ContextCompat.startForegroundService(this,Intent(this,OverlayService::class.java))
 }
}
@Composable private fun Screen(onStart:()->Unit,onStop:()->Unit,onOverlay:()->Unit,onSettings:()->Unit){
 val c=androidx.compose.ui.platform.LocalContext.current
 var fps by remember{mutableStateOf(RecorderState.fps)}
 var rate by remember{mutableStateOf(RecorderState.bitrate)}
 var resolution by remember{mutableStateOf(RecorderState.resolution)}
 var audio by remember{mutableStateOf(RecorderState.audioEnabled)}
 var rec by remember{mutableStateOf(false)}
 var busy by remember{mutableStateOf(false)}
 var ov by remember{mutableStateOf(false)}
 var msg by remember{mutableStateOf("")}
 LaunchedEffect(Unit){while(true){rec=RecorderState.recording;busy=RecorderState.busy;ov=RecorderState.overlay;msg=RecorderState.message;audio=RecorderState.audioEnabled;fps=RecorderState.fps;rate=RecorderState.bitrate;resolution=RecorderState.resolution;kotlinx.coroutines.delay(500)}}
 Column(Modifier.fillMaxSize().background(bg).verticalScroll(rememberScrollState()).padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
  Spacer(Modifier.height(12.dp))
  Row(verticalAlignment=Alignment.CenterVertically){
   Box(Modifier.size(52.dp).clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(accent,Color(0xFF1743A3)))),contentAlignment=Alignment.Center){Text("JX",fontSize=22.sp,fontWeight=FontWeight.Black,color=Color.White)}
   Spacer(Modifier.width(12.dp))
   Column{Text("JX Recorder",fontSize=25.sp,fontWeight=FontWeight.Bold,color=Color.White);Text("Screen capture • v5",color=muted,fontSize=13.sp)}
  }
  Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(listOf(Color(0xFF203B65),panel))).padding(20.dp)){
   Column{Text(if(rec)"●  RECORDING" else if(busy)"SAVING" else "READY",color=if(rec)Color(0xFFFF6666) else accent,fontWeight=FontWeight.Bold,fontSize=12.sp)
    Spacer(Modifier.height(8.dp));Text("$fps FPS  /  ${rate/1000000} Mbps",color=Color.White,fontSize=24.sp,fontWeight=FontWeight.Bold)
    Text(msg,color=muted,fontSize=13.sp)}
  }
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
   Chip("Ringan",resolution==480&&fps==30,Modifier.weight(1f),!rec&&!busy){resolution=480;fps=30;rate=4000000;RecorderState.resolution=resolution;RecorderState.fps=fps;RecorderState.bitrate=rate;RecorderState.save(c)}
   Chip("1080p60",resolution==1080&&fps==60,Modifier.weight(1f),!rec&&!busy){resolution=1080;fps=60;rate=12000000;RecorderState.resolution=resolution;RecorderState.fps=fps;RecorderState.bitrate=rate;RecorderState.save(c)}
  }
  Text("VIDEO SETTINGS",color=accent,fontWeight=FontWeight.Bold,fontSize=12.sp)
  Text("Frame rate",color=Color.White,fontWeight=FontWeight.Medium)
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf(30,60).forEach{v->Chip("$v FPS",fps==v,Modifier.weight(1f),!rec&&!busy){fps=v;RecorderState.fps=v;RecorderState.save(c)}}}
  Text("Resolusi (sisi pendek)",color=Color.White,fontWeight=FontWeight.Medium)
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf(360,480,720,1080).forEach{v->Chip("${v}p",resolution==v,Modifier.weight(1f),!rec&&!busy){resolution=v;RecorderState.resolution=v;RecorderState.save(c)}}}
  Text("Bitrate",color=Color.White,fontWeight=FontWeight.Medium)
  Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf(4,8,12,24).forEach{v->Chip("$v Mbps",rate==v*1000000,Modifier.weight(1f),!rec&&!busy){rate=v*1000000;RecorderState.bitrate=rate;RecorderState.save(c)}}}
  Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(panel).padding(16.dp),verticalAlignment=Alignment.CenterVertically){
   Column(Modifier.weight(1f)){Text("Audio internal",color=Color.White,fontWeight=FontWeight.Bold);Text("Android 10+ • sesuai izin aplikasi",color=muted,fontSize=12.sp)}
   Switch(checked=audio,enabled=!rec&&!busy,onCheckedChange={audio=it;RecorderState.audioEnabled=it;RecorderState.save(c)})
  }
  Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(panel).clickable{onOverlay()}.padding(16.dp),verticalAlignment=Alignment.CenterVertically){
   Column(Modifier.weight(1f)){Text("Floating control",color=Color.White,fontWeight=FontWeight.Bold);Text("Geser tombol JX • ketuk untuk kontrol",color=muted,fontSize=12.sp)}
   Text(if(ov)"ON" else "OFF",color=accent,fontWeight=FontWeight.Bold)
  }
  Button(onClick={if(rec)onStop() else onStart()},enabled=!busy,modifier=Modifier.fillMaxWidth().height(58.dp),shape=RoundedCornerShape(16.dp),colors=ButtonDefaults.buttonColors(containerColor=if(rec)Color(0xFFDC3545) else accent)){
   Text(if(busy)"MENYIMPAN..." else if(rec)"STOP REKAM" else "MULAI REKAM",fontWeight=FontWeight.Bold,color=Color.White)
  }
  TextButton(onClick=onSettings,modifier=Modifier.fillMaxWidth()){Text("Pengaturan",color=accent)}
  Text("Output: Movies/FFRecorder • FPS tergantung encoder",color=muted,fontSize=12.sp)
 }
}
@Composable private fun Chip(label:String,selected:Boolean,m:Modifier,enabled:Boolean,click:()->Unit){
 Box(m.height(44.dp).clip(RoundedCornerShape(12.dp)).background(if(selected)accent else panel).border(1.dp,if(selected)accent else line,RoundedCornerShape(12.dp)).clickable(enabled=enabled){click()},contentAlignment=Alignment.Center){Text(label,color=if(selected)Color.White else muted,fontSize=13.sp,fontWeight=FontWeight.Bold)}
}
