package com.example

import android.app.Application
import android.content.Context
import com.example.data.RecordingsRepository
import com.example.data.SettingsRepository
import com.example.editor.VideoEditEngine

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val settingsRepository = SettingsRepository(appContext)
    val recordingsRepository = RecordingsRepository(appContext)
    val videoEditEngine = VideoEditEngine(appContext, recordingsRepository)
}

class TelaCastApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
