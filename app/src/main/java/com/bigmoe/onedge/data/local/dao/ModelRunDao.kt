package com.bigmoe.onedge.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.bigmoe.onedge.data.local.entity.ModelRunEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ModelRunDao {

    @Query("SELECT * FROM model_runs ORDER BY started_at DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<ModelRunEntity>>

    @Query("SELECT * FROM model_runs WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ModelRunEntity?

    @Query("SELECT * FROM model_runs ORDER BY started_at DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<ModelRunEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(run: ModelRunEntity)

    @Query("UPDATE model_runs SET is_current = 0 WHERE is_current = 1")
    suspend fun clearCurrent()

    @Query("""
        UPDATE model_runs
        SET status = 'LOADED',
            finished_at = :finishedAt,
            load_seconds = :loadSeconds,
            mmproj_path = :mmprojPath,
            draft_path = :draftPath,
            warning_message = :warningMessage,
            error_message = NULL,
            is_current = 1
        WHERE id = :id
    """)
    suspend fun markLoaded(
        id: String,
        finishedAt: Long,
        loadSeconds: Double?,
        mmprojPath: String?,
        draftPath: String?,
        warningMessage: String?
    )

    @Query("""
        UPDATE model_runs
        SET status = 'FAILED',
            finished_at = :finishedAt,
            error_message = :errorMessage,
            warning_message = :warningMessage,
            is_current = 0
        WHERE id = :id
    """)
    suspend fun markFailed(id: String, finishedAt: Long, errorMessage: String, warningMessage: String?)

    @Query("""
        UPDATE model_runs
        SET status = 'UNLOADED', is_current = 0
        WHERE is_current = 1
    """)
    suspend fun markCurrentUnloaded()

    @Query("""
        UPDATE model_runs
        SET status = 'INTERRUPTED', is_current = 0,
            finished_at = :recoveredAt,
            error_message = 'The app stopped while this model was loading.'
        WHERE status = 'LOADING'
    """)
    suspend fun recoverInterrupted(recoveredAt: Long)

    @Query("""
        UPDATE model_runs
        SET status = 'UNLOADED', is_current = 0
        WHERE is_current = 1 AND status = 'LOADED'
    """)
    suspend fun clearStaleCurrent()

    @Query("""
        UPDATE model_runs
        SET total_generated_tokens = total_generated_tokens + :generatedTokens,
            last_tokens_per_second = :tokensPerSecond,
            last_generation_at = :generatedAt
        WHERE id = (
            SELECT id FROM model_runs
            WHERE is_current = 1 AND model_path = :modelPath
            ORDER BY started_at DESC LIMIT 1
        )
    """)
    suspend fun addGenerationStats(
        modelPath: String,
        generatedTokens: Int,
        tokensPerSecond: Double?,
        generatedAt: Long
    )

    @Query("DELETE FROM model_runs WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM model_runs")
    suspend fun deleteAll()

    @Query("""
        DELETE FROM model_runs
        WHERE id NOT IN (
            SELECT id FROM model_runs ORDER BY started_at DESC LIMIT :keep
        )
    """)
    suspend fun prune(keep: Int)
}
