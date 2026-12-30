package com.ritesh.parser.core

import java.math.BigDecimal
import java.security.MessageDigest

/**
 * Ingestion source hierarchy for confidence-weighted UTR deduplication and merging.
 * Higher [trustRank] wins when conflicting metadata exists for the same transaction.
 */
enum class TransactionSource(val trustRank: Int) {
    PSP_GATEWAY(1),
    UPI_PUSH(2),
    NATIVE_BANK(3),
    EMAIL_STATEMENT(4)
}

data class ParsedTransaction(
    val amount: BigDecimal,
    val type: TransactionType,
    val merchant: String?,
    val reference: String?,
    val accountLast4: String?,
    val balance: BigDecimal?,
    val creditLimit: BigDecimal? = null,
    val smsBody: String,
    val sender: String,
    val timestamp: Long,
    val bankName: String,
    val transactionHash: String? = null,
    val isFromCard: Boolean = false,
    val currency: String = "INR",
    val fromAccount: String? = null,
    val toAccount: String? = null,
    val sourceType: TransactionSource = TransactionSource.NATIVE_BANK,
    val confidence: Float = 1.0f,
    val vpa: String? = null,
    val isPspGateway: Boolean = false
) {
    fun generateTransactionId(): String {
        val normalizedAmount = amount.setScale(2, java.math.RoundingMode.HALF_UP)
        // Use SMS body hash for reliable deduplication across different timestamp sources
        // (BroadcastReceiver uses SC timestamp, ContentProvider uses device timestamp)
        val smsBodyHash = MessageDigest.getInstance("SHA-256")
            .digest(smsBody.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(16) // First 16 chars of SMS body hash
        val data = "$sender|$normalizedAmount|$smsBodyHash"
        return MessageDigest.getInstance("SHA-256")
            .digest(data.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}


