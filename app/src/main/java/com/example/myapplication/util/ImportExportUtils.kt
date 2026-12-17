package com.example.myapplication.util

import android.content.Context
import android.net.Uri
import com.example.myapplication.data.LogWithCategory
import com.example.myapplication.data.model.ExternalLogEntry
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.*

object ImportExportUtils {

    val gson = GsonBuilder().setPrettyPrinting().create()

    fun exportToJson(context: Context, uri: Uri, logs: List<LogWithCategory>) {
        val outputStream = context.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Cannot open destination file for writing")
        outputStream.use { stream ->
            OutputStreamWriter(stream, Charsets.UTF_8).use { writer ->
                val externalLogs = logs.map { it.toExternal() }
                gson.toJson(externalLogs, writer)
            }
        }
    }

    fun exportToCsv(context: Context, uri: Uri, logs: List<LogWithCategory>) {
        val outputStream = context.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Cannot open destination file for writing")
        outputStream.use { stream ->
            OutputStreamWriter(stream, Charsets.UTF_8).use { writer ->
                writer.write("id,category,tags,pinned,message,attachment,attachment_size,created_at,updated_at\n")
                val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                logs.forEach { l ->
                    val log = l.log
                    val createdAtStr = sdf.format(Date(log.createdAt))
                    val updatedAtStr = sdf.format(Date(log.updatedAt))
                    val cat = (l.categoryName ?: "Uncategorized").replace("\"", "\"\"")
                    val tagStr = l.tags.joinToString("|") { it.name }.replace("\"", "\"\"")
                    val msg = log.message.replace("\"", "\"\"")
                    val att = (log.attachmentName ?: "").replace("\"", "\"\"")
                    val csvLine = "\"${log.id}\",\"$cat\",\"$tagStr\",${log.pinned.toString().uppercase()},\"$msg\",\"$att\",${log.attachmentSize ?: 0},$createdAtStr,$updatedAtStr\n"
                    writer.write(csvLine)
                }
            }
        }
    }

    private data class ExportCategoryItem(
        val id: String? = null,
        val name: String? = null,
        val color: String? = null
    )

    fun importFromJsonContent(content: String): List<ExternalLogEntry>? {
        return try {
            val root = JsonParser.parseString(content.trim())
            val listType = object : TypeToken<List<ExternalLogEntry>>() {}.type
            if (root.isJsonArray) {
                gson.fromJson<List<ExternalLogEntry>>(root, listType)
            } else if (root.isJsonObject) {
                val obj = root.asJsonObject
                val logsEl = obj.get("logs") ?: return null
                val rawLogs: List<ExternalLogEntry> = gson.fromJson(logsEl, listType) ?: emptyList()
                val catsEl = obj.get("categories")
                val catList: List<ExportCategoryItem> = if (catsEl != null && catsEl.isJsonArray) {
                    val catType = object : TypeToken<List<ExportCategoryItem>>() {}.type
                    gson.fromJson(catsEl, catType) ?: emptyList()
                } else {
                    emptyList()
                }
                val catById = catList.filter { !it.id.isNullOrBlank() }.associateBy { it.id!! }
                rawLogs.map { entry ->
                    val matchedCat = entry.categoryId?.let { catById[it] }
                    if (matchedCat != null) {
                        entry.copy(
                            categoryName = entry.categoryName?.takeIf { it.isNotBlank() } ?: matchedCat.name,
                            categoryColor = entry.categoryColor?.takeIf { it.isNotBlank() } ?: matchedCat.color
                        )
                    } else {
                        entry
                    }
                }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun importFromJson(context: Context, uri: Uri): List<ExternalLogEntry>? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                val content = inputStream.bufferedReader().readText()
                importFromJsonContent(content)
            }
        } catch (e: Exception) {
            null
        }
    }

