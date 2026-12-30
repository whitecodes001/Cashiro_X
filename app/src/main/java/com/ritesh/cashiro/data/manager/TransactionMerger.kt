package com.ritesh.cashiro.data.manager

import com.ritesh.cashiro.data.database.entity.TransactionEntity
import com.ritesh.parser.core.TransactionSource

/**
 * Performs confidence-weighted field-level merging when two records refer to the same
 * transaction (matched by 12-digit UTR + amount within the 24h deduplication window).
 *
 * Hierarchy (highest to lowest trust):
 *   EMAIL_STATEMENT (4) > NATIVE_BANK (3) > UPI_PUSH (2) > PSP_GATEWAY (1)
 */
object TransactionMerger {

    private fun trustRank(sourceType: String): Int =
        runCatching { TransactionSource.valueOf(sourceType).trustRank }.getOrDefault(1)

    private fun isWeakMerchant(name: String?): Boolean {
        if (name.isNullOrBlank()) return true
        val lower = name.trim().lowercase()
        return lower == "unknown" || lower == "unknown merchant" || lower == "us" || lower == "upi"
    }

    /**
     * Merges [incoming] into [existing], returning an updated entity preserving [existing.id]
     * and [existing.transactionHash] so the database row is updated in place without churn.
     *
     * Rules:
     * - Direction (`transactionType`), `bankName`, `accountNumber`, `balanceAfter`, and `amount`
     *   follow the higher-trust source (or the one that actually carries a non-null balance).
     * - Counterparty `counterpartyVpa` and descriptive `merchantName` are enriched from whichever
     *   source provides them (even if the higher-trust bank SMS omits the VPA).
     */
    fun merge(existing: TransactionEntity, incoming: TransactionEntity): TransactionEntity {
        val existingRank = trustRank(existing.sourceType)
        val incomingRank = trustRank(incoming.sourceType)

        val incomingWins = when {
            incomingRank != existingRank -> incomingRank > existingRank
            incoming.sourceConfidence != existing.sourceConfidence ->
                incoming.sourceConfidence > existing.sourceConfidence
            existing.balanceAfter == null && incoming.balanceAfter != null -> true
            else -> false
        }

        val primary = if (incomingWins) incoming else existing
        val secondary = if (incomingWins) existing else incoming

        // Keep UPI push VPA/merchant enrichment even when a higher-trust bank SMS wins
        val mergedVpa = primary.counterpartyVpa?.takeIf { it.isNotBlank() }
            ?: secondary.counterpartyVpa?.takeIf { it.isNotBlank() }

        val mergedMerchant = when {
            !isWeakMerchant(primary.merchantName) -> primary.merchantName
            !isWeakMerchant(secondary.merchantName) -> secondary.merchantName
            mergedVpa != null -> mergedVpa
            else -> primary.merchantName
        }

        // Prefer authoritative bank name (never let PSP overwrite a higher-trust bank)
        val mergedBankName = primary.bankName?.takeIf { it.isNotBlank() }
            ?: secondary.bankName?.takeIf { it.isNotBlank() }

        val mergedAccount = primary.accountNumber?.takeIf { it.isNotBlank() }
            ?: secondary.accountNumber?.takeIf { it.isNotBlank() }

        val mergedBalance = primary.balanceAfter ?: secondary.balanceAfter

        return existing.copy(
            amount = primary.amount,
            merchantName = mergedMerchant,
            transactionType = primary.transactionType,
            bankName = mergedBankName,
            accountNumber = mergedAccount,
            balanceAfter = mergedBalance,
            fromAccount = primary.fromAccount ?: secondary.fromAccount,
            toAccount = primary.toAccount ?: secondary.toAccount,
            reference = primary.reference ?: secondary.reference,
            smsBody = if (incomingWins && !incoming.smsBody.isNullOrBlank()) incoming.smsBody else existing.smsBody,
            smsSender = if (incomingWins && !incoming.smsSender.isNullOrBlank()) incoming.smsSender else existing.smsSender,
            sourceType = primary.sourceType,
            sourceConfidence = maxOf(existing.sourceConfidence, incoming.sourceConfidence),
            counterpartyVpa = mergedVpa,
            category = if (primary.category != "Miscellaneous") primary.category else secondary.category
        )
    }

    /**
     * Returns true if merging produced any material change worth writing back to Room.
     */
    fun hasMaterialChanges(original: TransactionEntity, merged: TransactionEntity): Boolean {
        val balanceChanged = when {
            original.balanceAfter == null && merged.balanceAfter == null -> false
            original.balanceAfter == null || merged.balanceAfter == null -> true
            else -> original.balanceAfter.compareTo(merged.balanceAfter) != 0
        }
        return original.merchantName != merged.merchantName ||
            original.transactionType != merged.transactionType ||
            original.bankName != merged.bankName ||
            original.accountNumber != merged.accountNumber ||
            balanceChanged ||
            original.sourceType != merged.sourceType ||
            original.counterpartyVpa != merged.counterpartyVpa ||
            original.fromAccount != merged.fromAccount ||
            original.toAccount != merged.toAccount
    }
}
