package com.example.myapplication.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.*

class ImportExportUtilsTest {

    @Test
    fun testParseTimestamp_ISO8601() {
        val timestamp = "2026-07-04T10:49:02.0799478Z"
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val expected = sdf.parse("2026-07-04T10:49:02.079Z")?.time ?: 0L

        val actual = ImportExportUtils.parseTimestamp(timestamp)
        assertEquals(expected, actual)
    }

    @Test
    fun testParseTimestamp_PostgresOffset() {
        val timestamp = "2026-07-04T10:49:02.079000+00:00"
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val expected = sdf.parse("2026-07-04T10:49:02.079Z")?.time ?: 0L

        val actual = ImportExportUtils.parseTimestamp(timestamp)
        assertEquals(expected, actual)
    }

    @Test
    fun testParseTimestamp_Long() {
        val now = System.currentTimeMillis()
        val actual = ImportExportUtils.parseTimestamp(now.toString())
        assertEquals(now, actual)
    }

    @Test
    fun testParseCsvLine_WithQuotesAndCommas() {
        val line = "\"uuid-61\",\"General\",\"important|network\",\"This is a test, with a comma\",1720082942000,true"
        val parts = ImportExportUtils.parseCsvLine(line)
        assertEquals(6, parts.size)
        assertEquals("uuid-61", parts[0])
        assertEquals("General", parts[1])
        assertEquals("important|network", parts[2])
        assertEquals("This is a test, with a comma", parts[3])
        assertEquals("1720082942000", parts[4])
        assertEquals("true", parts[5])
    }

    @Test
    fun testParseCsvLine_WithEscapedQuotes() {
        val line = "\"uuid-62\",\"Logs\",\"review\",\"Message with \"\"quotes\"\" inside\",1720082942000,false"
        val parts = ImportExportUtils.parseCsvLine(line)
        assertEquals("Message with \"quotes\" inside", parts[3])
    }

