package com.hammil.nativeapp

import android.app.Application
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

class HammilApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // التهيئة الفعلية للمحرك تتم داخل خيط خلفي في MainActivity لضمان سرعة فتح الواجهة
    }

    companion object {
        @Volatile
        var isEngineReady: Boolean = false
            private set

        @Synchronized
        fun initEngine(app: Application) {
            if (isEngineReady) return
            YoutubeDL.getInstance().init(app)
            FFmpeg.getInstance().init(app)
            isEngineReady = true
        }
    }
}
