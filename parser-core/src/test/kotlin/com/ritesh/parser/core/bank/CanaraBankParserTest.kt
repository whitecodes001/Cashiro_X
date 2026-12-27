package com.ritesh.parser.core.bank

import com.ritesh.parser.core.TransactionType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class CanaraBankParserTest {

    private val parser = CanaraBankParser()

    @Test
    fun `canara NEFT credit extracts XXX269, sender merchant, UTR, and balance`() {
        val sms = "An amount of INR 400.00 has been credited to XXX269 on 07/12/2026 towards NEFT by Sender RAISE SECURITIES PRIVATE LIMIT, IFSC ICIC0099999, Sender A/c XXXXFTPL, ICICI BANK LIMITED, CASH MANAG, UTR IN22634149838497, Total Avail. Bal INR 627.82- Canara Bank"
        val parsed = parser.parse(sms, "AX-CANBNK-S", 0L)

        assertNotNull(parsed)
        assertEquals(BigDecimal("400.00"), parsed?.amount)
        assertEquals(TransactionType.INCOME, parsed?.type)
        assertEquals("269", parsed?.accountLast4)
        assertEquals("RAISE SECURITIES PRIVATE LIMIT", parsed?.merchant)
        assertEquals("IN22634149838497", parsed?.reference)
        assertEquals(BigDecimal("627.82"), parsed?.balance)
    }

    @Test
    fun `canara NEFT debit ignores Benf Ac 3883 and uses own XXX269 account`() {
        val sms = "An amount of INR 200.00 has been debited to XXX269 on 04/12/2026 towards NEFT fvg Benf RAISE SECURITIES, IFSC UTIB0CCH274, Benf A/c XXXX3883, AXIS BANK, CENTRALISED COLLECT, UTR CNRBH00180398995. Total Avail. Bal INR 67.82. Dial 1930 to report cyber fraud - Canara Bank"
        val parsed = parser.parse(sms, "AX-CANBNK-S", 0L)

        assertNotNull(parsed)
        assertEquals(BigDecimal("200.00"), parsed?.amount)
        assertEquals(TransactionType.EXPENSE, parsed?.type)
        assertEquals("269", parsed?.accountLast4)
        assertEquals("RAISE SECURITIES", parsed?.merchant)
        assertEquals("CNRBH00180398995", parsed?.reference)
        assertEquals(BigDecimal("67.82"), parsed?.balance)
    }

    @Test
    fun `canara Digital Rupee credit maps to eINR wallet`() {
        val sms = "Your Digital Rupee wallet XXXXXXd5a6f1 is credited with INR5632.00 on 10-12-26 from XXXXXXHVXM2n. eINR:867547747327 - Canara Bank."
        val parsed = parser.parse(sms, "AX-CANBNK-S", 0L)

        assertNotNull(parsed)
        assertEquals(BigDecimal("5632.00"), parsed?.amount)
        assertEquals(TransactionType.INCOME, parsed?.type)
        assertEquals("eINR", parsed?.accountLast4)
        assertEquals("Digital Rupee (eINR)", parsed?.merchant)
        assertEquals("867547747327", parsed?.reference)
    }

    @Test
    fun `canara Digital Rupee unload maps as TRANSFER from eINR to 6269`() {
        val sms = "Your Digital Rupee wallet XXXXXXd5a6f1 unloaded with INR 5632.00 tokens. Bank Ac XXXXXX6269 credited. Call 18001030 for disputes. - Canara Bank."
        val parsed = parser.parse(sms, "AX-CANBNK-S", 0L)

        assertNotNull(parsed)
        assertEquals(BigDecimal("5632.00"), parsed?.amount)
        assertEquals(TransactionType.TRANSFER, parsed?.type)
        assertEquals("6269", parsed?.accountLast4)
        assertEquals("eINR", parsed?.fromAccount)
        assertEquals("6269", parsed?.toAccount)
        assertEquals("Digital Rupee Unload", parsed?.merchant)
    }

    @Test
    fun `global BankParser handles Digital Rupee load, unload, and Benf or Sender rejection for all banks`() {
        val genericParser = object : BankParser() {
            override fun getBankName() = "Other Bank"
            override fun canHandle(sender: String) = true
        }

        val loadSms = "Your Digital Rupee wallet XXXXXXa1b2c3 loaded with INR 500.00 tokens. Bank Ac XXXXXX4321 debited. eINR:998877665544"
        val loaded = genericParser.parse(loadSms, "AD-OTHRBK-S", 0L)
        assertNotNull(loaded)
        assertEquals(TransactionType.TRANSFER, loaded?.type)
        assertEquals("4321", loaded?.accountLast4)
        assertEquals("4321", loaded?.fromAccount)
        assertEquals("eINR", loaded?.toAccount)
        assertEquals("Digital Rupee Load", loaded?.merchant)
        assertEquals("998877665544", loaded?.reference)

        val benfOnly = "INR 200.00 debited towards NEFT fvg Benf ACME, Benf A/c XXXX3883, UTR ABC123"
        assertNull(genericParser.parse(benfOnly, "AD-OTHRBK-S", 0L)?.accountLast4)

        val senderOnly = "INR 400.00 credited towards NEFT by Sender ACME, Sender A/c XXXX1122, UTR XYZ789"
        assertNull(genericParser.parse(senderOnly, "AD-OTHRBK-S", 0L)?.accountLast4)

        val directDebit = "INR 200.00 debited to XXX269 towards NEFT fvg Benf ACME, Benf A/c XXXX3883"
        assertEquals("269", genericParser.parse(directDebit, "AD-OTHRBK-S", 0L)?.accountLast4)

        val outgoingWithCredit = "INR 500.00 debited from A/c XX1234 and credited to XXX9876"
        assertEquals("1234", genericParser.parse(outgoingWithCredit, "AD-OTHRBK-S", 0L)?.accountLast4)

        val iciciUnload = ICICIBankParser().parse(
            "Your Digital Rupee wallet XXXXXXa1b2c3 unloaded with INR 250.00 tokens. Bank Ac XXXXXX4321 credited.",
            "AX-ICICIB-S",
            0L
        )
        assertNotNull(iciciUnload)
        assertEquals(TransactionType.TRANSFER, iciciUnload?.type)
        assertEquals("eINR", iciciUnload?.fromAccount)
        assertEquals("4321", iciciUnload?.toAccount)
    }
}
