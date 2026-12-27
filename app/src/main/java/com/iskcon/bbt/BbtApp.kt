package com.iskcon.bbt

import android.app.Application

class BbtApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        Push.createChannels(this)
    }
}
