package com.example.myapplication.data

import com.example.myapplication.data.model.Category
import com.example.myapplication.data.model.CloudProvider
import com.example.myapplication.data.model.DatabaseMode
import com.example.myapplication.data.model.ExternalLogEntry
import com.example.myapplication.data.model.LogAttachment
import com.example.myapplication.data.model.LogEntry
import com.example.myapplication.data.model.Tag
import com.example.myapplication.data.model.User
import com.example.myapplication.data.supabase.SupabaseConnectionStatus
import com.example.myapplication.data.supabase.SupabaseLogService
import com.example.myapplication.data.supabase.SupabaseManager
import com.example.myapplication.util.ExistingLogFingerprint
import com.example.myapplication.util.FileUtils
import com.example.myapplication.util.ImportExportUtils
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import java.io.File
import java.util.UUID

data class ImportPreviewEntry(
    val message: String,
    val categoryName: String?,
    val tags: List<String>
)

data class UnifiedImportResult(
    val imported: Int,
    val skipped: Int,
    val failed: Int,
    val categories: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val preview: List<ImportPreviewEntry> = emptyList(),
    val errors: List<String> = emptyList()
)

@OptIn(ExperimentalCoroutinesApi::class)
class LogRepository(
    val logDao: LogDao,
    val databaseManager: DatabaseManager,
    val supabaseLogService: SupabaseLogService,
    val userManager: UserManager
) {

    val databaseMode: Flow<DatabaseMode> = userManager.databaseMode
    val cloudProvider: Flow<CloudProvider> = userManager.cloudProvider
    val supabaseError: StateFlow<String?> = supabaseLogService.workspaceError
    val supabaseConnectionStatus: StateFlow<SupabaseConnectionStatus> = supabaseLogService.connectionStatus

    suspend fun activeCloudProvider(): CloudProvider = userManager.cloudProvider.first()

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

    fun reportSupabaseOffline(
        message: String = "No internet connection. Cannot reach ${SupabaseManager.getActiveProvider().shortLabel} server."
    ) {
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

    private fun syncLogPrimaryAttachmentFields(log: LogEntry, attachments: List<LogAttachment>): LogEntry {
        val first = attachments.firstOrNull()
        return log.copy(
            attachmentName = first?.fileName,
            attachmentPath = first?.filePath,
            attachmentSize = first?.fileSize
        )
    }

    private suspend fun cleanupLocalLogFiles(logId: String, userId: String, legacyPath: String?, filesDir: File?) {
        if (filesDir == null) return
        val attachments = logDao.getAttachmentsForLogAndUser(logId, userId)
        attachments.forEach { FileUtils.deleteInternalFile(filesDir, it.filePath) }
        FileUtils.deleteInternalFile(filesDir, legacyPath)
    }

    suspend fun isAttachmentOwnedByUser(fileName: String, userId: String): Boolean {
        val cleanName = fileName.substringAfterLast('/').substringAfterLast('\\').trim()
        if (cleanName.isEmpty() || userId.isBlank()) return false
        return logDao.countAttachmentsOwnedByUser(userId, cleanName) > 0 ||
            logDao.countLegacyAttachmentsOwnedByUser(userId, cleanName) > 0
    }

    suspend fun insertLog(
        log: LogEntry,
        tagIds: List<String> = emptyList(),
        attachments: List<LogAttachment>? = null
    ): String {
        val mode = userManager.databaseMode.first()
        val finalLog = if (log.id.isBlank()) log.copy(id = UUID.randomUUID().toString()) else log
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.insertLog(finalLog, tagIds)
        } else {
            val effectiveAttachments = (attachments ?: if (!finalLog.attachmentPath.isNullOrBlank()) {
                listOf(
                    LogAttachment(
                        logId = finalLog.id,
                        userId = finalLog.userId,
                        fileName = finalLog.attachmentName ?: finalLog.attachmentPath.substringAfterLast('/'),
                        filePath = finalLog.attachmentPath,
                        fileSize = finalLog.attachmentSize ?: 0L,
                        createdAt = finalLog.createdAt
                    )
                )
            } else {
                emptyList()
            }).map { it.copy(logId = finalLog.id, userId = finalLog.userId) }

            val syncedLog = syncLogPrimaryAttachmentFields(finalLog, effectiveAttachments)
            logDao.insertLog(syncedLog)
            if (tagIds.isNotEmpty()) {
                logDao.replaceTagsForLog(syncedLog.id, tagIds, syncedLog.userId)
            }
            if (effectiveAttachments.isNotEmpty()) {
                logDao.replaceAttachmentsForLog(syncedLog.id, effectiveAttachments)
            }
            syncedLog.id
        }
    }

    suspend fun updateLog(
        log: LogEntry,
        tagIds: List<String>? = null,
        attachments: List<LogAttachment>? = null
    ) {
        val mode = userManager.databaseMode.first()
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.updateLog(log, tagIds)
        } else {
            val syncedLog = if (attachments != null) {
                syncLogPrimaryAttachmentFields(log, attachments)
            } else {
                log
            }
            val updatedRows = logDao.updateLogForUser(
                id = syncedLog.id,
                userId = syncedLog.userId,
                message = syncedLog.message,
                categoryId = syncedLog.categoryId,
                pinned = syncedLog.pinned,
                attachmentName = syncedLog.attachmentName,
                attachmentPath = syncedLog.attachmentPath,
                attachmentSize = syncedLog.attachmentSize,
                updatedAt = syncedLog.updatedAt
            )
            if (updatedRows > 0) {
                if (tagIds != null) {
                    logDao.replaceTagsForLog(syncedLog.id, tagIds, syncedLog.userId)
                }
                if (attachments != null) {
                    logDao.replaceAttachmentsForLog(
                        syncedLog.id,
                        attachments.map { it.copy(logId = syncedLog.id, userId = syncedLog.userId) }
                    )
                }
            }
        }
    }

    suspend fun deleteLog(log: LogEntry, filesDir: File? = null) {
        val mode = userManager.databaseMode.first()
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.deleteLogById(log.id, log.userId)
        } else {
            val owned = logDao.getLogByIdForUser(log.id, log.userId) ?: return
            cleanupLocalLogFiles(owned.id, log.userId, owned.attachmentPath, filesDir)
            logDao.deleteLogByIdAndUser(owned.id, log.userId)
        }
    }

    suspend fun deleteLogById(id: String, filesDir: File? = null) {
        val mode = userManager.databaseMode.first()
        val userId = userManager.loggedInUserId.first() ?: return
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.deleteLogById(id, userId)
        } else {
            logDao.getLogByIdForUser(id, userId)?.let {
                cleanupLocalLogFiles(it.id, userId, it.attachmentPath, filesDir)
                logDao.deleteLogByIdAndUser(it.id, userId)
            }
        }
    }

    suspend fun getLogById(id: String, userId: String): LogEntry? {
        val mode = userManager.databaseMode.first()
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getLogById(id, userId)
        } else {
            logDao.getLogByIdForUser(id, userId)
        }
    }

    suspend fun getCategoryById(id: String): Category? {
        val mode = userManager.databaseMode.first()
        val userId = userManager.loggedInUserId.first() ?: return null
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getCategoryById(id, userId)
        } else {
            logDao.getCategoryByIdForUser(id, userId)
        }
    }

    suspend fun togglePin(id: String) {
        val mode = userManager.databaseMode.first()
        val userId = userManager.loggedInUserId.first() ?: return
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.togglePin(id, userId)
        } else {
            logDao.togglePinForUser(id, userId)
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
        return bulkSetPinnedForMode(logs, pinned, userManager.databaseMode.first())
    }

    suspend fun bulkSetCategory(logs: List<LogWithCategory>, categoryId: String?): Int {
        return bulkSetCategoryForMode(logs, categoryId, userManager.databaseMode.first())
    }

    suspend fun bulkModifyTag(logs: List<LogWithCategory>, tagId: String, add: Boolean): Int {
        return bulkModifyTagForMode(logs, tagId, add, userManager.databaseMode.first())
    }

    suspend fun bulkDeleteLogs(logs: List<LogWithCategory>, filesDir: File? = null): Int {
        return bulkDeleteLogsForMode(logs, userManager.databaseMode.first(), filesDir)
    }

    suspend fun bulkSetPinnedForMode(logs: List<LogWithCategory>, pinned: Boolean, mode: DatabaseMode): Int {
        if (logs.isEmpty()) return 0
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

    suspend fun bulkSetCategoryForMode(logs: List<LogWithCategory>, categoryId: String?, mode: DatabaseMode): Int {
        if (logs.isEmpty()) return 0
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

    suspend fun bulkModifyTagForMode(logs: List<LogWithCategory>, tagId: String, add: Boolean, mode: DatabaseMode): Int {
        if (logs.isEmpty()) return 0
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

    suspend fun bulkDeleteLogsForMode(
        logs: List<LogWithCategory>,
        mode: DatabaseMode,
        filesDir: File? = null
    ): Int {
        if (logs.isEmpty()) return 0
        var deleted = 0
        for (item in logs) {
            if (mode == DatabaseMode.SUPABASE) {
                supabaseLogService.deleteLogById(item.log.id, item.log.userId, refreshAfter = false)
            } else {
                if (filesDir != null) {
                    item.effectiveAttachments().forEach { FileUtils.deleteInternalFile(filesDir, it.filePath) }
                }
                logDao.deleteLog(item.log)
            }
            deleted++
        }
        if (mode == DatabaseMode.SUPABASE && deleted > 0) {
            supabaseLogService.refreshWorkspaceCache()
        }
        return deleted
    }

    suspend fun importLogsForMode(
        userId: String,
        entries: List<ExternalLogEntry>,
        mode: DatabaseMode,
        fallbackToGeneralCategory: Boolean = false
    ): UnifiedImportResult {
        if (entries.isEmpty()) {
            return UnifiedImportResult(imported = 0, skipped = 0, failed = 0)
        }
        if (mode == DatabaseMode.SUPABASE) {
            val res = supabaseLogService.importLogsToCmsDetailed(entries)
            return UnifiedImportResult(
                imported = res.imported,
                skipped = res.skipped,
                failed = res.failed,
                categories = res.categories,
                tags = res.tags,
                preview = res.preview.map {
                    ImportPreviewEntry(
                        message = it.message,
                        categoryName = it.categoryName,
                        tags = it.tags
                    )
                },
                errors = res.errors
            )
        }

        val existingLogs = logDao.getFilteredLogs(userId, "", "", "").first()
        val existingFingerprints = existingLogs.map {
            ExistingLogFingerprint(
                id = it.log.id,
                message = it.log.message,
                categoryName = it.categoryName,
                tagNames = it.tags.map { t -> t.name },
                createdAtMillis = it.log.createdAt
            )
        }
        val partition = ImportExportUtils.partitionImportRecords(entries, existingFingerprints)
        val categories = logDao.getAllCategoriesList(userId).toMutableList()
        val tags = logDao.getAllTagsList(userId).toMutableList()
        val existingIds = existingLogs.map { it.log.id }.toHashSet()

        var imported = 0
        var failed = partition.invalidCount
        val errors = partition.errors.toMutableList()
        val usedCategories = linkedSetOf<String>()
        val usedTags = linkedSetOf<String>()
        val preview = mutableListOf<ImportPreviewEntry>()

        for (extLog in partition.toImport) {
            try {
                var catId: String? = null
                var resolvedCatName: String? = null

                if (!extLog.categoryId.isNullOrBlank()) {
                    val byId = categories.find { it.id == extLog.categoryId }
                    if (byId != null) {
                        catId = byId.id
                        resolvedCatName = byId.name
                    }
                }

                if (catId == null && !extLog.categoryName.isNullOrBlank() && !extLog.categoryName.equals("Uncategorized", ignoreCase = true)) {
                    val cleanCatName = extLog.categoryName.trim()
                    val match = categories.find { it.name.equals(cleanCatName, ignoreCase = true) }
                    if (match != null) {
                        catId = match.id
                        resolvedCatName = match.name
                    } else {
                        val newCat = Category(
                            id = UUID.randomUUID().toString(),
                            userId = userId,
                            name = cleanCatName,
                            color = extLog.categoryColor?.takeIf { it.isNotBlank() } ?: "#3b82f6"
                        )
                        logDao.insertCategory(newCat)
                        categories.add(newCat)
                        catId = newCat.id
                        resolvedCatName = newCat.name
                    }
                }

                if (catId == null && fallbackToGeneralCategory) {
                    val fallbackCat = categories.find { it.name.equals("General", ignoreCase = true) }
                        ?: categories.firstOrNull()
                    if (fallbackCat != null) {
                        catId = fallbackCat.id
                        resolvedCatName = fallbackCat.name
                    }
                }

                val cleanTags = extLog.tags
                    .map { it.trim().removePrefix("#").trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                val resolvedTagIds = cleanTags.map { cleanName ->
                    val existingTag = tags.find { it.name.equals(cleanName, ignoreCase = true) }
                    if (existingTag != null) {
                        existingTag.id
                    } else {
                        val importedColor = extLog.tagColors.entries
                            .firstOrNull { it.key.equals(cleanName, ignoreCase = true) }
                            ?.value
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?: "#64748b"
                        val newTag = Tag(
                            id = UUID.randomUUID().toString(),
                            userId = userId,
                            name = cleanName,
                            color = importedColor
                        )
                        logDao.insertTag(newTag)
                        tags.add(newTag)
                        newTag.id
                    }
                }

                val createdTs = ImportExportUtils.parseTimestamp(extLog.createdAt)
                val updatedTs = ImportExportUtils.parseTimestampOrNull(extLog.updatedAt) ?: createdTs

                val preferredId = extLog.id?.trim()?.takeIf { it.isNotEmpty() && !existingIds.contains(it) && logDao.getLogById(it) == null }
                val finalId = preferredId ?: UUID.randomUUID().toString()
                existingIds.add(finalId)

                val log = LogEntry(
                    id = finalId,
                    userId = userId,
                    message = extLog.message,
                    categoryId = catId,
                    pinned = extLog.pinned,
                    createdAt = createdTs,
                    updatedAt = updatedTs,
                    attachmentName = extLog.attachmentName,
                    attachmentPath = extLog.attachmentPath,
                    attachmentSize = extLog.attachmentSize
                )
                logDao.insertLog(log)
                if (resolvedTagIds.isNotEmpty()) {
                    logDao.replaceTagsForLog(log.id, resolvedTagIds, userId)
                }

                imported++
                if (!resolvedCatName.isNullOrBlank()) usedCategories.add(resolvedCatName)
                usedTags.addAll(cleanTags)
                if (preview.size < 50) {
                    preview.add(
                        ImportPreviewEntry(
                            message = extLog.message,
                            categoryName = resolvedCatName,
                            tags = cleanTags
                        )
                    )
                }
            } catch (e: Exception) {
                failed++
                if (errors.size < 20) {
                    errors.add(e.localizedMessage ?: "Failed to import entry")
                }
            }
        }

        return UnifiedImportResult(
            imported = imported,
            skipped = partition.skippedCount,
            failed = failed,
            categories = usedCategories.toList(),
            tags = usedTags.toList(),
            preview = preview,
            errors = errors
        )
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
            logDao.updateCategoryForUser(category.id, category.userId, category.name, category.color)
        }
    }

    suspend fun deleteCategory(category: Category) {
        val mode = userManager.databaseMode.first()
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.deleteCategory(category)
        } else {
            logDao.deleteCategoryByIdAndUser(category.id, category.userId)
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
            logDao.updateTagForUser(tag.id, tag.userId, tag.name, tag.color)
        }
    }

    suspend fun deleteTag(tag: Tag) {
        val mode = userManager.databaseMode.first()
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.deleteTag(tag)
        } else {
            logDao.deleteTagByIdAndUser(tag.id, tag.userId)
        }
    }

    suspend fun switchDatabaseMode(mode: DatabaseMode) {
        userManager.setDatabaseMode(mode)
    }

    suspend fun syncLocalToSupabase(userId: String, localUserIdOverride: String? = null): Int {
        val provider = userManager.cloudProvider.first()
        if (!SupabaseManager.isConfigured(provider)) {
            throw IllegalStateException("${provider.label} is not configured yet. Set its endpoint URL and anon key first.")
        }
        if (!userManager.isInternetAvailable()) {
            throw IllegalStateException("No internet connection. Cannot reach ${provider.shortLabel} server.")
        }
        if (!supabaseLogService.hasActiveSession()) {
            throw IllegalStateException("Sign out and sign in with ${provider.label} mode first to establish a secure cloud session.")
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
        val provider = userManager.cloudProvider.first()
        if (!SupabaseManager.isConfigured(provider)) {
            throw IllegalStateException("${provider.label} is not configured yet. Set its endpoint URL and anon key first.")
        }
        if (!userManager.isInternetAvailable()) {
            throw IllegalStateException("No internet connection. Cannot reach ${provider.shortLabel} server.")
        }
        if (!supabaseLogService.hasActiveSession()) {
            throw IllegalStateException("Sign out and sign in with ${provider.label} mode first to establish a secure cloud session.")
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
            val updatedRows = logDao.updateLogForUser(
                id = log.id,
                userId = log.userId,
                message = log.message,
                categoryId = log.categoryId,
                pinned = log.pinned,
                attachmentName = log.attachmentName,
                attachmentPath = log.attachmentPath,
                attachmentSize = log.attachmentSize,
                updatedAt = log.updatedAt
            )
            if (updatedRows > 0 && tagIds != null) {
                logDao.replaceTagsForLog(log.id, tagIds, log.userId)
            }
        }
    }

    suspend fun deleteLogByIdForMode(id: String, userId: String, mode: DatabaseMode, filesDir: File? = null) {
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.deleteLogById(id, userId)
        } else {
            logDao.getLogByIdForUser(id, userId)?.let {
                cleanupLocalLogFiles(it.id, userId, it.attachmentPath, filesDir)
                logDao.deleteLogByIdAndUser(it.id, userId)
            }
        }
    }

    suspend fun getAttachmentsForLogForMode(logId: String, userId: String, mode: DatabaseMode): List<LogAttachment> {
        return if (mode == DatabaseMode.SUPABASE) {
            emptyList()
        } else {
            logDao.getAttachmentsForLogAndUser(logId, userId)
        }
    }

    suspend fun addAttachmentsForLogForMode(
        logId: String,
        userId: String,
        newAttachments: List<LogAttachment>,
        mode: DatabaseMode
    ): LogEntry? {
        if (mode == DatabaseMode.SUPABASE) return null
        val log = logDao.getLogById(logId) ?: return null
        if (log.userId != userId) return null

        val existing = logDao.getAttachmentsForLog(logId).toMutableList()
        if (existing.isEmpty() && !log.attachmentPath.isNullOrBlank()) {
            val legacyAtt = LogAttachment(
                logId = log.id,
                userId = log.userId,
                fileName = log.attachmentName ?: log.attachmentPath.substringAfterLast('/'),
                filePath = log.attachmentPath,
                fileSize = log.attachmentSize ?: 0L,
                createdAt = log.createdAt
            )
            logDao.insertAttachment(legacyAtt)
            existing.add(legacyAtt)
        }

        val normalizedNew = newAttachments.map {
            it.copy(logId = log.id, userId = log.userId)
        }
        if (normalizedNew.isNotEmpty()) {
            logDao.insertAttachments(normalizedNew)
        }

        val all = existing + normalizedNew
        val updated = syncLogPrimaryAttachmentFields(
            log.copy(updatedAt = System.currentTimeMillis()),
            all
        )
        logDao.updateLog(updated)
        return updated
    }

    suspend fun deleteAttachmentByIdForMode(
        logId: String,
        attachmentId: String,
        userId: String,
        mode: DatabaseMode,
        filesDir: File? = null
    ): LogEntry? {
        if (mode == DatabaseMode.SUPABASE) return null
        val log = logDao.getLogById(logId) ?: return null
        if (log.userId != userId) return null

        val target = logDao.getAttachmentById(attachmentId)?.takeIf { it.logId == logId }
        if (target != null) {
            logDao.deleteAttachmentById(target.id)
            if (filesDir != null) {
                FileUtils.deleteInternalFile(filesDir, target.filePath)
            }
        } else if (attachmentId == "legacy_${log.id}") {
            if (filesDir != null) {
                FileUtils.deleteInternalFile(filesDir, log.attachmentPath)
            }
        }

        val remaining = logDao.getAttachmentsForLog(logId)
        val updated = syncLogPrimaryAttachmentFields(
            log.copy(updatedAt = System.currentTimeMillis()),
            remaining
        )
        logDao.updateLog(updated)
        return updated
    }

    suspend fun deleteAllAttachmentsForLogForMode(
        logId: String,
        userId: String,
        mode: DatabaseMode,
        filesDir: File? = null
    ): LogEntry? {
        if (mode == DatabaseMode.SUPABASE) return null
        val log = logDao.getLogById(logId) ?: return null
        if (log.userId != userId) return null

        if (filesDir != null) {
            logDao.getAttachmentsForLog(logId).forEach { FileUtils.deleteInternalFile(filesDir, it.filePath) }
            FileUtils.deleteInternalFile(filesDir, log.attachmentPath)
        }
        logDao.deleteAttachmentsForLog(logId)
        val updated = log.copy(
            attachmentName = null,
            attachmentPath = null,
            attachmentSize = null,
            updatedAt = System.currentTimeMillis()
        )
        logDao.updateLog(updated)
        return updated
    }

    suspend fun getLogByIdForMode(id: String, userId: String, mode: DatabaseMode): LogEntry? {
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getLogById(id, userId)
        } else {
            logDao.getLogByIdForUser(id, userId)
        }
    }

    suspend fun getTagsForLogForMode(logId: String, userId: String, mode: DatabaseMode): List<Tag> {
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getTagsForLog(logId, userId)
        } else {
            val owned = logDao.getLogByIdForUser(logId, userId) ?: return emptyList()
            logDao.getTagsForLog(owned.id)
        }
    }

    suspend fun getCategoryByIdForMode(id: String, mode: DatabaseMode, userId: String = ""): Category? {
        return if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.getCategoryById(id, userId)
        } else {
            if (userId.isBlank()) null else logDao.getCategoryByIdForUser(id, userId)
        }
    }

    suspend fun togglePinForMode(id: String, userId: String, mode: DatabaseMode) {
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.togglePin(id, userId)
        } else {
            logDao.togglePinForUser(id, userId)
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
            logDao.updateCategoryForUser(category.id, category.userId, category.name, category.color)
        }
    }

    suspend fun deleteCategoryForMode(category: Category, mode: DatabaseMode) {
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.deleteCategory(category)
        } else {
            logDao.deleteCategoryByIdAndUser(category.id, category.userId)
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
            logDao.updateTagForUser(tag.id, tag.userId, tag.name, tag.color)
        }
    }

    suspend fun deleteTagForMode(tag: Tag, mode: DatabaseMode) {
        if (mode == DatabaseMode.SUPABASE) {
            supabaseLogService.deleteTag(tag)
        } else {
            logDao.deleteTagByIdAndUser(tag.id, tag.userId)
        }
    }
}
