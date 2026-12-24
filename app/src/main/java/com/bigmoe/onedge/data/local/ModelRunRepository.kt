package com.bigmoe.onedge.data.local

import com.bigmoe.onedge.core.LoadConfig
import com.bigmoe.onedge.data.local.dao.ModelRunDao
import com.bigmoe.onedge.data.local.entity.ModelRunEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Persists successful/failed model-load sessions and the latest generation measurements for each session. */
class ModelRunRepository(
    private val dao: ModelRunDao,
    private val io: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO
) {
    fun observeRecent(): Flow<List<ModelRunEntity>> = dao.observeRecent(ModelRunEntity.HISTORY_LIMIT)

    suspend fun recent(): List<ModelRunEntity> = withContext(io) {
        dao.getRecent(ModelRunEntity.HISTORY_LIMIT)
    }

    suspend fun getById(id: String): ModelRunEntity? = withContext(io) {
        dao.getById(id)
    }

    suspend fun beginLoad(
        modelPath: String,
        modelName: String,
        mmprojPath: String?,
        draftPath: String?,
        config: LoadConfig
    ): String = withContext(io) {
        dao.markCurrentUnloaded()
        val id = UUID.randomUUID().toString()
        dao.insert(
            ModelRunEntity(
                id = id,
                modelPath = modelPath,
                modelName = modelName,
                mmprojPath = mmprojPath,
                draftPath = draftPath,
                loadConfigJson = ModelRunConfigCodec.encode(config),
                startedAt = System.currentTimeMillis()
            )
        )
        dao.prune(ModelRunEntity.HISTORY_LIMIT)
        id
    }

    suspend fun markLoaded(
        id: String,
        loadSeconds: Double?,
        actualMmprojPath: String?,
        actualDraftPath: String?,
        warning: String? = null
    ) = withContext(io) {
        dao.markLoaded(
            id = id,
            finishedAt = System.currentTimeMillis(),
            loadSeconds = loadSeconds,
            mmprojPath = actualMmprojPath,
            draftPath = actualDraftPath,
            warningMessage = warning
        )
        dao.prune(ModelRunEntity.HISTORY_LIMIT)
    }

    suspend fun markFailed(id: String, error: String, warning: String? = null) = withContext(io) {
        dao.markFailed(id, System.currentTimeMillis(), error, warning)
        dao.prune(ModelRunEntity.HISTORY_LIMIT)
    }

    suspend fun markCurrentUnloaded() = withContext(io) {
        dao.markCurrentUnloaded()
    }

    suspend fun recoverInterrupted() = withContext(io) {
        dao.recoverInterrupted(System.currentTimeMillis())
        dao.clearStaleCurrent()
    }

    suspend fun recordGeneration(modelPath: String, generatedTokens: Int, tokensPerSecond: Double?) = withContext(io) {
        if (generatedTokens <= 0) return@withContext
        dao.addGenerationStats(
            modelPath = modelPath,
            generatedTokens = generatedTokens,
            tokensPerSecond = tokensPerSecond?.takeIf { it.isFinite() && it > 0.0 },
            generatedAt = System.currentTimeMillis()
        )
    }

    suspend fun delete(id: String) = withContext(io) {
        dao.deleteById(id)
    }

    suspend fun clear() = withContext(io) {
        dao.deleteAll()
    }

    fun canLoad(run: ModelRunEntity): Boolean {
        if (!File(run.modelPath).isFile) return false
        val config = ModelRunConfigCodec.decode(run.loadConfigJson) ?: return false
        val needsDraft = config.spec.usesDraftFile(
            separateMtpDraftEnabled = run.draftPath != null
        )
        if (needsDraft) {
            val draft = run.draftPath ?: return false
            if (draft.isBlank() || !File(draft).isFile) return false
        }
        return true
    }
}
