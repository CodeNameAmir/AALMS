package com.example.myapplication.data

import androidx.room.*
import com.example.myapplication.data.model.Category
import com.example.myapplication.data.model.LogAttachment
import com.example.myapplication.data.model.LogEntry
import com.example.myapplication.data.model.LogTag
import com.example.myapplication.data.model.Tag
import com.example.myapplication.data.model.User
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Dao
interface LogDao {
    // --- Users ---
    @Query("SELECT * FROM users WHERE username = :username LIMIT 1")
    suspend fun getUserByUsername(username: String): User?

    @Query("SELECT * FROM users WHERE LOWER(username) = LOWER(:username) AND TRIM(password_hash) != '' LIMIT 1")
    suspend fun getLocalUserByUsernameIgnoreCase(username: String): User?

    @Query("SELECT * FROM users WHERE LOWER(username) = LOWER(:username) AND TRIM(password_hash) = '' LIMIT 1")
    suspend fun getCloudMirrorUserByUsernameIgnoreCase(username: String): User?

    @Query("SELECT * FROM users WHERE id = :id LIMIT 1")
    suspend fun getUserById(id: String): User?

    @Query("SELECT * FROM users WHERE id = :id AND TRIM(password_hash) != '' LIMIT 1")
    suspend fun getLocalUserById(id: String): User?

    @Query("SELECT COUNT(*) FROM users")
    suspend fun getUserCount(): Int

    @Query("SELECT COUNT(*) FROM users WHERE TRIM(password_hash) != ''")
    suspend fun getLocalUserCount(): Int

    @Query("SELECT COUNT(*) FROM logs WHERE user_id = :userId")
    suspend fun countLogsForUser(userId: String): Int

    @Query("SELECT * FROM users ORDER BY username ASC")
    fun getAllUsers(): Flow<List<User>>

    @Query("SELECT * FROM users WHERE TRIM(password_hash) != '' ORDER BY username ASC")
    fun getAllLocalUsers(): Flow<List<User>>

    @Query("SELECT user_id FROM logs GROUP BY user_id ORDER BY COUNT(*) DESC LIMIT 1")
    suspend fun getPrimaryLogOwnerUserId(): String?

    @Query("""
        SELECT logs.user_id FROM logs
        INNER JOIN users ON logs.user_id = users.id
        WHERE TRIM(users.password_hash) != ''
        GROUP BY logs.user_id
        ORDER BY COUNT(*) DESC
        LIMIT 1
    """)
    suspend fun getPrimaryLocalLogOwnerUserId(): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUser(user: User): Long

    @Update
    suspend fun updateUser(user: User)

    @Transaction
    suspend fun createLocalUserHandlingLegacyMirror(
        username: String,
        passwordHash: String,
        mustChangePassword: Boolean
    ): User? {
        if (getLocalUserByUsernameIgnoreCase(username) != null) {
            return null
        }
        val legacyMirror = getCloudMirrorUserByUsernameIgnoreCase(username)
        if (legacyMirror != null) {
            return if (countLogsForUser(legacyMirror.id) == 0) {
                deleteUserAndData(legacyMirror.id)
                val newUser = User(
                    username = username,
                    passwordHash = passwordHash,
                    mustChangePassword = mustChangePassword
                )
                insertUser(newUser)
                newUser
            } else {
                val upgraded = legacyMirror.copy(
                    username = username,
                    passwordHash = passwordHash,
                    mustChangePassword = mustChangePassword
                )
                updateUser(upgraded)
                upgraded
            }
        }
        val newUser = User(
            username = username,
            passwordHash = passwordHash,
            mustChangePassword = mustChangePassword
        )
        insertUser(newUser)
        return newUser
    }

    @Query("SELECT file_path FROM log_attachments WHERE user_id = :userId")
    suspend fun getAllAttachmentPathsForUser(userId: String): List<String>

    @Query("SELECT attachment_path FROM logs WHERE user_id = :userId AND attachment_path IS NOT NULL AND TRIM(attachment_path) != ''")
    suspend fun getAllLegacyAttachmentPathsForUser(userId: String): List<String>

