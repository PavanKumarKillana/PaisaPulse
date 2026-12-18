package com.roastspend.app

import android.app.Application
import com.roastspend.app.di.AppContainer

class RoastSpendApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
