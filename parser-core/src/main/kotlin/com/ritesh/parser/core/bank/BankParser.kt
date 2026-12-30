package com.ritesh.parser.core.bank

import com.ritesh.parser.core.CompiledPatterns
import com.ritesh.parser.core.Constants
import com.ritesh.parser.core.PspGatewayDetector
import com.ritesh.parser.core.SlotExtractorFallback
import com.ritesh.parser.core.SmsFilter
import com.ritesh.parser.core.ParsedTransaction
import com.ritesh.parser.core.TransactionSource
import com.ritesh.parser.core.TransactionType
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * Base class for bank-specific message parsers.
 * Each bank should extend this class and implement its specific parsing logic.
 */
abstract class BankParser {

    /**
     * Returns the name of the bank this parser handles.
     */
    abstract fun getBankName(): String

    /**
     * Checks if this parser can handle messages from the given sender.
     */
    abstract fun canHandle(sender: String): Boolean

    /**
     * Returns the currency used by this bank.
     * Defaults to INR for Indian banks. International banks should override this.
     */
    open fun getCurrency(): String = "INR"

    companion object {
        private const val MAX_SMS_LENGTH = 5000

        /**
         * Generic data class representing a parsed balance-update notification.
         * Used by [isBalanceUpdateNotification] / [parseBalanceUpdate] and consumed by
         * workers that call [AccountBalanceRepository.insertBalanceUpdate].
         */
        data class BalanceUpdateInfo(
            val bankName: String,
            val accountLast4: String,
            val balance: BigDecimal,
            val asOfDate: LocalDateTime? = null,
            /** true when the balance figure represents CC outstanding (Total Amount Due) */
            val isCreditCard: Boolean = false
        )
    }

    /**
     * Parses an SMS message and extracts transaction information.
     * Returns null if the message cannot be parsed.
     */
    open fun parse(smsBody: String, sender: String, timestamp: Long): ParsedTransaction? {
        // Reject excessively long messages to prevent ReDoS
        if (smsBody.length > MAX_SMS_LENGTH) return null

        // Skip non-debit UPI AutoPay / mandate notifications
        if (SmsFilter.isNonDebitMandateNotification(smsBody)) {
            return null
        }

        // Skip non-transaction messages
        if (!isTransactionMessage(smsBody)) {
            return null
        }

        val slots by lazy { SlotExtractorFallback.extract(smsBody) }

        val amount = extractAmount(smsBody) ?: slots.amount ?: return null

        val lowerBody = smsBody.lowercase()
        val rawType = extractTransactionType(smsBody) ?: slots.direction ?: return null
        val type = if (rawType == TransactionType.INCOME && isOutgoingBeneficiaryTransfer(lowerBody)) {
            TransactionType.EXPENSE
        } else {
            rawType
        }

        val isCard = detectIsCard(smsBody)
        val isCreditCardContext = type == TransactionType.CREDIT ||
            (isCard && (lowerBody.contains("credit card") || lowerBody.contains("creditcard") ||
                Regex("""\bcc\s+(?:ending|xx|x*\*?\d|no\.?)""").containsMatchIn(lowerBody)))

        // Extract available limit for both credit card spends and CC bill payments
        val availableLimit = if (isCreditCardContext) {
            extractAvailableLimit(smsBody)
        } else {
            null
        }

        val rawAccountLast4 = extractAccountLast4(smsBody) ?: slots.accountLast4
        val normalizedAccountLast4 = rawAccountLast4?.let { extractLast4Digits(it) } ?: rawAccountLast4
        val safeAccountLast4 = sanitizeExtractedAccountLast4(smsBody, normalizedAccountLast4)

        val vpa = PspGatewayDetector.extractVpa(smsBody)
        val isPsp = PspGatewayDetector.isPspGatewayAlert(sender, smsBody)
        val merchant = extractMerchant(smsBody, sender) ?: slots.merchant ?: vpa
        val reference = extractReference(smsBody) ?: slots.utrReference
        val balance = extractBalance(smsBody) ?: slots.balance

        var confidence = 0.7f
        if (safeAccountLast4 != null) confidence += 0.1f
        if (reference != null) confidence += 0.1f
        if (balance != null) confidence += 0.1f
        if (isPsp) confidence = (confidence - 0.3f).coerceAtLeast(0.35f)

        val parsed = ParsedTransaction(
            amount = amount,
            type = type,
            merchant = merchant,
            reference = reference,
            accountLast4 = safeAccountLast4,
            balance = balance,
            creditLimit = availableLimit,
            smsBody = smsBody,
            sender = sender,
            timestamp = timestamp,
            bankName = getBankName(),
            isFromCard = isCard,
            currency = getCurrency(),
            sourceType = if (isPsp) TransactionSource.PSP_GATEWAY else TransactionSource.NATIVE_BANK,
            confidence = confidence.coerceIn(0f, 1f),
            vpa = vpa,
            isPspGateway = isPsp
        )

        return applyDigitalRupeeMapping(parsed)
    }

