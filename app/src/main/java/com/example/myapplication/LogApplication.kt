package com.example.myapplication

import android.app.Application
import com.example.myapplication.data.DatabaseManager
import com.example.myapplication.data.LogDatabase
import com.example.myapplication.data.LogRepository
import com.example.myapplication.data.UserManager
import com.example.myapplication.data.supabase.SupabaseLogService
import com.example.myapplication.data.supabase.SupabaseManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LogApplication : Application() {
    val applicationScope = CoroutineScope(SupervisorJob())

    val database by lazy { LogDatabase.getDatabase(this, applicationScope) }
    val databaseManager by lazy { DatabaseManager(this, database.logDao()) }
    val supabaseLogService by lazy { SupabaseLogService() }
    val userManager by lazy { UserManager(this, database.logDao(), supabaseLogService, databaseManager) }
    val repository by lazy { LogRepository(database.logDao(), databaseManager, supabaseLogService, userManager) }

    override fun onCreate() {
        super.onCreate()
        applicationScope.launch {
            userManager.syncCloudConfigToManager()
            val active = SupabaseManager.getActiveProvider()
            if (SupabaseManager.isConfigured(active)) {
                SupabaseManager.getClient(active)
            }
        }
    }
}
