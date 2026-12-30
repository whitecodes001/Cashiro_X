package com.ritesh.cashiro.data.repository

import android.content.Context
import com.ritesh.cashiro.data.database.dao.AccountBalanceDao
import com.ritesh.cashiro.data.database.entity.AccountBalanceEntity
import com.ritesh.cashiro.data.database.entity.TransactionType
import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal
import java.time.LocalDateTime
import com.ritesh.cashiro.data.database.entity.TransactionEntity
import com.ritesh.parser.core.ParsedTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import com.ritesh.cashiro.utils.IconResolutionUtils
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AccountBalanceRepository @Inject constructor(
    private val accountBalanceDao: AccountBalanceDao,
    @ApplicationContext private val context: Context
) {
    suspend fun insertBalance(balance: AccountBalanceEntity): Long {
        val balanceWithIconName = if (balance.iconName.isEmpty() && balance.iconResId != 0) {
            balance.copy(iconName = IconResolutionUtils.resIdToName(context, balance.iconResId))
        } else {
            balance
        }
        return accountBalanceDao.insertBalance(balanceWithIconName)
    }
    
    suspend fun getLatestBalance(bankName: String, accountLast4: String): AccountBalanceEntity? {
        return accountBalanceDao.getLatestBalance(bankName, accountLast4)
    }

    suspend fun getLatestBalanceOnOrBefore(
        bankName: String,
        accountLast4: String,
        timestamp: LocalDateTime
    ): AccountBalanceEntity? {
        return accountBalanceDao.getLatestBalanceOnOrBefore(bankName, accountLast4, timestamp)
    }

    suspend fun getKnownAccountsByBank(): MutableMap<String, MutableSet<String>> {
        val map = mutableMapOf<String, MutableSet<String>>()
        for (pair in accountBalanceDao.getAllBankAccountPairs()) {
            map.getOrPut(pair.bankName) { mutableSetOf() }.add(pair.accountLast4)
        }
        return map
    }

    suspend fun resolveAccountLast4(
        bankName: String,
        accountLast4: String,
        knownAccounts: MutableMap<String, MutableSet<String>>? = null
    ): String {
        if (accountLast4.isBlank()) {
            return accountLast4
        }

        if (!accountLast4.all { it.isDigit() }) {
            return accountLast4
        }

        if (accountLast4.length >= 4) {
            val fullLast4 = accountLast4.takeLast(4)
            val suffix3 = fullLast4.takeLast(3)
            if (knownAccounts != null) {
                val bankSet = knownAccounts.getOrPut(bankName) { mutableSetOf() }
                if (bankSet.contains(suffix3)) {
                    val existingFullMatches = bankSet.filter { it.length >= 4 && it.endsWith(suffix3) }
                    if (existingFullMatches.isEmpty() || existingFullMatches == listOf(fullLast4)) {
                        accountBalanceDao.mergeShortAccountIntoFull(bankName, suffix3, fullLast4)
                        bankSet.remove(suffix3)
                    }
                }
                bankSet.add(fullLast4)
                return fullLast4
            }
            if (accountBalanceDao.hasAccountLast4(bankName, suffix3)) {
                val existingFullMatches = accountBalanceDao.getAccountLast4sEndingWith(bankName, suffix3)
                // Merge only if no other 4-digit account shares this 3-digit suffix
                if (existingFullMatches.isEmpty() || existingFullMatches == listOf(fullLast4)) {
                    accountBalanceDao.mergeShortAccountIntoFull(bankName, suffix3, fullLast4)
                }
            }
            return fullLast4
        }

        val matches = if (knownAccounts != null) {
            knownAccounts[bankName]?.filter { it.length >= 4 && it.endsWith(accountLast4) } ?: emptyList()
        } else {
            accountBalanceDao.getAccountLast4sEndingWith(bankName, accountLast4)
        }
        val resolved = if (matches.size == 1) matches.first() else accountLast4
        knownAccounts?.getOrPut(bankName) { mutableSetOf() }?.add(resolved)
        return resolved
    }

    suspend fun resolveEntityAccountNumber(
        entity: TransactionEntity,
        parsedTransaction: ParsedTransaction,
        knownAccounts: MutableMap<String, MutableSet<String>>? = null
    ): TransactionEntity {
        if (!parsedTransaction.isFromCard && entity.bankName != null && entity.accountNumber != null) {
            return entity.copy(
                accountNumber = resolveAccountLast4(entity.bankName, entity.accountNumber, knownAccounts)
            )
        }
        return entity
    }

    /**
     * Resolves a masked account suffix (3 or 4 digits) across ALL banks in the user's Accounts table.
     * Returns `(bankName, canonicalLast4)` ONLY when there is a single unambiguous match.
     */
    suspend fun findUniqueAccountBySuffix(
        rawSuffix: String,
        knownAccounts: Map<String, Set<String>>? = null
    ): Pair<String, String>? {
        val digits = rawSuffix.filter { it.isDigit() }
        if (digits.length < 3) return null

        val allByBank = knownAccounts ?: getKnownAccountsByBank()
        val matches = mutableListOf<Pair<String, String>>()
        for ((bank, accounts) in allByBank) {
            for (acc in accounts) {
                val accDigits = acc.filter { it.isDigit() }
                if (accDigits.isEmpty()) continue
                val isMatch = accDigits == digits ||
                    (digits.length >= 4 && accDigits.length >= 4 && accDigits.takeLast(4) == digits.takeLast(4)) ||
                    (digits.length == 3 && accDigits.length >= 4 && accDigits.endsWith(digits)) ||
                    (accDigits.length == 3 && digits.length >= 4 && digits.endsWith(accDigits))
                if (isMatch) {
                    val canonical = if (digits.length >= 4 && accDigits.length == 3) digits.takeLast(4) else acc
                    matches.add(bank to canonical)
                }
            }
        }
        val distinct = matches.distinctBy { "${it.first}:${it.second.takeLast(4)}" }
        return if (distinct.size == 1) distinct.first() else null
    }

    fun getLatestBalanceFlow(bankName: String, accountLast4: String): Flow<AccountBalanceEntity?> {
        return accountBalanceDao.getLatestBalanceFlow(bankName, accountLast4)
    }
    
    fun getAllLatestBalances(): Flow<List<AccountBalanceEntity>> {
        return accountBalanceDao.getAllLatestBalances()
    }
    
    fun getTotalBalance(): Flow<BigDecimal?> {
        return accountBalanceDao.getTotalBalance()
    }
    
    fun getBalanceHistory(
        bankName: String,
        accountLast4: String,
        startDate: LocalDateTime,
        endDate: LocalDateTime
    ): Flow<List<AccountBalanceEntity>> {
        return accountBalanceDao.getBalanceHistory(bankName, accountLast4, startDate, endDate)
    }
    
    fun getAccountCount(): Flow<Int> {
        return accountBalanceDao.getAccountCount()
    }
    
    suspend fun deleteOldBalances(beforeDate: LocalDateTime): Int {
        return accountBalanceDao.deleteOldBalances(beforeDate)
    }
    
    suspend fun updateBalance(balance: AccountBalanceEntity) {
        accountBalanceDao.updateBalance(balance)
    }
    
    fun getAllBalances(): Flow<List<AccountBalanceEntity>> {
        return accountBalanceDao.getAllBalances()
    }

    suspend fun deleteBalance(balance: AccountBalanceEntity) {
        accountBalanceDao.deleteBalance(balance)
    }

    suspend fun insertBalanceFromTransaction(
        bankName: String?,
        accountLast4: String?,
        balance: BigDecimal?,
        creditLimit: BigDecimal? = null,
        timestamp: LocalDateTime,
        transactionId: Long?,
        isCreditCard: Boolean = false
    ) {
        if (bankName != null && accountLast4 != null && (balance != null || creditLimit != null)) {
            val latest = getLatestBalance(bankName, accountLast4)
            val balanceEntity = AccountBalanceEntity(
                bankName = bankName,
                accountLast4 = accountLast4,
                balance = balance ?: BigDecimal.ZERO,
                timestamp = timestamp,
                transactionId = transactionId,
                creditLimit = creditLimit ?: latest?.creditLimit,
                isCreditCard = isCreditCard || (latest?.isCreditCard ?: false),
                iconResId = latest?.iconResId ?: 0,
                iconName = latest?.iconName ?: "",
                isWallet = latest?.isWallet ?: false,
                color = latest?.color ?: "#33B5E5"
            )
            insertBalance(balanceEntity)
        }
    }

    /**
     * Inserts a balance entry linked to a transaction, and sequentially recalculates succeeding balances.
     *
     * @param bankName The name of the bank.
     * @param accountLast4 The last 4 digits of the account number.
     * @param amount The transaction amount.
     * @param transactionType The transaction type.
     * @param explicitBalance The bank-reported explicit balance (if any).
     * @param timestamp The transaction timestamp.
     * @param transactionId The associated transaction ID.
     * @param creditLimit Optionally, a custom credit limit parsed from SMS.
     * @param isCreditCard Whether this account is a credit card.
     * @param smsSource Sanitized SMS snippet source.
     * @param currency The transaction currency.
     * @return The ID of the inserted balance record.
     */
    suspend fun insertTransactionBalance(
        bankName: String,
        accountLast4: String,
        amount: BigDecimal,
        transactionType: TransactionType,
        explicitBalance: BigDecimal?,
        timestamp: LocalDateTime,
        transactionId: Long?,
        creditLimit: BigDecimal?,
        isCreditCard: Boolean,
        smsSource: String?,
        currency: String,
        isTransferOutgoing: Boolean? = null
    ): Long {
        return accountBalanceDao.insertTransactionBalance(
            bankName = bankName,
            accountLast4 = accountLast4,
            amount = amount,
            transactionType = transactionType,
            explicitBalance = explicitBalance,
            timestamp = timestamp,
            transactionId = transactionId,
            creditLimit = creditLimit,
            isCreditCard = isCreditCard,
            smsSource = smsSource,
            currency = currency,
            isTransferOutgoing = isTransferOutgoing
        )
    }

    suspend fun deleteBalancesByTransactionId(transactionId: Long) {
        accountBalanceDao.deleteBalancesByTransactionId(transactionId)
    }

    suspend fun deleteOrphanedBlankAccounts(): Int {
        return accountBalanceDao.deleteOrphanedBlankAccounts()
    }


    suspend fun insertBalanceUpdate(
        bankName: String,
        accountLast4: String,
        balance: BigDecimal,
        timestamp: LocalDateTime,
        smsSource: String? = null,
        sourceType: String? = null,
        currency: String = "INR",
        isCreditCard: Boolean = false
    ): Long {
        if (accountLast4.isBlank()) return -1L
        val latest = getLatestBalance(bankName, accountLast4)
        val balanceEntity = AccountBalanceEntity(
            bankName = bankName,
            accountLast4 = accountLast4,
            balance = balance,
            timestamp = timestamp,
            transactionId = null,
            smsSource = smsSource?.take(500),  // Limit to 500 chars
            sourceType = sourceType,
            currency = currency,
            iconResId = latest?.iconResId ?: 0,
            iconName = latest?.iconName ?: "",
            isWallet = latest?.isWallet ?: false,
            isCreditCard = isCreditCard || (latest?.isCreditCard ?: false),
            creditLimit = latest?.creditLimit,
            color = latest?.color ?: "#33B5E5"
        )
        return insertBalance(balanceEntity)
    }
    
    suspend fun getBalanceHistoryForAccount(bankName: String, accountLast4: String): List<AccountBalanceEntity> {
        return accountBalanceDao.getBalanceHistoryForAccount(bankName, accountLast4)
    }
    
    suspend fun deleteBalanceById(id: Long) {
        accountBalanceDao.deleteBalanceById(id)
    }
    
    suspend fun updateBalanceById(id: Long, newBalance: BigDecimal) {
        accountBalanceDao.updateBalanceById(id, newBalance)
    }
    
    suspend fun getBalanceCountForAccount(bankName: String, accountLast4: String): Int {
        return accountBalanceDao.getBalanceCountForAccount(bankName, accountLast4)
    }

    suspend fun deleteAccount(bankName: String, accountLast4: String): Int {
        return accountBalanceDao.deleteAccount(bankName, accountLast4)
    }

    suspend fun updateAccountBankName(oldBankName: String, accountLast4: String, newBankName: String): Int {
        return accountBalanceDao.updateAccountBankName(oldBankName, accountLast4, newBankName)
    }

    suspend fun deleteAllBalances() {
        accountBalanceDao.deleteAllBalances()
    }

    suspend fun deleteSampleBalances() {
        accountBalanceDao.deleteSampleBalances()
    }

    suspend fun getAccountByLast4(accountLast4: String): AccountBalanceEntity? {
        return accountBalanceDao.getAccountByLast4(accountLast4)
    }

    suspend fun getBalanceByTransactionId(transactionId: Long): AccountBalanceEntity? {
        return accountBalanceDao.getBalanceByTransactionId(transactionId)
    }

    suspend fun getBalanceById(id: Long): AccountBalanceEntity? {
        return accountBalanceDao.getBalanceById(id)
    }

    suspend fun recalculateBalancesAfter(
        bankName: String,
        accountLast4: String,
        timestamp: LocalDateTime,
        startingBalance: BigDecimal
    ) {
        accountBalanceDao.recalculateBalancesAfter(bankName, accountLast4, timestamp, startingBalance)
    }
}