    /**
     * Classifies Digital Rupee (eINR / CBDC) SMS uniformly across all banks:
     * - wallet unload/load with a linked bank account -> TRANSFER between "eINR" and that bank account
     * - wallet-only credit/debit -> INCOME/EXPENSE on the "eINR" account key
     */
    protected open fun applyDigitalRupeeMapping(parsed: ParsedTransaction): ParsedTransaction {
        val lower = parsed.smsBody.lowercase()
        val isDigitalRupee = lower.contains("digital rupee") || lower.contains("einr:")
        if (!isDigitalRupee) return parsed

        val bankAcc = parsed.accountLast4?.takeIf { it.isNotBlank() && it != "eINR" }
        val isUnload = lower.contains("unloaded") || lower.contains("unload")
        val isLoad = !isUnload && (lower.contains("loaded") || lower.contains("load"))

        return when {
            isUnload && bankAcc != null -> parsed.copy(
                type = TransactionType.TRANSFER,
                merchant = "Digital Rupee Unload",
                accountLast4 = bankAcc,
                fromAccount = "eINR",
                toAccount = bankAcc
            )
            isLoad && bankAcc != null -> parsed.copy(
                type = TransactionType.TRANSFER,
                merchant = "Digital Rupee Load",
                accountLast4 = bankAcc,
                fromAccount = bankAcc,
                toAccount = "eINR"
            )
            isUnload -> parsed.copy(
                type = TransactionType.EXPENSE,
                merchant = "Digital Rupee Unload",
                accountLast4 = "eINR"
            )
            isLoad -> parsed.copy(
                type = TransactionType.INCOME,
                merchant = "Digital Rupee Load",
                accountLast4 = "eINR"
            )
            else -> parsed.copy(
                merchant = parsed.merchant?.takeUnless { it.isBlank() } ?: "Digital Rupee (eINR)",
                accountLast4 = "eINR"
            )
        }
    }

    /**
     * Returns true when the message is a balance-update/statement notification that should
     * NOT be processed as a regular transaction but stored as an explicit balance anchor.
     *
     * Subclasses should override this to add bank-specific detection.
     */
    open fun isBalanceUpdateNotification(message: String): Boolean = false

    /**
     * Parses a balance-update/statement notification and returns the extracted balance info.
     * Returns null if the message is not a recognisable balance update.
     *
     * Subclasses should override this alongside [isBalanceUpdateNotification].
     */
    open fun parseBalanceUpdate(message: String): BalanceUpdateInfo? = null

