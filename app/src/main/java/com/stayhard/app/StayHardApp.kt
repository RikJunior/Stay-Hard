package com.stayhard.app

import android.app.Application
import com.stayhard.app.di.AppContainer

class StayHardApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
