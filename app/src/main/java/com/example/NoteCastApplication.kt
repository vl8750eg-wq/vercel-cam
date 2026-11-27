package com.example

import android.app.Application
import com.example.camera.Camera2SlideshowEngine
import com.example.camera.CameraInventory
import com.example.data.SettingsRepository
import com.example.vercel.VercelApiClient
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class NoteCastApplication : Application() {

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var cameraInventory: CameraInventory
        private set

    lateinit var vercelApiClient: VercelApiClient
        private set

    lateinit var cameraEngine: Camera2SlideshowEngine
        private set

    private val _stopEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val stopEvents: SharedFlow<Unit> = _stopEvents.asSharedFlow()

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(this)
        cameraInventory = CameraInventory(this)
        vercelApiClient = VercelApiClient()
        cameraEngine = Camera2SlideshowEngine(this)
    }

    fun requestStopSlideshowFromService() {
        _stopEvents.tryEmit(Unit)
    }

    override fun onTerminate() {
        super.onTerminate()
        cameraEngine.releaseAll()
    }
}