    /**
     * Checks if the message is a transaction message (not OTP, promotional, etc.)
     */
    protected open fun isTransactionMessage(message: String): Boolean {
        if (SmsFilter.isNonDebitMandateNotification(message)) {
            return false
        }

        val lowerMessage = message.lowercase()

        // Skip OTP messages
        if (lowerMessage.contains("otp") ||
            lowerMessage.contains("one time password") ||
            lowerMessage.contains("verification code")
        ) {
            return false
        }

        // Skip promotional messages
        if (lowerMessage.contains("offer") ||
            lowerMessage.contains("discount") ||
            lowerMessage.contains("cashback offer") ||
            lowerMessage.contains("win ")
        ) {
            return false
        }

        // Skip payment request messages (common across banks)
        if (lowerMessage.contains("has requested") ||
            lowerMessage.contains("payment request") ||
            lowerMessage.contains("collect request") ||
            lowerMessage.contains("requesting payment") ||
            lowerMessage.contains("requests rs") ||
            lowerMessage.contains("ignore if already paid")
        ) {
            return false
        }

        // Skip merchant payment acknowledgments
        if (lowerMessage.contains("have received payment")) {
            return false
        }

        // Skip payment reminder/due messages
        if (lowerMessage.contains("is due") ||
            lowerMessage.contains("min amount due") ||
            lowerMessage.contains("minimum amount due") ||
            lowerMessage.contains("in arrears") ||
            lowerMessage.contains("is overdue") ||
            lowerMessage.contains("ignore if paid") ||
            (lowerMessage.contains("pls pay") && lowerMessage.contains("min of"))
        ) {
            return false
        }

        // Must contain transaction keywords
        val transactionKeywords = listOf(
            "debited", "credited", "withdrawn", "deposited",
            "spent", "received", "transferred", "paid"
        )

        val hasKeyword = transactionKeywords.any { lowerMessage.contains(it) } ||
            (lowerMessage.contains("digital rupee") && (
                lowerMessage.contains("loaded") ||
                lowerMessage.contains("unloaded") ||
                lowerMessage.contains("paid") ||
                lowerMessage.contains("spent")
            ))

        // Final fallback to SmsFilter for broad pattern matching
        return hasKeyword || SmsFilter.isTransactionMessage(message)
    }

    /**
     * Extracts the transaction currency from the message.
     * Can be overridden by specific bank parsers for custom logic.
     */
    protected open fun extractCurrency(message: String): String? {
        // Default implementation - try to find currency pattern
        val currencyPattern = Regex("""([A-Z]{3})\s*[0-9,]+(?:\.\d{2})?""", RegexOption.IGNORE_CASE)
        currencyPattern.find(message)?.let { match ->
            return match.groupValues[1].uppercase()
        }
        return null
    }

    /**
     * Extracts the transaction amount from the message.
     */
    protected open fun extractAmount(message: String): BigDecimal? {
        for (pattern in CompiledPatterns.Amount.ALL_PATTERNS) {
            pattern.find(message)?.let { match ->
                val amountStr = match.groupValues[1].replace(",", "")
                return try {
                    BigDecimal(amountStr)
                } catch (e: NumberFormatException) {
                    null
                }
            }
        }

        return null
    }

    /**
     * Extracts the transaction type (INCOME/EXPENSE/INVESTMENT).
     */
    protected open fun extractTransactionType(message: String): TransactionType? {
        val lowerMessage = message.lowercase()

        // Check for investment transactions first (highest priority)
        if (isInvestmentTransaction(lowerMessage)) {
            return TransactionType.INVESTMENT
        }

        if (isOutgoingBeneficiaryTransfer(lowerMessage)) {
            return TransactionType.EXPENSE
        }

        return when {
            lowerMessage.contains("digital rupee") && lowerMessage.contains("unloaded") -> TransactionType.EXPENSE
            lowerMessage.contains("digital rupee") && lowerMessage.contains("loaded") -> TransactionType.INCOME
            else -> SlotExtractorFallback.classifyDirectionStrict(message)
        }
    }

    protected fun isOutgoingBeneficiaryTransfer(lowerMessage: String): Boolean {
        return SlotExtractorFallback.isOutgoingBeneficiaryPhrasing(lowerMessage)
    }

