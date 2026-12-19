package com.example.myapplication.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.myapplication.data.model.Category
import com.example.myapplication.data.model.LogAttachment
import com.example.myapplication.data.model.LogEntry
import com.example.myapplication.data.model.LogTag
import com.example.myapplication.data.model.Tag
import com.example.myapplication.data.model.User
import kotlinx.coroutines.CoroutineScope

@Database(
    entities = [User::class, Category::class, Tag::class, LogEntry::class, LogTag::class, LogAttachment::class],
    version = 5,
    exportSchema = false
)
abstract class LogDatabase : RoomDatabase() {
    abstract fun logDao(): LogDao

    companion object {
        @Volatile
        private var INSTANCE: LogDatabase? = null

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `log_attachments` (
                        `id` TEXT NOT NULL,
                        `log_id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL,
                        `file_name` TEXT NOT NULL,
                        `file_path` TEXT NOT NULL,
                        `file_size` INTEGER NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`log_id`) REFERENCES `logs`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_log_attachments_log_id` ON `log_attachments` (`log_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_log_attachments_user_id` ON `log_attachments` (`user_id`)")
                db.execSQL(
                    """
                    INSERT INTO `log_attachments` (`id`, `log_id`, `user_id`, `file_name`, `file_path`, `file_size`, `created_at`)
                    SELECT
                        lower(hex(randomblob(16))),
                        `id`,
                        `user_id`,
                        COALESCE(NULLIF(`attachment_name`, ''), 'attachment'),
                        `attachment_path`,
                        COALESCE(`attachment_size`, 0),
                        `created_at`
                    FROM `logs`
                    WHERE `attachment_path` IS NOT NULL AND TRIM(`attachment_path`) != ''
                    """.trimIndent()
                )
            }
        }

        fun getDatabase(context: Context, scope: CoroutineScope): LogDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    LogDatabase::class.java,
                    "log_database"
                )
                    .addMigrations(MIGRATION_4_5)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
