package com.ritesh.parser.core

import java.math.BigDecimal

/**
 * Lightweight contextual slot-extractor fallback for non-standard bank/wallet templates
 * where rigid regexes fail to extract direction, reference, suffix, balance, or merchant.
 */
object SlotExtractorFallback {

    data class ExtractedSlots(
        val amount: BigDecimal? = null,
        val direction: TransactionType? = null,
        val accountLast4: String? = null,
        val utrReference: String? = null,
        val balance: BigDecimal? = null,
        val vpa: String? = null,
        val merchant: String? = null,
        val confidence: Float = 0.0f
    )

    private val amountRegex = Regex(
        """(?:INR|Rs\.?|₹)\s*([0-9][0-9,]*(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )
    private val utr12Regex = Regex(
        """(?:UTR|RRN|UPI(?:\s*(?:Ref|Txn|Transaction)(?:\s*(?:No|ID))?)?|Ref(?:\s*No\.?)?)[:\s#-]*([0-9]{12})\b""",
        RegexOption.IGNORE_CASE
    )
    private val fallback12DigitRegex = Regex("""\b([0-9]{12})\b""")
    private val maskedSuffixRegex = Regex(
        """(?:a/c|acct|account|card)(?:\s+no\.?|\s+ending(?:\s+with|\s+in)?)?\s*[:\-]?\s*(?:[xX*]{1,12})([0-9]{3,4})\b""",
        RegexOption.IGNORE_CASE
    )
    private val bareMaskedSuffixRegex = Regex(
        """\b[xX*]{2,12}([0-9]{3,4})\b"""
    )
    private val balanceRegex = Regex(
        """(?:avl\.?\s*bal|available\s+bal(?:ance)?|bal(?:ance)?)[:\s]*(?:is\s*)?(?:INR|Rs\.?|₹)?\s*([0-9][0-9,]*(?:\.\d{1,2})?)""",
        RegexOption.IGNORE_CASE
    )
    private val merchantSlotRegex = Regex(
        """\b(?:paid\s+to|sent\s+to|transferred\s+to|received\s+from|credited\s+by|at|towards|from|to)\s+([A-Za-z][A-Za-z0-9 &._'-]{1,40}?)(?=\s+(?:on|at|via|for|ref|upi|utr|rrn|avl|bal|not\s+you)|[.,\n]|$)""",
        RegexOption.IGNORE_CASE
    )

    /**
     * Strict direction classifier where explicit credit/debit tokens always override
     * neutral rail words like "transfer", "UPI", "IMPS", "NEFT", or "RTGS".
     */
    fun classifyDirectionStrict(message: String): TransactionType? {
        val lower = message.lowercase()

        // Explicit outgoing beneficiary transfer phrased as "credited to beneficiary / BARB A/c ..."
        if (isOutgoingBeneficiaryPhrasing(lower)) {
            return TransactionType.EXPENSE
        }

        val hasCreditCard = lower.contains("credit card") || lower.contains("creditcard") ||
            Regex("""\bcc\s+(?:ending|xx|x*\*?\d|no\.?)""").containsMatchIn(lower)

        val explicitDebitWords = listOf(
            "debited", "withdrawn", "spent", "paid", "deducted", "charged", "purchase", "sent"
        )
        val explicitCreditWords = listOf(
            "credited", "received", "deposited", "refunded", "refund", "cashback", "reversed", "reversal"
        )

        val hasDebit = explicitDebitWords.any { Regex("""\b$it\b""").containsMatchIn(lower) } ||
            Regex("""\bdr\.?\b""").containsMatchIn(lower)
        val hasCredit = explicitCreditWords.any { Regex("""\b$it\b""").containsMatchIn(lower) } ||
            Regex("""\bcr\.?\b""").containsMatchIn(lower)

        // When both appear (e.g., "debited from A/c X and credited to Y"), debited takes precedence
        // unless it's explicitly a payment credited TO a credit card ("Payment ... credited to Credit Card").
        if (hasCreditCard) {
            if (hasCredit && (lower.contains("payment") || lower.contains("refund") || lower.contains("reversal"))) {
                return TransactionType.INCOME
            }
            if (hasDebit || lower.contains("used for") || lower.contains("used at")) {
                return TransactionType.CREDIT
            }
        }

        if (hasDebit && hasCredit) {
            val debitPos = Regex("""\b(?:debited|dr\.?|withdrawn|spent|paid|sent)\b""").find(lower)?.range?.first ?: Int.MAX_VALUE
            val creditPos = Regex("""\b(?:credited|cr\.?|received|deposited|refund(?:ed)?)\b""").find(lower)?.range?.first ?: Int.MAX_VALUE
            return if (debitPos <= creditPos) TransactionType.EXPENSE else TransactionType.INCOME
        }

        if (hasCredit) return TransactionType.INCOME
        if (hasDebit) return TransactionType.EXPENSE
        return null
    }

    fun isOutgoingBeneficiaryPhrasing(lower: String): Boolean {
        if (lower.contains("credited to beneficiary") ||
            lower.contains("credited to benef ") ||
            lower.contains("credited to payee") ||
            lower.contains("credited to recipient")
        ) {
            return true
        }
        val isOwnCredit = lower.contains("credited to your") ||
            lower.contains("credited to a/c") && !Regex("""your\s+(?:neft|imps|rtgs)\s+(?:txn|transaction)""").containsMatchIn(lower)
        if (isOwnCredit) return false

        return Regex("""your\s+(?:neft|imps|rtgs)\s+(?:txn|transaction)\b""").containsMatchIn(lower) &&
            Regex("""\bcredited\s+to\b""").containsMatchIn(lower)
    }

    fun extract(message: String): ExtractedSlots {
        val amount = amountRegex.find(message)?.groupValues?.get(1)?.replace(",", "")?.toBigDecimalOrNull()
        val direction = classifyDirectionStrict(message)
        val utr = utr12Regex.find(message)?.groupValues?.get(1)
            ?: fallback12DigitRegex.find(message)?.groupValues?.get(1)
        val suffix = maskedSuffixRegex.find(message)?.groupValues?.get(1)
            ?: bareMaskedSuffixRegex.find(message)?.groupValues?.get(1)
        val balance = balanceRegex.find(message)?.groupValues?.get(1)?.replace(",", "")?.toBigDecimalOrNull()
        val vpa = PspGatewayDetector.extractVpa(message)
        val merchant = extractCleanMerchant(message)

        var score = 0f
        if (amount != null) score += 0.30f
        if (direction != null) score += 0.25f
        if (suffix != null) score += 0.20f
        if (utr != null) score += 0.15f
        if (merchant != null || vpa != null) score += 0.10f

        return ExtractedSlots(
            amount = amount,
            direction = direction,
            accountLast4 = suffix,
            utrReference = utr,
            balance = balance,
            vpa = vpa,
            merchant = merchant,
            confidence = score.coerceIn(0f, 1f)
        )
    }

    private fun extractCleanMerchant(message: String): String? {
        val noise = setOf(
            "us", "me", "you", "your account", "your a/c", "account", "a/c",
            "upi", "neft", "imps", "rtgs", "support", "customer care", "helpline"
        )
        for (match in merchantSlotRegex.findAll(message)) {
            val raw = match.groupValues[1].trim()
            val lower = raw.lowercase()
            if (raw.length >= 2 && lower !in noise && !raw.contains("@") && raw.any { it.isLetter() }) {
                return raw
            }
        }
        return null
    }
}
