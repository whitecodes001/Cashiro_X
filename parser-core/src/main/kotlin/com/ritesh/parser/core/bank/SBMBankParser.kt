package com.ritesh.parser.core.bank

import com.ritesh.parser.core.TransactionType
import java.math.BigDecimal

/**
 * Parser for SBM Bank India accounts and co-branded credit cards (Novio, Niyo, Zet, Kredit.Pe, etc.).
 *
 * Confirmed format (CP-SBMIND-S):
 * - "Dear Customer, your SBM novio  Credit card ending with 5665 has been used for a UPI transaction of INR 30.0 at RAJESHAHEE PAN SHOP on 2026-12-19 16:17:57. Ref 468..."
 */
class SBMBankParser : BaseIndianBankParser() {

    override fun getBankName() = "SBM Bank India"

    override fun canHandle(sender: String): Boolean {
        val normalized = sender.uppercase()
        if (normalized.endsWith("-P")) return false
        return normalized.matches(Regex("^[A-Z]{2}-SBMIND-[ST]$")) ||
            normalized.matches(Regex("^[A-Z]{2}-SBMBNK-[ST]$")) ||
            normalized.matches(Regex("^[A-Z]{2}-SBMIN-[ST]$")) ||
            normalized.matches(Regex("^[A-Z]{2}-SBMBK-[ST]$")) ||
            normalized.matches(Regex("^[A-Z]{2}-NOVIO-[ST]$")) ||
            normalized == "SBMIND" ||
            normalized == "SBMBNK"
    }

    override fun extractAmount(message: String): BigDecimal? {
        val amountPattern = Regex(
            """(?:of\s+)?(?:INR|Rs\.?|₹)\s*([0-9,]+(?:\.\d{1,2})?)""",
            RegexOption.IGNORE_CASE
        )
        amountPattern.find(message)?.groupValues?.get(1)?.let { str ->
            return str.replace(",", "").toBigDecimalOrNull()
        }
        return super.extractAmount(message)
    }

    override fun extractAccountLast4(message: String): String? {
        val cardEnding = Regex(
            """card\s+ending(?:\s+with|\s+in)?\s+[Xx\*]*(\d{3,4})\b""",
            RegexOption.IGNORE_CASE
        )
        cardEnding.find(message)?.groupValues?.get(1)?.let {
            return extractLast4Digits(it)
        }
        return super.extractAccountLast4(message)
    }

    override fun extractMerchant(message: String, sender: String): String? {
        val lower = message.lowercase()
        if (lower.contains("payment credit received") ||
            lower.contains("payment received") ||
            lower.contains("payment credited")
        ) {
            return "Credit Card Bill Payment"
        }

        val atOnPattern = Regex(
            """\bat\s+([^.\n]+?)\s+on\s+\d{2,4}[-/]""",
            RegexOption.IGNORE_CASE
        )
        atOnPattern.find(message)?.groupValues?.get(1)?.trim()?.let { raw ->
            val cleaned = cleanMerchantName(raw)
            if (isValidMerchantName(cleaned)) return cleaned
        }
        return super.extractMerchant(message, sender)
    }

    override fun extractTransactionType(message: String): TransactionType? {
        val lower = message.lowercase()
        val isCreditCard = lower.contains("credit card") || lower.contains("creditcard")
        return when {
            isCreditCard && (lower.contains("payment") && (lower.contains("credited") || lower.contains("received"))) -> TransactionType.INCOME
            isCreditCard && (lower.contains("refund") || lower.contains("reversal")) -> TransactionType.INCOME
            isCreditCard && (lower.contains("used for") || lower.contains("spent") || lower.contains("debited") || lower.contains("charged") || lower.contains("paid")) -> TransactionType.CREDIT
            else -> super.extractTransactionType(message)
        }
    }

    override fun isTransactionMessage(message: String): Boolean {
        val lower = message.lowercase()
        if (lower.contains("has been used for") || lower.contains("used for a upi transaction")) {
            return !lower.contains("otp") &&
                !lower.contains("declined") &&
                !lower.contains("failed") &&
                !com.ritesh.parser.core.SmsFilter.isNonDebitMandateNotification(message)
        }
        return super.isTransactionMessage(message)
    }
}
