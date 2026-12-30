package com.vanta.ffrecorder
import android.content.Context
object RecorderState {
 @Volatile var recording=false
 @Volatile var busy=false
 @Volatile var overlay=false
 @Volatile var message="Siap merekam"
 @Volatile var fps=60
 @Volatile var bitrate=12000000
 @Volatile var audioEnabled=true
 @Volatile var resolution=720
 @Volatile var overlaySize=48
 fun load(c:Context){val p=c.getSharedPreferences("ffrec",0);fps=p.getInt("fps",30);bitrate=p.getInt("bitrate",4000000);audioEnabled=p.getBoolean("audio",false);resolution=p.getInt("resolution",480);overlaySize=p.getInt("overlaySize",48)}
 fun save(c:Context){c.getSharedPreferences("ffrec",0).edit().putInt("fps",fps).putInt("bitrate",bitrate).putBoolean("audio",audioEnabled).putInt("resolution",resolution).putInt("overlaySize",overlaySize).apply()}
}
