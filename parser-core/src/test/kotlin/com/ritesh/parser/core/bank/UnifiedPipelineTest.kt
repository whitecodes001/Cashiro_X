package com.ritesh.parser.core.bank

import com.ritesh.parser.core.BankEmailAlertParser
import com.ritesh.parser.core.PspGatewayDetector
import com.ritesh.parser.core.SlotExtractorFallback
import com.ritesh.parser.core.TransactionSource
import com.ritesh.parser.core.TransactionType
import com.ritesh.parser.core.UpiNotificationParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class UnifiedPipelineTest {

    private val now = 1767081600000L

    @Test
    fun `SBM credit card bill payment is INCOME, extracts INR limit, and rejects noise merchant us`() {
        val sms = "Dear Customer, Payment credit received of INR 5081.66 for your SBM novio Credit Card. " +
            "Available Credit Limit is INR 9000.00. Write to us at customercare@sbmbank.co.in for any queries."
        val parsed = SBMBankParser().parse(sms, "JX-SBMBNK-S", now)
        assertNotNull(parsed)
        assertEquals(TransactionType.INCOME, parsed!!.type)
        assertEquals(BigDecimal("5081.66"), parsed.amount)
        assertEquals(BigDecimal("9000.00"), parsed.creditLimit)
        assertEquals("Credit Card Bill Payment", parsed.merchant)
        assertTrue(parsed.isFromCard)
    }

    @Test
    fun `Slice bank account UPI debit is EXPENSE not CREDIT`() {
        val sms = "Rs. 8 sent from a/c xx1466 on 28-12-25 to TEA SHOP via UPI Ref 536212345678 - slice(NESFB)"
        val parsed = SliceParser().parse(sms, "VK-SLICEB-S", now)
        assertNotNull(parsed)
        assertEquals(TransactionType.EXPENSE, parsed!!.type)
        assertEquals(BigDecimal("8"), parsed.amount)
        assertEquals("1466", parsed.accountLast4)
        assertFalse(parsed.isFromCard)
    }

    @Test
    fun `AU credit card bill payment is INCOME`() {
        val sms = "Payment of INR 2500.00 received towards your AU Bank Credit Card ending 4321. Available Credit Limit is INR 45000.00."
        val parsed = AUBankParser().parse(sms, "JD-AUBANK-S", now)
        assertNotNull(parsed)
        assertEquals(TransactionType.INCOME, parsed!!.type)
        assertEquals(BigDecimal("2500.00"), parsed.amount)
        assertEquals(BigDecimal("45000.00"), parsed.creditLimit)
    }

    @Test
    fun `HSBC credit card payment is INCOME not CREDIT`() {
        val sms = "Dear Customer, payment received of INR 4000.00 for your HSBC Credit Card xxxx1122. Thank you."
        val parsed = HSBCBankParser().parse(sms, "AD-HSBCIN-S", now)
        assertNotNull(parsed)
        assertEquals(TransactionType.INCOME, parsed!!.type)
        assertEquals(BigDecimal("4000.00"), parsed.amount)
    }

    @Test
    fun `HSBC unpadded account suffix preserves 006 instead of padding to 0006`() {
        val sms = "INR 100.00 is paid from A/c 074-260***-006 to Swiggy on 09-09-2025 with ref 123456789012. Your Avl Bal is INR 5000.00"
        val parsed = HSBCBankParser().parse(sms, "AD-HSBCIN-S", now)
        assertNotNull(parsed)
        assertEquals("006", parsed!!.accountLast4)
        assertEquals(TransactionType.EXPENSE, parsed.type)
    }

    @Test
    fun `HSBC outgoing NEFT to BARB beneficiary is EXPENSE with clean merchant and no ghost account`() {
        val sms = "Dear HSBC Customer, your NEFT transaction with reference number HSBCN25274149700 for INR 4,575.00 " +
            "has been credited to the BARB A/c XXXXXXXXXX5943 of SATADAL MONDAL on 09-09-2025 at 15:18:06 ."
        val parsed = HSBCBankParser().parse(sms, "AD-HSBCIN-S", now)
        assertNotNull(parsed)
        assertEquals(TransactionType.EXPENSE, parsed!!.type)
        assertEquals(BigDecimal("4575.00"), parsed.amount)
        assertEquals("SATADAL MONDAL", parsed.merchant)
        assertNull(parsed.accountLast4)
    }

    @Test
    fun `Kerala Gramin Bank does not zero-pad 3-digit account suffix`() {
        val sms = "Your a/c no. XXXX321 is debited for Rs.250.00 on 10/10/25 12:00 PM (UPI Ref no 528312345678)-Kerala Gramin Bank"
        val parsed = KeralaGraminBankParser().parse(sms, "VM-KGBANK-S", now)
        assertNotNull(parsed)
        assertEquals("321", parsed!!.accountLast4)
    }

    @Test
    fun `strict direction precedence overrides neutral rail words like transfer and UPI`() {
        assertEquals(
            TransactionType.INCOME,
            SlotExtractorFallback.classifyDirectionStrict("INR 500.00 credited via UPI transfer Ref 123456789012")
        )
        assertEquals(
            TransactionType.EXPENSE,
            SlotExtractorFallback.classifyDirectionStrict("INR 500.00 debited for NEFT transfer Ref 123456789012")
        )
        assertEquals(
            TransactionType.INCOME,
            SlotExtractorFallback.classifyDirectionStrict("Rs 1200 received via IMPS transfer from Alice")
        )
        assertEquals(
            TransactionType.INCOME,
            SlotExtractorFallback.classifyDirectionStrict("Rs 399 refunded to your account via UPI")
        )
    }

    @Test
    fun `PSP gateway detector flags sponsor header and extracts VPA`() {
        assertTrue(PspGatewayDetector.isPspGatewayAlert("VM-SBIUPI-S", "Dear UPI user A/C X6269 debited by 150.00 to shop@oksbi Ref 536299887766"))
        assertEquals("shop@oksbi", PspGatewayDetector.extractVpa("Paid to shop@oksbi via UPI Ref 536299887766"))
        assertFalse(PspGatewayDetector.isPspGatewayAlert("AD-CANBNK-S", "Your A/c XX6269 debited by Rs 150.00 Avl Bal Rs 2000.00"))
    }

    @Test
    fun `slot extractor handles non-standard template`() {
        val slots = SlotExtractorFallback.extract("Alert: INR 749.50 spent via UPI Ref No 536211223344 at Zomato (zomato@icici) A/c XX4821 Avl Bal INR 12340.00")
        assertEquals(BigDecimal("749.50"), slots.amount)
        assertEquals(TransactionType.EXPENSE, slots.direction)
        assertEquals("4821", slots.accountLast4)
        assertEquals("536211223344", slots.utrReference)
        assertEquals(BigDecimal("12340.00"), slots.balance)
        assertEquals("zomato@icici", slots.vpa)
    }

    @Test
    fun `UpiNotificationParser extracts linked bank name, VPA, and UTR`() {
        val parsed = UpiNotificationParser.parse(
            title = "Paid to Chai Point",
            body = "₹120.00 paid from Canara Bank XX6269 to chaipoint@okaxis UPI Ref 536244556677",
            packageName = "com.google.android.apps.nbu.paisa.user",
            defaultBankName = "Google Pay",
            sourceType = TransactionSource.UPI_PUSH,
            timestamp = now
        )
        assertNotNull(parsed)
        assertEquals("Canara Bank", parsed!!.bankName)
        assertEquals("6269", parsed.accountLast4)
        assertEquals("chaipoint@okaxis", parsed.vpa)
        assertEquals("536244556677", parsed.reference)
        assertEquals(TransactionSource.UPI_PUSH, parsed.sourceType)
    }

    @Test
    fun `BankEmailAlertParser parses HTML email with EMAIL_STATEMENT trust tier`() {
        val html = "<html><body><p>Dear Customer, Rs. 1,250.00 has been <b>credited</b> to your A/c XX6269 " +
            "via UPI Ref 536277889900. Avl Bal &#8377; 15,000.00</p></body></html>"
        val parsed = BankEmailAlertParser.parseEmail(
            fromAddress = "alerts@canarabank.com",
            subject = "Transaction Alert",
            rawBody = html,
            timestamp = now
        )
        assertNotNull(parsed)
        assertEquals(TransactionSource.EMAIL_STATEMENT, parsed!!.sourceType)
        assertEquals("Canara Bank", parsed.bankName)
        assertEquals(TransactionType.INCOME, parsed.type)
        assertEquals(BigDecimal("1250.00"), parsed.amount)
        assertEquals("536277889900", parsed.reference)
        assertEquals("6269", parsed.accountLast4)
        assertEquals(BigDecimal("15000.00"), parsed.balance)
    }
}
