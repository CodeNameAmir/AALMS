package com.example.myapplication.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.myapplication.data.model.Category
import com.example.myapplication.data.model.LogEntry
import com.example.myapplication.data.model.LogTag
import com.example.myapplication.data.model.Tag
import com.example.myapplication.data.model.User
import kotlinx.coroutines.CoroutineScope

@Database(
    entities = [User::class, Category::class, Tag::class, LogEntry::class, LogTag::class],
    version = 4,
    exportSchema = false
)
abstract class LogDatabase : RoomDatabase() {
    abstract fun logDao(): LogDao

    companion object {
        @Volatile
        private var INSTANCE: LogDatabase? = null

        fun getDatabase(context: Context, scope: CoroutineScope): LogDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    LogDatabase::class.java,
                    "log_database"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
