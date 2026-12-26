package com.ritesh.parser.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TestSmsFilter {

    @Test
    fun `isTransactionMessage filters out OTPs`() {
        val otpMessages = listOf(
            "<#> 557026 is the One Time Password (OTP) for Phone Verification on NoBroker - World's largest brokerage free platform. A7jPtLVJWz3",
            "Your OTP for ICICI Bank is 1234. Do not share it with anyone.",
            "Verification code: 987654. Valid for 10 mins.",
            "Use 123456 as your one time password for Amazon Pay."
        )

        for (msg in otpMessages) {
            assertFalse(SmsFilter.isTransactionMessage(msg), "Should filter out OTP: $msg")
        }
    }

    @Test
    fun `isTransactionMessage filters out promotional messages`() {
        val promoMessages = listOf(
            "Get up to 50% discount on your next ride. Use code GO50.",
            "Special offer: Open your account and win up to Rs. 1000.",
            "Earn cashback offer on every UPI transaction."
        )

        for (msg in promoMessages) {
            assertFalse(SmsFilter.isTransactionMessage(msg), "Should filter out promo: $msg")
        }
    }

    @Test
    fun `isTransactionMessage filters out payment requests`() {
        val requestMessages = listOf(
            "SENDER NAME has requested Rs. 500 from you. Ignore if already paid.",
            "Payment request for Rs. 1200 is pending. Pay now to avoid late fee.",
            "Collect request of Rs.100 from VPA name@upi"
        )

        for (msg in requestMessages) {
            assertFalse(SmsFilter.isTransactionMessage(msg), "Should filter out request: $msg")
        }
    }

    @Test
    fun `isTransactionMessage accepts real transactions`() {
        val transactions = listOf(
            "Rs.500.00 debited from A/c XX1234. Avl Bal Rs.4500.00 Ref:REF001",
            "Rs.1000.00 credited to A/c XX1234 from SENDER NAME. Ref:TXN123",
            "You have spent Rs.250 at AMAZON via your Credit Card.",
            "ATM withdrawal of Rs.2000 successful for A/c XX5566."
        )

        for (msg in transactions) {
            assertTrue(SmsFilter.isTransactionMessage(msg), "Should accept transaction: $msg")
        }
    }

    @Test
    fun `isTransactionMessage filters out non-debit UPI AutoPay mandates`() {
        val mandateMessages = listOf(
            "Your UPI-Mandate is successfully created towards Google for Rs.1500.00 from A/c No.XXXXXX4356. UMN:1d478c77808c410281f435rer5qwerty6@ybl-PNB",
            "Pre-debit notification: Your A/c XX1234 will be debited with Rs. 649.00 on 03-Oct-25 towards Netflix AutoPay.",
            "Your UPI AutoPay mandate for Rs. 299.00 towards Spotify has been modified.",
            "Your UPI AutoPay mandate for Rs. 499.00 towards YouTube has been approved.",
            "Your AutoPay mandate for Rs. 199.00 has been revoked.",
            "Reminder: AutoPay mandate of Rs. 599.00 towards Amazon Prime is scheduled for 10-Nov-25."
        )

        for (msg in mandateMessages) {
            assertTrue(SmsFilter.isNonDebitMandateNotification(msg), "Should detect non-debit mandate: $msg")
            assertFalse(SmsFilter.isTransactionMessage(msg), "Should filter out non-debit mandate: $msg")
        }
    }

    @Test
    fun `isTransactionMessage accepts actual completed AutoPay debits`() {
        val completedDebits = listOf(
            "Your account has been debited with Rs 649.00 towards Netflix Entertainment Ser for AutoPay MERCHANTMANDATE. RRN 421723106963. Avl Bal Rs 10,000.00-ICICI Bank",
            "Hi, payment of INR 199.00 for Netflix via e-mandate ID: NX789XYZABC on Federal Bank Debit Card 3456 is processed successfully.",
            "Dear Customer, auto pay facility has been successfully activated on your Punjab National Bank Card XX4356 for Rs. 75000.00, from Google Clouds. An initial amount of Rs. 2.00 has been debited from your account."
        )

        for (msg in completedDebits) {
            assertFalse(SmsFilter.isNonDebitMandateNotification(msg), "Should allow completed debit: $msg")
        }
    }

    @Test
    fun `airtel payments bank does not extract phantom accounts from txn ids or helpline`() {
        val parser = com.ritesh.parser.core.bank.AirtelPaymentsBankParser()
        val creditMsg = "Airtel Payments Bank a/c is credited with Rs.20.00. Txn ID: 560992310006. Call 180023400 for help"
        val debitMsg = "Rs. 5.00 debited from Airtel Payments Bank a/c Txn ID 998877665544 Bal:15.56 Call 180023400 for help"

        val parsedCredit = parser.parse(creditMsg, "AD-AIRBNK-S", 0L)
        val parsedDebit = parser.parse(debitMsg, "AD-AIRBNK-S", 0L)

        assertNotNull(parsedCredit)
        assertNull(parsedCredit?.accountLast4, "Should not extract Txn ID/helpline as account")
        assertNotNull(parsedDebit)
        assertNull(parsedDebit?.accountLast4, "Should not extract Txn ID/helpline as account")
        assertFalse(parser.canHandle("AD-AIRBNK-P"), "Should ignore promotional -P sender")
    }

    @Test
    fun `base parser skips recipient accounts and reference numbers`() {
        val parser = object : com.ritesh.parser.core.bank.BankParser() {
            override fun getBankName() = "Test Bank"
            override fun canHandle(sender: String) = true
        }

        val transferToOnly = "Rs. 500.00 transferred to A/c XX9876 on 12-05-25 Ref 432198765432"
        assertNull(parser.parse(transferToOnly, "AD-TESTBK-S", 0L)?.accountLast4)

        val debitFromWithRecipient = "Rs. 500.00 debited from A/c XX1234 and credited to A/c XX9876 Ref 432198765432"
        assertEquals("1234", parser.parse(debitFromWithRecipient, "AD-TESTBK-S", 0L)?.accountLast4)

        val creditToOwn = "Rs. 1000.00 credited to A/c XX1234 from SENDER NAME. Ref:TXN123"
        assertEquals("1234", parser.parse(creditToOwn, "AD-TESTBK-S", 0L)?.accountLast4)

        val depositedIntoOwn = "Rs. 5000.00 deposited into A/c XX1234 on 12-05-25"
        assertEquals("1234", parser.parse(depositedIntoOwn, "AD-TESTBK-S", 0L)?.accountLast4)

        val transferredIntoRecipient = "Rs. 500.00 transferred into A/c XX9876 on 12-05-25"
        assertNull(parser.parse(transferredIntoRecipient, "AD-TESTBK-S", 0L)?.accountLast4)

        val hdfcParser = com.ritesh.parser.core.bank.HDFCBankParser()
        assertEquals(
            "1234",
            hdfcParser.parse("Rs. 500.00 debited from A/c XX1234 and credited to A/c XX9876", "VM-HDFCBK-S", 0L)?.accountLast4
        )
        assertNull(
            hdfcParser.parse("Rs. 500.00 transferred to A/c XX9876 on 12-05-25", "VM-HDFCBK-S", 0L)?.accountLast4
        )

        val sbiParser = com.ritesh.parser.core.bank.SBIBankParser()
        assertNull(
            sbiParser.parse("Rs. 500.00 transferred to A/c XX9876 on 12-05-25", "VM-SBIINB-S", 0L)?.accountLast4
        )

        val iciciParser = com.ritesh.parser.core.bank.ICICIBankParser()
        assertNull(
            iciciParser.parse("Rs. 500.00 transferred to Acct XX9876 on 12-05-25", "AX-ICICIB-S", 0L)?.accountLast4
        )

        val axisParser = com.ritesh.parser.core.bank.AxisBankParser()
        assertNull(
            axisParser.parse("Rs. 500.00 transferred to A/c no. XX9876 on 12-05-25", "AX-AXISBK-S", 0L)?.accountLast4
        )
    }
}