    fun importFromCsv(context: Context, uri: Uri): List<ExternalLogEntry>? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                val content = inputStream.bufferedReader().readText()
                importFromCsvContent(content)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun splitCsvRecords(content: String): List<String> {
        val rows = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < content.length) {
            val c = content[i]
            if (c == '"') {
                current.append(c)
                if (inQuotes && i + 1 < content.length && content[i + 1] == '"') {
                    current.append('"')
                    i++
                } else {
                    inQuotes = !inQuotes
                }
            } else if ((c == '\n' || c == '\r') && !inQuotes) {
                if (c == '\r' && i + 1 < content.length && content[i + 1] == '\n') {
                    i++
                }
                if (current.isNotEmpty()) {
                    rows.add(current.toString())
                    current.clear()
                }
            } else {
                current.append(c)
            }
            i++
        }
        if (current.isNotEmpty()) {
            rows.add(current.toString())
        }
        return rows
    }

    fun importFromCsvContent(content: String): List<ExternalLogEntry>? {
        return try {
            val logs = mutableListOf<ExternalLogEntry>()
            val lines = splitCsvRecords(content.removePrefix("\uFEFF"))
            if (lines.size > 1) {
                val header = lines[0].lowercase()
                val partsHeader = parseCsvLine(header)

                val idxId = partsHeader.indexOf("id")
                val idxCategory = partsHeader.indexOf("category")
                val idxTags = partsHeader.indexOf("tags")
                val idxPinned = partsHeader.indexOf("pinned")
                val idxMessage = partsHeader.indexOf("message")
                val idxAttachment = partsHeader.indexOf("attachment")
                val idxAttachmentSize = partsHeader.indexOf("attachment_size")
                val idxCreatedAt = partsHeader.indexOf("created_at")
                val idxUpdatedAt = partsHeader.indexOf("updated_at")

                for (i in 1 until lines.size) {
                    val line = lines[i]
                    if (line.isBlank()) continue
                    val parts = parseCsvLine(line)

                    val rawTags = if (idxTags != -1) parts.getOrNull(idxTags) ?: "" else ""
                    val parsedTags = rawTags.split("|", ";")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }

                    logs.add(
                        ExternalLogEntry(
                            id = if (idxId != -1) parts.getOrNull(idxId)?.takeIf { it.isNotBlank() } else null,
                            categoryName = if (idxCategory != -1) parts.getOrNull(idxCategory) else null,
                            tags = parsedTags,
                            pinned = if (idxPinned != -1) parts.getOrNull(idxPinned)?.equals("TRUE", ignoreCase = true) ?: false else false,
                            message = if (idxMessage != -1) parts.getOrNull(idxMessage) ?: "" else "",
                            attachmentName = if (idxAttachment != -1) parts.getOrNull(idxAttachment)?.takeIf { it.isNotBlank() } else null,
                            attachmentSize = if (idxAttachmentSize != -1) parts.getOrNull(idxAttachmentSize)?.toLongOrNull() else null,
                            createdAt = if (idxCreatedAt != -1) parts.getOrNull(idxCreatedAt) else null,
                            updatedAt = if (idxUpdatedAt != -1) parts.getOrNull(idxUpdatedAt) else null
                        )
                    )
                }
            }
            logs
        } catch (e: Exception) {
            null
        }
    }

    internal fun parseCsvLine(line: String): List<String> {
        val result = mutableListOf<String>()
        var currentPart = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (c == '\"') {
                if (inQuotes && (i + 1 < line.length) && line[i + 1] == '\"') {
                    currentPart.append('\"')
                    i++
                } else {
                    inQuotes = !inQuotes
                }
            } else if (c == ',' && !inQuotes) {
                result.add(currentPart.toString())
                currentPart = StringBuilder()
            } else {
                currentPart.append(c)
            }
            i++
        }
        result.add(currentPart.toString())
        return result
    }

    fun parseTimestamp(timestamp: String?): Long {
        if (timestamp.isNullOrBlank()) return System.currentTimeMillis()

        // Try as Long
        timestamp.toLongOrNull()?.let { return it }

        // Handle PostgreSQL/ISO timezone offsets like +00:00 or +00
        val utcNormalized = timestamp.trim()
            .replace("+00:00", "Z")
            .replace("+00", "Z")

        // Normalize fractional seconds if present (e.g. .0799478Z -> .079Z)
        val normalized = if (utcNormalized.contains(".") && utcNormalized.endsWith("Z")) {
            val dotIdx = utcNormalized.indexOf('.')
            val zIdx = utcNormalized.lastIndexOf('Z')
            val fraction = utcNormalized.substring(dotIdx + 1, zIdx)
            val millisFraction = if (fraction.length > 3) fraction.take(3) else fraction.padEnd(3, '0')
            utcNormalized.substring(0, dotIdx + 1) + millisFraction + "Z"
        } else {
            utcNormalized
        }

        val formats = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd HH:mm:ss"
        )

        for (format in formats) {
            try {
                val sdf = SimpleDateFormat(format, Locale.US)
                if (format.endsWith("'Z'")) {
                    sdf.timeZone = TimeZone.getTimeZone("UTC")
                }
                return sdf.parse(normalized)?.time ?: continue
            } catch (_: Exception) {
                // ignore
            }
        }

        return System.currentTimeMillis()
    }

    internal fun LogWithCategory.toExternal(): ExternalLogEntry {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return ExternalLogEntry(
            id = log.id,
            userId = log.userId,
            message = log.message,
            categoryId = log.categoryId,
            categoryName = categoryName,
            categoryColor = categoryColor,
            tags = tags.map { it.name },
            pinned = log.pinned,
            createdAt = sdf.format(Date(log.createdAt)),
            updatedAt = sdf.format(Date(log.updatedAt)),
            attachmentName = log.attachmentName,
            attachmentPath = log.attachmentPath?.substringAfterLast("/"),
            attachmentSize = log.attachmentSize
        )
    }
}
