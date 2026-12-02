package com.example.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.ZeroPayApp
import com.example.data.repository.SmsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SmsForwarderService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private lateinit var repository: SmsRepository
    private var retryJob: Job? = null
    private var heartbeatJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        repository = SmsRepository.getInstance(this)
        registerNetworkCallback()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_SERVICE) {
            retryJob?.cancel()
            heartbeatJob?.cancel()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = createNotification("Monitoring incoming SMS...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        repository.isWhitelistEnabled.onEach { whitelistOn ->
            val subtitle = if (whitelistOn) {
                val senders = repository.allowedSenders.value
                if (senders.isEmpty()) "Whitelist active (0 senders)" else "Whitelist: ${senders.take(4).joinToString(", ")}"
            } else {
                "Monitoring all incoming payment SMS"
            }
            val updated = createNotification(subtitle)
            val manager = getSystemService(NotificationManager::class.java)
            manager?.notify(NOTIFICATION_ID, updated)
        }.launchIn(serviceScope)

        // Periodic background worker: auto-retries queued/offline SMS every 30s & runs auto-cleanup
        if (retryJob == null || retryJob?.isCancelled == true) {
            retryJob = serviceScope.launch(Dispatchers.IO) {
                while (isActive) {
                    try {
                        val config = repository.getConfig()
                        if (config.isConfigured && repository.isForwardingActive.value && repository.isNetworkConnected()) {
                            repository.retryAllFailed()
                        }
                        repository.runAutoCleanupIfDue()
                    } catch (e: Exception) {
                        Log.w(TAG, "Background retry loop warning: ${e.message}")
                    }
                    delay(30_000L)
                }
            }
        }

        // Periodic cloud sync heartbeat (every 5 minutes when Cloud Sync is enabled)
        if (heartbeatJob == null || heartbeatJob?.isCancelled == true) {
            heartbeatJob = serviceScope.launch(Dispatchers.IO) {
                while (isActive) {
                    try {
                        val config = repository.getConfig()
                        if (config.isConfigured && repository.isCloudSyncEnabled.value && repository.isNetworkConnected()) {
                            val (batteryPct, charging) = readBatteryStatus()
                            repository.sendCloudHeartbeat(
                                batteryLevel = batteryPct,
                                isCharging = charging,
                                networkType = detectNetworkType()
                            )
                        }
                    } catch (_: Exception) {}
                    delay(5 * 60_000L)
                }
            }
        }

        return START_STICKY
    }

    private fun registerNetworkCallback() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    serviceScope.launch(Dispatchers.IO) {
                        try {
                            val config = repository.getConfig()
                            if (config.isConfigured && repository.isForwardingActive.value) {
                                Log.d(TAG, "Network restored — flushing queued offline SMS")
                                repository.retryAllFailed()
                            }
                        } catch (_: Exception) {}
                    }
                }
            }
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        } catch (e: Exception) {
            Log.w(TAG, "Unable to register network callback: ${e.message}")
        }
    }

    private fun readBatteryStatus(): Pair<Int?, Boolean?> {
        return try {
            val statusIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = statusIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = statusIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val pct = if (level >= 0 && scale > 0) (level * 100) / scale else null
            val status = statusIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            pct to charging
        } catch (_: Exception) {
            null to null
        }
    }

    private fun detectNetworkType(): String {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return "UNKNOWN"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return "NONE"
                when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
                    else -> "OTHER"
                }
            } else {
                "ONLINE"
            }
        } catch (_: Exception) {
            "UNKNOWN"
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            networkCallback?.let { cm?.unregisterNetworkCallback(it) }
        } catch (_: Exception) {}
        serviceScope.cancel()
    }

    private fun createNotification(subtitle: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = Intent(this, SmsForwarderService::class.java).apply {
            action = ACTION_STOP_SERVICE
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, ZeroPayApp.CHANNEL_STATUS_ID)
            .setContentTitle("Zero Pay SMS Forwarder Active")
            .setContentText(subtitle)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Pause", stopPendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "ZeroPayForwarderSvc"
        const val NOTIFICATION_ID = 1001
        const val ACTION_STOP_SERVICE = "com.example.ACTION_STOP_FORWARDER"

        fun start(context: Context) {
            val intent = Intent(context, SmsForwarderService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, SmsForwarderService::class.java).apply {
                action = ACTION_STOP_SERVICE
            }
            context.startService(intent)
        }
    }
}
