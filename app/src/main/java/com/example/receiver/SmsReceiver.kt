package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Telephony
import android.telephony.SmsMessage
import android.util.Log
import android.widget.Toast
import com.example.ZeroPayApp
import com.example.data.network.DispatchResult
import com.example.data.repository.SmsRepository
import com.example.util.FilterEvaluation
import com.example.util.SmsFilterAndParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            return
        }

        val messages: Array<SmsMessage>? = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) {
            Log.w(TAG, "SMS_RECEIVED intent received with empty messages")
            return
        }

        val firstMessage = messages[0]
        val sender = firstMessage.displayOriginatingAddress
            ?: firstMessage.originatingAddress
            ?: ""

        val fullBodyBuilder = StringBuilder()
        for (part in messages) {
            val body = part.displayMessageBody ?: part.messageBody
            if (!body.isNullOrEmpty()) {
                fullBodyBuilder.append(body)
            }
        }
        val fullBody = fullBodyBuilder.toString()
        val simSlot = detectSimSlot(intent)

        Log.d(TAG, "SMS received from: '$sender' (simSlot: $simSlot, length: ${fullBody.length})")

        val repository = SmsRepository.getInstance(context)

        // Optional local enrichment only — NEVER drop SMS based on strict client-side TrxID/regex matching.
        // Server-side ParserRegistry & amount-tweaking MatchingEngine are authoritative.
        val customRules = repository.getCustomFilterRules()
        val evaluation = SmsFilterAndParser.evaluateSms(sender, fullBody, customRules)
        val optionalCleanData = (evaluation as? FilterEvaluation.Allowed)?.data

        // Quick exit only if strict whitelist is enabled AND sender is not whitelisted
        if (!repository.isSenderAllowed(sender)) {
            Log.d(TAG, "Sender '$sender' is not in active whitelist. Dropping/logging locally.")
        }

        Handler(Looper.getMainLooper()).post {
            Toast.makeText(
                context.applicationContext,
                "SMS intercepted: $sender",
                Toast.LENGTH_SHORT
            ).show()
        }

        val pendingResult = goAsync()
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "ZeroPay:SmsDispatchWakeLock"
        )
        wakeLock?.acquire(60_000L)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val result = repository.processIncomingSms(
                    sender = sender,
                    messageBody = fullBody,
                    simSlot = simSlot,
                    cleanData = optionalCleanData
                )

                val displayLabel = if (optionalCleanData != null) {
                    "${optionalCleanData.gateway} (${optionalCleanData.trxId})"
                } else {
                    sender.ifBlank { "SMS" }
                }

                withContext(Dispatchers.Main) {
                    when (result) {
                        is DispatchResult.Success -> {
                            Log.d(TAG, "SMS forwarded successfully (HTTP ${result.code})")
                            ZeroPayApp.showForwardSuccessNotification(
                                context = context,
                                sender = displayLabel,
                                code = result.code
                            )
                        }
                        is DispatchResult.Failure -> {
                            Log.w(TAG, "SMS dispatch result: ${result.errorMessage}")
                            if (
                                result.errorMessage != "Forwarding paused" &&
                                result.errorMessage != "Contains ignored keyword" &&
                                result.errorMessage != "Sender not allowed"
                            ) {
                                if (result.errorMessage.contains("queued", ignoreCase = true) ||
                                    result.errorMessage.contains("retry", ignoreCase = true)
                                ) {
                                    ZeroPayApp.showForwardQueuedNotification(
                                        context = context,
                                        sender = displayLabel,
                                        note = result.errorMessage
                                    )
                                } else {
                                    ZeroPayApp.showForwardFailureNotification(
                                        context = context,
                                        sender = sender,
                                        error = result.errorMessage
                                    )
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error in SmsReceiver dispatch coroutine", e)
            } finally {
                try {
                    if (wakeLock?.isHeld == true) {
                        wakeLock.release()
                    }
                } catch (_: Exception) {}
                pendingResult.finish()
            }
        }
    }

    private fun detectSimSlot(intent: Intent): String {
        return try {
            val extras = intent.extras ?: return "SLOT_1"
            val slot = when {
                extras.containsKey("slot") -> extras.getInt("slot", 0)
                extras.containsKey("simSlot") -> extras.getInt("simSlot", 0)
                extras.containsKey("simId") -> extras.getInt("simId", 0)
                extras.containsKey("phone") -> extras.getInt("phone", 0)
                extras.containsKey("subscription") -> {
                    val subId = extras.getInt("subscription", 0)
                    if (subId > 1) 1 else 0
                }
                else -> 0
            }
            if (slot == 1) "SLOT_2" else "SLOT_1"
        } catch (_: Exception) {
            "SLOT_1"
        }
    }

    companion object {
        private const val TAG = "ZeroPaySmsReceiver"

        private val TRANSACTION_ID_REGEX = Regex(
            """(?i)\b(TrxID|TxnId|Transaction\s*ID|Trx\s*ID|Txn\s*ID|Trx|Txn)(\b|[:#\s\d]|$)"""
        )

        private val FINANCIAL_REGEX = Regex(
            """(?i)\b(Tk|BDT|Amount|Balance|Received|Sent|Fee)(\b|[:#.\s\d]|$)"""
        )

        fun checkIsTransactionSms(messageBody: String): Boolean {
            if (messageBody.isBlank()) return false
            return TRANSACTION_ID_REGEX.containsMatchIn(messageBody) &&
                FINANCIAL_REGEX.containsMatchIn(messageBody)
        }
    }
}
