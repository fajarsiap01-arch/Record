package com.vanta.ffrecorder
import android.content.Context
import android.content.Intent
object RecorderState {
    @Volatile var recording: Boolean = false
    @Volatile var outputPath: String? = null
    @Volatile var fps: Int = 60
    @Volatile var bitrate: Int = 16_000_000
    @Volatile var audioEnabled: Boolean = true
    @Volatile var resultCode: Int = -1
    @Volatile var resultData: Intent? = null
    fun load(ctx: Context) {
        val sp = ctx.getSharedPreferences("ffrec", Context.MODE_PRIVATE)
        fps = sp.getInt("fps", 60)
        bitrate = sp.getInt("bitrate", 16_000_000)
        audioEnabled = sp.getBoolean("audio", true)
    }
    fun save(ctx: Context) {
        ctx.getSharedPreferences("ffrec", Context.MODE_PRIVATE).edit()
            .putInt("fps", fps).putInt("bitrate", bitrate)
            .putBoolean("audio", audioEnabled).apply()
    }
}
