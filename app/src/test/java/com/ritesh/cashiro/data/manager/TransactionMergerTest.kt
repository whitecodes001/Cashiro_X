package com.ritesh.cashiro.data.manager

import com.ritesh.cashiro.data.database.entity.TransactionEntity
import com.ritesh.cashiro.data.database.entity.TransactionType
import com.ritesh.parser.core.TransactionSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDateTime

class TransactionMergerTest {

    private val baseTime = LocalDateTime.of(2026, 12, 30, 10, 0)

    private fun tx(
        id: Long = 1L,
        amount: String = "500.00",
        merchant: String = "Unknown",
        type: TransactionType = TransactionType.EXPENSE,
        bank: String? = "State Bank of India",
        account: String? = "6269",
        balance: String? = null,
        ref: String? = "536212345678",
        source: TransactionSource = TransactionSource.PSP_GATEWAY,
        confidence: Float = 0.5f,
        vpa: String? = null,
        dateTime: LocalDateTime = baseTime
    ) = TransactionEntity(
        id = id,
        amount = BigDecimal(amount),
        merchantName = merchant,
        category = "Miscellaneous",
        transactionType = type,
        dateTime = dateTime,
        bankName = bank,
        accountNumber = account,
        balanceAfter = balance?.let { BigDecimal(it) },
        transactionHash = "hash-$id",
        reference = ref,
        sourceType = source.name,
        sourceConfidence = confidence,
        counterpartyVpa = vpa
    )

    @Test
    fun `matches same UTR and amount across 24h window even when direction differs`() {
        val psp = tx(id = 1, type = TransactionType.EXPENSE, source = TransactionSource.PSP_GATEWAY, dateTime = baseTime)
        val email = tx(id = 2, type = TransactionType.INCOME, source = TransactionSource.EMAIL_STATEMENT, dateTime = baseTime.plusHours(18))
        val tooLate = tx(id = 3, type = TransactionType.INCOME, source = TransactionSource.EMAIL_STATEMENT, dateTime = baseTime.plusHours(25))

        assertTrue(TransactionDeduplication.isSameUpiTransaction(psp, email))
        assertFalse(TransactionDeduplication.isSameUpiTransaction(psp, tooLate))
    }

    @Test
    fun `native bank SMS overrides inverted PSP direction and bank while preserving VPA and merchant`() {
        val upiPush = tx(
            id = 10,
            merchant = "Swiggy",
            type = TransactionType.EXPENSE,
            bank = "Google Pay",
            account = null,
            balance = null,
            source = TransactionSource.UPI_PUSH,
            confidence = 0.7f,
            vpa = "swiggy@icici"
        )
        val bankSms = tx(
            id = 11,
            merchant = "Unknown",
            type = TransactionType.INCOME,
            bank = "Canara Bank",
            account = "6269",
            balance = "14200.00",
            source = TransactionSource.NATIVE_BANK,
            confidence = 0.95f,
            vpa = null
        )

        val merged = TransactionMerger.merge(upiPush, bankSms)
        assertEquals(10L, merged.id)
        assertEquals("Canara Bank", merged.bankName)
        assertEquals("6269", merged.accountNumber)
        assertEquals(TransactionType.INCOME, merged.transactionType)
        assertEquals(BigDecimal("14200.00"), merged.balanceAfter)
        assertEquals("Swiggy", merged.merchantName)
        assertEquals("swiggy@icici", merged.counterpartyVpa)
        assertEquals(TransactionSource.NATIVE_BANK.name, merged.sourceType)
        assertTrue(TransactionMerger.hasMaterialChanges(upiPush, merged))
    }

    @Test
    fun `email statement overrides native bank SMS as highest trust tier`() {
        val bankSms = tx(
            id = 20,
            merchant = "UPI Transfer",
            type = TransactionType.EXPENSE,
            bank = "State Bank of India",
            account = "9006",
            balance = "1000.00",
            source = TransactionSource.NATIVE_BANK,
            confidence = 0.9f
        )
        val email = tx(
            id = 21,
            merchant = "Amazon India",
            type = TransactionType.EXPENSE,
            bank = "HSBC Bank",
            account = "9006",
            balance = "1000.00",
            source = TransactionSource.EMAIL_STATEMENT,
            confidence = 0.98f,
            vpa = "amazon@apl"
        )

        val merged = TransactionMerger.merge(bankSms, email)
        assertEquals("HSBC Bank", merged.bankName)
        assertEquals("Amazon India", merged.merchantName)
        assertEquals("amazon@apl", merged.counterpartyVpa)
        assertEquals(TransactionSource.EMAIL_STATEMENT.name, merged.sourceType)
    }

    @Test
    fun `hasMaterialChanges returns false when both balanceAfter are null and fields match`() {
        val a = tx(id = 30, merchant = "Coffee", balance = null)
        val b = tx(id = 31, merchant = "Coffee", balance = null)
        val merged = TransactionMerger.merge(a, b)
        assertFalse(TransactionMerger.hasMaterialChanges(a, merged))
    }
}
