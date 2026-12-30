package com.vanta.ffrecorder
import android.content.Context
object RecorderState {
 @Volatile var recording=false
 @Volatile var busy=false
 @Volatile var overlay=false
 @Volatile var message="Siap merekam"
 @Volatile var fps=60
 @Volatile var bitrate=16000000
 @Volatile var audioEnabled=true
 fun load(c:Context){val p=c.getSharedPreferences("ffrec",0);fps=p.getInt("fps",60);bitrate=p.getInt("bitrate",16000000);audioEnabled=p.getBoolean("audio",true)}
 fun save(c:Context){c.getSharedPreferences("ffrec",0).edit().putInt("fps",fps).putInt("bitrate",bitrate).putBoolean("audio",audioEnabled).apply()}
}
