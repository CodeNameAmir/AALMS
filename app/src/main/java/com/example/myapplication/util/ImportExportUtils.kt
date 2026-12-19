package com.example.myapplication.util

import android.content.Context
import android.net.Uri
import com.example.myapplication.data.LogWithCategory
import com.example.myapplication.data.model.ExternalLogEntry
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.*

data class ExistingLogFingerprint(
    val id: String? = null,
    val message: String,
    val categoryName: String? = null,
    val tagNames: List<String> = emptyList(),
    val createdAtMillis: Long
)

data class ImportPartitionResult(
    val toImport: List<ExternalLogEntry>,
    val skippedCount: Int,
    val invalidCount: Int,
    val errors: List<String> = emptyList()
)

object ImportExportUtils {

    val gson = GsonBuilder().setPrettyPrinting().create()

    fun normalizeMessageForDedup(message: String): String =
        message.replace("\r\n", "\n").trim()

    private fun normalizeCategoryForDedup(categoryName: String?): String {
        val clean = categoryName?.trim()?.lowercase().orEmpty()
        return if (clean == "uncategorized") "" else clean
    }

    private fun normalizeTagsForDedup(tags: List<String>): String =
        tags.map { it.trim().removePrefix("#").trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
            .joinToString("|")

    fun partitionImportRecords(
        incoming: List<ExternalLogEntry>,
        existing: List<ExistingLogFingerprint>
    ): ImportPartitionResult {
        val seenIds = HashSet<String>(existing.size + incoming.size)
        val seenTsSignatures = HashSet<String>(existing.size + incoming.size)
        val seenMetaSignatures = HashSet<String>(existing.size + incoming.size)

        for (item in existing) {
            item.id?.trim()?.takeIf { it.isNotEmpty() }?.let { seenIds.add(it) }
            val normMsg = normalizeMessageForDedup(item.message)
            if (normMsg.isNotEmpty()) {
                seenTsSignatures.add("$normMsg|${item.createdAtMillis / 1000L}")
                seenMetaSignatures.add(
                    "$normMsg|${normalizeCategoryForDedup(item.categoryName)}|${normalizeTagsForDedup(item.tagNames)}"
                )
            }
        }

        val toImport = mutableListOf<ExternalLogEntry>()
        var skipped = 0
        var invalid = 0
        val errors = mutableListOf<String>()

        incoming.forEachIndexed { idx, entry ->
            val normMsg = normalizeMessageForDedup(entry.message)
            if (normMsg.isEmpty()) {
                invalid++
                if (errors.size < 20) {
                    errors.add("Row ${idx + 1}: empty message")
                }
                return@forEachIndexed
            }

            val candidateId = entry.id?.trim()?.takeIf { it.isNotEmpty() }
            val parsedTs = parseTimestampOrNull(entry.createdAt)
            val tsSig = parsedTs?.let { "$normMsg|${it / 1000L}" }
            val metaSig = "$normMsg|${normalizeCategoryForDedup(entry.categoryName)}|${normalizeTagsForDedup(entry.tags)}"

            val isDuplicate = (candidateId != null && seenIds.contains(candidateId)) ||
                (tsSig != null && seenTsSignatures.contains(tsSig)) ||
                (candidateId == null && tsSig == null && seenMetaSignatures.contains(metaSig))

            if (isDuplicate) {
                skipped++
                return@forEachIndexed
            }

            candidateId?.let { seenIds.add(it) }
            tsSig?.let { seenTsSignatures.add(it) }
            seenMetaSignatures.add(metaSig)
            toImport.add(entry)
        }

        return ImportPartitionResult(
            toImport = toImport,
            skippedCount = skipped,
            invalidCount = invalid,
            errors = errors
        )
    }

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

    private fun JsonObject.strOrNull(vararg keys: String): String? {
        for (k in keys) {
            val el = get(k)
            if (el != null && el.isJsonPrimitive) {
                val s = el.asString.takeIf { it.isNotBlank() }
                if (s != null) return s
            }
        }
        return null
    }

    private fun parseJsonLogObject(obj: JsonObject): ExternalLogEntry {
        val tagsEl = obj.get("tags")
        val parsedTags = if (tagsEl != null && tagsEl.isJsonArray) {
            tagsEl.asJsonArray.mapNotNull { item ->
                when {
                    item.isJsonPrimitive -> item.asString
                    item.isJsonObject -> item.asJsonObject.strOrNull("name")
                    else -> null
                }?.trim()?.removePrefix("#")?.trim()?.takeIf { it.isNotEmpty() }
            }.distinct()
        } else {
            emptyList()
        }

        val pinnedEl = obj.get("pinned")
        val pinnedVal = if (pinnedEl != null && pinnedEl.isJsonPrimitive) {
            val prim = pinnedEl.asJsonPrimitive
            if (prim.isBoolean) prim.asBoolean else prim.asString.equals("true", ignoreCase = true)
        } else {
            false
        }

        val attSizeEl = obj.get("attachment_size")
        val attSize = if (attSizeEl != null && attSizeEl.isJsonPrimitive) {
            runCatching { attSizeEl.asLong }.getOrNull()
        } else {
            null
        }

        return ExternalLogEntry(
            id = obj.strOrNull("id"),
            userId = obj.strOrNull("user_id"),
            message = obj.strOrNull("message") ?: "",
            categoryId = obj.strOrNull("category_id"),
            categoryName = obj.strOrNull("category_name", "category"),
            categoryColor = obj.strOrNull("category_color"),
            tags = parsedTags,
            pinned = pinnedVal,
            createdAt = obj.strOrNull("created_at"),
            updatedAt = obj.strOrNull("updated_at"),
            attachmentName = obj.strOrNull("attachment_name", "attachment"),
            attachmentPath = obj.strOrNull("attachment_path"),
            attachmentSize = attSize
        )
    }

    fun importFromJsonContent(content: String): List<ExternalLogEntry>? {
        return try {
            val trimmed = content.trim()
            if (trimmed.isEmpty()) return null
            val root = JsonParser.parseString(trimmed)
            if (root.isJsonArray) {
                root.asJsonArray.mapNotNull { el ->
                    if (el.isJsonObject) parseJsonLogObject(el.asJsonObject) else null
                }
            } else if (root.isJsonObject) {
                val obj = root.asJsonObject
                val logsEl = obj.get("logs")
                if (logsEl == null) {
                    if (obj.has("message")) {
                        return listOf(parseJsonLogObject(obj))
                    }
                    return null
                }
                if (!logsEl.isJsonArray) return null
                val rawLogs = logsEl.asJsonArray.mapNotNull { el ->
                    if (el.isJsonObject) parseJsonLogObject(el.asJsonObject) else null
                }
                val catsEl = obj.get("categories")
                val catMap = mutableMapOf<String, ExportCategoryItem>()
                if (catsEl != null && catsEl.isJsonArray) {
                    catsEl.asJsonArray.forEach { el ->
                        if (el.isJsonObject) {
                            val cObj = el.asJsonObject
                            val cId = cObj.strOrNull("id")
                            if (cId != null) {
                                catMap[cId] = ExportCategoryItem(
                                    id = cId,
                                    name = cObj.strOrNull("name"),
                                    color = cObj.strOrNull("color")
                                )
                            }
                        }
                    }
                }
                rawLogs.map { entry ->
                    val matchedCat = entry.categoryId?.let { catMap[it] }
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
                    val parsedTags = rawTags.split("|", ";", ",")
                        .map { it.trim().removePrefix("#").trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()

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

    private val FRACTIONAL_TS_REGEX = Regex("""\.(\d+)(Z|[+-]\d{2}:?\d{2})?$""")

    fun parseTimestampOrNull(timestamp: String?): Long? {
        if (timestamp.isNullOrBlank()) return null

        timestamp.trim().toLongOrNull()?.let { return it }

        val utcNormalized = timestamp.trim()
            .replace("+00:00", "Z")
            .replace("+0000", "Z")
            .replace("+00", "Z")

        val normalized = FRACTIONAL_TS_REGEX.replace(utcNormalized) { match ->
            val fraction = match.groupValues[1]
            val tz = match.groupValues[2]
            val millisFraction = if (fraction.length > 3) fraction.take(3) else fraction.padEnd(3, '0')
            ".$millisFraction$tz"
        }

        val formats = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'" to true,
            "yyyy-MM-dd'T'HH:mm:ss'Z'" to true,
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX" to false,
            "yyyy-MM-dd'T'HH:mm:ssXXX" to false,
            "yyyy-MM-dd'T'HH:mm:ss.SSS" to true,
            "yyyy-MM-dd'T'HH:mm:ss" to true,
            "yyyy-MM-dd HH:mm:ss.SSS" to false,
            "yyyy-MM-dd HH:mm:ss" to false
        )

        for ((format, forceUtc) in formats) {
            try {
                val sdf = SimpleDateFormat(format, Locale.US)
                if (forceUtc) {
                    sdf.timeZone = TimeZone.getTimeZone("UTC")
                }
                sdf.parse(normalized)?.time?.let { return it }
            } catch (_: Exception) {
                // ignore
            }
        }

        return null
    }

    fun parseTimestamp(timestamp: String?): Long =
        parseTimestampOrNull(timestamp) ?: System.currentTimeMillis()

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
