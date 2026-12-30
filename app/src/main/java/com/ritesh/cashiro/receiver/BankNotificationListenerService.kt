package com.ritesh.cashiro.receiver

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.ritesh.cashiro.data.database.entity.BankNotificationEntity
import com.ritesh.cashiro.data.manager.SmsTransactionProcessor
import com.ritesh.cashiro.data.repository.BankNotificationRepository
import com.ritesh.parser.core.UpiNotificationParser
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import javax.inject.Inject

@AndroidEntryPoint
class BankNotificationListenerService : NotificationListenerService() {

    companion object {
        private const val TAG = "BankNotifListener"
    }

    @Inject lateinit var smsTransactionProcessor: SmsTransactionProcessor
    @Inject lateinit var bankNotificationRepository: BankNotificationRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val packageName = sbn.packageName

        if (!BankNotificationConfig.isAllowed(packageName)) return

        val notification = sbn.notification ?: return
        val title = BankNotificationConfig.extractTitle(notification)
        val body = BankNotificationConfig.extractBody(notification)
        val messageBody = BankNotificationConfig.extractMessage(notification) ?: return
        val senderAlias = BankNotificationConfig.senderAlias(packageName) ?: return
        val sourceType = BankNotificationConfig.sourceTypeFor(packageName)
        val notificationId = sbn.id

        Log.d(TAG, "Notification from $packageName ($senderAlias, $sourceType): ${messageBody.take(100)}...")

        val entity = BankNotificationEntity(
            packageName = packageName,
            notificationId = notificationId,
            senderAlias = senderAlias,
            messageBody = messageBody,
            status = "PENDING",
            receivedAt = LocalDateTime.now()
        )

        scope.launch {
            val dbId = bankNotificationRepository.insert(entity)
            if (dbId == -1L) {
                Log.d(TAG, "Duplicate notification, skipping: $notificationId from $packageName")
                return@launch
            }

            try {
                val timestamp = sbn.postTime.takeIf { it > 0L } ?: System.currentTimeMillis()
                val parsedUpiOrBank = UpiNotificationParser.parse(
                    title = title,
                    body = body,
                    packageName = packageName,
                    defaultBankName = senderAlias,
                    sourceType = sourceType,
                    timestamp = timestamp
                )

                val result = if (parsedUpiOrBank != null) {
                    smsTransactionProcessor.saveParsedTransaction(
                        parsedTransaction = parsedUpiOrBank,
                        smsBody = messageBody
                    )
                } else {
                    smsTransactionProcessor.processAndSaveTransaction(
                        sender = senderAlias,
                        body = messageBody,
                        timestamp = timestamp
                    )
                }

                if (result.success) {
                    Log.d(TAG, "Successfully processed notification: ${result.transactionId}")
                    bankNotificationRepository.markProcessed(dbId, result.transactionId)
                } else {
                    Log.w(TAG, "Skipped notification: ${result.reason}")
                    bankNotificationRepository.markSkipped(dbId, result.reason ?: "Unknown")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error processing bank notification", e)
                bankNotificationRepository.markFailed(dbId, e.message ?: "Unknown error")
            }
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        // No-op
    }
}
