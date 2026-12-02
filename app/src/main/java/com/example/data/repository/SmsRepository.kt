package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.data.local.AppDatabase
import com.example.data.local.SecurePreferencesManager
import com.example.data.local.entity.SmsLogEntity
import com.example.data.model.ConfigData
import com.example.data.model.CustomFilterRule
import com.example.data.network.DispatchResult
import com.example.data.network.WebhookDispatcher
import com.example.util.ExtractedTransactionData
import com.example.util.FilterEvaluation
import com.example.util.SmsFilterAndParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

class SmsRepository(
    private val securePreferencesManager: SecurePreferencesManager,
    private val database: AppDatabase,
    private val webhookDispatcher: WebhookDispatcher = WebhookDispatcher(),
    private val context: Context? = null
) {
    val configState: StateFlow<ConfigData> = securePreferencesManager.configState
    val allowedSenders: StateFlow<Set<String>> = securePreferencesManager.allowedSenders
    val isForwardingActive: StateFlow<Boolean> = securePreferencesManager.isForwardingActive
    val isWhitelistEnabled: StateFlow<Boolean> = securePreferencesManager.isWhitelistEnabled
    val ignoreKeywords: StateFlow<Set<String>> = securePreferencesManager.ignoreKeywords
    val customFilterRules: StateFlow<List<CustomFilterRule>> = securePreferencesManager.customFilterRules
    val cleaningIntervalDays: StateFlow<Int> = securePreferencesManager.cleaningIntervalDays
    val isAutoCleanEnabled: StateFlow<Boolean> = securePreferencesManager.isAutoCleanEnabled
    val isCloudSyncEnabled: StateFlow<Boolean> = securePreferencesManager.isCloudSyncEnabled
    val themeMode: StateFlow<String> = securePreferencesManager.themeMode

    val allLogs: Flow<List<SmsLogEntity>> = database.smsLogDao().getAllLogs()
    val successCount: Flow<Int> = database.smsLogDao().getSuccessCount()
    val failedCount: Flow<Int> = database.smsLogDao().getFailedCount()

    fun getConfig(): ConfigData = securePreferencesManager.readConfig()

    fun saveConfig(
        webhookUrl: String,
        deviceToken: String,
        deviceId: String,
        deviceSecret: String = "",
        baseUrl: String = "",
        userEmail: String = ""
    ) {
        securePreferencesManager.saveConfig(
            webhookUrl = webhookUrl,
            deviceToken = deviceToken,
            deviceId = deviceId,
            deviceSecret = deviceSecret,
            baseUrl = baseUrl,
            userEmail = userEmail
        )
    }

    fun parseAndSaveQrJson(qrJson: String): Result<ConfigData> {
        return securePreferencesManager.parseAndSaveQrJson(qrJson)
    }

    fun parseQrPayload(rawPayload: String): Result<ConfigData> {
        return securePreferencesManager.parseQrJson(rawPayload)
    }

    suspend fun verifyAndConnect(
        webhookUrl: String,
        deviceToken: String,
        deviceId: String = "",
        deviceSecret: String = "",
        baseUrl: String = "",
        userEmail: String = ""
    ): DispatchResult {
        val trimmedUrl = webhookUrl.trim()
        val trimmedToken = deviceToken.trim()
        val trimmedDeviceId = deviceId.trim().ifBlank { "sim-gateway-01" }
        val trimmedSecret = deviceSecret.trim()
        val trimmedBase = baseUrl.trim()

        if (trimmedUrl.isBlank() && trimmedBase.isBlank()) {
            return DispatchResult.Failure(code = null, errorMessage = "Webhook URL or Base URL cannot be empty")
        }
        if (trimmedToken.isBlank()) {
            return DispatchResult.Failure(code = null, errorMessage = "Device Token cannot be empty")
        }

        val resolvedUrl = trimmedUrl.ifBlank { "${trimmedBase.trimEnd('/')}${ConfigData.DEFAULT_SMS_PATH}" }
        val testConfig = ConfigData(
            webhookUrl = resolvedUrl,
            deviceToken = trimmedToken,
            deviceId = trimmedDeviceId,
            deviceSecret = trimmedSecret,
            baseUrl = trimmedBase,
            userEmail = userEmail.trim()
        )

        Log.d(TAG, "Verifying gateway connectivity to ${testConfig.effectiveWebhookUrl} (device=${testConfig.effectiveDeviceId})")
        val handshakeResult = webhookDispatcher.testConnection(testConfig)

        return when (handshakeResult) {
            is DispatchResult.Success -> {
                Log.d(TAG, "Handshake successful (HTTP ${handshakeResult.code}). Persisting credentials.")
                saveConfig(
                    webhookUrl = resolvedUrl,
                    deviceToken = trimmedToken,
                    deviceId = trimmedDeviceId,
                    deviceSecret = trimmedSecret,
                    baseUrl = trimmedBase,
                    userEmail = userEmail.trim()
                )
                handshakeResult
            }
            is DispatchResult.Failure -> {
                Log.w(TAG, "Handshake failed: ${handshakeResult.errorMessage} (code=${handshakeResult.code})")
                val formattedMsg = if (handshakeResult.code in listOf(401, 403)) {
                    "Invalid Token or Server Rejected Pairing"
                } else {
                    handshakeResult.errorMessage
                }
                DispatchResult.Failure(code = handshakeResult.code, errorMessage = formattedMsg)
            }
        }
    }

    suspend fun verifyAndConnectPayload(rawPayload: String): DispatchResult {
        val parseResult = securePreferencesManager.parseQrJson(rawPayload)
        if (parseResult.isFailure) {
            return DispatchResult.Failure(
                code = null,
                errorMessage = parseResult.exceptionOrNull()?.message ?: "Invalid QR/JSON format"
            )
        }
        val config = parseResult.getOrThrow()
        return verifyAndConnect(
            webhookUrl = config.webhookUrl,
            deviceToken = config.deviceToken,
            deviceId = config.deviceId,
            deviceSecret = config.deviceSecret,
            baseUrl = config.baseUrl,
            userEmail = config.userEmail
        )
    }

    suspend fun loginWithEmailPassword(
        baseUrl: String,
        email: String,
        password: String,
        appVersion: String = ""
    ): Result<ConfigData> {
        val current = securePreferencesManager.readConfig()
        val loginResult = webhookDispatcher.loginWithEmailPassword(
            baseUrl = baseUrl,
            email = email,
            password = password,
            existingDeviceId = current.deviceId,
            appVersion = appVersion
        )
        if (loginResult.isSuccess) {
            val cfg = loginResult.getOrThrow()
            saveConfig(
                webhookUrl = cfg.webhookUrl,
                deviceToken = cfg.deviceToken,
                deviceId = cfg.deviceId,
                deviceSecret = cfg.deviceSecret,
                baseUrl = cfg.baseUrl,
                userEmail = cfg.userEmail
            )
        }
        return loginResult
    }

    fun readLastScannedPayload(): String = securePreferencesManager.readLastScannedPayload()

    fun saveLastScannedPayload(payload: String) {
        securePreferencesManager.saveLastScannedPayload(payload)
    }

    fun clearConfig() {
        securePreferencesManager.clearConfig()
    }

    fun toggleSender(sender: String, enabled: Boolean) {
        securePreferencesManager.toggleSender(sender, enabled)
    }

    fun setAllSenders(senders: Set<String>) {
        securePreferencesManager.setAllSenders(senders)
    }

    fun addSender(sender: String): Boolean = securePreferencesManager.addSender(sender)
    fun removeSender(sender: String) = securePreferencesManager.removeSender(sender)
    fun setForwardingActive(active: Boolean) = securePreferencesManager.setForwardingActive(active)
    fun setWhitelistEnabled(enabled: Boolean) = securePreferencesManager.setWhitelistEnabled(enabled)
    fun addIgnoreKeyword(keyword: String): Boolean = securePreferencesManager.addIgnoreKeyword(keyword)
    fun removeIgnoreKeyword(keyword: String) = securePreferencesManager.removeIgnoreKeyword(keyword)
    fun isSenderAllowed(sender: String): Boolean = securePreferencesManager.isSenderAllowed(sender)

    fun setCleaningIntervalDays(days: Int) = securePreferencesManager.setCleaningIntervalDays(days)
    fun setAutoCleanEnabled(enabled: Boolean) = securePreferencesManager.setAutoCleanEnabled(enabled)
    fun setCloudSyncEnabled(enabled: Boolean) = securePreferencesManager.setCloudSyncEnabled(enabled)
    fun setThemeMode(mode: String) = securePreferencesManager.setThemeMode(mode)

    fun getCustomFilterRules(): List<CustomFilterRule> = securePreferencesManager.getCustomFilterRules()
    fun saveCustomFilterRules(rules: List<CustomFilterRule>) = securePreferencesManager.saveCustomFilterRules(rules)
    fun addCustomFilterRule(rule: CustomFilterRule) = securePreferencesManager.addCustomFilterRule(rule)
    fun updateCustomFilterRule(rule: CustomFilterRule) = securePreferencesManager.updateCustomFilterRule(rule)
    fun deleteCustomFilterRule(ruleId: String) = securePreferencesManager.deleteCustomFilterRule(ruleId)
    fun toggleCustomFilterRule(ruleId: String, enabled: Boolean) = securePreferencesManager.toggleCustomFilterRule(ruleId, enabled)

    suspend fun cleanOldLogs(olderThanDays: Int): Int {
        val clamped = olderThanDays.coerceIn(1, 90)
        val cutoffMillis = System.currentTimeMillis() - (clamped.toLong() * 24L * 60L * 60L * 1000L)
        return database.smsLogDao().deleteLogsOlderThan(cutoffMillis)
    }

    suspend fun runAutoCleanupIfDue(): Int {
        if (!securePreferencesManager.isAutoCleanEnabled()) return 0
        val now = System.currentTimeMillis()
        val lastRun = securePreferencesManager.getLastAutoCleanMillis()
        val twelveHoursMs = 12L * 60L * 60L * 1000L
        if (now - lastRun < twelveHoursMs) return 0

        val days = securePreferencesManager.getCleaningIntervalDays()
        val deleted = cleanOldLogs(days)
        securePreferencesManager.setLastAutoCleanMillis(now)
        if (deleted > 0) {
            Log.d(TAG, "Auto-cleaned $deleted SMS logs older than $days days")
        }
        return deleted
    }

    suspend fun clearLogs() {
        database.smsLogDao().clearAll()
    }

    suspend fun deleteLog(id: Long) {
        database.smsLogDao().deleteById(id)
    }

    suspend fun testConnection(): DispatchResult {
        val config = securePreferencesManager.readConfig()
        return webhookDispatcher.testConnection(config)
    }

    suspend fun sendCloudHeartbeat(
        batteryLevel: Int? = null,
        isCharging: Boolean? = null,
        networkType: String? = null
    ): DispatchResult {
        val config = securePreferencesManager.readConfig()
        if (!config.isConfigured || !securePreferencesManager.isCloudSyncEnabled()) {
            return DispatchResult.Failure(code = null, errorMessage = "Cloud sync disabled or unpaired")
        }
        return webhookDispatcher.sendHeartbeat(config, batteryLevel, isCharging, networkType)
    }

    suspend fun logIgnoredSms(
        sender: String,
        messageBody: String,
        simSlot: String = "SLOT_1",
        reason: String = "Filtered"
    ): SmsLogEntity {
        val isoTimestamp = WebhookDispatcher.getCurrentIsoTimestamp()
        val config = securePreferencesManager.readConfig()
        val ignoredLog = SmsLogEntity(
            sender = sender,
            messageBody = messageBody,
            timestamp = isoTimestamp,
            simSlot = WebhookDispatcher.normalizeSimSlot(simSlot),
            deviceId = config.effectiveDeviceId,
            status = "FILTERED",
            httpCode = null,
            errorMessage = reason
        )
        database.smsLogDao().insertLog(ignoredLog)
        return ignoredLog
    }

    fun isNetworkConnected(): Boolean {
        val ctx = context ?: return true
        return try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                val network = cm?.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(network) ?: return false
                caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } else {
                @Suppress("DEPRECATION")
                cm?.activeNetworkInfo?.isConnected == true
            }
        } catch (_: Exception) {
            true
        }
    }

    suspend fun processIncomingSms(
        sender: String,
        messageBody: String,
        simSlot: String = "SLOT_1",
        cleanData: ExtractedTransactionData? = null
    ): DispatchResult {
        val isoTimestamp = WebhookDispatcher.getCurrentIsoTimestamp()
        val normalizedSimSlot = WebhookDispatcher.normalizeSimSlot(simSlot)
        val deviceMessageId = "sms_${UUID.randomUUID()}"
        var config = securePreferencesManager.readConfig()
        val effectiveDeviceId = config.effectiveDeviceId

        if (config.deviceId.isBlank() && config.isConfigured) {
            securePreferencesManager.saveConfig(
                webhookUrl = config.webhookUrl,
                deviceToken = config.deviceToken,
                deviceId = effectiveDeviceId,
                deviceSecret = config.deviceSecret,
                baseUrl = config.baseUrl,
                userEmail = config.userEmail
            )
            config = securePreferencesManager.readConfig()
        }

        // 1. Check pairing
        if (config.deviceToken.isBlank() && config.webhookUrl.isBlank()) {
            Log.w(TAG, "No credentials configured. Logging as Failed: Not Paired")
            database.smsLogDao().insertLog(
                SmsLogEntity(
                    sender = sender,
                    messageBody = messageBody,
                    timestamp = isoTimestamp,
                    simSlot = normalizedSimSlot,
                    deviceId = "NOT_PAIRED",
                    status = "Failed: Not Paired",
                    httpCode = null,
                    errorMessage = "Failed: Not Paired",
                    deviceMessageId = deviceMessageId
                )
            )
            return DispatchResult.Failure(code = null, errorMessage = "Failed: Not Paired")
        }

        // 2. Check ignore keywords
        if (securePreferencesManager.containsIgnoreKeyword(messageBody)) {
            Log.d(TAG, "SMS contains ignored keyword, logging filtered: $sender")
            database.smsLogDao().insertLog(
                SmsLogEntity(
                    sender = sender,
                    messageBody = messageBody,
                    timestamp = isoTimestamp,
                    simSlot = normalizedSimSlot,
                    deviceId = effectiveDeviceId,
                    status = "FILTERED",
                    errorMessage = "Message contains ignored keyword",
                    deviceMessageId = deviceMessageId
                )
            )
            return DispatchResult.Failure(code = null, errorMessage = "Contains ignored keyword")
        }

        // 3. Check if forwarding is paused
        if (!securePreferencesManager.isForwardingActive()) {
            Log.d(TAG, "Forwarding paused by user, logging paused SMS from: $sender")
            database.smsLogDao().insertLog(
                SmsLogEntity(
                    sender = sender,
                    messageBody = messageBody,
                    timestamp = isoTimestamp,
                    simSlot = normalizedSimSlot,
                    deviceId = effectiveDeviceId,
                    status = "PAUSED",
                    errorMessage = "Forwarding is turned off in app settings",
                    deviceMessageId = deviceMessageId
                )
            )
            return DispatchResult.Failure(code = null, errorMessage = "Forwarding paused")
        }

        // 4. Check sender whitelist (only blocks when user explicitly enabled strict whitelist)
        if (!securePreferencesManager.isSenderAllowed(sender)) {
            Log.d(TAG, "Sender '$sender' not in allowed senders list. Logging filtered.")
            database.smsLogDao().insertLog(
                SmsLogEntity(
                    sender = sender,
                    messageBody = messageBody,
                    timestamp = isoTimestamp,
                    simSlot = normalizedSimSlot,
                    deviceId = effectiveDeviceId,
                    status = "FILTERED",
                    errorMessage = "Sender not in allowed senders list",
                    deviceMessageId = deviceMessageId
                )
            )
            return DispatchResult.Failure(code = null, errorMessage = "Sender not allowed")
        }

        // 5. If offline, queue immediately for durable background retry
        if (!isNetworkConnected()) {
            Log.w(TAG, "Device offline. Queuing incoming SMS for background retry.")
            database.smsLogDao().insertLog(
                SmsLogEntity(
                    sender = sender,
                    messageBody = messageBody,
                    timestamp = isoTimestamp,
                    simSlot = normalizedSimSlot,
                    deviceId = effectiveDeviceId,
                    status = "RETRY",
                    errorMessage = "Device offline - queued for retry",
                    deviceMessageId = deviceMessageId
                )
            )
            return DispatchResult.Failure(code = null, errorMessage = "Device offline - queued for retry")
        }

        // 6. Dispatch directly to server gateway/webhook (no redundant per-SMS PING)
        val result = webhookDispatcher.dispatchSms(
            config = config,
            sender = sender,
            messageBody = messageBody,
            simSlot = normalizedSimSlot,
            isoTimestamp = isoTimestamp,
            cleanData = cleanData,
            deviceMessageId = deviceMessageId
        )

        // 7. Persist result into Room DB
        val logEntity = when (result) {
            is DispatchResult.Success -> SmsLogEntity(
                sender = sender,
                messageBody = messageBody,
                timestamp = isoTimestamp,
                simSlot = normalizedSimSlot,
                deviceId = effectiveDeviceId,
                status = "SUCCESS",
                httpCode = result.code,
                errorMessage = null,
                deviceMessageId = deviceMessageId
            )
            is DispatchResult.Failure -> {
                val shouldQueueRetry = result.code == null || result.code >= 500 || result.code == 429
                val status = if (shouldQueueRetry) "RETRY" else "FAILED"
                SmsLogEntity(
                    sender = sender,
                    messageBody = messageBody,
                    timestamp = isoTimestamp,
                    simSlot = normalizedSimSlot,
                    deviceId = effectiveDeviceId,
                    status = status,
                    httpCode = result.code,
                    errorMessage = if (shouldQueueRetry) "Queued for retry: ${result.errorMessage}" else result.errorMessage,
                    deviceMessageId = deviceMessageId
                )
            }
        }
        database.smsLogDao().insertLog(logEntity)

        return result
    }

    suspend fun retryLog(log: SmsLogEntity): DispatchResult {
        val config = securePreferencesManager.readConfig()
        if (!config.isConfigured) {
            return DispatchResult.Failure(code = null, errorMessage = "Zero Pay webhook not configured yet")
        }

        val resolvedMsgId = log.deviceMessageId?.ifBlank { null } ?: "sms_log_${log.id}"

        // Pure raw SMS retry — preserves exact sender, rawText/messageBody, timestamp, simSlot & deviceMessageId
        val result = webhookDispatcher.dispatchSms(
            config = config,
            sender = log.sender,
            messageBody = log.messageBody,
            simSlot = WebhookDispatcher.normalizeSimSlot(log.simSlot),
            isoTimestamp = log.timestamp,
            cleanData = null,
            deviceMessageId = resolvedMsgId
        )

        when (result) {
            is DispatchResult.Success -> {
                database.smsLogDao().updateLogStatus(log.id, "SUCCESS", result.code, null)
            }
            is DispatchResult.Failure -> {
                val shouldQueueRetry = result.code == null || result.code >= 500 || result.code == 429
                val newStatus = if (shouldQueueRetry) "RETRY" else "FAILED"
                database.smsLogDao().updateLogStatus(log.id, newStatus, result.code, result.errorMessage)
            }
        }

        return result
    }

    suspend fun retryAllFailed(): Int {
        val failed = database.smsLogDao().getFailedLogsList()
        var successCount = 0
        for (log in failed) {
            val res = retryLog(log)
            if (res is DispatchResult.Success) {
                successCount++
            }
        }
        return successCount
    }

    companion object {
        private const val TAG = "ZeroPaySmsRepository"

        @Volatile
        private var INSTANCE: SmsRepository? = null

        fun getInstance(context: Context): SmsRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val appContext = context.applicationContext
                    val database = AppDatabase.getInstance(appContext)
                    val securePrefs = SecurePreferencesManager(appContext)
                    val dispatcher = WebhookDispatcher()
                    SmsRepository(securePrefs, database, dispatcher, appContext).also { INSTANCE = it }
                }
            }
        }
    }
}
