package com.chatsoul.her.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.chatsoul.her.bridge.PythonRuntime
import com.chatsoul.her.data.SecretStore

/**
 * AlarmManager wakeup receiver honoring Doze mode while handing off a bounded WakeLock
 * to PythonRuntime / HerEngineService so CPU stays awake through the actual tick/send.
 */
class WakeAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val reason = intent.getStringExtra(EXTRA_REASON) ?: "alarm"
        val appCtx = context.applicationContext
        // Synchronously acquire bounded wake lock before returning from onReceive so CPU
        // cannot suspend before the background wake coroutine / foreground service runs.
        PythonRuntime.acquireWakeLock(appCtx, MAX_WAKELOCK_MS)
        if (!PythonRuntime.status.value.running &&
            !PythonRuntime.starting.value &&
            SecretStore(appCtx).wasRunning
        ) {
            // Launch FGS synchronously while AlarmManager's broadcast FGS exemption is active.
            if (!HerEngineService.wakeTick(appCtx)) {
                PythonRuntime.releaseWakeLock()
            }
            return
        }
        val pending = goAsync()
        PythonRuntime.handleWakeAlarm(appCtx, reason) {
            runCatching { pending.finish() }
        }
    }

    companion object {
        private const val EXTRA_REASON = "reason"
        private const val RC_OUTBOX = 2001
        private const val RC_TURN = 2002
        private const val RC_OTHER = 2003
        private const val MAX_WAKELOCK_MS = 120_000L

        private fun requestCodeFor(reason: String): Int = when (reason) {
            "outbox" -> RC_OUTBOX
            "silent_reconsider", "proactive_wait", "turn",
            "wait", "llm_retry", "send_retry", "llm_giveup", "catchup" -> RC_TURN
            else -> RC_OTHER
        }

        fun schedule(context: Context, targetTsEpochSec: Double, reason: String) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = buildPendingIntent(context, reason, requestCodeFor(reason))
            val triggerMs = maxOf(
                System.currentTimeMillis() + 1_000L,
                (targetTsEpochSec * 1000.0).toLong()
            )
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.canScheduleExactAlarms()
            } else {
                true
            }
            if (canExact) {
                runCatching {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
                }.onFailure {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
                }
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pi)
            }
        }

        fun cancel(context: Context) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            listOf(RC_OUTBOX, RC_TURN, RC_OTHER).forEach { rc ->
                am.cancel(buildPendingIntent(context, "cancel", rc))
            }
        }

        private fun buildPendingIntent(context: Context, reason: String, requestCode: Int): PendingIntent {
            val i = Intent(context, WakeAlarmReceiver::class.java).apply {
                putExtra(EXTRA_REASON, reason)
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                i,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }
    }
}