    /**
     * Checks if the message is for an investment transaction.
     * Can be overridden by specific bank parsers for custom logic.
     */
    protected open fun isInvestmentTransaction(lowerMessage: String): Boolean {
        val investmentKeywords = listOf(
            // Clearing corporations
            "iccl",                         // Indian Clearing Corporation Limited
            "indian clearing corporation",
            "nsccl",                        // NSE Clearing Corporation
            "nse clearing",
            "clearing corporation",

            // Auto-pay indicators (excluding mandate/UMRN to avoid subscription false positives)
            "nach",                         // National Automated Clearing House
            "ach",                          // Automated Clearing House
            "ecs",                          // Electronic Clearing Service

            // Investment platforms
            "groww",
            "zerodha",
            "upstox",
            "kite",
            "kuvera",
            "paytm money",
            "etmoney",
            "coin by zerodha",
            "smallcase",
            "angel one",
            "angel broking",
            "5paisa",
            "icici securities",
            "icici direct",
            "hdfc securities",
            "kotak securities",
            "motilal oswal",
            "sharekhan",
            "edelweiss",
            "axis direct",
            "sbi securities",

            // Investment types
            "mutual fund",
            "sip",                          // Systematic Investment Plan
            "elss",                         // Tax saving funds
            "ipo",                          // Initial Public Offering
            "folio",                        // Mutual fund folio
            "demat",
            "stockbroker",
            "digital gold",                 // Digital Gold investments
            "sovereign gold",               // Sovereign Gold Bonds

            // Stock exchanges
            "nse",                          // National Stock Exchange
            "bse",                          // Bombay Stock Exchange
            "cdsl",                         // Central Depository Services
            "nsdl"                          // National Securities Depository
        )

        return investmentKeywords.any { lowerMessage.contains(it) }
    }

    /**
     * Extracts merchant/payee information.
     */
    protected open fun extractMerchant(message: String, sender: String): String? {
        val beneficiaryPattern = Regex(
            """\bcredited\s+to\s+(?:beneficiary|payee|recipient)\s+([^,.\n]+?)(?:,\s*A/?c|\s+A/?c|\s+on\s+|$)""",
            RegexOption.IGNORE_CASE
        )
        beneficiaryPattern.find(message)?.let { match ->
            val merchant = cleanMerchantName(match.groupValues[1].trim())
            if (isValidMerchantName(merchant)) {
                return merchant
            }
        }

        for (pattern in CompiledPatterns.Merchant.ALL_PATTERNS) {
            pattern.find(message)?.let { match ->
                val merchant = cleanMerchantName(match.groupValues[1].trim())
                if (isValidMerchantName(merchant)) {
                    return merchant
                }
            }
        }

        return null
    }

    /**
     * Extracts transaction reference number.
     */
    protected open fun extractReference(message: String): String? {
        for (pattern in CompiledPatterns.Reference.ALL_PATTERNS) {
            pattern.find(message)?.let { match ->
                return match.groupValues[1].trim()
            }
        }

        return null
    }

    /**
     * Extracts last 4 digits from a raw captured string.
     * Filters to digits only, takes last 4. Returns null if fewer than 3 digits.
     */
    protected fun extractLast4Digits(raw: String): String? {
        val digits = raw.filter { it.isDigit() }
        val last4 = digits.takeLast(4)
        return if (last4.length >= 3) last4 else null
    }

    /**
     * Extracts last 4 digits of account number.
     */
    protected open fun extractAccountLast4(message: String): String? {
        val directAccountPattern = Regex(
            """(?:credited|debited)\s+(?:to|from)\s+[Xx\*]+(\d{3,4})\b""",
            RegexOption.IGNORE_CASE
        )
        val lowerMessage = message.lowercase()
        val hasOutgoingFrom = lowerMessage.contains("debited from") ||
            lowerMessage.contains("transferred from") ||
            lowerMessage.contains("sent from") ||
            lowerMessage.contains("paid from") ||
            lowerMessage.contains("withdrawn")
        for (match in directAccountPattern.findAll(message)) {
            if (hasOutgoingFrom && match.value.lowercase().startsWith("credited to")) continue
            return extractLast4Digits(match.groupValues[1])
        }

        for (pattern in CompiledPatterns.Account.ALL_PATTERNS) {
            for (match in pattern.findAll(message)) {
                val rawCapture = match.groupValues[1]
                val last4 = extractLast4Digits(rawCapture)

                if (last4 != null &&
                    !isRecipientOrReferenceMatch(message, match.range.first) &&
                    isValidAccountLast4(last4, match.value, message)
                ) {
                    return last4
                }
            }
        }

        return null
    }