    @Query("DELETE FROM log_attachments WHERE user_id = :userId")
    suspend fun deleteAllAttachmentsForUser(userId: String)

    @Query("DELETE FROM log_tags WHERE user_id = :userId")
    suspend fun deleteAllLogTagsForUser(userId: String)

    @Query("DELETE FROM logs WHERE user_id = :userId")
    suspend fun deleteAllLogsForUser(userId: String)

    @Query("DELETE FROM tags WHERE user_id = :userId")
    suspend fun deleteAllTagsForUser(userId: String)

    @Query("DELETE FROM categories WHERE user_id = :userId")
    suspend fun deleteAllCategoriesForUser(userId: String)

    @Query("DELETE FROM users WHERE id = :userId")
    suspend fun deleteUserById(userId: String)

    @Transaction
    suspend fun deleteUserAndData(userId: String) {
        deleteAllAttachmentsForUser(userId)
        deleteAllLogTagsForUser(userId)
        deleteAllLogsForUser(userId)
        deleteAllTagsForUser(userId)
        deleteAllCategoriesForUser(userId)
        deleteUserById(userId)
    }

    // --- Categories ---
    @Query("SELECT * FROM categories WHERE user_id = :userId ORDER BY name ASC")
    fun getAllCategories(userId: String): Flow<List<Category>>

    @Query("SELECT * FROM categories WHERE user_id = :userId ORDER BY created_at ASC, name ASC")
    suspend fun getAllCategoriesList(userId: String): List<Category>

    @Query("SELECT * FROM categories WHERE user_id = :userId AND LOWER(TRIM(name)) = LOWER(TRIM(:name)) LIMIT 1")
    suspend fun getCategoryByName(userId: String, name: String): Category?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategory(category: Category): Long

    @Update
    suspend fun updateCategory(category: Category)

    @Delete
    suspend fun deleteCategory(category: Category)

    @Query("SELECT * FROM categories WHERE id = :id LIMIT 1")
    suspend fun getCategoryById(id: String): Category?

    @Query("SELECT * FROM categories WHERE id = :id AND user_id = :userId LIMIT 1")
    suspend fun getCategoryByIdForUser(id: String, userId: String): Category?

    @Query("UPDATE categories SET name = :name, color = :color WHERE id = :id AND user_id = :userId")
    suspend fun updateCategoryForUser(id: String, userId: String, name: String, color: String): Int

    @Query("DELETE FROM categories WHERE id = :id AND user_id = :userId")
    suspend fun deleteCategoryByIdAndUser(id: String, userId: String): Int

    @Query("SELECT COUNT(*) FROM categories WHERE user_id = :userId")
    suspend fun getCategoryCount(userId: String): Int

    @Query("UPDATE logs SET category_id = :targetCategoryId WHERE user_id = :userId AND category_id = :duplicateCategoryId")
    suspend fun reassignLogsCategory(userId: String, duplicateCategoryId: String, targetCategoryId: String)

    // --- Tags ---
    @Query("SELECT * FROM tags WHERE user_id = :userId ORDER BY name ASC")
    fun getAllTags(userId: String): Flow<List<Tag>>

    @Query("SELECT * FROM tags WHERE user_id = :userId ORDER BY created_at ASC, name ASC")
    suspend fun getAllTagsList(userId: String): List<Tag>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTag(tag: Tag): Long

    @Update
    suspend fun updateTag(tag: Tag)

    @Delete
    suspend fun deleteTag(tag: Tag)

    @Query("SELECT * FROM tags WHERE id = :id LIMIT 1")
    suspend fun getTagById(id: String): Tag?

    @Query("SELECT * FROM tags WHERE id = :id AND user_id = :userId LIMIT 1")
    suspend fun getTagByIdForUser(id: String, userId: String): Tag?

    @Query("UPDATE tags SET name = :name, color = :color WHERE id = :id AND user_id = :userId")
    suspend fun updateTagForUser(id: String, userId: String, name: String, color: String): Int

