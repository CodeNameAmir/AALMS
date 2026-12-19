package com.example.myapplication.util

import com.example.myapplication.data.LogWithCategory
import com.example.myapplication.data.effectiveAttachments
import com.example.myapplication.data.model.LogAttachment
import com.example.myapplication.data.model.LogEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AttachmentUtilsTest {

    @Test
    fun `effectiveAttachments returns sorted multi-attachments when present`() {
        val log = LogEntry(
            id = "log-1",
            userId = "user-1",
            message = "Build artifacts",
            attachmentName = "first.zip",
            attachmentPath = "/tmp/first.zip",
            attachmentSize = 100L
        )
        val a2 = LogAttachment(
            id = "att-2",
            logId = "log-1",
            userId = "user-1",
            fileName = "second.log",
            filePath = "/tmp/second.log",
            fileSize = 2048L,
            createdAt = 2000L
        )
        val a1 = LogAttachment(
            id = "att-1",
            logId = "log-1",
            userId = "user-1",
            fileName = "first.zip",
            filePath = "/tmp/first.zip",
            fileSize = 100L,
            createdAt = 1000L
        )

        val item = LogWithCategory(
            log = log,
            categoryName = "General",
            categoryColor = "#3b82f6",
            attachments = listOf(a2, a1)
        )

        val result = item.effectiveAttachments()
        assertEquals(2, result.size)
        assertEquals(listOf("att-1", "att-2"), result.map { it.id })
    }

    @Test
    fun `effectiveAttachments falls back to legacy single attachment field`() {
        val log = LogEntry(
            id = "log-legacy",
            userId = "user-1",
            message = "Legacy file log",
            attachmentName = "report.pdf",
            attachmentPath = "/data/files/attach_123_report.pdf",
            attachmentSize = 4096L,
            createdAt = 5000L
        )
        val item = LogWithCategory(
            log = log,
            categoryName = "API",
            categoryColor = "#8b5cf6",
            attachments = emptyList()
        )

        val result = item.effectiveAttachments()
        assertEquals(1, result.size)
        assertEquals("legacy_log-legacy", result[0].id)
        assertEquals("report.pdf", result[0].fileName)
        assertEquals("/data/files/attach_123_report.pdf", result[0].filePath)
        assertEquals(4096L, result[0].fileSize)
    }

    @Test
    fun `deleteInternalFile deletes files inside baseDir and rejects traversal`() {
        val baseDir = Files.createTempDirectory("att_base").toFile()
        val outsideDir = Files.createTempDirectory("att_outside").toFile()
        try {
            val insideFile = File(baseDir, "notes.txt").apply { writeText("hello") }
            val outsideFile = File(outsideDir, "secret.txt").apply { writeText("keep") }

            assertTrue(FileUtils.deleteInternalFile(baseDir, insideFile.absolutePath))
            assertFalse(insideFile.exists())

            assertFalse(FileUtils.deleteInternalFile(baseDir, outsideFile.absolutePath))
            assertTrue(outsideFile.exists())
        } finally {
            baseDir.deleteRecursively()
            outsideDir.deleteRecursively()
        }
    }

    @Test
    fun `formatFileSize formats bytes kilobytes and megabytes cleanly`() {
        assertEquals("512 B", FileUtils.formatFileSize(512L))
        assertEquals("1.5 KB", FileUtils.formatFileSize(1536L))
        assertEquals("2.0 MB", FileUtils.formatFileSize(2L * 1024L * 1024L))
        assertEquals("", FileUtils.formatFileSize(null))
    }
}
