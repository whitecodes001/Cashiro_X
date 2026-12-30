package com.ritesh.cashiro.data.manager

import android.util.Log
import com.ritesh.parser.core.ParsedTransaction
import com.ritesh.parser.core.TransactionSource
import com.ritesh.parser.core.bank.BankParserFactory
import com.ritesh.cashiro.data.database.dao.AccountSuffixMappingDao
import com.ritesh.cashiro.data.database.dao.PendingPspTransactionDao
import com.ritesh.cashiro.data.database.entity.AccountSuffixMappingEntity
import com.ritesh.cashiro.data.database.entity.CardType
import com.ritesh.cashiro.data.database.entity.PendingPspTransactionEntity
import com.ritesh.cashiro.data.database.entity.TransactionEntity
import com.ritesh.cashiro.data.mapper.toEntity
import com.ritesh.cashiro.data.repository.AccountBalanceRepository
import com.ritesh.cashiro.data.repository.CardRepository
import com.ritesh.cashiro.data.repository.MerchantMappingRepository
import com.ritesh.cashiro.data.repository.SubscriptionRepository
import com.ritesh.cashiro.data.repository.TransactionRepository
import com.ritesh.cashiro.domain.repository.RuleRepository
import com.ritesh.cashiro.domain.service.RuleEngine
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Shared processor for SMS, notification, email, and CSV transactions.
 */
