package com.chatsoul.her.service

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.chatsoul.her.bridge.PythonRuntime
import com.chatsoul.her.data.SecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

/**
 * Long-lived foreground service (`specialUse`) hosting the local Python companion engine.
 */
class HerEngineService : LifecycleService() {

    private var networkMonitor: NetworkMonitor? = null
    private val latestStartId = AtomicInteger(0)

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        networkMonitor = NetworkMonitor(this).also { it.register() }

        lifecycleScope.launch {
            PythonRuntime.status.collectLatest { st ->
                if (st.running) {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(
                        NotificationHelper.SERVICE_NOTIF_ID,
                        NotificationHelper.buildServiceNotification(this@HerEngineService, st)
                    )
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val action = intent?.action ?: ACTION_START

        when (action) {
            ACTION_STOP -> {
                latestStartId.updateAndGet { maxOf(it, startId) }
                lifecycleScope.launch(Dispatchers.IO) {
                    runCatching { PythonRuntime.stopEngine(this@HerEngineService, markStopped = true) }
                    if (latestStartId.get() == startId) {
                        runCatching { KeepAliveWorker.cancel(this@HerEngineService) }
                        runCatching { WakeAlarmReceiver.cancel(this@HerEngineService) }
                        PythonRuntime.releaseWakeLock(force = true)
                        stopForeground(STOP_FOREGROUND_REMOVE)
                    }
                    stopSelf(startId)
                }
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                lifecycleScope.launch(Dispatchers.IO) {
                    runCatching { PythonRuntime.runSilentCommand("/pause") }
                }
                return START_STICKY
            }
            ACTION_RESUME -> {
                lifecycleScope.launch(Dispatchers.IO) {
                    runCatching { PythonRuntime.runSilentCommand("/resume") }
                }
                return START_STICKY
            }
            ACTION_WAKE_TICK -> {
                startForegroundCompat(NotificationHelper.buildServiceNotification(this, PythonRuntime.status.value))
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        runCatching { PythonRuntime.ensureInitialized(this@HerEngineService) }
                        if (PythonRuntime.stopping.value) {
                            withTimeoutOrNull(5_000L) {
                                PythonRuntime.stopping.first { !it }
                            }
                        }
                        val wasRunning = SecretStore(this@HerEngineService).wasRunning
                        if (!PythonRuntime.status.value.running &&
                            !PythonRuntime.starting.value &&
                            !PythonRuntime.stopping.value
                        ) {
                            if (wasRunning) {
                                latestStartId.updateAndGet { maxOf(it, startId) }
                                val mode = SecretStore(this@HerEngineService).lastMode
                                val res = PythonRuntime.startEngine(this@HerEngineService, mode)
                                if (res.ok) {
                                    KeepAliveWorker.schedulePeriodic(this@HerEngineService)
                                } else if (
                                    latestStartId.get() == startId &&
                                    !PythonRuntime.status.value.running &&
                                    !PythonRuntime.starting.value
                                ) {
                                    stopForeground(STOP_FOREGROUND_REMOVE)
                                    stopSelf(startId)
                                }
                            } else {
                                if (latestStartId.get() <= startId &&
                                    !PythonRuntime.status.value.running &&
                                    !PythonRuntime.starting.value
                                ) {
                                    stopForeground(STOP_FOREGROUND_REMOVE)
                                }
                                stopSelf(startId)
                            }
                        } else if (PythonRuntime.status.value.running && wasRunning) {
                            PythonRuntime.triggerWakeTick(this@HerEngineService, "service_wake")
                        }
                    } finally {
                        PythonRuntime.releaseWakeLock()
                    }
                }
                return START_STICKY
            }
            else -> {
                val mode = intent?.getStringExtra(EXTRA_MODE)
                    ?: SecretStore(this).lastMode
                startForegroundCompat(
                    NotificationHelper.buildServiceNotification(
                        this,
                        PythonRuntime.status.value.copy(running = true, mode = mode)
                    )
                )
                if (PythonRuntime.starting.value) {
                    return START_STICKY
                }
                latestStartId.updateAndGet { maxOf(it, startId) }
                lifecycleScope.launch(Dispatchers.IO) {
                    val initOk = runCatching { PythonRuntime.ensureInitialized(this@HerEngineService) }.getOrDefault(false)
                    val res = if (initOk) {
                        PythonRuntime.startEngine(this@HerEngineService, mode)
                    } else {
                        com.chatsoul.her.bridge.ActionResult(ok = false, error = "Python 内核初始化失败")
                    }
                    if (res.ok) {
                        KeepAliveWorker.schedulePeriodic(this@HerEngineService)
                    } else if (
                        latestStartId.get() == startId &&
                        !PythonRuntime.status.value.running &&
                        !PythonRuntime.starting.value
                    ) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf(startId)
                    }
                }
                return START_STICKY
            }
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        lifecycleScope.launch(Dispatchers.IO) {
            withTimeoutOrNull(3_000L) {
                runCatching { PythonRuntime.stopEngine(this@HerEngineService, markStopped = false) }
            }
            KeepAliveWorker.enqueueOneTimeRecovery(this@HerEngineService)
            if (latestStartId.get() == startId) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
            stopSelf(startId)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            super.onTimeout(startId, fgsType)
        }
    }

    private fun startForegroundCompat(notification: android.app.Notification) {
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NotificationHelper.SERVICE_NOTIF_ID, notification, fgsType)
    }

    override fun onDestroy() {
        networkMonitor?.unregister()
        networkMonitor = null
        if (PythonRuntime.status.value.running) {
            val appCtx = applicationContext
            CoroutineScope(Dispatchers.IO).launch {
                runCatching { PythonRuntime.stopEngine(appCtx, markStopped = false) }
            }
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.chatsoul.her.action.START"
        const val ACTION_STOP = "com.chatsoul.her.action.STOP"
        const val ACTION_PAUSE = "com.chatsoul.her.action.PAUSE"
        const val ACTION_RESUME = "com.chatsoul.her.action.RESUME"
        const val ACTION_WAKE_TICK = "com.chatsoul.her.action.WAKE_TICK"
        const val EXTRA_MODE = "mode"

        fun start(context: Context, mode: String): Boolean {
            val intent = Intent(context, HerEngineService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_MODE, mode)
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrElse { false }
        }

        fun stop(context: Context) {
            val intent = Intent(context, HerEngineService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching { context.startService(intent) }
        }

        fun wakeTick(context: Context): Boolean {
            val intent = Intent(context, HerEngineService::class.java).apply {
                action = ACTION_WAKE_TICK
            }
            return runCatching {
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrElse { false }
        }
    }
}
