package com.ritesh.cashiro.data.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.math.BigDecimal
import java.time.LocalDateTime

/**
 * Queue of PSP/sponsor gateway alerts whose masked account suffix did not match
 * any existing account or cached suffix mapping. Awaits one-tap user confirmation
 * instead of auto-creating a phantom bank account.
 */
@Entity(
    tableName = "pending_psp_transactions",
    indices = [Index(value = ["transaction_hash"], unique = true)]
)
data class PendingPspTransactionEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "id")
    val id: Long = 0,
    @ColumnInfo(name = "amount")
    val amount: BigDecimal,
    @ColumnInfo(name = "merchant_name")
    val merchantName: String,
    @ColumnInfo(name = "transaction_type")
    val transactionType: String,
    @ColumnInfo(name = "date_time")
    val dateTime: LocalDateTime,
    @ColumnInfo(name = "sender")
    val sender: String,
    @ColumnInfo(name = "raw_body")
    val rawBody: String,
    @ColumnInfo(name = "suggested_bank_name")
    val suggestedBankName: String,
    @ColumnInfo(name = "account_suffix")
    val accountSuffix: String,
    @ColumnInfo(name = "reference")
    val reference: String? = null,
    @ColumnInfo(name = "counterparty_vpa")
    val counterpartyVpa: String? = null,
    @ColumnInfo(name = "currency", defaultValue = "INR")
    val currency: String = "INR",
    @ColumnInfo(name = "transaction_hash")
    val transactionHash: String,
    @ColumnInfo(name = "is_resolved", defaultValue = "0")
    val isResolved: Boolean = false,
    @ColumnInfo(name = "created_at")
    val createdAt: LocalDateTime = LocalDateTime.now()
)
