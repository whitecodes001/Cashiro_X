package com.ritesh.cashiro.data.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.LocalDateTime

/**
 * Permanent user-confirmed (or high-trust inferred) mapping from a masked account suffix
 * (e.g. "6269" or "006") to its real bank name and canonical account suffix.
 * Used to route PSP/sponsor gateway alerts without creating phantom accounts.
 */
@Entity(tableName = "account_suffix_mappings")
data class AccountSuffixMappingEntity(
    @PrimaryKey
    @ColumnInfo(name = "account_suffix")
    val accountSuffix: String,
    @ColumnInfo(name = "bank_name")
    val bankName: String,
    @ColumnInfo(name = "canonical_last4")
    val canonicalLast4: String,
    @ColumnInfo(name = "is_credit_card", defaultValue = "0")
    val isCreditCard: Boolean = false,
    @ColumnInfo(name = "created_at")
    val createdAt: LocalDateTime = LocalDateTime.now()
)
