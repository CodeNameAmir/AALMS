package com.example.myapplication

import com.example.myapplication.data.supabase.KtorSupabaseHttpTransport
import com.example.myapplication.data.supabase.LbUserDto
import com.example.myapplication.data.supabase.requireHttpsUrl
import com.example.myapplication.util.AttachmentTooLargeException
import com.example.myapplication.util.FileUtils
import com.example.myapplication.util.ImportExportUtils
import com.example.myapplication.util.ImportPayloadTooLargeException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

class Phase2SecurityHardeningTest {

    private fun withTempDir(block: (File) -> Unit) {
        val dir = kotlin.io.path.createTempDirectory("logbook_sec_test").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun saveStreamToInternal_acceptsStreamAtExactLimit() {
        withTempDir { dir ->
            val payload = ByteArray(1024) { it.toByte() }
            val saved = FileUtils.saveStreamToInternal(
                directory = dir,
                originalFileName = "sample.bin",
                input = ByteArrayInputStream(payload),
                maxBytes = 1024L
            )
            assertEquals(1024L, saved.fileSize)
            assertTrue(File(saved.filePath).exists())
        }
    }

    @Test
    fun saveStreamToInternal_rejectsOversizedStreamAndDeletesPartialFile() {
        withTempDir { dir ->
            val payload = ByteArray(2048) { 0x41 }
            try {
                FileUtils.saveStreamToInternal(
                    directory = dir,
                    originalFileName = "oversized.txt",
                    input = ByteArrayInputStream(payload),
                    maxBytes = 1024L
                )
                fail("Expected AttachmentTooLargeException for oversized stream")
            } catch (e: AttachmentTooLargeException) {
                assertEquals(1024L, e.maxBytes)
            }
            val remaining = dir.listFiles().orEmpty()
            assertTrue("Expected partial file to be removed, found: ${remaining.map { it.name }}", remaining.isEmpty())
        }
    }

    @Test
    fun readUtf8WithLimit_acceptsWithinCapAndRejectsOverflow() {
        val ok = ImportExportUtils.readUtf8WithLimit(
            ByteArrayInputStream("hello".toByteArray(Charsets.UTF_8)),
            maxBytes = 5
        )
        assertEquals("hello", ok)

        try {
            ImportExportUtils.readUtf8WithLimit(
                ByteArrayInputStream("hello!".toByteArray(Charsets.UTF_8)),
                maxBytes = 5
            )
            fail("Expected ImportPayloadTooLargeException")
        } catch (e: ImportPayloadTooLargeException) {
            assertEquals(5, e.maxBytes)
        }
    }

    @Test
    fun importFromJsonContent_rejectsOversizedPayload() {
        val oversized = """[{"message":"${"a".repeat(256)}"}]"""
        try {
            ImportExportUtils.importFromJsonContent(oversized, maxBytes = 64)
            fail("Expected ImportPayloadTooLargeException for JSON payload")
        } catch (e: ImportPayloadTooLargeException) {
            assertEquals(64, e.maxBytes)
        }
    }

    @Test
    fun importFromCsvContent_rejectsOversizedPayload() {
        val oversized = "message\n" + "b".repeat(256)
        try {
            ImportExportUtils.importFromCsvContent(oversized, maxBytes = 64)
            fail("Expected ImportPayloadTooLargeException for CSV payload")
        } catch (e: ImportPayloadTooLargeException) {
            assertEquals(64, e.maxBytes)
        }
    }

    @Test
    fun escapeCsvCell_neutralizesFormulaInjectionPrefixes() {
        val prefixes = listOf(
            "=cmd|'/C calc'!A0" to "\"'=cmd|'/C calc'!A0\"",
            "+1+1" to "\"'+1+1\"",
            "-2+3" to "\"'-2+3\"",
            "@SUM(1+1)" to "\"'@SUM(1+1)\"",
            "\tleading_tab" to "\"'\tleading_tab\"",
            "\rleading_cr" to "\"'\rleading_cr\""
        )
        prefixes.forEach { (input, expected) ->
            assertEquals("Failed for prefix input: $input", expected, ImportExportUtils.escapeCsvCell(input))
        }
    }

    @Test
    fun escapeCsvCell_escapesQuotesAndPreservesNormalText() {
        assertEquals("\"normal log entry\"", ImportExportUtils.escapeCsvCell("normal log entry"))
        assertEquals("\"said \"\"hello\"\"\"", ImportExportUtils.escapeCsvCell("said \"hello\""))
        assertEquals("\"\"", ImportExportUtils.escapeCsvCell(null))
    }

    @Test
    fun requireHttpsUrl_allowsHttpsAndRejectsInsecureSchemes() {
        requireHttpsUrl("https://example.supabase.co/rest/v1/rpc/lb_login")
        requireHttpsUrl("  HTTPS://example.supabase.co/functions/v1/public-auth  ")

        val rejected = listOf(
            "http://example.supabase.co/rest/v1/rpc/lb_login",
            "ftp://example.supabase.co/file",
            "file:///etc/passwd",
            "https:///missing-host",
            "not a valid url",
            ""
        )
        rejected.forEach { badUrl ->
            try {
                requireHttpsUrl(badUrl)
                fail("Expected SecurityException for URL: $badUrl")
            } catch (_: SecurityException) {
                // Expected
            }
        }
    }

    @Test
    fun ktorTransport_refusesPlainHttpBeforeNetworkCall() = runBlocking {
        val transport = KtorSupabaseHttpTransport()
        try {
            transport.postJson(
                url = "http://example.supabase.co/rest/v1/rpc/lb_login",
                headers = emptyMap(),
                jsonBody = "{}"
            )
            fail("Expected SecurityException for non-HTTPS URL")
        } catch (_: SecurityException) {
            // Expected
        }
    }

    @Test
    fun strictJsonDecoder_rejectsUnquotedMalformedPayload() {
        val strictJson = Json {
            ignoreUnknownKeys = true
            isLenient = false
            coerceInputValues = true
        }
        val valid = strictJson.decodeFromString<LbUserDto>(
            """{"id":"u1","username":"alice","must_change_password":false,"extra":"ignored"}"""
        )
        assertNotNull(valid)
        assertEquals("u1", valid.id)

        try {
            strictJson.decodeFromString<LbUserDto>("""{id: u1, username: alice}""")
            fail("Expected SerializationException for unquoted JSON with isLenient = false")
        } catch (_: SerializationException) {
            // Expected
        }
    }
}
