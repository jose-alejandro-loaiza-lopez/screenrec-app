package com.josefo.screenrec

import android.app.Application
import com.josefo.screenrec.backend.ScreenRecorder

class ScreenRecApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ScreenRecorder.getInstance(this)
    }
}