    @Query("DELETE FROM tags WHERE id = :id AND user_id = :userId")
    suspend fun deleteTagByIdAndUser(id: String, userId: String): Int

    @Query("SELECT * FROM tags WHERE user_id = :userId AND LOWER(TRIM(name)) = LOWER(TRIM(:name)) LIMIT 1")
    suspend fun getTagByName(userId: String, name: String): Tag?

    // --- Log Tags ---
    @Query("SELECT * FROM log_tags WHERE user_id = :userId")
    suspend fun getAllLogTagsForUser(userId: String): List<LogTag>

    @Query("SELECT * FROM log_tags WHERE log_id = :logId")
    suspend fun getLogTagsForLog(logId: String): List<LogTag>

    @Query("""
        SELECT tags.* FROM tags
        INNER JOIN log_tags ON tags.id = log_tags.tag_id
        WHERE log_tags.log_id = :logId
        ORDER BY tags.name ASC
    """)
    suspend fun getTagsForLog(logId: String): List<Tag>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLogTag(logTag: LogTag)

    @Query("UPDATE OR IGNORE log_tags SET tag_id = :targetTagId WHERE user_id = :userId AND tag_id = :duplicateTagId")
    suspend fun reassignLogTags(userId: String, duplicateTagId: String, targetTagId: String)

    @Query("DELETE FROM log_tags WHERE user_id = :userId AND tag_id = :duplicateTagId")
    suspend fun deleteLogTagsByTagId(userId: String, duplicateTagId: String)

    @Query("DELETE FROM log_tags WHERE log_id = :logId")
    suspend fun deleteLogTagsForLog(logId: String)

    @Query("DELETE FROM log_tags WHERE log_id = :logId AND user_id = :userId")
    suspend fun deleteLogTagsForLogAndUser(logId: String, userId: String)

    @Transaction
    suspend fun replaceTagsForLog(logId: String, tagIds: List<String>, userId: String) {
        deleteLogTagsForLog(logId)
        tagIds.distinct().forEach { tagId ->
            insertLogTag(LogTag(logId = logId, tagId = tagId, userId = userId))
        }
    }

    @Transaction
    suspend fun deduplicateTaxonomy(userId: String) {
        val categoriesByKey = getAllCategoriesList(userId)
            .groupBy { it.name.trim().lowercase() }
        for ((key, group) in categoriesByKey) {
            if (key.isEmpty() || group.size <= 1) continue
            val canonical = group.first()
            for (duplicate in group.drop(1)) {
                reassignLogsCategory(userId, duplicate.id, canonical.id)
                deleteCategory(duplicate)
            }
        }

        val tagsByKey = getAllTagsList(userId)
            .groupBy { it.name.trim().lowercase() }
        for ((key, group) in tagsByKey) {
            if (key.isEmpty() || group.size <= 1) continue
            val canonical = group.first()
            for (duplicate in group.drop(1)) {
                reassignLogTags(userId, duplicate.id, canonical.id)
                deleteLogTagsByTagId(userId, duplicate.id)
                deleteTag(duplicate)
            }
        }
    }

    @Query("SELECT * FROM logs WHERE user_id = :userId")
    suspend fun getAllLogsList(userId: String): List<LogEntry>

