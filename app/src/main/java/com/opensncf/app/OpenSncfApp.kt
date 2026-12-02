package com.opensncf.app

import android.app.Application
import android.content.res.Configuration
import com.opensncf.app.data.Txt

class OpenSncfApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Txt.init(this)
    }

    /** Сменили язык системы: тексты виджета и фоновых задач должны его подхватить. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Txt.reset()
    }
}
