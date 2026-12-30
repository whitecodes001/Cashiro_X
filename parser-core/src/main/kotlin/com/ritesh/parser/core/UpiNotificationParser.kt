package com.ritesh.parser.core

import java.math.BigDecimal

/**
 * Parses real-time push notifications from Indian UPI apps (GPay, PhonePe, Paytm, BHIM,
 * Amazon Pay, CRED, Navi, Jupiter, Revolut) and native Indian banking apps.
 *
 * UPI app pushes carry counterparty VPA and often the true linked destination bank name.
 */
object UpiNotificationParser {

    private val bankNameHints = listOf(
        "state bank of india" to "State Bank of India",
        "sbi" to "State Bank of India",
        "hdfc bank" to "HDFC Bank",
        "hdfc" to "HDFC Bank",
        "icici bank" to "ICICI Bank",
        "icici" to "ICICI Bank",
        "axis bank" to "Axis Bank",
        "axis" to "Axis Bank",
        "kotak811" to "Kotak Bank",
        "kotak" to "Kotak Bank",
        "canara bank" to "Canara Bank",
        "canara" to "Canara Bank",
        "bank of baroda" to "Bank of Baroda",
        "bob" to "Bank of Baroda",
        "bank of india" to "Bank of India",
        "bank of maharashtra" to "Bank of Maharashtra",
        "punjab national bank" to "Punjab National Bank",
        "pnb" to "Punjab National Bank",
        "union bank" to "Union Bank of India",
        "indian bank" to "Indian Bank",
        "india post" to "India Post Payments Bank",
        "ippb" to "India Post Payments Bank",
        "idfc first" to "IDFC First Bank",
        "idfc" to "IDFC First Bank",
        "indusind" to "IndusInd Bank",
        "yes bank" to "Yes Bank",
        "federal bank" to "Federal Bank",
        "rbl bank" to "RBL Bank",
        "au small finance" to "AU Small Finance Bank",
        "hsbc" to "HSBC Bank",
        "sbm bank" to "SBM Bank India",
        "sbm" to "SBM Bank India",
        "airtel payments bank" to "Airtel Payments Bank",
        "jio payments bank" to "Jio Payments Bank",
        "slice" to "Slice",
        "revolut" to "Revolut India"
    )

    private val ignoreKeywords = listOf(
        "otp", "one time password", "verification code", "requesting", "has requested",
        "collect request", "offer", "win up to", "scratch card", "flat rs", "reminder"
    )

    fun parse(
        title: String,
        body: String,
        packageName: String,
        defaultBankName: String,
        sourceType: TransactionSource,
        timestamp: Long
    ): ParsedTransaction? {
        val combined = listOf(title.trim(), body.trim()).filter { it.isNotEmpty() }.joinToString(" | ")
        if (combined.isBlank() || combined.length > 5000) return null

        val lower = combined.lowercase()
        if (ignoreKeywords.any { lower.contains(it) }) return null
        if (SmsFilter.isNonDebitMandateNotification(combined)) return null

        val slots = SlotExtractorFallback.extract(combined)
        val amount = slots.amount ?: return null
        if (amount <= BigDecimal.ZERO) return null
        val type = slots.direction ?: return null

        val resolvedBank = detectLinkedBank(lower) ?: defaultBankName
        val isCreditCard = lower.contains("credit card") || lower.contains("creditcard")
        val finalType = if (isCreditCard && type == TransactionType.EXPENSE) TransactionType.CREDIT else type
        val merchant = extractCounterparty(title, body) ?: slots.merchant ?: slots.vpa ?: resolvedBank

        return ParsedTransaction(
            amount = amount,
            type = finalType,
            merchant = merchant,
            reference = slots.utrReference,
            accountLast4 = slots.accountLast4,
            balance = slots.balance,
            smsBody = combined,
            sender = "NOTIF:$packageName",
            timestamp = timestamp,
            bankName = resolvedBank,
            isFromCard = isCreditCard || lower.contains("debit card"),
            currency = "INR",
            sourceType = sourceType,
            confidence = slots.confidence.coerceAtLeast(0.65f),
            vpa = slots.vpa,
            isPspGateway = false
        )
    }

    private fun detectLinkedBank(lower: String): String? {
        for ((token, canonical) in bankNameHints) {
            if (Regex("""\b${Regex.escape(token)}\b""").containsMatchIn(lower)) {
                return canonical
            }
        }
        return null
    }

    private fun extractCounterparty(title: String, body: String): String? {
        val combined = "$title $body"
        val patterns = listOf(
            Regex("""(?:Paid to|Sent to)\s+([^.,\n|]+?)(?:\s+(?:from|via|using|on|UPI|Ref|₹|Rs)|[.,\n|]|$)""", RegexOption.IGNORE_CASE),
            Regex("""(?:Received from|Money from|Credited by)\s+([^.,\n|]+?)(?:\s+(?:in|into|via|to|on|UPI|Ref|₹|Rs)|[.,\n|]|$)""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            p.find(combined)?.groupValues?.get(1)?.trim()?.let { raw ->
                if (raw.length >= 2 && raw.any { it.isLetter() } && !raw.contains("@")) {
                    return raw
                }
            }
        }
        return null
    }
}
