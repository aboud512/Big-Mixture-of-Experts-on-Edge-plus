package com.bigmoe.onedge.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE chat_sessions ADD COLUMN model_names_json TEXT NOT NULL DEFAULT '[]'")
        db.execSQL("ALTER TABLE chat_sessions ADD COLUMN generation_state TEXT NOT NULL DEFAULT 'IDLE'")
        db.execSQL("ALTER TABLE chat_sessions ADD COLUMN generation_started_at INTEGER")
        db.execSQL("ALTER TABLE chat_sessions ADD COLUMN generation_elapsed_ms INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE chat_sessions ADD COLUMN generation_tokens INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE chat_sessions ADD COLUMN context_used INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE chat_sessions ADD COLUMN context_total INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE chat_sessions ADD COLUMN generation_note TEXT")
    }
}


val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE chat_messages ADD COLUMN generation_elapsed_ms INTEGER")
        db.execSQL("ALTER TABLE chat_messages ADD COLUMN context_used INTEGER")
        db.execSQL("ALTER TABLE chat_messages ADD COLUMN context_total INTEGER")
    }
}

/** Adds the timings shown next to thinking, prompt reading and tool results. Same shape as MIGRATION_3_4. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE chat_messages ADD COLUMN prefill_tokens INTEGER")
        db.execSQL("ALTER TABLE chat_messages ADD COLUMN thinking_ms INTEGER")
        db.execSQL("ALTER TABLE chat_messages ADD COLUMN tool_ms INTEGER")
    }
}

/** Adds a separate, bounded model-load/run history without touching existing conversations. */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS model_runs (
                id TEXT NOT NULL,
                model_path TEXT NOT NULL,
                model_name TEXT NOT NULL,
                mmproj_path TEXT,
                draft_path TEXT,
                load_config_json TEXT NOT NULL,
                started_at INTEGER NOT NULL,
                finished_at INTEGER,
                status TEXT NOT NULL,
                error_message TEXT,
                warning_message TEXT,
                load_seconds REAL,
                total_generated_tokens INTEGER NOT NULL,
                last_tokens_per_second REAL,
                last_generation_at INTEGER,
                is_current INTEGER NOT NULL,
                PRIMARY KEY(id)
            )""".trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_model_runs_started_at ON model_runs(started_at)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_model_runs_is_current ON model_runs(is_current)")
    }
}