@Singleton
class SmsTransactionProcessor @Inject constructor(
    private val transactionRepository: TransactionRepository,
    private val accountBalanceRepository: AccountBalanceRepository,
    private val merchantMappingRepository: MerchantMappingRepository,
    private val subscriptionRepository: SubscriptionRepository,
    private val ruleRepository: RuleRepository,
    private val ruleEngine: RuleEngine,
    private val balanceUpdateProcessor: BalanceUpdateProcessor,
    private val cardRepository: CardRepository,
    private val accountSuffixMappingDao: AccountSuffixMappingDao,
    private val pendingPspTransactionDao: PendingPspTransactionDao
) {
    companion object {
        private const val TAG = "SmsTransactionProcessor"
    }

    /**
     * Result of processing a transaction message
     */
    data class ProcessingResult(
        val success: Boolean,
        val transactionId: Long? = null,
        val reason: String? = null
    )

    /**
     * Parses and saves a transaction from an SMS message.
     *
     * @param sender SMS sender address
     * @param body SMS body text
     * @param timestamp SMS timestamp in milliseconds
     * @return ProcessingResult indicating success/failure and transaction ID
     */
    suspend fun processAndSaveTransaction(
        sender: String,
        body: String,
        timestamp: Long
    ): ProcessingResult {
        try {
            // Get all parsers that can handle this sender and let content decide
            val parsers = BankParserFactory.getParsers(sender)
            if (parsers.isEmpty()) return ProcessingResult(
                false,
                reason = "No parser found for sender: $sender"
            )

            // Parse the SMS — try each matching parser in order, return first result
            val parsedTransaction = parsers.firstNotNullOfOrNull { parser ->
                parser.parse(body, sender, timestamp)
            } ?: return ProcessingResult(
                false,
                reason = "Could not parse transaction from SMS"
            )

            Log.d(TAG, "Parsed transaction: ${parsedTransaction.amount} from ${parsedTransaction.bankName}")

            // Save the transaction
            return saveParsedTransaction(parsedTransaction, body)
        } catch (e: Exception) {
            Log.e(TAG, "Error processing SMS", e)
            return ProcessingResult(false, reason = e.message)
        }
    }

    /**
     * Preloaded read-only/append-only cache used during bulk SMS scans so invariant
     * tables (rules, merchant mappings, active subscriptions, account suffixes) are
     * queried once per scan instead of once per transaction.
     */
    data class ScanCache(
        val merchantCategories: Map<String, String>,
        val rulesByType: Map<com.ritesh.cashiro.data.database.entity.TransactionType, List<com.ritesh.cashiro.domain.model.rule.TransactionRule>>,
        val activeSubscriptionsByMerchant: Map<String, List<com.ritesh.cashiro.data.database.entity.SubscriptionEntity>>,
        val knownAccountsByBank: MutableMap<String, MutableSet<String>>,
        val suffixMappings: MutableMap<String, AccountSuffixMappingEntity> = mutableMapOf()
    )

    suspend fun createScanCache(): ScanCache {
        val merchantCategories = merchantMappingRepository.getAllMappingsMap()
        val allActiveRules = ruleRepository.getActiveRules()
        val rulesByType = com.ritesh.cashiro.data.database.entity.TransactionType.entries.associateWith { type ->
            allActiveRules.filter { rule ->
                val hasTypeCondition = rule.conditions.any { it.field == com.ritesh.cashiro.domain.model.rule.TransactionField.TYPE }
                if (!hasTypeCondition) {
                    true
                } else {
                    rule.conditions.any { condition ->
                        condition.field == com.ritesh.cashiro.domain.model.rule.TransactionField.TYPE &&
                            when (condition.operator) {
                                com.ritesh.cashiro.domain.model.rule.ConditionOperator.EQUALS ->
                                    condition.value.equals(type.name, ignoreCase = true)
                                com.ritesh.cashiro.domain.model.rule.ConditionOperator.IN ->
                                    condition.value.split(",").map { it.trim() }.any { it.equals(type.name, ignoreCase = true) }
                                com.ritesh.cashiro.domain.model.rule.ConditionOperator.NOT_EQUALS ->
                                    !condition.value.equals(type.name, ignoreCase = true)
                                com.ritesh.cashiro.domain.model.rule.ConditionOperator.NOT_IN ->
                                    !condition.value.split(",").map { it.trim() }.any { it.equals(type.name, ignoreCase = true) }
                                else -> false
                            }
                    }
                }
            }
        }
        val activeSubsByMerchant = subscriptionRepository.getActiveSubscriptionsList()
            .groupBy { it.merchantName.lowercase() }
        val knownAccounts = accountBalanceRepository.getKnownAccountsByBank()
        val suffixMappings = accountSuffixMappingDao.getAllMappings()
            .associateBy { it.accountSuffix }
            .toMutableMap()
        return ScanCache(
            merchantCategories = merchantCategories,
            rulesByType = rulesByType,
            activeSubscriptionsByMerchant = activeSubsByMerchant,
            knownAccountsByBank = knownAccounts,
            suffixMappings = suffixMappings
        )
    }

    /**
     * One-tap confirmation handler for a queued PSP gateway alert.
     * Permanently caches the suffix-to-bank mapping and ingests the transaction under that bank.
     */
    suspend fun confirmPendingPspTransaction(
        pendingId: Long,
        confirmedBankName: String,
        confirmedLast4: String,
        isCreditCard: Boolean = false
    ): ProcessingResult {
        val pending = pendingPspTransactionDao.getById(pendingId)
            ?: return ProcessingResult(false, reason = "Pending transaction not found")

        accountSuffixMappingDao.upsertMapping(
            AccountSuffixMappingEntity(
                accountSuffix = pending.accountSuffix,
                bankName = confirmedBankName,
                canonicalLast4 = confirmedLast4,
                isCreditCard = isCreditCard
            )
        )
        pendingPspTransactionDao.markResolved(pendingId)

        val parsedType = runCatching {
            com.ritesh.parser.core.TransactionType.valueOf(pending.transactionType)
        }.getOrDefault(com.ritesh.parser.core.TransactionType.EXPENSE)

        val parsed = ParsedTransaction(
            amount = pending.amount,
            type = parsedType,
            merchant = pending.merchantName,
            reference = pending.reference,
            accountLast4 = confirmedLast4,
            balance = null,
            smsBody = pending.rawBody,
            sender = pending.sender,
            timestamp = pending.dateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            bankName = confirmedBankName,
            isFromCard = isCreditCard,
            currency = pending.currency,
            sourceType = TransactionSource.NATIVE_BANK,
            confidence = 0.9f,
            vpa = pending.counterpartyVpa,
            isPspGateway = false
        )
        return saveParsedTransaction(parsed, pending.rawBody)
    }

    /**
     * Saves a parsed transaction to the database with:
     * - Single-CC auto-linking when bank SMS omits card digits
     * - Cross-bank account-suffix-first resolution & permanent cache lookup
     * - PSP Gateway Guard (queues unrecognized suffix alerts instead of phantom accounts)
     * - 24h UTR deduplication & confidence-weighted field-level merging
     * - Merchant mapping, rules, subscriptions, and balance updates
     */
    suspend fun saveParsedTransaction(
        parsedTransaction: ParsedTransaction,
        smsBody: String,
        scanCache: ScanCache? = null
    ): ProcessingResult {
        return try {
            var entity = parsedTransaction.toEntity()

            // 1. Check exact hash duplicate / previously deleted
            val existingByHash = transactionRepository.getTransactionByHash(entity.transactionHash)
            if (existingByHash != null) {
                when (TransactionDeduplication.checkHash(existingByHash)) {
                    DedupResult.PreviouslyDeleted -> {
                        Log.d(TAG, "Skipping previously deleted transaction with hash: ${entity.transactionHash}")
                        return ProcessingResult(false, reason = "Transaction was previously deleted")
                    }
                    DedupResult.HashDuplicate -> {
                        Log.d(TAG, "Transaction already exists: ${entity.transactionHash}")
                        return ProcessingResult(false, reason = "Duplicate transaction")
                    }
                    else -> {}
                }
            }

            // 2. Auto-link credit card bill payments / CC alerts when bank SMS omits card digits
            //    and the bank has exactly 1 active credit card (fixes SBM/all Indian CCs).
            val lowerBody = smsBody.lowercase()
            val isCreditCardContext = parsedTransaction.isFromCard &&
                (lowerBody.contains("credit card") || lowerBody.contains("creditcard") ||
                    parsedTransaction.creditLimit != null ||
                    Regex("""\bcc\s+(?:ending|xx|x*\*?\d|no\.?)""").containsMatchIn(lowerBody))
            if (isCreditCardContext && entity.accountNumber.isNullOrBlank() && !entity.bankName.isNullOrBlank()) {
                val activeCreditCards = cardRepository.getBankCards(entity.bankName!!, CardType.CREDIT)
                    .filter { it.isActive }
                if (activeCreditCards.size == 1) {
                    val linkedLast4 = activeCreditCards.first().cardLast4
                    Log.d(TAG, "Auto-linked CC alert for ${entity.bankName} to sole active card ****$linkedLast4")
                    entity = entity.copy(accountNumber = linkedLast4)
                }
            }

            // 3. Account-suffix-first resolution (cached mapping -> unique cross-bank match)
            var suffixResolvedToKnownAccount = false
            val rawSuffix = entity.accountNumber
            if (!rawSuffix.isNullOrBlank()) {
                val cachedMapping = if (scanCache != null) {
                    scanCache.suffixMappings[rawSuffix]
                } else {
                    accountSuffixMappingDao.getMapping(rawSuffix)
                }
                if (cachedMapping != null) {
                    entity = entity.copy(
                        bankName = cachedMapping.bankName,
                        accountNumber = cachedMapping.canonicalLast4
                    )
                    suffixResolvedToKnownAccount = true
                } else {
                    val uniqueMatch = accountBalanceRepository.findUniqueAccountBySuffix(
                        rawSuffix,
                        scanCache?.knownAccountsByBank
                    )
                    if (uniqueMatch != null) {
                        val (resolvedBank, resolvedLast4) = uniqueMatch
                        if (!resolvedBank.equals(entity.bankName, ignoreCase = true) || parsedTransaction.isPspGateway) {
                            Log.d(TAG, "Suffix-first routed ****$rawSuffix from ${entity.bankName} -> $resolvedBank ****$resolvedLast4")
                        }
                        entity = entity.copy(
                            bankName = resolvedBank,
                            accountNumber = resolvedLast4
                        )
                        suffixResolvedToKnownAccount = true
                    }
                }
            }

            // 4. 24h UTR deduplication with confidence-weighted field-level merge
            if (TransactionDeduplication.hasUpiReference(entity)) {
                val windowStart = entity.dateTime.minus(TransactionDeduplication.UPI_DUPLICATE_WINDOW)
                val windowEnd = entity.dateTime.plus(TransactionDeduplication.UPI_DUPLICATE_WINDOW)
                val upiCandidates = transactionRepository.getTransactionsByReferenceAndAmountAnyType(
                    reference = entity.reference!!,
                    amount = entity.amount,
                    startDate = windowStart,
                    endDate = windowEnd
                )
                val matchingExisting = upiCandidates.firstOrNull { existing ->
                    TransactionDeduplication.isSameUpiTransaction(existing, entity)
                }
                if (matchingExisting != null) {
                    val merged = TransactionMerger.merge(matchingExisting, entity)
                    return if (TransactionMerger.hasMaterialChanges(matchingExisting, merged)) {
                        Log.d(
                            TAG,
                            "Merged UTR ${entity.reference} (${matchingExisting.sourceType} + ${entity.sourceType}) -> ${merged.bankName} ${merged.transactionType}"
                        )
                        transactionRepository.updateTransaction(merged)
                        val needsBalanceRefresh =
                            matchingExisting.transactionType != merged.transactionType ||
                                matchingExisting.bankName != merged.bankName ||
                                matchingExisting.accountNumber != merged.accountNumber ||
                                matchingExisting.balanceAfter?.compareTo(merged.balanceAfter ?: java.math.BigDecimal.ZERO) != 0 &&
                                merged.balanceAfter != null
                        if (needsBalanceRefresh) {
                            accountBalanceRepository.deleteBalancesByTransactionId(merged.id)
                            balanceUpdateProcessor.process(parsedTransaction, merged, merged.id)
                        }
                        ProcessingResult(true, transactionId = merged.id, reason = "Merged with existing UTR record")
                    } else {
                        Log.d(TAG, "UPI duplicate transaction detected for reference: ${entity.reference}")
                        ProcessingResult(false, reason = "UPI duplicate transaction")
                    }
                }
            }

            // 5. PSP Gateway Guard: queue unrecognized-suffix alerts instead of creating phantom accounts
            if (parsedTransaction.isPspGateway &&
                !entity.accountNumber.isNullOrBlank() &&
                !suffixResolvedToKnownAccount
            ) {
                val queuedId = pendingPspTransactionDao.insertPending(
                    PendingPspTransactionEntity(
                        amount = entity.amount,
                        merchantName = entity.merchantName,
                        transactionType = entity.transactionType.name,
                        dateTime = entity.dateTime,
                        sender = entity.smsSender ?: parsedTransaction.sender,
                        rawBody = smsBody,
                        suggestedBankName = entity.bankName ?: parsedTransaction.bankName,
                        accountSuffix = entity.accountNumber!!,
                        reference = entity.reference,
                        counterpartyVpa = entity.counterpartyVpa,
                        currency = entity.currency,
                        transactionHash = entity.transactionHash
                    )
                )
                Log.d(TAG, "Queued PSP gateway alert for suffix ****${entity.accountNumber} (pendingId=$queuedId)")
                return ProcessingResult(false, reason = "Queued for PSP bank confirmation")
            }

            // 6. Check for custom merchant mapping
            val customCategory = if (scanCache != null) {
                scanCache.merchantCategories[entity.merchantName]
            } else {
                merchantMappingRepository.getCategoryForMerchant(entity.merchantName)
            }
            val entityWithMapping = if (customCategory != null) {
                Log.d(TAG, "Found custom category mapping: ${entity.merchantName} -> $customCategory")
                entity.copy(category = customCategory)
            } else {
                entity
            }

            // 7. Apply rule engine to the transaction
            val activeRules = if (scanCache != null) {
                scanCache.rulesByType[entityWithMapping.transactionType].orEmpty()
            } else {
                ruleRepository.getActiveRulesByType(entityWithMapping.transactionType)
            }

            val blockingRule = if (activeRules.isEmpty()) null else ruleEngine.shouldBlockTransaction(
                entityWithMapping,
                smsBody,
                activeRules
            )

            if (blockingRule != null) {
                Log.d(TAG, "Transaction blocked by rule: ${blockingRule.name}")
                return ProcessingResult(false, reason = "Blocked by rule: ${blockingRule.name}")
            }

            val (entityWithRules, ruleApplications) = if (activeRules.isEmpty()) {
                entityWithMapping to emptyList()
            } else {
                ruleEngine.evaluateRules(
                    entityWithMapping,
                    smsBody,
                    activeRules
                )
            }

            if (ruleApplications.isNotEmpty()) {
                Log.d(TAG, "Applied ${ruleApplications.size} rules to transaction")
            }

            // 8. Check if this transaction matches an active subscription
            val matchedSubscription = if (scanCache != null) {
                scanCache.activeSubscriptionsByMerchant[entityWithRules.merchantName.lowercase()]
                    ?.firstOrNull { sub ->
                        val tolerance = sub.amount.multiply(java.math.BigDecimal("0.05"))
                        sub.amount.subtract(entityWithRules.amount).abs() <= tolerance
                    }
            } else {
                subscriptionRepository.matchTransactionToSubscription(
                    entityWithRules.merchantName,
                    entityWithRules.amount
                )
            }

            val finalEntity = if (matchedSubscription != null) {
                Log.d(TAG, "Transaction matched to active subscription: ${matchedSubscription.merchantName}")
                subscriptionRepository.updateNextPaymentDateAfterCharge(
                    matchedSubscription.id,
                    entityWithRules.dateTime.toLocalDate()
                )
                entityWithRules.copy(isRecurring = true)
            } else {
                entityWithRules
            }
            val finalEntityForInsert = accountBalanceRepository.resolveEntityAccountNumber(
                finalEntity,
                parsedTransaction,
                scanCache?.knownAccountsByBank
            )

            val rowId = transactionRepository.insertTransaction(finalEntityForInsert)
            if (rowId != -1L) {
                Log.d(TAG, "Saved new transaction with ID: $rowId${if (finalEntityForInsert.isRecurring) " (Recurring)" else ""}")

                if (ruleApplications.isNotEmpty()) {
                    val applicationsWithId = ruleApplications.map {
                        it.copy(transactionId = rowId.toString())
                    }
                    ruleRepository.saveRuleApplications(applicationsWithId)
                }

                balanceUpdateProcessor.process(parsedTransaction, finalEntityForInsert, rowId)

                return ProcessingResult(true, transactionId = rowId)
            } else {
                Log.d(TAG, "Transaction already exists (duplicate): ${entity.transactionHash}")
                return ProcessingResult(false, reason = "Duplicate transaction")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error saving transaction: ${e.message}")
            return ProcessingResult(false, reason = e.message)
        }
    }
}
