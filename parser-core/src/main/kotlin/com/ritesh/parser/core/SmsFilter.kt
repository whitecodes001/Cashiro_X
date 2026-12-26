package com.ritesh.parser.core

/**
 * Utility to filter and identify transaction messages.
 */
object SmsFilter {

    /**
     * Checks if the message is a transaction message (not OTP, promotional, etc.)
     */
    fun isTransactionMessage(message: String): Boolean {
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

        // Skip non-debit UPI AutoPay / mandate notifications
        if (isNonDebitMandateNotification(message)) {
            return false
        }

        // Must contain transaction keywords
        val transactionKeywords = listOf(
            "debited", "credited", "withdrawn", "withdrawal", "withdrawing", "deposited",
            "spent", "received", "transferred", "paid", "credit", "debit"
        )

        return transactionKeywords.any { lowerMessage.contains(it) }
    }

    /**
     * Checks if the message is a non-debit UPI AutoPay / mandate notification
     * (setup, creation, modification, approval, revocation, or pre-debit reminder)
     * rather than an actual completed debit transaction.
     */
    fun isNonDebitMandateNotification(message: String): Boolean {
        val lowerMessage = message.lowercase()
        val hasMandateKeyword = lowerMessage.contains("autopay") ||
            lowerMessage.contains("auto-pay") ||
            lowerMessage.contains("auto pay") ||
            lowerMessage.contains("mandate") ||
            lowerMessage.contains("e-mandate") ||
            lowerMessage.contains("upi-mandate")

        val hasPreDebitIndicator = lowerMessage.contains("pre-debit") ||
            lowerMessage.contains("predebit") ||
            lowerMessage.contains("pre debit") ||
            lowerMessage.contains("will be debited") ||
            lowerMessage.contains("will be deducted") ||
            lowerMessage.contains("to be debited") ||
            lowerMessage.contains("is scheduled on") ||
            lowerMessage.contains("upcoming debit") ||
            lowerMessage.contains("upcoming mandate") ||
            lowerMessage.contains("mandate set for") ||
            (hasMandateKeyword && (
                lowerMessage.contains("scheduled for") ||
                lowerMessage.contains("prior debit")
            ))

        if (hasPreDebitIndicator) {
            return true
        }

        if (!hasMandateKeyword) {
            return false
        }

        val isCompletedDebit = lowerMessage.contains("has been debited") ||
            lowerMessage.contains("is debited") ||
            lowerMessage.contains("was debited") ||
            lowerMessage.contains("debited with") ||
            lowerMessage.contains("debited for") ||
            lowerMessage.contains("debited from") ||
            lowerMessage.contains("processed successfully") ||
            lowerMessage.contains("was posted") ||
            lowerMessage.contains("has been executed") ||
            lowerMessage.contains("executed successfully")

        if (isCompletedDebit) {
            return false
        }

        val nonDebitMandateActions = listOf(
            "successfully created",
            "created a mandate",
            "has been created",
            "is created",
            "mandate created",
            "setup",
            "set up",
            "set for",
            "modified",
            "updated",
            "approved",
            "authorized",
            "authorised",
            "registered",
            "activated",
            "paused",
            "suspended",
            "revoked",
            "cancelled",
            "canceled",
            "declined",
            "failed",
            "expired",
            "pending approval",
            "reminder",
            "request"
        )

        return nonDebitMandateActions.any { lowerMessage.contains(it) }
    }
}