    // --- Logs ---
    @Transaction
    @Query("""
        SELECT logs.*, categories.name as categoryName, categories.color as categoryColor
        FROM logs
        LEFT JOIN categories ON logs.category_id = categories.id
        WHERE logs.user_id = :userId
        AND (
            :search = ''
            OR logs.message LIKE '%' || :search || '%'
            OR COALESCE(categories.name, '') LIKE '%' || :search || '%'
            OR EXISTS (
                SELECT 1 FROM log_tags
                INNER JOIN tags ON tags.id = log_tags.tag_id
                WHERE log_tags.log_id = logs.id
                AND (tags.name LIKE '%' || :search || '%' OR '#' || tags.name LIKE '%' || :search || '%')
            )
        )
        AND (:tagId = '' OR EXISTS (
            SELECT 1 FROM log_tags WHERE log_tags.log_id = logs.id AND log_tags.tag_id = :tagId
        ))
        AND (
            :categoryId = ''
            OR (:categoryId = '__uncategorized__' AND (logs.category_id IS NULL OR logs.category_id = ''))
            OR logs.category_id = :categoryId
        )
        AND (:startDate = 0 OR logs.created_at >= :startDate)
        AND (:endDate = 0 OR logs.created_at <= :endDate)
        AND (:pinned = 0 OR logs.pinned = 1)
        AND (
            :hasFile = 0
            OR (logs.attachment_path IS NOT NULL AND TRIM(logs.attachment_path) != '')
            OR EXISTS (SELECT 1 FROM log_attachments WHERE log_attachments.log_id = logs.id)
        )
        ORDER BY logs.pinned DESC, logs.created_at DESC
    """)
    fun getFilteredLogs(
        userId: String,
        search: String,
        tagId: String,
        categoryId: String,
        pinned: Boolean = false,
        hasFile: Boolean = false,
        startDate: Long = 0,
        endDate: Long = 0
    ): Flow<List<LogWithCategory>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLog(log: LogEntry): Long

    @Update
    suspend fun updateLog(log: LogEntry)

    @Delete
    suspend fun deleteLog(log: LogEntry)

