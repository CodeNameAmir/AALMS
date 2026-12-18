package com.example.myapplication.data

import com.example.myapplication.data.model.Category
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.model.LogEntry
import com.example.myapplication.data.model.Tag
import com.example.myapplication.data.model.User
import com.example.myapplication.data.supabase.SupabaseConnectionStatus
import com.example.myapplication.data.supabase.SupabaseLogService
import com.example.myapplication.data.supabase.SupabaseManager
import com.example.myapplication.util.ImportExportUtils
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class LogRepository(
    val logDao: LogDao,
    val databaseManager: DatabaseManager,
    val supabaseLogService: SupabaseLogService,
    val userManager: UserManager
) {

    val databaseMode: Flow<DatabaseMode> = userManager.databaseMode
    val supabaseError: StateFlow<String?> = supabaseLogService.workspaceError
    val supabaseConnectionStatus: StateFlow<SupabaseConnectionStatus> = supabaseLogService.connectionStatus

    fun isInternetAvailable(): Boolean = userManager.isInternetAvailable()

    suspend fun testSupabaseConnection(): SupabaseConnectionStatus {
        return supabaseLogService.testConnection(userManager.isInternetAvailable())
    }

    suspend fun ensureSupabaseWorkspaceReachable(userId: String) {
        supabaseLogService.ensureWorkspaceReachable(userId)
    }

    fun refreshSupabaseWorkspace() {
        supabaseLogService.triggerRefresh()
    }

    suspend fun refreshSupabaseNow(userId: String, forceEmit: Boolean = true): String? {
        return supabaseLogService.refreshWorkspaceNow(userId, forceEmit = forceEmit)
    }

    fun reportSupabaseOffline(message: String = "No internet connection. Cannot reach Supabase server.") {
        supabaseLogService.reportOffline(message)
    }

    fun formatSupabaseError(e: Exception, contextHint: String = "rpc"): String {
        return supabaseLogService.formatSupabaseError(e, contextHint)
    }

    fun getAllCategories(userId: String): Flow<List<Category>> {
        return userManager.databaseMode.flatMapLatest { mode ->
            if (mode == DatabaseMode.SUPABASE) {
                supabaseLogService.getAllCategories(userId)
            } else {
                logDao.getAllCategories(userId)
            }
        }
    }

    fun getAllTags(userId: String): Flow<List<Tag>> {
        return userManager.databaseMode.flatMapLatest { mode ->
            if (mode == DatabaseMode.SUPABASE) {
                supabaseLogService.getAllTags(userId)
            } else {
                logDao.getAllTags(userId)
            }
        }
    }

    fun getTotalLogCount(userId: String): Flow<Int> {
        return userManager.databaseMode.flatMapLatest { mode ->
            if (mode == DatabaseMode.SUPABASE) {
                supabaseLogService.getTotalLogCount(userId)
            } else {
                logDao.getLogCount(userId)
            }
        }
    }

    fun getLogCountsByTag(userId: String): Flow<List<TagCount>> {
        return userManager.databaseMode.flatMapLatest { mode ->
            if (mode == DatabaseMode.SUPABASE) {
                supabaseLogService.getLogCountsByTag(userId)
            } else {
                logDao.getLogCountsByTag(userId)
            }
        }
    }

    fun getLogCountsByCategory(userId: String): Flow<List<CategoryCount>> {
        return userManager.databaseMode.flatMapLatest { mode ->
            if (mode == DatabaseMode.SUPABASE) {
                supabaseLogService.getLogCountsByCategory(userId)
            } else {
                logDao.getLogCountsByCategory(userId)
            }
        }
    }

    fun getLogCountsByDay(userId: String): Flow<List<DayCount>> {
        return userManager.databaseMode.flatMapLatest { mode ->
            if (mode == DatabaseMode.SUPABASE) {
                supabaseLogService.getLogCountsByDay(userId)
            } else {
                logDao.getLogCountsByDay(userId)
            }
        }
    }

    fun getFilteredLogs(
        userId: String,
        search: String,
        tagId: String,
        categoryId: String,
        pinned: Boolean = false,
        hasFile: Boolean = false,
        startDate: Long = 0,
        endDate: Long = 0
    ): Flow<List<LogWithCategory>> {
        return userManager.databaseMode.flatMapLatest { mode ->
            getFilteredLogsForMode(
                userId = userId,
                mode = mode,
                search = search,
                tagId = tagId,
                categoryId = categoryId,
                pinned = pinned,
                hasFile = hasFile,
                startDate = startDate,
                endDate = endDate
            )
        }
    }

    suspend fun insertLog(log: LogEntry, tagIds: List<String> = emptyList()): String {
        val mode = userManager.databaseMode.first()
        val finalLog = if (log.id.isBlank()) log.copy(id = UUID.randomUUID().toString()) else log
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.insertLog(finalLog, tagIds)
        } else {
            logDao.insertLog(finalLog)
            if (tagIds.isNotEmpty()) {
                logDao.replaceTagsForLog(finalLog.id, tagIds, finalLog.userId)
            }
            finalLog.id
        }
    }

    suspend fun updateLog(log: LogEntry, tagIds: List<String>? = null) {
        val mode = userManager.databaseMode.first()
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.updateLog(log, tagIds)
        } else {
            logDao.updateLog(log)
            if (tagIds != null) {
                logDao.replaceTagsForLog(log.id, tagIds, log.userId)
            }
        }
    }

    suspend fun deleteLog(log: LogEntry) {
        val mode = userManager.databaseMode.first()
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.deleteLogById(log.id, log.userId)
        } else {
            logDao.deleteLog(log)
        }
    }

    suspend fun deleteLogById(id: String) {
        val mode = userManager.databaseMode.first()
        val userId = userManager.loggedInUserId.first() ?: return
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.deleteLogById(id, userId)
        } else {
            logDao.getLogById(id)?.let { logDao.deleteLog(it) }
        }
    }

    suspend fun getLogById(id: String, userId: String): LogEntry? {
        val mode = userManager.databaseMode.first()
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getLogById(id, userId)
        } else {
            logDao.getLogById(id)
        }
    }

    suspend fun getCategoryById(id: String): Category? {
        val mode = userManager.databaseMode.first()
        val userId = userManager.loggedInUserId.first() ?: ""
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getCategoryById(id, userId)
        } else {
            logDao.getCategoryById(id)
        }
    }

    suspend fun togglePin(id: String) {
        val mode = userManager.databaseMode.first()
        val userId = userManager.loggedInUserId.first() ?: return
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.togglePin(id, userId)
        } else {
            logDao.togglePin(id)
        }
    }

    suspend fun getLogsForExport(userId: String): List<LogWithCategory> {
        val mode = userManager.databaseMode.first()
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.ensureWorkspaceReachable(userId, forceRefresh = false)
            return supabaseLogService.fetchAllLogsWithDetails(userId)
        }
        return logDao.getFilteredLogs(userId, "", "", "").first()
    }

    suspend fun bulkSetPinned(logs: List<LogWithCategory>, pinned: Boolean): Int {
        if (logs.isEmpty()) return 0
        val mode = userManager.databaseMode.first()
        val now = System.currentTimeMillis()
        var updated = 0
        for (item in logs) {
            if (item.log.pinned == pinned) continue
            val nextLog = item.log.copy(pinned = pinned, updatedAt = now)
            if (mode == DatabaseMode.SUPABASE) {
                supabaseLogService.updateLog(nextLog, null, refreshAfter = false)
            } else {
                logDao.updateLog(nextLog)
            }
            updated++
        }
        if (mode == DatabaseMode.SUPABASE && updated > 0) {
            supabaseLogService.refreshWorkspaceCache()
        }
        return updated
    }

    suspend fun bulkSetCategory(logs: List<LogWithCategory>, categoryId: String?): Int {
        if (logs.isEmpty()) return 0
        val mode = userManager.databaseMode.first()
        val now = System.currentTimeMillis()
        var updated = 0
        for (item in logs) {
            val normalizedNew = categoryId?.takeIf { it.isNotBlank() }
            val normalizedCur = item.log.categoryId?.takeIf { it.isNotBlank() }
            if (normalizedNew == normalizedCur) continue
            val nextLog = item.log.copy(categoryId = normalizedNew, updatedAt = now)
            if (mode == DatabaseMode.SUPABASE) {
                supabaseLogService.updateLog(nextLog, null, refreshAfter = false)
            } else {
                logDao.updateLog(nextLog)
            }
            updated++
        }
        if (mode == DatabaseMode.SUPABASE && updated > 0) {
            supabaseLogService.refreshWorkspaceCache()
        }
        return updated
    }

    suspend fun bulkModifyTag(logs: List<LogWithCategory>, tagId: String, add: Boolean): Int {
        if (logs.isEmpty()) return 0
        val mode = userManager.databaseMode.first()
        val now = System.currentTimeMillis()
        var updated = 0
        for (item in logs) {
            val currentTagIds = item.tags.map { it.id }
            val hasTag = currentTagIds.contains(tagId)
            if (add && hasTag) continue
            if (!add && !hasTag) continue
            val nextTagIds = if (add) currentTagIds + tagId else currentTagIds.filterNot { it == tagId }
            val nextLog = item.log.copy(updatedAt = now)
            if (mode == DatabaseMode.SUPABASE) {
                supabaseLogService.updateLog(nextLog, nextTagIds, refreshAfter = false)
            } else {
                logDao.updateLog(nextLog)
                logDao.replaceTagsForLog(nextLog.id, nextTagIds, nextLog.userId)
            }
            updated++
        }
        if (mode == DatabaseMode.SUPABASE && updated > 0) {
            supabaseLogService.refreshWorkspaceCache()
        }
        return updated
    }

    suspend fun bulkDeleteLogs(logs: List<LogWithCategory>): Int {
        if (logs.isEmpty()) return 0
        val mode = userManager.databaseMode.first()
        var deleted = 0
        for (item in logs) {
            if (mode == DatabaseMode.SUPABASE) {
                supabaseLogService.deleteLogById(item.log.id, item.log.userId, refreshAfter = false)
            } else {
                logDao.deleteLog(item.log)
            }
            deleted++
        }
        if (mode == DatabaseMode.SUPABASE && deleted > 0) {
            supabaseLogService.refreshWorkspaceCache()
        }
        return deleted
    }

    suspend fun insertCategory(category: Category): String {
        val mode = userManager.databaseMode.first()
        val finalCat = if (category.id.isBlank()) category.copy(id = UUID.randomUUID().toString()) else category
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.insertCategory(finalCat)
        } else {
            logDao.insertCategory(finalCat)
            finalCat.id
        }
    }

    suspend fun updateCategory(category: Category) {
        val mode = userManager.databaseMode.first()
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.updateCategory(category)
        } else {
            logDao.updateCategory(category)
        }
    }

    suspend fun deleteCategory(category: Category) {
        val mode = userManager.databaseMode.first()
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.deleteCategory(category)
        } else {
            logDao.deleteCategory(category)
        }
    }

    suspend fun insertTag(tag: Tag): String {
        val mode = userManager.databaseMode.first()
        val finalTag = if (tag.id.isBlank()) tag.copy(id = UUID.randomUUID().toString()) else tag
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.insertTag(finalTag)
        } else {
            logDao.insertTag(finalTag)
            finalTag.id
        }
    }

    suspend fun updateTag(tag: Tag) {
        val mode = userManager.databaseMode.first()
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.updateTag(tag)
        } else {
            logDao.updateTag(tag)
        }
    }

    suspend fun deleteTag(tag: Tag) {
        val mode = userManager.databaseMode.first()
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.deleteTag(tag)
        } else {
            logDao.deleteTag(tag)
        }
    }

    suspend fun switchDatabaseMode(mode: DatabaseMode) {
        userManager.setDatabaseMode(mode)
    }

    suspend fun syncLocalToSupabase(userId: String, localUserIdOverride: String? = null): Int {
        if (!SupabaseManager.isConfigured()) {
            throw IllegalStateException("Supabase is not configured. Set SUPABASE_KEY in Secrets panel.")
        }
        if (!userManager.isInternetAvailable()) {
            throw IllegalStateException("No internet connection. Cannot reach Supabase server.")
        }
        if (!supabaseLogService.hasActiveSession()) {
            throw IllegalStateException("Sign out and sign in with Supabase mode first to establish a secure cloud session.")
        }

        val cloudUserId = userManager.getEffectiveSupabaseUserId() ?: userId
        val localUserId = localUserIdOverride ?: userManager.getEffectiveLocalUserId() ?: userId

        val cloudCategoryNames = supabaseLogService.fetchCategories(cloudUserId)
            .map { it.name.trim().lowercase() }
            .toSet()
        val localCategories = logDao.getAllCategories(localUserId).first()
        for (cat in localCategories) {
            if (!cloudCategoryNames.contains(cat.name.trim().lowercase())) {
                supabaseLogService.insertCategory(cat.copy(userId = cloudUserId))
            }
        }

        val cloudTagNames = supabaseLogService.fetchTags(cloudUserId)
            .map { it.name.trim().lowercase() }
            .toSet()
        val localTags = logDao.getAllTags(localUserId).first()
        for (tag in localTags) {
            if (!cloudTagNames.contains(tag.name.trim().lowercase())) {
                supabaseLogService.insertTag(tag.copy(userId = cloudUserId))
            }
        }

        val localLogs = logDao.getFilteredLogs(localUserId, "", "", "").first()
        if (localLogs.isEmpty()) return 0

        val records = localLogs.map {
            with(ImportExportUtils) { it.toExternal() }
        }
        val importRes = supabaseLogService.importLogsToCms(records)
        return importRes.imported
    }

    suspend fun syncSupabaseToLocal(userId: String, localUserIdOverride: String? = null): Int {
        if (!SupabaseManager.isConfigured()) {
            throw IllegalStateException("Supabase is not configured. Set SUPABASE_KEY in Secrets panel.")
        }
        if (!userManager.isInternetAvailable()) {
            throw IllegalStateException("No internet connection. Cannot reach Supabase server.")
        }
        if (!supabaseLogService.hasActiveSession()) {
            throw IllegalStateException("Sign out and sign in with Supabase mode first to establish a secure cloud session.")
        }

        val cloudUserId = userManager.getEffectiveSupabaseUserId() ?: userId
        val localUserId = localUserIdOverride ?: userManager.getEffectiveLocalUserId() ?: userId

        val existingUser = logDao.getUserById(localUserId)
        if (existingUser == null) {
            val username = userManager.currentUsername.first() ?: "user"
            logDao.insertUser(User(id = localUserId, username = username, passwordHash = ""))
        }

        // First heal any pre-existing duplicate local categories/tags before matching cloud items.
        logDao.deduplicateTaxonomy(localUserId)

        val localCatsById = logDao.getAllCategoriesList(localUserId).associateBy { it.id }.toMutableMap()
        val localCatsByName = localCatsById.values.associateBy { it.name.trim().lowercase() }.toMutableMap()
        val categoryIdMap = mutableMapOf<String, String>()

        val cloudCategories = supabaseLogService.fetchCategories(cloudUserId)
        for (cat in cloudCategories) {
            val normalizedName = cat.name.trim()
            val key = normalizedName.lowercase()
            if (key.isEmpty()) continue
            val existing = localCatsById[cat.id] ?: localCatsByName[key]
            if (existing != null) {
                categoryIdMap[cat.id] = existing.id
            } else {
                val inserted = cat.copy(userId = localUserId, name = normalizedName)
                logDao.insertCategory(inserted)
                localCatsById[inserted.id] = inserted
                localCatsByName[key] = inserted
                categoryIdMap[cat.id] = inserted.id
            }
        }

        val localTagsById = logDao.getAllTagsList(localUserId).associateBy { it.id }.toMutableMap()
        val localTagsByName = localTagsById.values.associateBy { it.name.trim().lowercase() }.toMutableMap()
        val tagIdMap = mutableMapOf<String, String>()

        val cloudTags = supabaseLogService.fetchTags(cloudUserId)
        for (tag in cloudTags) {
            val normalizedName = tag.name.trim().removePrefix("#").trim()
            val key = normalizedName.lowercase()
            if (key.isEmpty()) continue
            val existing = localTagsById[tag.id] ?: localTagsByName[key]
            if (existing != null) {
                tagIdMap[tag.id] = existing.id
            } else {
                val inserted = tag.copy(userId = localUserId, name = normalizedName)
                logDao.insertTag(inserted)
                localTagsById[inserted.id] = inserted
                localTagsByName[key] = inserted
                tagIdMap[tag.id] = inserted.id
            }
        }

        val existingLogs = logDao.getAllLogsList(localUserId)
        val existingLogIds = existingLogs.map { it.id }.toHashSet()
        val existingLogsBySignature = existingLogs.associateBy {
            "${it.message.trim()}|${it.createdAt / 1000L}"
        }

        val cloudLogs = supabaseLogService.fetchAllLogsWithDetails(cloudUserId)
        for (item in cloudLogs) {
            val mappedCategoryId = item.log.categoryId
                ?.takeIf { it.isNotBlank() }
                ?.let { cid ->
                    categoryIdMap[cid]
                        ?: localCatsById[cid]?.id
                        ?: item.categoryName?.trim()?.lowercase()?.let { localCatsByName[it]?.id }
                }
                ?.takeIf { localCatsById.containsKey(it) }

            val mappedTagIds = item.tags.mapNotNull { t ->
                val resolved = tagIdMap[t.id]
                    ?: localTagsById[t.id]?.id
                    ?: localTagsByName[t.name.trim().removePrefix("#").trim().lowercase()]?.id
                resolved?.takeIf { localTagsById.containsKey(it) }
            }.distinct()

            val targetLogId = if (existingLogIds.contains(item.log.id)) {
                item.log.id
            } else {
                val sig = "${item.log.message.trim()}|${item.log.createdAt / 1000L}"
                existingLogsBySignature[sig]?.id ?: item.log.id
            }

            logDao.insertLog(
                item.log.copy(
                    id = targetLogId,
                    userId = localUserId,
                    categoryId = mappedCategoryId
                )
            )
            logDao.replaceTagsForLog(targetLogId, mappedTagIds, localUserId)
            existingLogIds.add(targetLogId)
        }
        return cloudLogs.size
    }

    // --- Mode-explicit methods (for Web Server sessions and direct callers) ---

    fun getFilteredLogsForMode(
        userId: String,
        mode: DatabaseMode,
        search: String = "",
        tagId: String = "",
        categoryId: String = "",
        pinned: Boolean = false,
        hasFile: Boolean = false,
        startDate: Long = 0L,
        endDate: Long = 0L
    ): Flow<List<LogWithCategory>> {
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getFilteredLogs(
                userId, search, tagId, categoryId, pinned, hasFile, startDate, endDate
            )
        } else {
            logDao.getFilteredLogs(userId, search, tagId, categoryId, pinned, hasFile, startDate, endDate)
        }
    }

    fun getAllCategoriesForMode(userId: String, mode: DatabaseMode): Flow<List<Category>> {
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getAllCategories(userId)
        } else {
            logDao.getAllCategories(userId)
        }
    }

    fun getAllTagsForMode(userId: String, mode: DatabaseMode): Flow<List<Tag>> {
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getAllTags(userId)
        } else {
            logDao.getAllTags(userId)
        }
    }

    fun getTotalLogCountForMode(userId: String, mode: DatabaseMode): Flow<Int> {
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getTotalLogCount(userId)
        } else {
            logDao.getLogCount(userId)
        }
    }

    fun getLogCountsByTagForMode(userId: String, mode: DatabaseMode): Flow<List<TagCount>> {
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getLogCountsByTag(userId)
        } else {
            logDao.getLogCountsByTag(userId)
        }
    }

    fun getLogCountsByCategoryForMode(userId: String, mode: DatabaseMode): Flow<List<CategoryCount>> {
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getLogCountsByCategory(userId)
        } else {
            logDao.getLogCountsByCategory(userId)
        }
    }

    fun getLogCountsByDayForMode(userId: String, mode: DatabaseMode): Flow<List<DayCount>> {
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getLogCountsByDay(userId)
        } else {
            logDao.getLogCountsByDay(userId)
        }
    }

    suspend fun insertLogForMode(log: LogEntry, tagIds: List<String>, mode: DatabaseMode): String {
        val finalLog = if (log.id.isBlank()) log.copy(id = UUID.randomUUID().toString()) else log
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.insertLog(finalLog, tagIds)
        } else {
            logDao.insertLog(finalLog)
            if (tagIds.isNotEmpty()) {
                logDao.replaceTagsForLog(finalLog.id, tagIds, finalLog.userId)
            }
            finalLog.id
        }
    }

    suspend fun updateLogForMode(log: LogEntry, tagIds: List<String>?, mode: DatabaseMode) {
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.updateLog(log, tagIds)
        } else {
            logDao.updateLog(log)
            if (tagIds != null) {
                logDao.replaceTagsForLog(log.id, tagIds, log.userId)
            }
        }
    }

    suspend fun deleteLogByIdForMode(id: String, userId: String, mode: DatabaseMode) {
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.deleteLogById(id, userId)
        } else {
            logDao.getLogById(id)?.let { logDao.deleteLog(it) }
        }
    }

    suspend fun getLogByIdForMode(id: String, userId: String, mode: DatabaseMode): LogEntry? {
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getLogById(id, userId)
        } else {
            logDao.getLogById(id)
        }
    }

    suspend fun getTagsForLogForMode(logId: String, userId: String, mode: DatabaseMode): List<Tag> {
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getTagsForLog(logId, userId)
        } else {
            logDao.getTagsForLog(logId)
        }
    }

    suspend fun getCategoryByIdForMode(id: String, mode: DatabaseMode, userId: String = ""): Category? {
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getCategoryById(id, userId)
        } else {
            logDao.getCategoryById(id)
        }
    }

    suspend fun togglePinForMode(id: String, userId: String, mode: DatabaseMode) {
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.togglePin(id, userId)
        } else {
            logDao.togglePin(id)
        }
    }

    suspend fun insertCategoryForMode(category: Category, mode: DatabaseMode): String {
        val finalCat = if (category.id.isBlank()) category.copy(id = UUID.randomUUID().toString()) else category
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.insertCategory(finalCat)
        } else {
            logDao.insertCategory(finalCat)
            finalCat.id
        }
    }

    suspend fun updateCategoryForMode(category: Category, mode: DatabaseMode) {
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.updateCategory(category)
        } else {
            logDao.updateCategory(category)
        }
    }

    suspend fun deleteCategoryForMode(category: Category, mode: DatabaseMode) {
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.deleteCategory(category)
        } else {
            logDao.deleteCategory(category)
        }
    }

    suspend fun insertTagForMode(tag: Tag, mode: DatabaseMode): String {
        val finalTag = if (tag.id.isBlank()) tag.copy(id = UUID.randomUUID().toString()) else tag
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.insertTag(finalTag)
        } else {
            logDao.insertTag(finalTag)
            finalTag.id
        }
    }

    suspend fun updateTagForMode(tag: Tag, mode: DatabaseMode) {
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.updateTag(tag)
        } else {
            logDao.updateTag(tag)
        }
    }

    suspend fun deleteTagForMode(tag: Tag, mode: DatabaseMode) {
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.deleteTag(tag)
        } else {
            logDao.deleteTag(tag)
        }
    }
}
