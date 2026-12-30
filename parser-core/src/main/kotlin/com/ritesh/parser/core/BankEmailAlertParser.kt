package com.ritesh.parser.core

/**
 * Parses official bank email alerts (HTML or plain text) into high-trust
 * [TransactionSource.EMAIL_STATEMENT] transactions for UTR enrichment and gap filling.
 */
object BankEmailAlertParser {

    private val htmlTagRegex = Regex("""<[^>]+>""")
    private val whitespaceRegex = Regex("""\s+""")

    private val senderDomainToBank = mapOf(
        "hdfcbank" to "HDFC Bank",
        "icicibank" to "ICICI Bank",
        "sbi.co.in" to "State Bank of India",
        "onlinesbi" to "State Bank of India",
        "axisbank" to "Axis Bank",
        "kotak" to "Kotak Bank",
        "canarabank" to "Canara Bank",
        "bankofbaroda" to "Bank of Baroda",
        "bankofindia" to "Bank of India",
        "bankofmaharashtra" to "Bank of Maharashtra",
        "pnbindia" to "Punjab National Bank",
        "unionbankofindia" to "Union Bank of India",
        "idfcfirstbank" to "IDFC First Bank",
        "indusind" to "IndusInd Bank",
        "yesbank" to "Yes Bank",
        "federalbank" to "Federal Bank",
        "rblbank" to "RBL Bank",
        "aubank" to "AU Small Finance Bank",
        "hsbc" to "HSBC Bank",
        "sbmbank" to "SBM Bank India",
        "sc.com" to "Standard Chartered Bank",
        "dbs.com" to "DBS Bank",
        "ippbonline" to "India Post Payments Bank",
        "airtelbank" to "Airtel Payments Bank",
        "sliceit" to "Slice",
        "revolut" to "Revolut India"
    )

    fun parseEmail(
        fromAddress: String,
        subject: String,
        rawBody: String,
        timestamp: Long
    ): ParsedTransaction? {
        val bankName = resolveBankFromEmail(fromAddress, subject) ?: return null
        val plainBody = stripHtml(rawBody)
        val combined = "${subject.trim()} | $plainBody".take(5000)
        val lower = combined.lowercase()

        if (SmsFilter.isNonDebitMandateNotification(combined)) return null
        if (lower.contains("one time password") || Regex("""\botp\b""").containsMatchIn(lower)) return null

        val slots = SlotExtractorFallback.extract(combined)
        val amount = slots.amount ?: return null
        val rawType = slots.direction ?: return null
        val isCreditCard = lower.contains("credit card") || lower.contains("creditcard")
        val finalType = if (isCreditCard && rawType == TransactionType.EXPENSE) TransactionType.CREDIT else rawType

        return ParsedTransaction(
            amount = amount,
            type = finalType,
            merchant = slots.merchant ?: slots.vpa ?: bankName,
            reference = slots.utrReference,
            accountLast4 = slots.accountLast4,
            balance = slots.balance,
            smsBody = combined,
            sender = "EMAIL:$fromAddress",
            timestamp = timestamp,
            bankName = bankName,
            isFromCard = isCreditCard || lower.contains("debit card"),
            currency = "INR",
            sourceType = TransactionSource.EMAIL_STATEMENT,
            confidence = slots.confidence.coerceAtLeast(0.85f),
            vpa = slots.vpa,
            isPspGateway = false
        )
    }

    private fun resolveBankFromEmail(fromAddress: String, subject: String): String? {
        val haystack = "${fromAddress.lowercase()} ${subject.lowercase()}"
        return senderDomainToBank.entries.firstOrNull { (token, _) -> haystack.contains(token) }?.value
    }

    fun stripHtml(input: String): String =
        input
            .replace(Regex("""<style[\s\S]*?</style>""", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("""<script[\s\S]*?</script>""", RegexOption.IGNORE_CASE), " ")
            .replace(htmlTagRegex, " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&#8377;", "₹")
            .replace(whitespaceRegex, " ")
            .trim()
}
