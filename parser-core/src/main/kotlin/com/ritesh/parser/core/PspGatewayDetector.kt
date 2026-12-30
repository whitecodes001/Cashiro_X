package com.ritesh.parser.core

/**
 * Detects UPI PSP / sponsor bank gateway SMS alerts that may relay transactions
 * belonging to another bank's account suffix (e.g., @oksbi, @okaxis, @okicici, @ybl).
 */
object PspGatewayDetector {

    private val pspSenderTokens = setOf(
        "SBIUPI", "OKSBI", "AXISUP", "OKAXIS", "ICIUPI", "OKICIC",
        "HDFCUP", "YESUPI", "PYTMUP", "BHIMUP", "NPCIUP", "UPIAPP", "UPIBNK",
        "PHONPE", "PHONEP", "GPAYIN"
    )

    private val pspHandles = listOf(
        "@oksbi", "@okaxis", "@okicici", "@okhdfcbank", "@ybl",
        "@ibl", "@axl", "@ptyes", "@ptaxis", "@pthdfc", "@ptsbi",
        "@apl", "@yapl", "@rapl", "@ikwik", "@jupiteraxis", "@naviaxis"
    )

    private val sponsorBankHeaderCodes = setOf(
        "SBIUPI", "AXISUP", "ICIUPI", "HDFCUP", "YESUPI"
    )

    /**
     * Returns true when the sender/body indicates a UPI PSP/sponsor gateway relay
     * rather than an authoritative core-banking statement SMS.
     */
    fun isPspGatewayAlert(sender: String, body: String): Boolean {
        val upperSender = sender.uppercase().trim()
        if (upperSender.startsWith("NOTIF:")) return false
        if (upperSender.startsWith("EMAIL:")) return false

        val senderCode = extractSenderCode(upperSender)
        if (senderCode in sponsorBankHeaderCodes) return true
        if (senderCode in pspSenderTokens && hasUpiRelayContext(body)) return true

        val lower = body.lowercase()
        val hasPspHandle = pspHandles.any { lower.contains(it) }
        val isGenericRelay = lower.contains("via upi") ||
            lower.contains("upi-mandate") ||
            lower.contains("upi app") ||
            lower.contains("sponsor bank") ||
            lower.contains("linked bank account")
        val lacksOwnBalance = !lower.contains("avl bal") &&
            !lower.contains("available bal") &&
            !lower.contains("bal:") &&
            !lower.contains("bal rs") &&
            !lower.contains("bal inr")

        // A native core-banking SMS almost always carries either its own balance or bank-branded wording.
        return hasPspHandle && isGenericRelay && lacksOwnBalance &&
            Regex("""[a-z]{2}-[a-z0-9]+-[st]""", RegexOption.IGNORE_CASE).matches(upperSender)
    }

    /**
     * Extracts the first counterparty UPI VPA handle from a message body.
     */
    fun extractVpa(body: String): String? {
        val vpaRegex = Regex("""\b([a-zA-Z0-9._-]{2,64}@[a-zA-Z][a-zA-Z0-9]{1,20})\b""")
        for (match in vpaRegex.findAll(body)) {
            val candidate = match.groupValues[1].lowercase()
            // Skip email addresses (contain a dot in the domain part or common mail domains)
            val domain = candidate.substringAfter("@")
            if (domain.contains(".") || domain in setOf("gmail", "yahoo", "outlook", "hotmail", "proton")) {
                continue
            }
            return candidate
        }
        return null
    }

    private fun extractSenderCode(upperSender: String): String {
        val parts = upperSender.split("-")
        return when {
            parts.size >= 3 -> parts[1]
            parts.size == 2 && parts[0].length == 2 -> parts[1]
            else -> upperSender
        }
    }

    private fun hasUpiRelayContext(body: String): Boolean {
        val lower = body.lowercase()
        return lower.contains("upi") || pspHandles.any { lower.contains(it) }
    }
}
