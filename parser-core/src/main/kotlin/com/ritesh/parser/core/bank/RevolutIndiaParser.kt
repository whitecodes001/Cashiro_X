package com.ritesh.parser.core.bank

import com.ritesh.parser.core.TransactionType
import java.math.BigDecimal

/**
 * Parser for Revolut India PPI wallet SMS notifications.
 *
 * Confirmed formats from Revolut India (VA-REVIN-S, JX-REVIN-S, JM-REVIN-S):
 * - "₹100 credited to your account via UPI on 26 December 2026 4:08 PM IST from ANSH ARUN GIRI. Balance: ₹179 - Revolut India"
 * - "₹35 debited on 26 December 2026 3:40 PM IST. Available balance: ₹79. Not you? Contact support in-app or at support-india@revolut.com - Revolut India"
 */
class RevolutIndiaParser : BaseIndianBankParser() {

    override fun getBankName() = "Revolut India"

    override fun canHandle(sender: String): Boolean {
        val normalized = sender.uppercase().trim()
        if (normalized.endsWith("-P")) return false
        return normalized.matches(Regex("^[A-Z]{2}-REVIN-[ST]$")) ||
            normalized.matches(Regex("^[A-Z]{2}-REVOLT-[ST]$")) ||
            normalized == "REVIN" ||
            normalized == "REVOLT" ||
            normalized == "REVOLUT"
    }

    override fun extractMerchant(message: String, sender: String): String? {
        val fromPattern = Regex(
            """\bfrom\s+([^.\n]+?)(?:\.\s*(?:Balance|Available|Not\s+you)|-\s*Revolut|$)""",
            RegexOption.IGNORE_CASE
        )
        fromPattern.find(message)?.groupValues?.get(1)?.trim()?.let { raw ->
            val cleaned = cleanMerchantName(raw)
            if (isValidMerchantName(cleaned)) return cleaned
        }

        val toAtPattern = Regex(
            """\b(?:at|to)\s+([^.\n]+?)(?:\s+on\s+|\.\s*(?:Balance|Available)|-\s*Revolut|$)""",
            RegexOption.IGNORE_CASE
        )
        toAtPattern.find(message)?.groupValues?.get(1)?.trim()?.let { raw ->
            val cleaned = cleanMerchantName(raw)
            if (isValidMerchantName(cleaned)) return cleaned
        }

        return super.extractMerchant(message, sender) ?: "Revolut India"
    }

    override fun extractBalance(message: String): BigDecimal? {
        val balPattern = Regex(
            """(?:Available\s+)?[Bb]alance[:\s]+(?:₹|Rs\.?|INR)\s*([0-9,]+(?:\.\d{1,2})?)""",
            RegexOption.IGNORE_CASE
        )
        balPattern.find(message)?.groupValues?.get(1)?.let { str ->
            return str.replace(",", "").toBigDecimalOrNull()
        }
        return super.extractBalance(message)
    }

    override fun extractAccountLast4(message: String): String? {
        // Revolut India wallet SMS omit masked account numbers; return a stable wallet key
        // when explicit card digits aren't present so transactions don't fragment or get orphaned.
        return super.extractAccountLast4(message) ?: "wallet"
    }

    override fun extractTransactionType(message: String): TransactionType? {
        val lower = message.lowercase()
        return when {
            lower.contains("debited") || lower.contains("spent") || lower.contains("paid") -> TransactionType.EXPENSE
            lower.contains("credited") || lower.contains("received") || lower.contains("refund") -> TransactionType.INCOME
            else -> super.extractTransactionType(message)
        }
    }
}
