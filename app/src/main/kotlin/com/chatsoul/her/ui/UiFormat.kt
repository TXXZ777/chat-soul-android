package com.chatsoul.her.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatEpochShort(tsSec: Double): String {
    if (tsSec <= 0.0) return "--:--:--"
    val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
    return fmt.format(Date((tsSec * 1000.0).toLong()))
}

fun formatTimeOnly(tsSec: Double): String {
    if (tsSec <= 0.0) return "--:--"
    val fmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    return fmt.format(Date((tsSec * 1000.0).toLong()))
}

fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "已复制$label", Toast.LENGTH_SHORT).show()
}

fun modeDisplayName(mode: String): String = when (mode) {
    "qq" -> "QQ (OneBot)"
    "telegram" -> "Telegram"
    "both" -> "QQ + TG"
    "local" -> "本地试聊"
    else -> "已停止"
}
