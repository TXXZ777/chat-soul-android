package com.chatsoul.her.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.chatsoul.her.data.SecretStore

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val store = SecretStore(context)
        if (store.bootAutostart) {
            HerEngineService.start(context, store.lastMode)
        }
    }
}