    /**
     * Rejects an extracted account suffix when every occurrence in [smsBody] sits inside a
     * recipient/beneficiary/reference context (protecting subclasses that override
     * [extractAccountLast4] without calling [isRecipientOrReferenceMatch]).
     */
    protected fun sanitizeExtractedAccountLast4(smsBody: String, extracted: String?): String? {
        if (extracted.isNullOrBlank()) return null
        // Preserve non-numeric virtual wallet keys like "eINR"
        if (extracted.none { it.isDigit() }) return extracted

        val occurrenceRegex = Regex(Regex.escape(extracted), RegexOption.IGNORE_CASE)
        val matches = occurrenceRegex.findAll(smsBody).toList()
        if (matches.isEmpty()) return extracted

        val hasOwnedOccurrence = matches.any { !isRecipientOrReferenceMatch(smsBody, it.range.first) }
        return if (hasOwnedOccurrence) extracted else null
    }

    /**
     * Rejects matches whose preceding context indicates a reference/helpline number
     * or a recipient/beneficiary/counterparty account rather than the user's own account.
     */
    protected fun isRecipientOrReferenceMatch(fullMessage: String, matchStart: Int): Boolean {
        val prefixStart = (matchStart - 80).coerceAtLeast(0)
        val prefix = fullMessage.substring(prefixStart, matchStart).lowercase()
        val fullLower = fullMessage.lowercase()

        val accTail = """(?:\s+(?:bank|the|your|a|a/?c|acct|account|no\.?|number|ending|with|in))*[\s:\-x*]*$"""

        val referencePrefix = Regex("""\b(?:txn\s*id|transaction\s*id|utr|rrn|ref(?:\s*no\.?)?|umn|call)$accTail""")
        if (referencePrefix.containsMatchIn(prefix)) {
            return true
        }

        val recipientPrefix = Regex("""\b(?:beneficiary|benef|benf|payee|recipient|sender|remitter|fvg\s+benf|transferred\s+(?:to|into)|sent\s+(?:to|into)|paid\s+to)$accTail""")
        if (recipientPrefix.containsMatchIn(prefix)) {
            return true
        }

        // Handles intervening name & optional "no.", e.g. "beneficiary Raise Securi, A/c no. XX3883"
        val namedBeneficiaryPrefix = Regex("""\b(?:beneficiary|benef|benf|payee|recipient)\s+(?!.*\b(?:from|your|debited)\b)(?:no\.?|[^.\n]){1,55}$""")
        if (namedBeneficiaryPrefix.containsMatchIn(prefix)) {
            return true
        }

        // Handles bank-code beneficiary format: "credited to the BARB A/c XXXXXXXXXX5943"
        val creditedToBankCodePrefix = Regex("""\bcredited\s+to\s+(?:the\s+)?[a-z]{3,6}\s+(?:a/?c|account|acct)\s*(?:no\.?|number)?\s*[:\-]?\s*[x*]*$""")
        if (creditedToBankCodePrefix.containsMatchIn(prefix)) {
            return true
        }

        // Handles any "credited to ... A/c XXXX" inside an outgoing NEFT/IMPS/RTGS transfer
        val isCreditedToDest = Regex("""\bcredited\s+to\b(?:no\.?|[^.\n]){0,45}$""").containsMatchIn(prefix)
        if (isCreditedToDest && isOutgoingBeneficiaryTransfer(fullLower)) {
            return true
        }

        val isDebitedToOwn = Regex("""\bdebited\s+to$accTail""").containsMatchIn(prefix)
        val isToAccount = !isDebitedToOwn && Regex("""\b(?:to|into)$accTail""").containsMatchIn(prefix)
        if (isToAccount) {
            val hasOutgoingContext = fullLower.contains("debited") ||
                fullLower.contains("transferred from") ||
                fullLower.contains("sent from") ||
                fullLower.contains("paid from") ||
                fullLower.contains("withdrawn")
            if (hasOutgoingContext) {
                return true
            }
        }

        return false
    }

