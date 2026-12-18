package com.chatsoul.her

import android.app.Application
import com.chatsoul.her.bridge.PythonRuntime
import com.chatsoul.her.service.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class HerApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        PythonRuntime.attachContext(this)
        appScope.launch {
            runCatching { PythonRuntime.ensureInitialized(this@HerApp) }
        }
    }
}
