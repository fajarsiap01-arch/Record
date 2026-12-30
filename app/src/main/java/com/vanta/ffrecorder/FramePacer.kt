package com.vanta.ffrecorder

import android.os.Process

object FramePacer {
    /**
     * Naikkan prioritas thread encoder ke URGENT_DISPLAY biar fps gak drop
     * walau HP lagi berat. Dipanggil sekali sebelum recorder.start().
     */
    fun boost() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        } catch (_: Exception) {}
    }
}
