package com.vanta.ffrecorder

import android.app.ActivityManager
import android.content.Context
import android.os.Build

data class DeviceProfile(
    val lowEnd: Boolean,
    val maxFps: Int,
    val defaultFps: Int,
    val defaultBitrate: Int,
    val scaleDivisor: Int,   // 1 = native, 2 = half-res
    val keyframeInterval: Int
)

object DeviceProfiler {

    fun detect(ctx: Context): DeviceProfile {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val lowRam = am.isLowRamDevice
        val cores = Runtime.getRuntime().availableProcessors()
        val memClass = am.memoryClass // MB

        // kentang: lowram, core <=4, atau RAM class < 256MB
        val kentang = lowRam || cores <= 4 || memClass < 256

        return if (kentang) {
            DeviceProfile(
                lowEnd = true,
                maxFps = 60,
                defaultFps = 30,
                defaultBitrate = 6_000_000,
                scaleDivisor = 2,          // half-res
                keyframeInterval = 2
            )
        } else {
            DeviceProfile(
                lowEnd = false,
                maxFps = 90,
                defaultFps = 60,
                defaultBitrate = 16_000_000,
                scaleDivisor = 1,          // native
                keyframeInterval = 1
            )
        }
    }
}
