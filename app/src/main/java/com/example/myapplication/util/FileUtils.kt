package com.example.myapplication.util

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import com.example.myapplication.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale

class AttachmentTooLargeException(val maxBytes: Long) :
    IllegalArgumentException("Attachment exceeds maximum allowed size of ${maxBytes / (1024L * 1024L)} MB")

data class SavedAttachment(
    val fileName: String,
    val filePath: String,
    val fileSize: Long
)

object FileUtils {
    const val MAX_ATTACHMENT_SIZE_BYTES = 10L * 1024L * 1024L // 10 MB
    private const val MAX_FILE_NAME_LENGTH = 180
    private val INVALID_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F\\u007F]")
    private val LEGACY_ATTACH_REGEX = Regex("^attach_\\d+_(.+)$")

    fun sanitizeFileName(rawName: String?): String {
        val baseOnly = rawName
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.replace(INVALID_FILENAME_CHARS, "_")
            ?.trim()
            ?.trimEnd('.')
            ?.trim()
            ?: ""

        if (baseOnly.isEmpty() || baseOnly == "." || baseOnly == "..") {
            return "attachment"
        }

        if (baseOnly.length <= MAX_FILE_NAME_LENGTH) {
            return baseOnly
        }

        val lastDot = baseOnly.lastIndexOf('.')
        return if (lastDot > 0) {
            val ext = baseOnly.substring(lastDot)
            val maxStemLen = (MAX_FILE_NAME_LENGTH - ext.length).coerceAtLeast(16)
            baseOnly.substring(0, lastDot.coerceAtMost(maxStemLen)).trimEnd() + ext
        } else {
            baseOnly.take(MAX_FILE_NAME_LENGTH).trimEnd()
        }
    }

    fun splitFileName(fileName: String): Pair<String, String> {
        val lastDot = fileName.lastIndexOf('.')
        return if (lastDot > 0 && lastDot < fileName.length - 1) {
            fileName.substring(0, lastDot) to fileName.substring(lastDot)
        } else {
            fileName to ""
        }
    }

    fun createUniqueFile(directory: File, desiredName: String): File {
        if (!directory.exists()) {
            directory.mkdirs()
        }
        val cleanName = sanitizeFileName(desiredName)
        val (stem, ext) = splitFileName(cleanName)
        val baseCanonical = directory.canonicalFile.toPath()

        var candidate = File(directory, cleanName)
        var counter = 1
        while (candidate.exists()) {
            candidate = File(directory, "$stem ($counter)$ext")
            counter++
        }

        require(candidate.canonicalFile.toPath().startsWith(baseCanonical)) {
            "Resolved attachment path escapes target directory"
        }
        return candidate
    }

    fun resolveOriginalFileName(context: Context, uri: Uri): String {
        val contentResolver = context.contentResolver
        var displayName: String? = null

        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        displayName = cursor.getString(idx)
                    }
                }
            }
        } catch (_: Exception) {
            // Fall back to URI segment
        }

        if (displayName.isNullOrBlank()) {
            displayName = uri.lastPathSegment?.substringAfterLast('/')
        }

        var sanitized = sanitizeFileName(displayName)
        val (_, existingExt) = splitFileName(sanitized)
        if (existingExt.isEmpty()) {
            val mimeType = try {
                contentResolver.getType(uri)
            } catch (_: Exception) {
                null
            }
            val inferredExt = mimeType?.let {
                MimeTypeMap.getSingleton().getExtensionFromMimeType(it)
            }
            if (!inferredExt.isNullOrBlank()) {
                sanitized = "$sanitized.$inferredExt"
            }
        }
        return sanitized
    }

    fun saveFileToInternal(context: Context, uri: Uri): SavedAttachment? {
        return try {
            val contentResolver = context.contentResolver
            val originalName = resolveOriginalFileName(context, uri)
            contentResolver.openInputStream(uri)?.use { input ->
                saveStreamToInternal(context.filesDir, originalName, input)
            }
        } catch (e: Exception) {
            if (BuildConfig.DEBUG) {
                Log.w("FileUtils", "Failed to save attachment", e)
            }
            null
        }
    }

    fun saveStreamToInternal(
        directory: File,
        originalFileName: String?,
        input: InputStream,
        maxBytes: Long = MAX_ATTACHMENT_SIZE_BYTES
    ): SavedAttachment {
        val cleanName = sanitizeFileName(originalFileName)
        val destFile = createUniqueFile(directory, cleanName)
        var totalBytes = 0L
        val buffer = ByteArray(8 * 1024)
        try {
            FileOutputStream(destFile).use { output ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    totalBytes += read
                    if (totalBytes > maxBytes) {
                        throw AttachmentTooLargeException(maxBytes)
                    }
                    output.write(buffer, 0, read)
                }
            }
        } catch (e: Exception) {
            try {
                destFile.delete()
            } catch (_: Exception) {
                // ignore cleanup errors
            }
            throw e
        }
        return SavedAttachment(
            fileName = destFile.name,
            filePath = destFile.absolutePath,
            fileSize = totalBytes
        )
    }

    fun resolveLegacyDisplayName(storedFileName: String, attachmentName: String? = null): String {
        val cleanStored = storedFileName.substringAfterLast('/')
        val legacyMatch = LEGACY_ATTACH_REGEX.matchEntire(cleanStored)
        if (legacyMatch != null) {
            return legacyMatch.groupValues[1]
        }
        if (!attachmentName.isNullOrBlank()) {
            return attachmentName
        }
        return cleanStored
    }

    fun getMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        if (ext.isNotEmpty()) {
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            if (!mime.isNullOrBlank()) return mime
        }
        return "application/octet-stream"
    }

    fun deleteInternalFile(filesDir: File, filePath: String?): Boolean {
        if (filePath.isNullOrBlank()) return false
        return try {
            val file = File(filePath)
            val baseCanonical = filesDir.canonicalFile.toPath()
            if (file.canonicalFile.toPath().startsWith(baseCanonical) && file.exists() && file.isFile) {
                file.delete()
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun formatFileSize(bytes: Long?): String {
        if (bytes == null || bytes < 0L) return ""
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        }
    }
}
