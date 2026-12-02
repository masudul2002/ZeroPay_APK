package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.data.repository.SmsRepository
import com.example.service.SmsForwarderService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            try {
                val repository = SmsRepository.getInstance(context)
                val config = repository.getConfig()
                if (config.isConfigured && repository.isForwardingActive.value) {
                    Log.d(TAG, "Auto-starting SmsForwarderService after $action")
                    SmsForwarderService.start(context)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start SmsForwarderService on $action: ${e.message}", e)
            }
        }
    }

    companion object {
        private const val TAG = "ZeroPayBootReceiver"
    }
}
