package com.ritesh.cashiro.data.manager

import com.ritesh.cashiro.data.database.entity.TransactionEntity
import com.ritesh.parser.core.TransactionSource
import java.time.Duration

sealed class DedupResult {
    data object NotDuplicate : DedupResult()
    data object PreviouslyDeleted : DedupResult()
    data object HashDuplicate : DedupResult()
    data object UpiDuplicate : DedupResult()
    data class Replaced(val replacementId: Long) : DedupResult()
    data class Merged(val transactionId: Long) : DedupResult()
}

object TransactionDeduplication {

    private val upiReferencePattern = Regex("""\d{12}""")
    val UPI_DUPLICATE_WINDOW: Duration = Duration.ofHours(24)

    fun checkHash(existing: TransactionEntity): DedupResult {
        return if (existing.isDeleted) {
            DedupResult.PreviouslyDeleted
        } else {
            DedupResult.HashDuplicate
        }
    }

    fun hasUpiReference(transaction: TransactionEntity): Boolean =
        transaction.reference?.let { upiReferencePattern.matches(it) } == true

    /**
     * Matches two records as the same UPI transaction based on 12-digit UTR/RRN,
     * equal amount, and 24-hour window. Direction (`transactionType`) is intentionally
     * NOT required to match so that a higher-trust source can correct an inverted PSP alert.
     */
    fun isSameUpiTransaction(
        existing: TransactionEntity,
        incoming: TransactionEntity,
        window: Duration = UPI_DUPLICATE_WINDOW
    ): Boolean {
        if (!hasUpiReference(existing) || !hasUpiReference(incoming)) return false
        if (existing.reference != incoming.reference) return false
        if (existing.amount.compareTo(incoming.amount) != 0) return false

        val gap = Duration.between(existing.dateTime, incoming.dateTime).abs()
        return gap <= window
    }

    private fun trustRank(sourceType: String): Int =
        runCatching { TransactionSource.valueOf(sourceType).trustRank }.getOrDefault(1)

    fun shouldReplaceWithIncoming(
        existing: TransactionEntity,
        incoming: TransactionEntity
    ): Boolean {
        if (!isSameUpiTransaction(existing, incoming)) return false

        val existingRank = trustRank(existing.sourceType)
        val incomingRank = trustRank(incoming.sourceType)
        if (incomingRank != existingRank) return incomingRank > existingRank

        if (incoming.sourceConfidence != existing.sourceConfidence) {
            return incoming.sourceConfidence > existing.sourceConfidence
        }

        return existing.balanceAfter == null && incoming.balanceAfter != null
    }
}
