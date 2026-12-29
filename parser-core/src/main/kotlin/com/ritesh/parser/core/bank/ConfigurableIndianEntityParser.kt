package com.ritesh.parser.core.bank

import com.ritesh.parser.core.TransactionType

/**
 * Data-driven parser for remaining Indian Scheduled Commercial Banks, Small Finance Banks,
 * Payments Banks, and RBI-authorized PPI Wallets.
 *
 * Uses strict DLT transactional/service (-S/-T) sender matching and excludes promotional (-P)
 * headers so unrelated promotional SMS cannot pollute accounts.
 */
class ConfigurableIndianEntityParser(
    private val entityName: String,
    private val senderCodes: Set<String>,
    private val isWallet: Boolean = false
) : BaseIndianBankParser() {

    private val exactCodes = senderCodes.map { it.uppercase() }.toSet()
    private val dltPattern = Regex("^[A-Z]{2}-(${exactCodes.joinToString("|") { Regex.escape(it) }})-[ST]$")

    override fun getBankName(): String = entityName

    override fun canHandle(sender: String): Boolean {
        val normalized = sender.uppercase().trim()
        if (normalized.endsWith("-P")) return false
        return dltPattern.matches(normalized) || normalized in exactCodes
    }

    override fun extractAccountLast4(message: String): String? {
        val explicit = super.extractAccountLast4(message)
        if (explicit != null) return explicit
        return if (isWallet) "wallet" else null
    }

    override fun extractTransactionType(message: String): TransactionType? {
        val lower = message.lowercase()
        val isCreditCard = lower.contains("credit card") || lower.contains("creditcard")
        return when {
            isCreditCard && (lower.contains("payment") && lower.contains("credited")) -> TransactionType.INCOME
            isCreditCard && (lower.contains("refund") || lower.contains("reversal")) -> TransactionType.INCOME
            isCreditCard && (lower.contains("used") || lower.contains("spent") || lower.contains("debited") || lower.contains("charged") || lower.contains("paid")) -> TransactionType.CREDIT
            else -> super.extractTransactionType(message)
        }
    }
}

/**
 * Additional Indian banks (Public Sector, Private, Small Finance, Payments, Foreign retail)
 * and RBI-authorized Prepaid Payment Instrument (PPI) issuers as of Dec 2026.
 */
object IndianEntitiesRegistry {

    val additionalBanks: List<BankParser> = listOf(
        // Public Sector
        ConfigurableIndianEntityParser("Bank of Maharashtra", setOf("MAHBNK", "MAHBK", "BOMBNK", "MAHABK")),
        // Private Sector
        ConfigurableIndianEntityParser("RBL Bank", setOf("RBLBNK", "RBLCRD", "RBLBK", "RBLB")),
        ConfigurableIndianEntityParser("CSB Bank", setOf("CSBBNK", "CSBBK", "CSB")),
        ConfigurableIndianEntityParser("DCB Bank", setOf("DCBBNK", "DCBBK", "DCBC", "DCB")),
        ConfigurableIndianEntityParser("Karur Vysya Bank", setOf("KVBBNK", "KVBBK", "KVBANK", "KVB")),
        ConfigurableIndianEntityParser("Tamilnad Mercantile Bank", setOf("TMBBNK", "TMBBK", "TMBANK", "TMB")),
        ConfigurableIndianEntityParser("Nainital Bank", setOf("NTBBNK", "NTBLBK", "NAINTL")),
        // Small Finance Banks
        ConfigurableIndianEntityParser("Capital Small Finance Bank", setOf("CAPSFB", "CSFBK", "CAPSFL")),
        ConfigurableIndianEntityParser("ESAF Small Finance Bank", setOf("ESAFBK", "ESAFSB", "ESAF")),
        ConfigurableIndianEntityParser("Suryoday Small Finance Bank", setOf("SURSFB", "SURYOD", "SSFBK")),
        ConfigurableIndianEntityParser("Ujjivan Small Finance Bank", setOf("UJVSFB", "UJJIVN", "UJVNBK")),
        ConfigurableIndianEntityParser("Jana Small Finance Bank", setOf("JANSFB", "JANABK", "JANASF")),
        ConfigurableIndianEntityParser("Shivalik Small Finance Bank", setOf("SHVSFB", "SHIVBK", "SHVLIK")),
        ConfigurableIndianEntityParser("Unity Small Finance Bank", setOf("UNISFB", "UNITYB", "USFBK")),
        // Payments Banks
        ConfigurableIndianEntityParser("Fino Payments Bank", setOf("FINOPB", "FINOBK", "FINO")),
        ConfigurableIndianEntityParser("Paytm Payments Bank", setOf("PYTMBK", "PPBLIN", "PAYTMB")),
        // Foreign retail banks in India
        ConfigurableIndianEntityParser("Deutsche Bank India", setOf("DBIND", "DBANK", "DEUTCH")),
        ConfigurableIndianEntityParser("Barclays India", setOf("BARCLY", "BARIND"))
    )