    @Test
    fun testImportFromCsvContent_ParsesTagsAndFields() {
        val csv = """
            id,category,tags,pinned,message,attachment,attachment_size,created_at,updated_at
            "log-1","API","network|important",TRUE,"Timeout calling endpoint","",0,2026-07-04T10:49:02Z,2026-07-04T10:49:02Z
        """.trimIndent()
        val parsed = ImportExportUtils.importFromCsvContent(csv)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.size)
        val entry = parsed[0]
        assertEquals("log-1", entry.id)
        assertEquals("API", entry.categoryName)
        assertEquals(listOf("network", "important"), entry.tags)
        assertTrue(entry.pinned)
        assertEquals("Timeout calling endpoint", entry.message)
    }

    @Test
    fun testImportFromCsvContent_HandlesMultilineQuotedMessage() {
        val csv = "id,category,tags,pinned,message,attachment,attachment_size,created_at,updated_at\n" +
            "\"log-2\",\"Deploy\",\"prod|v2\",FALSE,\"Line one\nLine two with \"\"quotes\"\"\",\"\",0,2026-07-04T10:49:02Z,2026-07-04T10:49:02Z"
        val parsed = ImportExportUtils.importFromCsvContent(csv)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.size)
        assertEquals("log-2", parsed[0].id)
        assertEquals("Line one\nLine two with \"quotes\"", parsed[0].message)
    }

    @Test
    fun testImportFromJsonContent_ObjectTagsAndCategoriesMap() {
        val json = """
            {
              "exported_at": "2026-07-04T12:00:00Z",
              "categories": [
                { "id": "cat-1", "name": "Deploy", "color": "#10b981" }
              ],
              "logs": [
                {
                  "id": "log-100",
                  "message": "Released v2.1.0",
                  "category_id": "cat-1",
                  "tags": [{"id": "t1", "name": "prod", "color": "#ef4444"}, "nginx"],
                  "pinned": true,
                  "created_at": "2026-07-04T10:49:02.500Z"
                }
              ]
            }
        """.trimIndent()

        val parsed = ImportExportUtils.importFromJsonContent(json)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.size)
        val entry = parsed[0]
        assertEquals("log-100", entry.id)
        assertEquals("Deploy", entry.categoryName)
        assertEquals("#10b981", entry.categoryColor)
        assertEquals(listOf("prod", "nginx"), entry.tags)
        assertTrue(entry.pinned)
    }

    @Test
    fun testParseTimestamp_NonUtcOffset() {
        val ts = "2026-07-04T14:19:02.120+03:30"
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val expected = sdf.parse("2026-07-04T10:49:02.120Z")?.time ?: 0L
        assertEquals(expected, ImportExportUtils.parseTimestampOrNull(ts))
    }

    @Test
    fun testPartitionImportRecords_SkipsExistingAndDuplicates() {
        val baseMillis = 1783162142750L
        val existing = (1..18).map { i ->
            ExistingLogFingerprint(
                id = "existing-$i",
                message = "Existing log entry #$i",
                categoryName = "General",
                tagNames = listOf("ops"),
                createdAtMillis = baseMillis + i * 1000L
            )
        }

        // 18 matching existing (mix of ID match, second-truncated timestamp match, and same message) + 3 new + 1 within-batch duplicate
        val incoming = (1..18).map { i ->
            com.example.myapplication.data.model.ExternalLogEntry(
                id = if (i <= 9) "existing-$i" else null, // second half has no ID, matched via message + second timestamp
                message = "  Existing log entry #$i ",
                categoryName = "General",
                tags = listOf("ops"),
                createdAt = (baseMillis + i * 1000L - (baseMillis % 1000L)).toString() // truncated to whole second like CSV export
            )
        } + listOf(
            com.example.myapplication.data.model.ExternalLogEntry(
                message = "Brand new log A",
                categoryName = "API",
                tags = listOf("new"),
                createdAt = "2026-07-05T09:00:00Z"
            ),
            com.example.myapplication.data.model.ExternalLogEntry(
                message = "Brand new log B",
                categoryName = "API",
                tags = listOf("new"),
                createdAt = "2026-07-05T09:01:00Z"
            ),
            com.example.myapplication.data.model.ExternalLogEntry(
                message = "Brand new log C",
                categoryName = "API",
                tags = listOf("new"),
                createdAt = "2026-07-05T09:02:00Z"
            ),
            com.example.myapplication.data.model.ExternalLogEntry(
                message = "Brand new log C",
                categoryName = "API",
                tags = listOf("new"),
                createdAt = "2026-07-05T09:02:00Z"
            )
        )

        val result = ImportExportUtils.partitionImportRecords(incoming, existing)
        assertEquals(3, result.toImport.size)
        assertEquals(19, result.skippedCount)
        assertEquals(0, result.invalidCount)
        assertEquals(
            listOf("Brand new log A", "Brand new log B", "Brand new log C"),
            result.toImport.map { it.message }
        )
    }

    @Test
    fun testPartitionImportRecords_NoIdOrTimestampDedupsByMetadata() {
        val existing = listOf(
            ExistingLogFingerprint(
                id = "id-1",
                message = "Restarted nginx",
                categoryName = "Ops",
                tagNames = listOf("prod", "nginx"),
                createdAtMillis = 1783162142000L
            )
        )
        val incoming = listOf(
            com.example.myapplication.data.model.ExternalLogEntry(
                message = "Restarted nginx",
                categoryName = "ops",
                tags = listOf("#nginx", "PROD")
            ),
            com.example.myapplication.data.model.ExternalLogEntry(
                message = "Restarted nginx",
                categoryName = "Staging",
                tags = listOf("nginx")
            )
        )
        val result = ImportExportUtils.partitionImportRecords(incoming, existing)
        assertEquals(1, result.toImport.size)
        assertEquals(1, result.skippedCount)
        assertEquals("Staging", result.toImport[0].categoryName)
    }

    @Test
    fun testImportFromJsonContent_PreservesCategoryAndTagColors() {
        val json = """
            {
              "exported_at": "2026-07-04T12:00:00Z",
              "categories": [
                { "id": "cat-1", "name": "Deploy", "color": "#10b981" }
              ],
              "tags": [
                { "id": "t-2", "name": "nginx", "color": "#8b5cf6" }
              ],
              "logs": [
                {
                  "id": "log-200",
                  "message": "Released v2.2.0",
                  "category_name": "Deploy",
                  "tags": [{"id": "t1", "name": "prod", "color": "#ef4444"}, "nginx"],
                  "pinned": false,
                  "created_at": "2026-07-04T10:49:02.500Z"
                }
              ]
            }
        """.trimIndent()

        val parsed = ImportExportUtils.importFromJsonContent(json)
        assertNotNull(parsed)
        val entry = parsed!![0]
        assertEquals("#10b981", entry.categoryColor)
        assertEquals("#ef4444", entry.tagColors["prod"])
        assertEquals("#8b5cf6", entry.tagColors["nginx"])
    }

    @Test
    fun testImportFromCsvContent_PreservesCategoryAndTagColors() {
        val csv = """
            id,category,category_color,tags,tag_colors,pinned,message,attachment,attachment_size,created_at,updated_at
            "log-9","API","#f59e0b","network|important","network:#06b6d4|important:#ec4899",FALSE,"Check latency","",0,2026-07-04T10:49:02Z,2026-07-04T10:49:02Z
        """.trimIndent()

        val parsed = ImportExportUtils.importFromCsvContent(csv)
        assertNotNull(parsed)
        val entry = parsed!![0]
        assertEquals("#f59e0b", entry.categoryColor)
        assertEquals("#06b6d4", entry.tagColors["network"])
        assertEquals("#ec4899", entry.tagColors["important"])
    }
}
