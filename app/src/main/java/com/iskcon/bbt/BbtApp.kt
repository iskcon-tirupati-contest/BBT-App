package com.iskcon.bbt

import android.app.Application
import com.iskcon.bbt.data.BbtRepository

class BbtApp : Application() {
    override fun onCreate() {
        super.onCreate()
        BbtRepository.initialize(this)
    }
}
