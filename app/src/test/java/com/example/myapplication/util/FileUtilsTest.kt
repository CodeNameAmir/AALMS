package com.example.myapplication.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class FileUtilsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun sanitizeFileName_preservesValidNameAndStripsTraversal() {
        assertEquals("report_2026.pdf", FileUtils.sanitizeFileName("report_2026.pdf"))
        assertEquals("secret.txt", FileUtils.sanitizeFileName("../../folder/secret.txt"))
        assertEquals("a_b_c.txt", FileUtils.sanitizeFileName("a:b*c.txt"))
        assertEquals("attachment", FileUtils.sanitizeFileName(".."))
        assertEquals("attachment", FileUtils.sanitizeFileName("   "))
    }

    @Test
    fun createUniqueFile_appendsIncrementingSuffixBeforeExtension() {
        val dir = tempFolder.newFolder("uploads")

        val first = FileUtils.createUniqueFile(dir, "invoice.pdf")
        assertEquals("invoice.pdf", first.name)
        first.writeText("v1")

        val second = FileUtils.createUniqueFile(dir, "invoice.pdf")
        assertEquals("invoice (1).pdf", second.name)
        second.writeText("v2")

        val third = FileUtils.createUniqueFile(dir, "invoice.pdf")
        assertEquals("invoice (2).pdf", third.name)
    }

    @Test
    fun createUniqueFile_handlesFilesWithoutExtensionAndDotfiles() {
        val dir = tempFolder.newFolder("noext")

        val noExt1 = FileUtils.createUniqueFile(dir, "README")
        assertEquals("README", noExt1.name)
        noExt1.writeText("1")

        val noExt2 = FileUtils.createUniqueFile(dir, "README")
        assertEquals("README (1)", noExt2.name)

        val dot1 = FileUtils.createUniqueFile(dir, ".env")
        assertEquals(".env", dot1.name)
        dot1.writeText("A=1")

        val dot2 = FileUtils.createUniqueFile(dir, ".env")
        assertEquals(".env (1)", dot2.name)
    }

    @Test
    fun saveStreamToInternal_savesOriginalNameSizeAndDeduplicates() {
        val dir = tempFolder.newFolder("streams")
        val content1 = "hello world".toByteArray()
        val content2 = "updated content".toByteArray()

        val saved1 = FileUtils.saveStreamToInternal(dir, "my_notes.txt", ByteArrayInputStream(content1))
        assertEquals("my_notes.txt", saved1.fileName)
        assertEquals(content1.size.toLong(), saved1.fileSize)
        assertTrue(File(saved1.filePath).exists())

        val saved2 = FileUtils.saveStreamToInternal(dir, "my_notes.txt", ByteArrayInputStream(content2))
        assertEquals("my_notes (1).txt", saved2.fileName)
        assertEquals(content2.size.toLong(), saved2.fileSize)
        assertEquals("hello world", File(saved1.filePath).readText())
        assertEquals("updated content", File(saved2.filePath).readText())
    }

    @Test
    fun resolveLegacyDisplayName_keepsUnderscoresAndStripsOnlyLegacyPrefix() {
        assertEquals(
            "my_log_file.txt",
            FileUtils.resolveLegacyDisplayName("my_log_file.txt")
        )
        assertEquals(
            "my_doc.pdf",
            FileUtils.resolveLegacyDisplayName("attach_1797237061108_my_doc.pdf")
        )
        assertEquals(
            "report (1).pdf",
            FileUtils.resolveLegacyDisplayName("report (1).pdf", "report (1).pdf")
        )
    }
}
