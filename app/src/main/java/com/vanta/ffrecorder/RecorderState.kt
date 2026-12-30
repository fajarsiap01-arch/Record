package com.vanta.ffrecorder

import android.content.Context
import android.content.Intent

object RecorderState {
    @Volatile var busy: Boolean = false
    @Volatile var overlay: Boolean = false
    @Volatile var message: String = ""
    @Volatile var overlaySize: Int = 52
    @Volatile var recording: Boolean = false
    @Volatile var outputPath: String? = null
    @Volatile var resolution: Int = 720
    @Volatile var preset: String = "Medium"
    @Volatile var fps: Int = 60
    @Volatile var bitrate: Int = 16_000_000
    @Volatile var audioEnabled: Boolean = true
    @Volatile var resultCode: Int = -1
    @Volatile var resultData: Intent? = null
    @Volatile var profile: DeviceProfile? = null
    @Volatile var actualWidth: Int = 0
    @Volatile var actualHeight: Int = 0
    @Volatile var droppedFrames: Long = 0

    fun init(ctx: Context) {
        val p = DeviceProfiler.detect(ctx)
        profile = p
        val sp = ctx.getSharedPreferences("ffrec", Context.MODE_PRIVATE)
        overlaySize = sp.getInt("overlaySize", 52).coerceIn(36, 80)
        resolution = sp.getInt("resolution", 720)
        preset = sp.getString("preset", "Medium") ?: "Medium"
        fps = sp.getInt("fps", 60).coerceIn(15, 120)
        bitrate = sp.getInt("bitrate", p.defaultBitrate)
        audioEnabled = sp.getBoolean("audio", true)
    }

    fun load(ctx: Context) {
        val p = DeviceProfiler.detect(ctx)
        profile = p
        val sp = ctx.getSharedPreferences("ffrec", Context.MODE_PRIVATE)
        resolution = sp.getInt("resolution", 720)
        preset = sp.getString("preset", "Medium") ?: "Medium"
        fps = sp.getInt("fps", 60).coerceIn(15, 120)
        bitrate = sp.getInt("bitrate", p.defaultBitrate)
        audioEnabled = sp.getBoolean("audio", true)
    }

    fun save(ctx: Context) {
        ctx.getSharedPreferences("ffrec", Context.MODE_PRIVATE).edit()
            .putInt("overlaySize", overlaySize)
            .putInt("resolution", resolution)
            .putString("preset", preset)
            .putInt("fps", fps)
            .putInt("bitrate", bitrate)
            .putBoolean("audio", audioEnabled)
            .apply()
    }
}