    /**
     * Validates that the extracted 4 digits are actually part of an account number,
     * not a date, RRN, or other numeric field.
     */
    protected open fun isValidAccountLast4(last4: String, matchedText: String, fullMessage: String): Boolean {
        // Escape the last4 for safe regex usage
        val escapedLast4 = Regex.escape(last4)

        // Check if it's part of a date pattern (dd/mm/yyyy, dd-mm-yyyy, etc.)
        val datePatterns = listOf(
            Regex("""\d{1,2}[/-]\d{1,2}[/-]$escapedLast4"""),  // 04/11/2025, 05-02-2025
            Regex("""$escapedLast4[/-]\d{1,2}[/-]\d{1,2}"""),  // 2025/11/04, 2025-02-05
            Regex("""\bon\s+\d{1,2}[/-]\d{1,2}[/-]$escapedLast4""", RegexOption.IGNORE_CASE),  // "on 04/11/2025"
            Regex("""\bdated\s+\d{1,2}[/-]\d{1,2}[/-]$escapedLast4""", RegexOption.IGNORE_CASE)  // "dated 05-02-2025"
        )

        for (datePattern in datePatterns) {
            if (datePattern.find(fullMessage) != null) {
                return false
            }
        }

        // Check if it's a standalone year (2024, 2025, etc.)
        if (last4.toIntOrNull() in 2000..2099) {
            // Only reject if it appears to be a year in date context
            val yearContextPatterns = listOf(
                Regex("""\bon\s+\d{1,2}[/-]\d{1,2}[/-]$escapedLast4""", RegexOption.IGNORE_CASE),
                Regex("""\bdated\s+.*?$escapedLast4""", RegexOption.IGNORE_CASE),
                Regex("""$escapedLast4(?:\s|$)""")  // Year at end of phrase
            )

            for (yearPattern in yearContextPatterns) {
                if (yearPattern.find(fullMessage) != null) {
                    // Only reject if NOT preceded by "Account" or "A/c" within 25 chars
                    val accountBeforeYear = Regex("""(?:A/c|Account|Acct).{0,25}$escapedLast4""", RegexOption.IGNORE_CASE)
                    if (accountBeforeYear.find(fullMessage) == null) {
                        return false
                    }
                }
            }
        }

        return true
    }

    /**
     * Extracts balance after transaction.
     */
    protected open fun extractBalance(message: String): BigDecimal? {
        for (pattern in CompiledPatterns.Balance.ALL_PATTERNS) {
            pattern.find(message)?.let { match ->
                val balanceStr = match.groupValues[1].replace(",", "")
                return try {
                    BigDecimal(balanceStr)
                } catch (e: NumberFormatException) {
                    null
                }
            }
        }

        return null
    }

    /**
     * Extracts credit card available limit from the message.
     * This is the remaining credit available to spend, NOT the total credit limit.
     */
    protected open fun extractAvailableLimit(message: String): BigDecimal? {
        val curr = """(?:is\s+)?(?:Rs\.?|INR|₹)\s*"""

        // Common patterns for credit limit across banks
        val creditLimitPatterns = listOf(
            // "Available Credit Limit is INR 9000.00" or "Available Credit Limit: Rs.111,111.89"
            Regex("""Available\s+Credit\s+Limit:?\s*$curr([0-9,]+(?:\.\d{2})?)""", RegexOption.IGNORE_CASE),
            // "Available limit Rs.111,111.89" / "Available limit is INR 9000.00"
            Regex("""Available\s+limit:?\s*$curr([0-9,]+(?:\.\d{2})?)""", RegexOption.IGNORE_CASE),
            // "Avl Lmt Rs.111,111.89" or "Avl Lmt: INR 111,111.89" (ICICI and others)
            Regex("""Avl\s+(?:Cr(?:edit)?\s+)?L(?:i)?m(?:i)?t:?\s*$curr([0-9,]+(?:\.\d{2})?)""", RegexOption.IGNORE_CASE),
            // "Avail Limit Rs.111,111.89"
            Regex("""Avail\s+(?:Credit\s+)?Limit:?\s*$curr([0-9,]+(?:\.\d{2})?)""", RegexOption.IGNORE_CASE),
            // "Limit: Rs.111,111.89" (generic, but only for credit card messages)
            Regex("""(?:^|\s)Limit:?\s*$curr([0-9,]+(?:\.\d{2})?)""", RegexOption.IGNORE_CASE)
        )

        for (pattern in creditLimitPatterns) {
            pattern.find(message)?.let { match ->
                val limitStr = match.groupValues[1].replace(",", "")
                return try {
                    BigDecimal(limitStr)
                } catch (e: NumberFormatException) {
                    null
                }
            }
        }

        return null
    }

