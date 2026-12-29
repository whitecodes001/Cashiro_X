package com.ritesh.cashiro.data.manager

import android.util.Log
import com.ritesh.cashiro.BuildConfig
import com.ritesh.parser.core.ParsedTransaction
import com.ritesh.cashiro.data.database.entity.CardType
import com.ritesh.cashiro.data.database.entity.TransactionEntity
import com.ritesh.cashiro.data.database.entity.TransactionType
import com.ritesh.cashiro.data.mapper.toEntityType
import com.ritesh.cashiro.data.repository.AccountBalanceRepository
import com.ritesh.cashiro.data.repository.CardRepository
import com.ritesh.cashiro.utils.PiiRedactor
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BalanceUpdateProcessor @Inject constructor(
    private val cardRepository: CardRepository,
    private val accountBalanceRepository: AccountBalanceRepository
) {
    companion object {
        private const val TAG = "BalanceUpdateProcessor"
    }

    suspend fun process(
        parsedTransaction: ParsedTransaction,
        entity: TransactionEntity,
        rowId: Long
    ) {
        val parsedAccountLast4 = parsedTransaction.accountLast4?.takeIf { it.isNotBlank() }
        val resolvedAccountLast4 = entity.accountNumber?.takeIf { it.isNotBlank() }
        val fallbackAccountLast4 = resolvedAccountLast4 ?: parsedAccountLast4
        if (fallbackAccountLast4 == null) return

        val isFromCard = parsedTransaction.isFromCard
        val lowerBody = parsedTransaction.smsBody.lowercase()
        val isCreditCardSms = parsedTransaction.type.toEntityType() == TransactionType.CREDIT ||
            lowerBody.contains("credit card") ||
            lowerBody.contains("creditcard") ||
            Regex("""\bcc\s+(?:ending|xx|x*\*?\d|no\.?)""").containsMatchIn(lowerBody) ||
            (parsedTransaction.creditLimit != null && isFromCard)

        val targetAccountLast4: String? = if (isFromCard) {
            var card = cardRepository.getCard(parsedTransaction.bankName, fallbackAccountLast4)

            if (card == null || (isCreditCardSms && card.cardType != CardType.CREDIT)) {
                card = cardRepository.findOrCreateCard(
                    cardLast4 = fallbackAccountLast4,
                    bankName = parsedTransaction.bankName,
                    isCredit = isCreditCardSms
                )
            }

            if (card == null) {
                Log.w(TAG, "Could not create/find card for ${parsedTransaction.bankName}")
                null
            } else {
                cardRepository.updateCardBalance(
                    cardId = card.id,
                    balance = parsedTransaction.balance,
                    source = sanitizeSmsSource(parsedTransaction).take(200),
                    date = LocalDateTime.ofInstant(
                        Instant.ofEpochMilli(parsedTransaction.timestamp),
                        ZoneId.systemDefault()
                    )
                )

                when {
                    card.cardType == CardType.CREDIT -> fallbackAccountLast4
                    card.cardType == CardType.DEBIT && card.accountLast4 != null -> card.accountLast4
                    else -> null
                }
            }
        } else {
            fallbackAccountLast4
        }

        if (targetAccountLast4 != null) {
            val entityType = parsedTransaction.type.toEntityType()
            val isCreditCard = isCreditCardSms ||
                    fallbackAccountLast4.let {
                        cardRepository.getCard(parsedTransaction.bankName, it)?.cardType
                    } == CardType.CREDIT
            val sanitizedSource = sanitizeSmsSource(parsedTransaction)

            if (entityType == TransactionType.TRANSFER &&
                !entity.fromAccount.isNullOrBlank() &&
                !entity.toAccount.isNullOrBlank() &&
                entity.fromAccount != entity.toAccount
            ) {
                val fromAcc = entity.fromAccount
                val toAcc = entity.toAccount
                val isPrimaryFrom = targetAccountLast4 == fromAcc
                val explicitFromBalance = if (isPrimaryFrom) parsedTransaction.balance else null
                val explicitToBalance = if (!isPrimaryFrom) parsedTransaction.balance else null

                accountBalanceRepository.insertTransactionBalance(
                    bankName = parsedTransaction.bankName,
                    accountLast4 = fromAcc,
                    amount = parsedTransaction.amount,
                    transactionType = entityType,
                    explicitBalance = explicitFromBalance,
                    timestamp = entity.dateTime,
                    transactionId = if (rowId != -1L) rowId else null,
                    creditLimit = null,
                    isCreditCard = false,
                    smsSource = sanitizedSource,
                    currency = parsedTransaction.currency,
                    isTransferOutgoing = true
                )
                accountBalanceRepository.insertTransactionBalance(
                    bankName = parsedTransaction.bankName,
                    accountLast4 = toAcc,
                    amount = parsedTransaction.amount,
                    transactionType = entityType,
                    explicitBalance = explicitToBalance,
                    timestamp = entity.dateTime,
                    transactionId = if (rowId != -1L) rowId else null,
                    creditLimit = null,
                    isCreditCard = false,
                    smsSource = sanitizedSource,
                    currency = parsedTransaction.currency,
                    isTransferOutgoing = false
                )
            } else {
                accountBalanceRepository.insertTransactionBalance(
                    bankName = parsedTransaction.bankName,
                    accountLast4 = targetAccountLast4,
                    amount = parsedTransaction.amount,
                    transactionType = entityType,
                    explicitBalance = parsedTransaction.balance,
                    timestamp = entity.dateTime,
                    transactionId = if (rowId != -1L) rowId else null,
                    creditLimit = parsedTransaction.creditLimit,
                    isCreditCard = isCreditCard,
                    smsSource = sanitizedSource,
                    currency = parsedTransaction.currency
                )
            }

            if (BuildConfig.DEBUG) {
                Log.d(TAG, "Saved balance update from SMS transaction")
            }
        }
    }

    private fun sanitizeSmsSource(parsedTransaction: ParsedTransaction): String {
        return PiiRedactor.redact(parsedTransaction.smsBody).take(500)
    }
}