    @Query("UPDATE logs SET pinned = NOT pinned, updated_at = :updatedAt WHERE id = :id")
    suspend fun togglePin(id: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE logs SET pinned = NOT pinned, updated_at = :updatedAt WHERE id = :id AND user_id = :userId")
    suspend fun togglePinForUser(id: String, userId: String, updatedAt: Long = System.currentTimeMillis()): Int

    @Query("SELECT * FROM logs WHERE id = :id LIMIT 1")
    suspend fun getLogById(id: String): LogEntry?

    @Query("SELECT * FROM logs WHERE id = :id AND user_id = :userId LIMIT 1")
    suspend fun getLogByIdForUser(id: String, userId: String): LogEntry?

    @Query("DELETE FROM logs WHERE id = :id AND user_id = :userId")
    suspend fun deleteLogByIdAndUser(id: String, userId: String): Int

    @Query("""
        UPDATE logs
        SET message = :message,
            category_id = :categoryId,
            pinned = :pinned,
            attachment_name = :attachmentName,
            attachment_path = :attachmentPath,
            attachment_size = :attachmentSize,
            updated_at = :updatedAt
        WHERE id = :id AND user_id = :userId
    """)
    suspend fun updateLogForUser(
        id: String,
        userId: String,
        message: String,
        categoryId: String?,
        pinned: Boolean,
        attachmentName: String?,
        attachmentPath: String?,
        attachmentSize: Long?,
        updatedAt: Long
    ): Int

    // --- Log Attachments ---
    @Query("SELECT * FROM log_attachments WHERE log_id = :logId ORDER BY created_at ASC")
    suspend fun getAttachmentsForLog(logId: String): List<LogAttachment>

    @Query("SELECT * FROM log_attachments WHERE log_id = :logId AND user_id = :userId ORDER BY created_at ASC")
    suspend fun getAttachmentsForLogAndUser(logId: String, userId: String): List<LogAttachment>

    @Query("SELECT * FROM log_attachments WHERE id = :attachmentId LIMIT 1")
    suspend fun getAttachmentById(attachmentId: String): LogAttachment?

    @Query("""
        SELECT COUNT(*) FROM log_attachments
        WHERE user_id = :userId
          AND (file_name = :fileName OR file_path = :fileName OR file_path LIKE '%/' || :fileName)
    """)
    suspend fun countAttachmentsOwnedByUser(userId: String, fileName: String): Int

    @Query("""
        SELECT COUNT(*) FROM logs
        WHERE user_id = :userId
          AND (attachment_path = :fileName OR attachment_path LIKE '%/' || :fileName)
    """)
    suspend fun countLegacyAttachmentsOwnedByUser(userId: String, fileName: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttachment(attachment: LogAttachment)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAttachments(attachments: List<LogAttachment>)

    @Query("DELETE FROM log_attachments WHERE id = :attachmentId AND user_id = :userId")
    suspend fun deleteAttachmentByIdAndUser(attachmentId: String, userId: String): Int

    @Query("DELETE FROM log_attachments WHERE log_id = :logId AND user_id = :userId")
    suspend fun deleteAttachmentsForLogAndUser(logId: String, userId: String): Int

    @Query("DELETE FROM log_attachments WHERE id = :attachmentId")
    suspend fun deleteAttachmentById(attachmentId: String)

    @Query("DELETE FROM log_attachments WHERE log_id = :logId")
    suspend fun deleteAttachmentsForLog(logId: String)

    @Transaction
    suspend fun replaceAttachmentsForLog(logId: String, attachments: List<LogAttachment>) {
        deleteAttachmentsForLog(logId)
        if (attachments.isNotEmpty()) {
            insertAttachments(attachments.map { it.copy(logId = logId) })
        }
    }

    // --- Stats ---
    @Query("SELECT COUNT(*) FROM logs WHERE user_id = :userId")
    fun getLogCount(userId: String): Flow<Int>

    @Query("""
        SELECT tags.id as tagId, tags.name as tagName, tags.color as tagColor, COUNT(log_tags.log_id) as count
        FROM log_tags
        INNER JOIN tags ON log_tags.tag_id = tags.id
        INNER JOIN logs ON log_tags.log_id = logs.id
        WHERE logs.user_id = :userId
        GROUP BY tags.id
        ORDER BY count DESC
    """)
    fun getLogCountsByTag(userId: String): Flow<List<TagCount>>

    @Query("""
        SELECT COALESCE(logs.category_id, '') as categoryId,
               COALESCE(categories.name, 'Uncategorized') as categoryName,
               COALESCE(categories.color, '#64748b') as categoryColor,
               COUNT(*) as count
        FROM logs
        LEFT JOIN categories ON logs.category_id = categories.id
        WHERE logs.user_id = :userId
        GROUP BY logs.category_id
        ORDER BY count DESC
    """)
    fun getLogCountsByCategory(userId: String): Flow<List<CategoryCount>>

    @Query("""
        SELECT date(created_at / 1000, 'unixepoch') as day, COUNT(*) as count
        FROM logs
        WHERE user_id = :userId
        GROUP BY day
        ORDER BY day DESC
        LIMIT 30
    """)
    fun getLogCountsByDay(userId: String): Flow<List<DayCount>>
}

@Serializable
data class LogWithCategory(
    @Embedded val log: LogEntry,
    val categoryName: String?,
    val categoryColor: String?,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = LogTag::class,
            parentColumn = "log_id",
            entityColumn = "tag_id"
        )
    )
    val tags: List<Tag> = emptyList(),
    @Relation(
        parentColumn = "id",
        entityColumn = "log_id"
    )
    val attachments: List<LogAttachment> = emptyList()
)

fun LogWithCategory.effectiveAttachments(): List<LogAttachment> {
    if (attachments.isNotEmpty()) {
        return attachments.sortedBy { it.createdAt }
    }
    val legacyPath = log.attachmentPath?.takeIf { it.isNotBlank() } ?: return emptyList()
    val legacyName = log.attachmentName?.takeIf { it.isNotBlank() }
        ?: legacyPath.substringAfterLast('/')
    return listOf(
        LogAttachment(
            id = "legacy_${log.id}",
            logId = log.id,
            userId = log.userId,
            fileName = legacyName,
            filePath = legacyPath,
            fileSize = log.attachmentSize ?: 0L,
            createdAt = log.createdAt
        )
    )
}

@Serializable
data class TagCount(
    val tagId: String,
    val tagName: String,
    val tagColor: String,
    val count: Int
)

@Serializable
data class CategoryCount(
    val categoryId: String,
    val categoryName: String,
    val categoryColor: String,
    val count: Int
)

@Serializable
data class DayCount(
    val day: String,
    val count: Int
)
