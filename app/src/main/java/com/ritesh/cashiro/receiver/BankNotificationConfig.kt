package com.ritesh.cashiro.receiver

import com.ritesh.parser.core.TransactionSource

object BankNotificationConfig {
    private val upiPackages = mapOf(
        "com.google.android.apps.nbu.paisa.user" to "Google Pay",
        "com.phonepe.app" to "PhonePe",
        "net.one97.paytm" to "Paytm",
        "in.org.npci.upiapp" to "BHIM",
        "in.amazon.mShop.android.shopping" to "Amazon Pay",
        "com.dreamplug.androidapp" to "CRED",
        "com.naviapp" to "Navi",
        "money.jupiter" to "Jupiter",
        "com.revolut.revolut" to "Revolut India",
        "indwin.c3.shareapp" to "Slice"
    )

    private val bankPackages = mapOf(
        "com.avanza.ambitwizfbl" to "FaysalBank",
        "finansbank.enpara" to "Enpara",
        "com.enparabank.retail" to "Enpara",
        "com.sbi.lotusintouch" to "State Bank of India",
        "com.snapwork.hdfc" to "HDFC Bank",
        "com.csam.icici.bank.imobile" to "ICICI Bank",
        "com.axis.mobile" to "Axis Bank",
        "com.msf.kbank.mobile" to "Kotak Bank",
        "com.canarabank.mobility" to "Canara Bank",
        "com.bankofbaroda.mconnect" to "Bank of Baroda",
        "com.idfcfirstbank.optimus" to "IDFC First Bank",
        "com.fss.indus" to "IndusInd Bank",
        "com.Version1" to "Punjab National Bank",
        "com.infrasoft.uboi" to "Union Bank of India",
        "com.yesbank.yesmobile" to "Yes Bank",
        "com.fedmobile" to "Federal Bank",
        "com.ausmallfinancebank.amb" to "AU Small Finance Bank",
        "com.rblbank.mobank" to "RBL Bank",
        "com.hsbc.hsbcindia" to "HSBC Bank",
        "com.sbm.bank.india" to "SBM Bank India"
    )

    private val packageToAlias: Map<String, String> = upiPackages + bankPackages

    private val allowedPackages: Set<String> = packageToAlias.keys

    fun isAllowed(packageName: String): Boolean = allowedPackages.contains(packageName)

    fun isUpiApp(packageName: String): Boolean = upiPackages.containsKey(packageName)

    fun sourceTypeFor(packageName: String): TransactionSource =
        if (isUpiApp(packageName)) TransactionSource.UPI_PUSH else TransactionSource.NATIVE_BANK

    fun senderAlias(packageName: String): String? = packageToAlias[packageName]

    fun extractTitle(notification: android.app.Notification): String {
        val extras = notification.extras ?: return ""
        return extras.getString("android.title")
            ?: extras.getCharSequence("android.title")?.toString()
            ?: ""
    }

    fun extractBody(notification: android.app.Notification): String {
        val extras = notification.extras ?: return ""
        return extras.getCharSequence("android.bigText")?.toString()?.takeIf { it.isNotBlank() }
            ?: extras.getString("android.text")?.takeIf { it.isNotBlank() }
            ?: extras.getCharSequence("android.text")?.toString()?.takeIf { it.isNotBlank() }
            ?: extras.getString("android.subText")?.takeIf { it.isNotBlank() }
            ?: extras.getString("android.infoText")?.takeIf { it.isNotBlank() }
            ?: ""
    }

    fun extractMessage(notification: android.app.Notification): String? {
        val title = extractTitle(notification).trim()
        val body = extractBody(notification).trim()
        val combined = listOf(title, body).filter { it.isNotEmpty() }.joinToString(" | ")
        return combined.takeIf { it.isNotBlank() }
    }
}