    val ppiWallets: List<BankParser> = listOf(
        ConfigurableIndianEntityParser("PhonePe Wallet", setOf("PHONPE", "PHONEP"), isWallet = true),
        ConfigurableIndianEntityParser("MobiKwik", setOf("MBKWIK", "MOBIKW", "MBKWKS", "MBKWAL"), isWallet = true),
        ConfigurableIndianEntityParser("Paytm Wallet", setOf("PAYTM", "PYTMWL"), isWallet = true),
        ConfigurableIndianEntityParser("Ola Money", setOf("OLAMNY", "OLAMON", "OLAFIN"), isWallet = true),
        ConfigurableIndianEntityParser("Freecharge", setOf("FRCHRG", "FREECH"), isWallet = true),
        ConfigurableIndianEntityParser("Bajaj Pay", setOf("BAJPAY", "BFLWAL", "BAJAJP"), isWallet = true),
        ConfigurableIndianEntityParser("Pluxee", setOf("PLUXEE", "SODEXO", "SDXIND"), isWallet = true),
        ConfigurableIndianEntityParser("FamPay", setOf("FAMPAY", "FAMAPP"), isWallet = true),
        ConfigurableIndianEntityParser("Junio", setOf("JUNIO", "JUNIOP"), isWallet = true),
        ConfigurableIndianEntityParser("OmniCard", setOf("OMNICD", "EROUTE"), isWallet = true),
        ConfigurableIndianEntityParser("EbixCash", setOf("EBIXCH", "EBIXCS", "ITZCSH"), isWallet = true),
        ConfigurableIndianEntityParser("True Balance", setOf("TRUBAL", "BALHRO"), isWallet = true),
        ConfigurableIndianEntityParser("Dhani Pay", setOf("DHANIP", "DHANI"), isWallet = true),
        ConfigurableIndianEntityParser("LivQuik", setOf("LIVQUK", "QUIKWL"), isWallet = true),
        ConfigurableIndianEntityParser("Navi Pay", setOf("NAVIPY", "NAVFIN"), isWallet = true),
        ConfigurableIndianEntityParser("Payworld", setOf("PAYWLD", "PWLDMY"), isWallet = true),
        ConfigurableIndianEntityParser("Spice Money", setOf("SPCMNY", "SPICEM"), isWallet = true),
        ConfigurableIndianEntityParser("Ongo", setOf("ONGOPY", "ONGO"), isWallet = true),
        ConfigurableIndianEntityParser("EnKash", setOf("ENKASH"), isWallet = true),
        ConfigurableIndianEntityParser("Transcorp", setOf("TRNSCP"), isWallet = true),
        ConfigurableIndianEntityParser("Pine Labs", setOf("PINELB", "QWKCLV"), isWallet = true),
        ConfigurableIndianEntityParser("PayU", setOf("PAYUIN", "PAYU"), isWallet = true),
        ConfigurableIndianEntityParser("Adani Digital", setOf("ADANIO", "ADANID"), isWallet = true),
        ConfigurableIndianEntityParser("ABCD", setOf("ABCDIN", "ABCWLT"), isWallet = true),
        ConfigurableIndianEntityParser("ZikZuk", setOf("ZIKZUK"), isWallet = true),
        ConfigurableIndianEntityParser("BlackBuck", setOf("BLCKBK", "TZFLOG"), isWallet = true),
        ConfigurableIndianEntityParser("Wizzmoni", setOf("WIZZMN", "UNIMNY"), isWallet = true),
        ConfigurableIndianEntityParser("Paul Pay", setOf("PAULPY"), isWallet = true),
        ConfigurableIndianEntityParser("Digi Khata", setOf("DGKHTA", "PAYPNT"), isWallet = true),
        ConfigurableIndianEntityParser("Mswipe", setOf("MSWIPE"), isWallet = true),
        ConfigurableIndianEntityParser("Quick Ride Wallet", setOf("QKRIDE"), isWallet = true),
        ConfigurableIndianEntityParser("CSCPay", setOf("CSCPAY"), isWallet = true),
        ConfigurableIndianEntityParser("GoWallet", setOf("GOWALT", "AVENAI"), isWallet = true),
        ConfigurableIndianEntityParser("Pay10", setOf("PAYTEN", "PAY10"), isWallet = true),
        ConfigurableIndianEntityParser("The Card Company", setOf("POCKKT", "PCKKET"), isWallet = true),
        ConfigurableIndianEntityParser("Mpurse", setOf("MPURSE"), isWallet = true),
        ConfigurableIndianEntityParser("Obopay", setOf("OBOPAY"), isWallet = true),
        ConfigurableIndianEntityParser("MobilePe", setOf("MOBLPE"), isWallet = true),
        ConfigurableIndianEntityParser("Manappuram", setOf("MFLWAL"), isWallet = true),
        ConfigurableIndianEntityParser("I Money Pay", setOf("IMNYPY"), isWallet = true),
        ConfigurableIndianEntityParser("Arthyam", setOf("ARTHYM"), isWallet = true)
    )
}
