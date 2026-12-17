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
}
