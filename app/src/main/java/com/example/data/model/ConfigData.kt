package com.example.data.model

data class ConfigData(
    val webhookUrl: String = "",
    val deviceToken: String = "",
    val deviceId: String = "",
    val deviceSecret: String = "",
    val baseUrl: String = "",
    val userEmail: String = ""
) {
    val effectiveDeviceId: String
        get() = deviceId.trim().ifBlank { "sim-gateway-01" }

    val effectiveBaseUrl: String
        get() {
            val explicit = baseUrl.trim().trimEnd('/')
            if (explicit.isNotBlank()) return explicit
            val url = webhookUrl.trim()
            if (url.startsWith("http://") || url.startsWith("https://")) {
                val idx = url.indexOf("/api/")
                if (idx > 0) return url.substring(0, idx).trimEnd('/')
                return try {
                    val uri = android.net.Uri.parse(url)
                    val scheme = uri.scheme ?: "https"
                    val authority = uri.authority
                    if (!authority.isNullOrBlank()) "$scheme://$authority" else DEFAULT_BASE_URL
                } catch (_: Exception) {
                    DEFAULT_BASE_URL
                }
            }
            return DEFAULT_BASE_URL
        }

    val effectiveWebhookUrl: String
        get() {
            val explicit = webhookUrl.trim()
            if (explicit.isNotBlank()) return explicit
            val base = baseUrl.trim().trimEnd('/')
            if (base.isNotBlank()) return "$base$DEFAULT_SMS_PATH"
            return DEFAULT_PRODUCTION_WEBHOOK_URL
        }

    val effectiveHeartbeatUrl: String
        get() = "${effectiveBaseUrl}/api/v1/gateway/devices/heartbeat"

    val isConfigured: Boolean
        get() = effectiveWebhookUrl.isNotBlank() && deviceToken.isNotBlank()

    companion object {
        const val DEFAULT_BASE_URL = "https://www.zero-pay.tech"
        const val DEFAULT_SMS_PATH = "/api/v1/gateway/sms"
        const val DEFAULT_LOGIN_PATH = "/api/v1/gateway/auth/login"
        const val DEFAULT_PRODUCTION_WEBHOOK_URL = "$DEFAULT_BASE_URL$DEFAULT_SMS_PATH"
    }
}

data class WebhookPayload(
    val sender: String,
    val rawText: String,
    val messageBody: String,
    val receivedAt: String,
    val timestamp: String,
    val simSlot: String = "SLOT_1",
    val deviceId: String,
    val deviceMessageId: String? = null
)
