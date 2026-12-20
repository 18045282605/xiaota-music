package com.xiaota.app

import android.app.Application

class AuroraApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
    }
}