    /**
     * Detects if the transaction is from a card (credit/debit) based on message patterns.
     * First excludes account-related patterns, then checks for actual card patterns.
     */
    protected open fun detectIsCard(message: String): Boolean {
        val lowerMessage = message.lowercase()

        // FIRST: Explicit card phrases always identify a card transaction (even if an SMS
        // also mentions a funding bank account, e.g. "Payment ... credited to Credit Card x7768 from A/c ...")
        val explicitCardPatterns = listOf(
            "credit card",
            "creditcard",
            "debit card",
            "card ending",
            "card xx",
            "card no.",
            "card number",
            "card *",
            "card x"
        )
        for (pattern in explicitCardPatterns) {
            if (lowerMessage.contains(pattern)) {
                return true
            }
        }
        if (Regex("""\bcc\s+(?:ending|xx|x*\*?\d|no\.?)""").containsMatchIn(lowerMessage)) {
            return true
        }

        // SECOND: Explicitly exclude account-related patterns using word boundaries
        // (avoids substring false positives like "accepted"/"access" matching "ac "/"acc ")
        val isAccountMessage = Regex(
            """\b(?:a/c|account|ac|acc|saving(?:s)?\s+(?:account|a/c)|current\s+(?:account|a/c))\b""",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(lowerMessage)
        if (isAccountMessage) {
            return false
        }

        // THIRD: Masked card number pattern with "ending"
        val maskedCardRegex = Regex("""(?:xx|XX|\*{2,})?\d{4}""")
        if (lowerMessage.contains("ending") && maskedCardRegex.containsMatchIn(message)) {
            return true
        }

        return false
    }

    /**
     * Cleans merchant name by removing common suffixes and noise.
     */
    protected open fun cleanMerchantName(merchant: String): String {
        return merchant
            .replace(CompiledPatterns.Cleaning.TRAILING_PARENTHESES, "")
            .replace(CompiledPatterns.Cleaning.REF_NUMBER_SUFFIX, "")
            .replace(CompiledPatterns.Cleaning.DATE_SUFFIX, "")
            .replace(CompiledPatterns.Cleaning.UPI_SUFFIX, "")
            .replace(CompiledPatterns.Cleaning.TIME_SUFFIX, "")
            .replace(CompiledPatterns.Cleaning.TRAILING_DASH, "")
            .replace(CompiledPatterns.Cleaning.PVT_LTD, "")
            .replace(CompiledPatterns.Cleaning.LTD, "")
            .trim()
    }

    /**
     * Validates if the extracted merchant name is valid.
     */
    protected open fun isValidMerchantName(name: String): Boolean {
        val commonWords = setOf(
            "USING", "VIA", "THROUGH", "BY", "WITH", "FOR", "TO", "FROM", "AT", "THE",
            "US", "ME", "YOU", "SUPPORT", "CUSTOMER CARE", "CUSTOMERCARE", "HELPLINE", "CARE"
        )

        return name.length >= Constants.Parsing.MIN_MERCHANT_NAME_LENGTH &&
                name.any { it.isLetter() } &&
                name.uppercase() !in commonWords &&
                !name.all { it.isDigit() } &&
                !name.contains("@") // Not a UPI ID
    }
}
