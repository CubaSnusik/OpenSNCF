package com.opensncf.app

import android.app.Application
import com.opensncf.app.data.Txt

class OpenSncfApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Txt.init(this)
    }
}
