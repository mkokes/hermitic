package com.martronics.hermitic.core.data

import androidx.room.Database
import androidx.room.migration.Migration
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.martronics.hermitic.core.data.dao.MessageDao
import com.martronics.hermitic.core.data.dao.SessionDao
import com.martronics.hermitic.core.data.entity.MessageEntity
import com.martronics.hermitic.core.data.entity.SessionEntity

@Database(
    entities = [
        SessionEntity::class,
        MessageEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class HermiticDatabase : RoomDatabase() {
    abstract fun sessionDao(): SessionDao
    abstract fun messageDao(): MessageDao

    companion object {
        /**
         * v1 → v2: add the epoch-millis ordering columns, preview/pinned flags and the message
         * metadata columns (`display_kind`, `timestamp`). Existing TEXT timestamp columns are
         * retained for backward compatibility; ordering falls back to `syncedAtMs` until the next
         * refresh populates the new columns.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sessions ADD COLUMN startedAtMs INTEGER")
                db.execSQL("ALTER TABLE sessions ADD COLUMN lastActiveAtMs INTEGER")
                db.execSQL("ALTER TABLE sessions ADD COLUMN preview TEXT")
                db.execSQL("ALTER TABLE sessions ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN displayKind TEXT")
                db.execSQL("ALTER TABLE messages ADD COLUMN timestampMs INTEGER")
            }
        }
    }
}