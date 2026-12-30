package com.ritesh.cashiro.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.ritesh.cashiro.data.database.entity.PendingPspTransactionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PendingPspTransactionDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPending(entity: PendingPspTransactionEntity): Long

    @Query("SELECT * FROM pending_psp_transactions WHERE is_resolved = 0 ORDER BY date_time DESC")
    fun getUnresolvedFlow(): Flow<List<PendingPspTransactionEntity>>

    @Query("SELECT * FROM pending_psp_transactions WHERE is_resolved = 0 ORDER BY date_time DESC")
    suspend fun getUnresolved(): List<PendingPspTransactionEntity>

    @Query("SELECT * FROM pending_psp_transactions WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PendingPspTransactionEntity?

    @Query("UPDATE pending_psp_transactions SET is_resolved = 1 WHERE id = :id")
    suspend fun markResolved(id: Long)

    @Query("DELETE FROM pending_psp_transactions WHERE id = :id")
    suspend fun deleteById(id: Long)
}
