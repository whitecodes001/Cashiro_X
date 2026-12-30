package com.ritesh.cashiro.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.ritesh.cashiro.data.database.entity.AccountSuffixMappingEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountSuffixMappingDao {
    @Query("SELECT * FROM account_suffix_mappings WHERE account_suffix = :suffix LIMIT 1")
    suspend fun getMapping(suffix: String): AccountSuffixMappingEntity?

    @Query("SELECT * FROM account_suffix_mappings")
    suspend fun getAllMappings(): List<AccountSuffixMappingEntity>

    @Query("SELECT * FROM account_suffix_mappings ORDER BY created_at DESC")
    fun getAllMappingsFlow(): Flow<List<AccountSuffixMappingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMapping(mapping: AccountSuffixMappingEntity)

    @Query("DELETE FROM account_suffix_mappings WHERE account_suffix = :suffix")
    suspend fun deleteMapping(suffix: String)
}
