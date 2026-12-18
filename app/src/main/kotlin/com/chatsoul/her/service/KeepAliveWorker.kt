package com.chatsoul.her.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.chatsoul.her.bridge.PythonRuntime
import com.chatsoul.her.data.SecretStore
import java.util.concurrent.TimeUnit

/**
 * Periodic 15-minute WorkManager safety net verifying engine liveness and ticking
 * scheduled queues after OS doze/timeout events.
 */
class KeepAliveWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val store = SecretStore(ctx)
        if (!store.wasRunning) return Result.success()

        PythonRuntime.ensureInitialized(ctx)
        if (!PythonRuntime.status.value.running && !PythonRuntime.starting.value) {
            val started = HerEngineService.start(ctx, store.lastMode)
            if (!started) {
                android.util.Log.w("KeepAliveWorker", "ForegroundService start blocked by OS; will retry if eligible")
                return if (runAttemptCount < 2) Result.retry() else Result.success()
            }
        } else if (PythonRuntime.status.value.running) {
            PythonRuntime.triggerWakeTick(ctx, "workmanager")
        }
        return Result.success()
    }

    companion object {
        private const val PERIODIC_NAME = "her_keepalive_periodic"
        private const val RECOVERY_NAME = "her_keepalive_recovery"

        fun schedulePeriodic(context: Context) {
            val req = PeriodicWorkRequestBuilder<KeepAliveWorker>(15, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                req
            )
        }

        fun enqueueOneTimeRecovery(context: Context) {
            val req = OneTimeWorkRequestBuilder<KeepAliveWorker>()
                .setInitialDelay(15, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                RECOVERY_NAME,
                ExistingWorkPolicy.REPLACE,
                req
            )
        }

        fun cancel(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(PERIODIC_NAME)
            wm.cancelUniqueWork(RECOVERY_NAME)
        }
    }
}
