package com.bigmoe.onedge.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "model_runs",
    indices = [
        Index(value = ["started_at"]),
        Index(value = ["is_current"])
    ]
)
data class ModelRunEntity(
    @PrimaryKey
    @ColumnInfo(name = "id")
    val id: String,

    @ColumnInfo(name = "model_path")
    val modelPath: String,

    @ColumnInfo(name = "model_name")
    val modelName: String,

    @ColumnInfo(name = "mmproj_path")
    val mmprojPath: String? = null,

    @ColumnInfo(name = "draft_path")
    val draftPath: String? = null,

    /** Only the native load configuration is saved; app/API credentials and tool secrets are never included. */
    @ColumnInfo(name = "load_config_json")
    val loadConfigJson: String,

    @ColumnInfo(name = "started_at")
    val startedAt: Long,

    @ColumnInfo(name = "finished_at")
    val finishedAt: Long? = null,

    /** LOADING, LOADED, UNLOADED, FAILED or INTERRUPTED. */
    @ColumnInfo(name = "status")
    val status: String = "LOADING",

    @ColumnInfo(name = "error_message")
    val errorMessage: String? = null,

    @ColumnInfo(name = "warning_message")
    val warningMessage: String? = null,

    @ColumnInfo(name = "load_seconds")
    val loadSeconds: Double? = null,

    @ColumnInfo(name = "total_generated_tokens")
    val totalGeneratedTokens: Long = 0L,

    @ColumnInfo(name = "last_tokens_per_second")
    val lastTokensPerSecond: Double? = null,

    @ColumnInfo(name = "last_generation_at")
    val lastGenerationAt: Long? = null,

    @ColumnInfo(name = "is_current")
    val isCurrent: Boolean = false
) {
    companion object {
        const val LOADING = "LOADING"
        const val LOADED = "LOADED"
        const val UNLOADED = "UNLOADED"
        const val FAILED = "FAILED"
        const val INTERRUPTED = "INTERRUPTED"
        const val HISTORY_LIMIT = 20
    }
}
