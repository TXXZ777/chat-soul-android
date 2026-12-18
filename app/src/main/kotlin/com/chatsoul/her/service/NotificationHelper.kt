package com.chatsoul.her.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.chatsoul.her.MainActivity
import com.chatsoul.her.R
import com.chatsoul.her.bridge.EngineStatus

object NotificationHelper {

    const val CHANNEL_SERVICE = "her_service"
    const val CHANNEL_CHAT = "her_chat"
    const val SERVICE_NOTIF_ID = 1001
    private const val CHAT_NOTIF_ID = 1002

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val svcChannel = NotificationChannel(
            CHANNEL_SERVICE,
            "陪伴引擎运行状态",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "保持 chat-soul 在后台维持心跳、QQ/Telegram 连接与定时发送"
            setShowBadge(false)
        }
        val chatChannel = NotificationChannel(
            CHANNEL_CHAT,
            "本地试聊消息",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "当应用退到后台时显示 chat-soul 的本地试聊回复"
        }
        nm.createNotificationChannel(svcChannel)
        nm.createNotificationChannel(chatChannel)
    }

    fun buildServiceNotification(context: Context, status: EngineStatus): Notification {
        ensureChannels(context)
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            context,
            1,
            Intent(context, HerEngineService::class.java).apply {
                action = HerEngineService.ACTION_STOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val roleName = status.cardName.ifBlank { "chat-soul" }
        val connText = when (status.mode) {
            "qq" -> if (status.qqConnected) "QQ 已连线" else "QQ 等待连线"
            "telegram" -> if (status.tgConnected) "Telegram 轮询中" else "Telegram 连接中"
            "both" -> "QQ(${if (status.qqConnected) "已连" else "重连中"}) · TG(${if (status.tgConnected) "已连" else "待连"})"
            "local" -> "本地试聊中"
            else -> "正在初始化…"
        }
        val detail = buildString {
            append(connText)
            if (status.paused) append(" · 已暂停")
            if (status.activity.isNotBlank()) append(" · ${status.activity}")
            if (status.mood.isNotBlank()) append(" · ${status.mood}")
        }

        return NotificationCompat.Builder(context, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_chatsoul)
            .setContentTitle("$roleName 在线")
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "停止引擎", stopIntent)
            .build()
    }

    fun notifyLocalReply(context: Context, senderName: String, text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        ensureChannels(context)
        val openIntent = PendingIntent.getActivity(
            context,
            2,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("open_local_chat", true)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_CHAT)
            .setSmallIcon(R.drawable.ic_stat_chatsoul)
            .setContentTitle(senderName)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        NotificationManagerCompat.from(context).notify(CHAT_NOTIF_ID, notif)
    }
}
