package com.ritesh.parser.core.bank

import com.ritesh.parser.core.TransactionType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class NewIndianEntitiesAndFixesTest {

    @Test
    fun `revolut india parses upi credit and debit with balances`() {
        val creditSms = "₹100 credited to your account via UPI on 26 December 2026 4:08 PM IST from ANSH ARUN GIRI. Balance: ₹179 - Revolut India"
        val credit = BankParserFactory.getParsers("VA-REVIN-S").firstNotNullOfOrNull {
            it.parse(creditSms, "VA-REVIN-S", 1L)
        }
        assertNotNull(credit)
        assertEquals("Revolut India", credit!!.bankName)
        assertEquals(BigDecimal("100"), credit.amount)
        assertEquals(TransactionType.INCOME, credit.type)
        assertEquals(BigDecimal("179"), credit.balance)
        assertEquals("wallet", credit.accountLast4)
        assertTrue(credit.merchant!!.contains("ANSH ARUN GIRI", ignoreCase = true))

        val debitSms = "₹35 debited on 26 December 2026 3:40 PM IST. Available balance: ₹79. Not you? Contact support in-app or at support-india@revolut.com - Revolut India"
        val debit = BankParserFactory.getParsers("JX-REVIN-S").firstNotNullOfOrNull {
            it.parse(debitSms, "JX-REVIN-S", 2L)
        }
        assertNotNull(debit)
        assertEquals(BigDecimal("35"), debit!!.amount)
        assertEquals(TransactionType.EXPENSE, debit.type)
        assertEquals(BigDecimal("79"), debit.balance)
        assertEquals("wallet", debit.accountLast4)
    }

    @Test
    fun `kotak811 credit and kotak credit card payment parse accurately`() {
        val k811Sms = "Received Rs.909.00 from Satadal Mondal in your Kotak811 a/c XX9636 on 29-Dec-26. UPI ref no. 258601455978. View balance: https://kotk.in/KOTAKD/KCEIBq -Kotak"
        val k811 = BankParserFactory.getParsers("JM-KOTAKD-S").firstNotNullOfOrNull {
            it.parse(k811Sms, "JM-KOTAKD-S", 1L)
        }
        assertNotNull(k811)
        assertEquals("Kotak Bank", k811!!.bankName)
        assertEquals(BigDecimal("909.00"), k811.amount)
        assertEquals(TransactionType.INCOME, k811.type)
        assertEquals("9636", k811.accountLast4)
        assertEquals("258601455978", k811.reference)
        assertEquals("Satadal Mondal", k811.merchant)
        assertFalse(k811.isFromCard)

        val ccPaymentSms = "Payment of INR 1000.51 is credited to your Kotak Bank Credit Card x7768 on 29-Dec-26."
        val ccPay = BankParserFactory.getParsers("AX-KOTAKB-S").firstNotNullOfOrNull {
            it.parse(ccPaymentSms, "AX-KOTAKB-S", 2L)
        }
        assertNotNull(ccPay)
        assertEquals(TransactionType.INCOME, ccPay!!.type)
        assertEquals("7768", ccPay.accountLast4)
        assertTrue(ccPay.isFromCard)

        val ccSpendSms = "Rs.450.00 spent on Kotak Credit Card x7768 at SWIGGY on 29-Dec-26."
        val ccSpend = BankParserFactory.getParsers("AX-KOTAKB-S").firstNotNullOfOrNull {
            it.parse(ccSpendSms, "AX-KOTAKB-S", 3L)
        }
        assertNotNull(ccSpend)
        assertEquals(TransactionType.CREDIT, ccSpend!!.type)
        assertEquals("7768", ccSpend.accountLast4)
        assertTrue(ccSpend.isFromCard)
    }

    @Test
    fun `sbm novio credit card parses double space format`() {
        val sms = "Dear Customer, your SBM novio  Credit card ending with 5665 has been used for a UPI transaction of INR 30.0 at RAJESHAHEE PAN SHOP on 2026-12-19 16:17:57. Ref 468123456789"
        val parsed = BankParserFactory.getParsers("CP-SBMIND-S").firstNotNullOfOrNull {
            it.parse(sms, "CP-SBMIND-S", 1L)
        }
        assertNotNull(parsed)
        assertEquals("SBM Bank India", parsed!!.bankName)
        assertEquals(BigDecimal("30.0"), parsed.amount)
        assertEquals(TransactionType.CREDIT, parsed.type)
        assertEquals("5665", parsed.accountLast4)
        assertEquals("RAJESHAHEE PAN SHOP", parsed.merchant)
        assertTrue(parsed.isFromCard)
    }

    @Test
    fun `additional indian banks and ppi wallets match strict dlt and reject promos`() {
        val bom = BankParserFactory.getParsers("AD-MAHBNK-S").firstOrNull()
        assertNotNull(bom)
        assertEquals("Bank of Maharashtra", bom!!.getBankName())

        val rbl = BankParserFactory.getParsers("VM-RBLBNK-S").firstOrNull()
        assertNotNull(rbl)
        assertEquals("RBL Bank", rbl!!.getBankName())

        val fino = BankParserFactory.getParsers("AX-FINOPB-S").firstOrNull()
        assertNotNull(fino)
        assertEquals("Fino Payments Bank", fino!!.getBankName())

        val mobikwik = BankParserFactory.getParsers("JD-MBKWIK-S").firstOrNull()
        assertNotNull(mobikwik)
        assertEquals("MobiKwik", mobikwik!!.getBankName())

        val pluxee = BankParserFactory.getParsers("VM-PLUXEE-S").firstOrNull()
        assertNotNull(pluxee)
        assertEquals("Pluxee", pluxee!!.getBankName())

        assertTrue(BankParserFactory.getParsers("AD-MBKWIK-P").isEmpty())
        assertTrue(BankParserFactory.getParsers("VM-REVIN-P").isEmpty())
        assertTrue(BankParserFactory.getParsers("AX-RBLBNK-P").isEmpty())
    }

    @Test
    fun `base indian balance update returns null without account last4`() {
        val bom = BankParserFactory.getParserByName("Bank of Maharashtra")!!
        val update = bom.parseBalanceUpdate("Your Available Balance is Rs. 5,000.00 as on 29-Dec-26.")
        assertNull(update)
    }

    @Test
    fun `detectIsCard ignores word-boundary false positives and prioritizes explicit credit card`() {
        val hsbc = HSBCBankParser()
        val ccWithAcSms = "Payment of INR 2000.00 credited to HSBC Credit Card ending 1234 from A/c XX5678 on 29-Dec-26."
        val parsed = hsbc.parse(ccWithAcSms, "VK-HSBCIN-S", 1L)
        assertNotNull(parsed)
        assertTrue(parsed!!.isFromCard)

        val mandateSms = "UPI AutoPay mandate of INR 499.00 created for Netflix on HSBC A/c XX5678."
        assertNull(hsbc.parse(mandateSms, "VK-HSBCIN-S", 2L))
    }

    @Test
    fun `axis beneficiary neft is debit with beneficiary merchant and no ghost account`() {
        val sms1 = "Your NEFT txn with Ref. No. AXOMB25202001781 for INR 2500.00 is credited to beneficiary Raise Securi, A/c no. XX3883 on 09-09-26 at 01:32:36 IST - Axis Bank"
        val p1 = BankParserFactory.getParsers("AD-AXISBK-S").firstNotNullOfOrNull {
            it.parse(sms1, "AD-AXISBK-S", 1L)
        }
        assertNotNull(p1)
        assertEquals("Axis Bank", p1!!.bankName)
        assertEquals(BigDecimal("2500.00"), p1.amount)
        assertEquals(TransactionType.EXPENSE, p1.type)
        assertEquals("Raise Securi", p1.merchant)
        assertNull(p1.accountLast4)

        val sms2 = "Your NEFT txn with Ref. No. AXOMB25002100121 for INR 3885.00 is credited to beneficiary Shaikh Aasif, A/c no. XX2751 on 07-09-26 at 15:41:42 IST - Axis Bank"
        val p2 = BankParserFactory.getParsers("AX-AXISBK-S").firstNotNullOfOrNull {
            it.parse(sms2, "AX-AXISBK-S", 2L)
        }
        assertNotNull(p2)
        assertEquals(BigDecimal("3885.00"), p2!!.amount)
        assertEquals(TransactionType.EXPENSE, p2.type)
        assertEquals("Shaikh Aasif", p2.merchant)
        assertNull(p2.accountLast4)
    }

    @Test
    fun `revolut and kotak screenshot variants all parse cleanly`() {
        val samples = listOf(
            "JD-REVIN-S" to "₹18 debited on 26 December 2026 4:39 PM IST. Available balance: ₹161. Not you? Contact support in-app or at support-india@revolut.com - Revolut India",
            "JD-REVIN-S" to "₹77 credited to your account via UPI on 29 December 2026 8:50 AM IST from Satadal Mondal. Balance: ₹77 - Revolut India",
            "JD-REVIN-S" to "₹122 credited to your account via UPI on 29 December 2026 4:30 AM IST from Satadal Mondal. Balance: ₹122 - Revolut India",
            "JD-REVIN-S" to "₹314 credited to your account via UPI on 29 December 2026 4:28 AM IST from Satadal Mondal. Balance: ₹314 - Revolut India",
            "JX-REVIN-S" to "₹680 credited to your account via UPI on 29 December 2026 7:04 PM IST from SATADAL MONDAL. Balance: ₹680 - Revolut India",
            "JX-KOTAKD-S" to "Received Rs.889.00 from Satadal Mondal in your Kotak811 a/c XX9636 on 29-Dec-26. UPI ref no. 009043828785. View balance: https://kotk.in/KOTAKD/KB6YyF -Kotak"
        )
        for ((sender, body) in samples) {
            val parsed = BankParserFactory.getParsers(sender).firstNotNullOfOrNull {
                it.parse(body, sender, 1L)
            }
            assertNotNull(parsed, "Failed to parse $sender: $body")
        }
    }
}
