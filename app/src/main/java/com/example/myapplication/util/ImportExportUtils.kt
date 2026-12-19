package com.example.myapplication.util

import android.content.Context
import android.net.Uri
import com.example.myapplication.data.LogWithCategory
import com.example.myapplication.data.model.ExternalLogEntry
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.*

class ImportPayloadTooLargeException(val maxBytes: Int) :
    IllegalArgumentException("Import payload exceeds maximum allowed size of ${maxBytes / (1024 * 1024)} MB")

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

    const val MAX_IMPORT_SIZE_BYTES = 2 * 1024 * 1024 // 2 MB
    val gson = GsonBuilder().setPrettyPrinting().create()

    /**
     * Neutralizes spreadsheet formula injection (CSV Injection) by prefixing cells starting
     * with '=', '+', '-', '@', '\t', or '\r' with a single quote before RFC-4180 quoting.
     */
    fun escapeCsvCell(rawValue: String?): String {
        val value = rawValue.orEmpty()
        val neutralized = if (value.isNotEmpty() && value[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
            "'$value"
        } else {
            value
        }
        return "\"${neutralized.replace("\"", "\"\"")}\""
    }

    /**
     * Reads UTF-8 text from [input] while strictly capping memory usage at [maxBytes].
     */
    fun readUtf8WithLimit(input: InputStream, maxBytes: Int = MAX_IMPORT_SIZE_BYTES): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw ImportPayloadTooLargeException(maxBytes)
            }
            out.write(buffer, 0, read)
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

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

    private data class ExportCategoryItem(
        val id: String? = null,
        val name: String? = null,
        val color: String? = null
    )

    private data class ExportTagItem(
        val id: String? = null,
        val name: String? = null,
        val color: String? = null
    )

    private data class ExportJsonEnvelope(
        val exported_at: String,
        val categories: List<ExportCategoryItem>,
        val tags: List<ExportTagItem>,
        val logs: List<ExternalLogEntry>
    )

    fun exportToJson(context: Context, uri: Uri, logs: List<LogWithCategory>) {
        val outputStream = context.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Cannot open destination file for writing")
        outputStream.use { stream ->
            OutputStreamWriter(stream, Charsets.UTF_8).use { writer ->
                val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val externalLogs = logs.map { it.toExternal() }
                val usedCategories = logs
                    .filter { !it.log.categoryId.isNullOrBlank() || !it.categoryName.isNullOrBlank() }
                    .distinctBy { it.log.categoryId ?: it.categoryName?.lowercase() }
                    .map {
                        ExportCategoryItem(
                            id = it.log.categoryId,
                            name = it.categoryName ?: "Uncategorized",
                            color = it.categoryColor?.takeIf { c -> c.isNotBlank() } ?: "#3b82f6"
                        )
                    }
                val usedTags = logs
                    .flatMap { it.tags }
                    .distinctBy { it.id.ifBlank { it.name.lowercase() } }
                    .map {
                        ExportTagItem(
                            id = it.id,
                            name = it.name,
                            color = it.color.ifBlank { "#64748b" }
                        )
                    }
                val payload = ExportJsonEnvelope(
                    exported_at = sdf.format(Date()),
                    categories = usedCategories,
                    tags = usedTags,
                    logs = externalLogs
                )
                gson.toJson(payload, writer)
            }
        }
    }

    fun formatTagColorsForCsv(tags: List<Pair<String, String>>): String =
        tags.filter { (name, color) -> name.isNotBlank() && color.isNotBlank() }
            .distinctBy { (name, _) -> name.lowercase() }
            .joinToString("|") { (name, color) -> "${name.trim()}:${color.trim()}" }

    fun parseTagColorsFromCsv(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val result = linkedMapOf<String, String>()
        raw.split("|", ";").forEach { entry ->
            val trimmed = entry.trim()
            val sep = trimmed.lastIndexOf(':')
            if (sep > 0 && sep < trimmed.lastIndex) {
                val name = trimmed.substring(0, sep).trim().removePrefix("#").trim()
                val color = trimmed.substring(sep + 1).trim()
                if (name.isNotEmpty() && color.isNotEmpty()) {
                    result[name] = color
                }
            }
        }
        return result
    }

    fun exportToCsv(context: Context, uri: Uri, logs: List<LogWithCategory>) {
        val outputStream = context.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Cannot open destination file for writing")
        outputStream.use { stream ->
            OutputStreamWriter(stream, Charsets.UTF_8).use { writer ->
                writer.write("id,category,category_color,tags,tag_colors,pinned,message,attachment,attachment_size,created_at,updated_at\n")
                val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                logs.forEach { l ->
                    val log = l.log
                    val createdAtStr = sdf.format(Date(log.createdAt))
                    val updatedAtStr = sdf.format(Date(log.updatedAt))
                    val idCell = escapeCsvCell(log.id)
                    val catCell = escapeCsvCell(l.categoryName ?: "Uncategorized")
                    val catColorCell = escapeCsvCell(l.categoryColor ?: "")
                    val tagCell = escapeCsvCell(l.tags.joinToString("|") { it.name })
                    val tagColorsCell = escapeCsvCell(formatTagColorsForCsv(l.tags.map { it.name to it.color }))
                    val msgCell = escapeCsvCell(log.message)
                    val attCell = escapeCsvCell(log.attachmentName ?: "")
                    val csvLine = "$idCell,$catCell,$catColorCell,$tagCell,$tagColorsCell,${log.pinned.toString().uppercase()},$msgCell,$attCell,${log.attachmentSize ?: 0},$createdAtStr,$updatedAtStr\n"
                    writer.write(csvLine)
                }
            }
        }
    }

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
        val parsedTagColors = linkedMapOf<String, String>()
        val tagColorsEl = obj.get("tag_colors")
        if (tagColorsEl != null && tagColorsEl.isJsonObject) {
            tagColorsEl.asJsonObject.entrySet().forEach { (k, v) ->
                val cleanName = k.trim().removePrefix("#").trim()
                val color = if (v != null && v.isJsonPrimitive) v.asString.trim() else ""
                if (cleanName.isNotEmpty() && color.isNotEmpty()) {
                    parsedTagColors[cleanName] = color
                }
            }
        }

        val tagsEl = obj.get("tags")
        val parsedTags = if (tagsEl != null && tagsEl.isJsonArray) {
            tagsEl.asJsonArray.mapNotNull { item ->
                when {
                    item.isJsonPrimitive -> item.asString
                    item.isJsonObject -> {
                        val tagObj = item.asJsonObject
                        val tName = tagObj.strOrNull("name")?.trim()?.removePrefix("#")?.trim()
                        val tColor = tagObj.strOrNull("color")?.trim()
                        if (!tName.isNullOrEmpty() && !tColor.isNullOrEmpty() &&
                            parsedTagColors.keys.none { it.equals(tName, ignoreCase = true) }
                        ) {
                            parsedTagColors[tName] = tColor
                        }
                        tName
                    }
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

        val nestedCategoryObj = obj.get("category")?.takeIf { it.isJsonObject }?.asJsonObject

        return ExternalLogEntry(
            id = obj.strOrNull("id"),
            userId = obj.strOrNull("user_id"),
            message = obj.strOrNull("message") ?: "",
            categoryId = obj.strOrNull("category_id") ?: nestedCategoryObj?.strOrNull("id"),
            categoryName = obj.strOrNull("category_name", "category") ?: nestedCategoryObj?.strOrNull("name"),
            categoryColor = obj.strOrNull("category_color") ?: nestedCategoryObj?.strOrNull("color"),
            tags = parsedTags,
            tagColors = parsedTagColors,
            pinned = pinnedVal,
            createdAt = obj.strOrNull("created_at"),
            updatedAt = obj.strOrNull("updated_at"),
            attachmentName = obj.strOrNull("attachment_name", "attachment"),
            attachmentPath = obj.strOrNull("attachment_path"),
            attachmentSize = attSize
        )
    }

    fun importFromJsonContent(content: String, maxBytes: Int = MAX_IMPORT_SIZE_BYTES): List<ExternalLogEntry>? {
        if (content.toByteArray(Charsets.UTF_8).size > maxBytes) {
            throw ImportPayloadTooLargeException(maxBytes)
        }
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
                val catMapById = mutableMapOf<String, ExportCategoryItem>()
                val catMapByName = mutableMapOf<String, ExportCategoryItem>()
                if (catsEl != null && catsEl.isJsonArray) {
                    catsEl.asJsonArray.forEach { el ->
                        if (el.isJsonObject) {
                            val cObj = el.asJsonObject
                            val cId = cObj.strOrNull("id")
                            val cName = cObj.strOrNull("name")
                            val item = ExportCategoryItem(
                                id = cId,
                                name = cName,
                                color = cObj.strOrNull("color")
                            )
                            if (cId != null) catMapById[cId] = item
                            if (cName != null) catMapByName[cName.trim().lowercase()] = item
                        }
                    }
                }
                val tagsTopEl = obj.get("tags")
                val topTagColorByName = mutableMapOf<String, String>()
                if (tagsTopEl != null && tagsTopEl.isJsonArray) {
                    tagsTopEl.asJsonArray.forEach { el ->
                        if (el.isJsonObject) {
                            val tObj = el.asJsonObject
                            val tName = tObj.strOrNull("name")?.trim()?.removePrefix("#")?.trim()
                            val tColor = tObj.strOrNull("color")?.trim()
                            if (!tName.isNullOrEmpty() && !tColor.isNullOrEmpty()) {
                                topTagColorByName[tName.lowercase()] = tColor
                            }
                        }
                    }
                }
                rawLogs.map { entry ->
                    val matchedCat = entry.categoryId?.let { catMapById[it] }
                        ?: entry.categoryName?.trim()?.lowercase()?.let { catMapByName[it] }
                    val mergedTagColors = linkedMapOf<String, String>()
                    mergedTagColors.putAll(entry.tagColors)
                    for (tagName in entry.tags) {
                        val hasExisting = mergedTagColors.keys.any { it.equals(tagName, ignoreCase = true) }
                        if (!hasExisting) {
                            topTagColorByName[tagName.trim().lowercase()]?.let { color ->
                                mergedTagColors[tagName] = color
                            }
                        }
                    }
                    entry.copy(
                        categoryName = entry.categoryName?.takeIf { it.isNotBlank() } ?: matchedCat?.name,
                        categoryColor = entry.categoryColor?.takeIf { it.isNotBlank() } ?: matchedCat?.color,
                        tagColors = mergedTagColors
                    )
                }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun importFromJson(context: Context, uri: Uri, maxBytes: Int = MAX_IMPORT_SIZE_BYTES): List<ExternalLogEntry>? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                val content = readUtf8WithLimit(inputStream, maxBytes)
                importFromJsonContent(content, maxBytes)
            }
        } catch (e: ImportPayloadTooLargeException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    fun importFromCsv(context: Context, uri: Uri, maxBytes: Int = MAX_IMPORT_SIZE_BYTES): List<ExternalLogEntry>? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                val content = readUtf8WithLimit(inputStream, maxBytes)
                importFromCsvContent(content, maxBytes)
            }
        } catch (e: ImportPayloadTooLargeException) {
            throw e
        } catch (_: Exception) {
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

    fun importFromCsvContent(content: String, maxBytes: Int = MAX_IMPORT_SIZE_BYTES): List<ExternalLogEntry>? {
        if (content.toByteArray(Charsets.UTF_8).size > maxBytes) {
            throw ImportPayloadTooLargeException(maxBytes)
        }
        return try {
            val logs = mutableListOf<ExternalLogEntry>()
            val lines = splitCsvRecords(content.removePrefix("\uFEFF"))
            if (lines.size > 1) {
                val header = lines[0].lowercase()
                val partsHeader = parseCsvLine(header)

                val idxId = partsHeader.indexOf("id")
                val idxCategory = partsHeader.indexOf("category")
                val idxCategoryColor = partsHeader.indexOf("category_color")
                val idxTags = partsHeader.indexOf("tags")
                val idxTagColors = partsHeader.indexOf("tag_colors")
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
                    val parsedTagColors = if (idxTagColors != -1) {
                        parseTagColorsFromCsv(parts.getOrNull(idxTagColors))
                    } else {
                        emptyMap()
                    }

                    logs.add(
                        ExternalLogEntry(
                            id = if (idxId != -1) parts.getOrNull(idxId)?.takeIf { it.isNotBlank() } else null,
                            categoryName = if (idxCategory != -1) parts.getOrNull(idxCategory) else null,
                            categoryColor = if (idxCategoryColor != -1) parts.getOrNull(idxCategoryColor)?.takeIf { it.isNotBlank() } else null,
                            tags = parsedTags,
                            tagColors = parsedTagColors,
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
            tagColors = tags.mapNotNull { t ->
                val color = t.color.trim()
                if (t.name.isNotBlank() && color.isNotEmpty()) t.name to color else null
            }.toMap(),
            pinned = log.pinned,
            createdAt = sdf.format(Date(log.createdAt)),
            updatedAt = sdf.format(Date(log.updatedAt)),
            attachmentName = log.attachmentName,
            attachmentPath = log.attachmentPath?.substringAfterLast("/"),
            attachmentSize = log.attachmentSize
        )
    }
}
