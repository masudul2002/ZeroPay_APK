package com.example.data.network

import android.os.Build
import android.util.Log
import com.example.data.model.ConfigData
import com.example.util.ExtractedTransactionData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

sealed class DispatchResult {
    data class Success(val code: Int, val body: String) : DispatchResult()
    data class Failure(val code: Int?, val errorMessage: String) : DispatchResult()
}

class WebhookDispatcher(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
) {

    suspend fun dispatchSms(
        config: ConfigData,
        sender: String,
        messageBody: String,
        simSlot: String = "SLOT_1",
        isoTimestamp: String = getCurrentIsoTimestamp(),
        cleanData: ExtractedTransactionData? = null,
        deviceMessageId: String? = null
    ): DispatchResult = withContext(Dispatchers.IO) {
        val effectiveToken = config.deviceToken.ifBlank { config.deviceSecret }.trim()
        val effectiveDeviceId = config.effectiveDeviceId
        val targetUrl = config.effectiveWebhookUrl

        if (targetUrl.isBlank()) {
            return@withContext DispatchResult.Failure(
                code = null,
                errorMessage = "Missing webhook URL"
            )
        }

        if (effectiveToken.isBlank()) {
            return@withContext DispatchResult.Failure(
                code = null,
                errorMessage = "Failed: Not Paired"
            )
        }

        try {
            val normalizedSimSlot = normalizeSimSlot(simSlot)
            val resolvedTimestamp = isoTimestamp.ifBlank { getCurrentIsoTimestamp() }
            val resolvedMsgId = deviceMessageId?.ifBlank { null } ?: "sms_${UUID.randomUUID()}"

            // Universal payload compatible with /api/v1/gateway/sms, /api/webhooks/sms, and /api/v1/webhook
            val jsonObject = JSONObject().apply {
                put("sender", sender)
                put("rawText", messageBody)
                put("messageBody", messageBody)
                put("receivedAt", resolvedTimestamp)
                put("timestamp", resolvedTimestamp)
                put("simSlot", normalizedSimSlot)
                put("deviceId", effectiveDeviceId)
                put("deviceMessageId", resolvedMsgId)

                // Optional pre-parsed metadata (ignored by /api/v1/gateway/sms and /api/webhooks/sms;
                // used only as fallback on /api/v1/webhook if server parser returns non-SUCCESS)
                if (cleanData != null) {
                    put("gateway", cleanData.gateway)
                    put("amount", cleanData.amount)
                    put("trxId", cleanData.trxId)
                    if (!cleanData.senderNumber.isNullOrBlank()) {
                        put("senderNumber", cleanData.senderNumber)
                    }
                    cleanData.fee?.let { put("fee", it) }
                    cleanData.balance?.let { put("balance", it) }
                }
            }

            val jsonString = jsonObject.toString()
            Log.d(TAG, "Dispatching SMS to $targetUrl (deviceId=$effectiveDeviceId, msgId=$resolvedMsgId)")

            val mediaType = "application/json; charset=utf-8".toMediaType()
            val requestBody = jsonString.toRequestBody(mediaType)

            val requestBuilder = Request.Builder()
                .url(targetUrl)
                .addHeader("Content-Type", "application/json")
                .addHeader("Authorization", "Bearer $effectiveToken")
                .addHeader("X-Device-Token", effectiveToken)
                .addHeader("X-Device-Id", effectiveDeviceId)
                .post(requestBody)

            if (config.deviceSecret.isNotBlank()) {
                val signatureHeader = generateHmacSignatureHeader(jsonString, config.deviceSecret.trim())
                if (signatureHeader != null) {
                    requestBuilder.addHeader("X-Device-Signature", signatureHeader)
                }
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()
                val code = response.code

                if (response.isSuccessful) {
                    Log.d(TAG, "SMS dispatched successfully! HTTP $code")
                    DispatchResult.Success(code = code, body = responseBody)
                } else {
                    val errorMsg = "HTTP $code: ${extractServerError(responseBody, response.message)}"
                    Log.w(TAG, "SMS dispatch failed: $errorMsg")
                    DispatchResult.Failure(code = code, errorMessage = errorMsg)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to dispatch SMS: ${e.message}", e)
            DispatchResult.Failure(
                code = null,
                errorMessage = e.localizedMessage ?: "Network connection error"
            )
        }
    }

    /**
     * Tests connectivity and activates the gateway device on the server.
     * - For /api/v1/gateway/sms: uses GET with auth headers (supported natively by route.ts).
     * - For /api/v1/webhook (legacy): uses POST with {"action": "PING"}.
     */
    suspend fun testConnection(config: ConfigData): DispatchResult = withContext(Dispatchers.IO) {
        val effectiveToken = config.deviceToken.ifBlank { config.deviceSecret }.trim()
        val effectiveDeviceId = config.effectiveDeviceId
        val targetUrl = config.effectiveWebhookUrl

        if (targetUrl.isBlank()) {
            return@withContext DispatchResult.Failure(code = null, errorMessage = "Missing webhook URL")
        }

        if (effectiveToken.isBlank()) {
            return@withContext DispatchResult.Failure(code = null, errorMessage = "Failed: Not Paired")
        }

        val isLegacyWebhook = targetUrl.trimEnd('/').endsWith("/api/v1/webhook", ignoreCase = true)

        return@withContext if (isLegacyWebhook) {
            postPingHandshake(targetUrl, effectiveToken, effectiveDeviceId, config.deviceSecret)
        } else {
            val getResult = getGatewayStatus(targetUrl, effectiveToken, effectiveDeviceId)
            if (getResult is DispatchResult.Failure && getResult.code == 405) {
                postPingHandshake(targetUrl, effectiveToken, effectiveDeviceId, config.deviceSecret)
            } else {
                getResult
            }
        }
    }

    private fun getGatewayStatus(
        targetUrl: String,
        effectiveToken: String,
        effectiveDeviceId: String
    ): DispatchResult {
        return try {
            Log.d(TAG, "Verifying gateway credentials via GET $targetUrl")
            val request = Request.Builder()
                .url(targetUrl)
                .addHeader("Authorization", "Bearer $effectiveToken")
                .addHeader("X-Device-Token", effectiveToken)
                .addHeader("X-Device-Id", effectiveDeviceId)
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()
                val code = response.code
                if (response.isSuccessful) {
                    DispatchResult.Success(code = code, body = responseBody)
                } else {
                    DispatchResult.Failure(
                        code = code,
                        errorMessage = "HTTP $code: ${extractServerError(responseBody, response.message)}"
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "GET gateway status failed: ${e.message}", e)
            DispatchResult.Failure(code = null, errorMessage = e.localizedMessage ?: "Network connection error")
        }
    }

    private fun postPingHandshake(
        targetUrl: String,
        effectiveToken: String,
        effectiveDeviceId: String,
        deviceSecret: String
    ): DispatchResult {
        return try {
            val jsonObject = JSONObject().apply {
                put("action", "PING")
                put("deviceId", effectiveDeviceId)
                put("deviceToken", effectiveToken)
                put("timestamp", getCurrentIsoTimestamp())
            }

            val jsonString = jsonObject.toString()
            Log.d(TAG, "Sending PING handshake to $targetUrl")

            val mediaType = "application/json; charset=utf-8".toMediaType()
            val requestBody = jsonString.toRequestBody(mediaType)

            val requestBuilder = Request.Builder()
                .url(targetUrl)
                .addHeader("Content-Type", "application/json")
                .addHeader("Authorization", "Bearer $effectiveToken")
                .addHeader("X-Device-Token", effectiveToken)
                .addHeader("X-Device-Id", effectiveDeviceId)
                .post(requestBody)

            if (deviceSecret.isNotBlank()) {
                val signatureHeader = generateHmacSignatureHeader(jsonString, deviceSecret.trim())
                if (signatureHeader != null) {
                    requestBuilder.addHeader("X-Device-Signature", signatureHeader)
                }
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()
                val code = response.code

                if (response.isSuccessful) {
                    DispatchResult.Success(code = code, body = responseBody)
                } else {
                    DispatchResult.Failure(
                        code = code,
                        errorMessage = "HTTP $code: ${extractServerError(responseBody, response.message)}"
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send PING: ${e.message}", e)
            DispatchResult.Failure(
                code = null,
                errorMessage = e.localizedMessage ?: "Network connection error"
            )
        }
    }

    /**
     * Fallback authentication: Base URL + Email/Password login via POST /api/v1/gateway/auth/login.
     * Returns verified ConfigData containing deviceToken, deviceSecret, deviceId, and webhookUrl.
     */
    suspend fun loginWithEmailPassword(
        baseUrl: String,
        email: String,
        password: String,
        existingDeviceId: String = "",
        appVersion: String = ""
    ): Result<ConfigData> = withContext(Dispatchers.IO) {
        val normalizedBase = baseUrl.trim().trimEnd('/')
        if (!normalizedBase.startsWith("http://") && !normalizedBase.startsWith("https://")) {
            return@withContext Result.failure(IllegalArgumentException("Base URL must start with http:// or https://"))
        }

        val loginUrl = if (normalizedBase.endsWith(ConfigData.DEFAULT_LOGIN_PATH)) {
            normalizedBase
        } else {
            "$normalizedBase${ConfigData.DEFAULT_LOGIN_PATH}"
        }

        try {
            val payload = JSONObject().apply {
                val trimmedIdent = email.trim()
                put("identifier", trimmedIdent)
                put("email", trimmedIdent)
                put("userId", trimmedIdent)
                put("password", password)
                if (existingDeviceId.isNotBlank() && existingDeviceId != "sim-gateway-01") {
                    put("deviceId", existingDeviceId.trim())
                }
                put("deviceName", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
                put("brand", Build.MANUFACTURER ?: "Android")
                put("model", Build.MODEL ?: "Android")
                put("osVersion", "Android ${Build.VERSION.RELEASE}")
                if (appVersion.isNotBlank()) {
                    put("appVersion", appVersion)
                }
            }

            val mediaType = "application/json; charset=utf-8".toMediaType()
            val request = Request.Builder()
                .url(loginUrl)
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(mediaType))
                .build()

            client.newCall(request).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val serverErr = extractServerError(responseBody, response.message)
                    return@withContext Result.failure(IllegalStateException("HTTP ${response.code}: $serverErr"))
                }

                val root = JSONObject(responseBody)
                val data = root.optJSONObject("data") ?: root

                val deviceToken = data.optString("deviceToken", "").trim()
                val deviceSecret = data.optString("deviceSecret", "").trim()
                val deviceId = data.optString("deviceId", "").trim()
                val webhookUrl = data.optString("webhookUrl", "")
                    .trim()
                    .ifBlank { "$normalizedBase${ConfigData.DEFAULT_SMS_PATH}" }
                val returnedBaseUrl = data.optString("baseUrl", "").trim().ifBlank { normalizedBase }

                if (deviceToken.isBlank()) {
                    return@withContext Result.failure(IllegalStateException("Server did not return a device token"))
                }

                Result.success(
                    ConfigData(
                        webhookUrl = webhookUrl,
                        deviceToken = deviceToken,
                        deviceId = deviceId.ifBlank { "sim-gateway-01" },
                        deviceSecret = deviceSecret,
                        baseUrl = returnedBaseUrl,
                        userEmail = email.trim()
                    )
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Email/password gateway login failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Sends optional device telemetry heartbeat to POST /api/v1/gateway/devices/heartbeat.
     */
    suspend fun sendHeartbeat(
        config: ConfigData,
        batteryLevel: Int? = null,
        isCharging: Boolean? = null,
        networkType: String? = null
    ): DispatchResult = withContext(Dispatchers.IO) {
        val effectiveToken = config.deviceToken.ifBlank { config.deviceSecret }.trim()
        val effectiveDeviceId = config.effectiveDeviceId
        val targetUrl = config.effectiveHeartbeatUrl

        if (effectiveToken.isBlank()) {
            return@withContext DispatchResult.Failure(code = null, errorMessage = "Not paired")
        }

        try {
            val payload = JSONObject().apply {
                batteryLevel?.let { put("batteryLevel", it.coerceIn(0, 100)) }
                isCharging?.let { put("isCharging", it) }
                networkType?.let { put("networkType", it.take(30)) }
            }
            val jsonString = payload.toString()
            val mediaType = "application/json; charset=utf-8".toMediaType()
            val requestBuilder = Request.Builder()
                .url(targetUrl)
                .addHeader("Content-Type", "application/json")
                .addHeader("Authorization", "Bearer $effectiveToken")
                .addHeader("X-Device-Token", effectiveToken)
                .addHeader("X-Device-Id", effectiveDeviceId)
                .post(jsonString.toRequestBody(mediaType))

            if (config.deviceSecret.isNotBlank()) {
                val sig = generateHmacSignatureHeader(jsonString, config.deviceSecret.trim())
                if (sig != null) {
                    requestBuilder.addHeader("X-Device-Signature", sig)
                }
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    DispatchResult.Success(code = response.code, body = body)
                } else {
                    DispatchResult.Failure(code = response.code, errorMessage = extractServerError(body, response.message))
                }
            }
        } catch (e: Exception) {
            DispatchResult.Failure(code = null, errorMessage = e.localizedMessage ?: "Heartbeat network error")
        }
    }

    companion object {
        private const val TAG = "ZeroPayDispatcher"

        fun normalizeSimSlot(simSlot: String): String {
            val upper = simSlot.trim().uppercase(Locale.US)
            return if (upper.contains("2") || upper == "SLOT_2" || upper == "SIM_2") "SLOT_2" else "SLOT_1"
        }

        /**
         * Matches server `lib/security/signature.ts`:
         * Header format: `t=<unix_sec>,v1=<hex_hmac_sha256>` over `${timestamp}.${rawBody}`
         */
        fun generateHmacSignatureHeader(rawBody: String, secret: String): String? {
            if (secret.isBlank()) return null
            return try {
                val timestampSec = System.currentTimeMillis() / 1000L
                val payload = "$timestampSec.$rawBody"
                val mac = Mac.getInstance("HmacSHA256")
                mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
                val digest = mac.doFinal(payload.toByteArray(Charsets.UTF_8))
                val hex = digest.joinToString("") { "%02x".format(it) }
                "t=$timestampSec,v1=$hex"
            } catch (e: Exception) {
                Log.w(TAG, "HMAC signature generation failed: ${e.message}")
                null
            }
        }

        private fun extractServerError(responseBody: String, fallbackMessage: String): String {
            if (responseBody.isBlank()) return fallbackMessage.ifBlank { "Request failed" }
            return try {
                val json = JSONObject(responseBody)
                val errObj = json.optJSONObject("error")
                val errMsg = errObj?.optString("message", "")
                    ?.ifBlank { json.optString("error", "") }
                    ?.ifBlank { json.optString("message", "") }
                    .orEmpty()
                errMsg.ifBlank { fallbackMessage.ifBlank { responseBody.take(120) } }
            } catch (_: Exception) {
                fallbackMessage.ifBlank { responseBody.take(120) }
            }
        }

        fun getCurrentIsoTimestamp(): String {
            val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            sdf.timeZone = TimeZone.getTimeZone("UTC")
            return sdf.format(Date())
        }
    }
}
