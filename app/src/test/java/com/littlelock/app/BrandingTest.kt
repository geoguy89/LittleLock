package com.littlelock.app

import org.junit.Test
import org.junit.Assert.*
import java.io.File

/**
 * Unit test verifying no references to original app names exist.
 * Ensures branding has been fully replaced with "LittleLock".
 */
class BrandingTest {

    private val srcMain = File("src/main")

    /**
     * Verify that strings.xml contains "LittleLock" as app_name.
     */
    @Test
    fun testAppNameIsLittleLock() {
        val stringsXml = File(srcMain, "res/values/strings.xml")
        assertTrue("strings.xml should exist", stringsXml.exists())

        val content = stringsXml.readText()
        assertTrue(
            "strings.xml should contain LittleLock for Switch as app_name",
            content.contains("<string name=\"app_name\">LittleLock for Switch</string>")
        )
    }

    /**
     * Verify that no source files contain references to original app names
     * (case-insensitive search across all .kt and .xml files).
     */
    @Test
    fun testNoOriginalAppNames() {
        val forbiddenPatterns = listOf(
            "kids home launcher",
            "com.kids.launcher",
            "kids launcher",
            "parental control launcher"
        )

        val filesToCheck = mutableListOf<File>()

        // Scan .kt files
        val javaDir = File(srcMain, "java")
        if (javaDir.exists()) {
            filesToCheck.addAll(collectFiles(javaDir, ".kt"))
        }

        // Scan .xml files in res
        val resDir = File(srcMain, "res")
        if (resDir.exists()) {
            filesToCheck.addAll(collectFiles(resDir, ".xml"))
        }

        for (file in filesToCheck) {
            val content = file.readText().lowercase()
            val relPath = try {
                file.relativeTo(srcMain).toString()
            } catch (_: IllegalArgumentException) {
                file.name
            }
            for (pattern in forbiddenPatterns) {
                assertFalse(
                    "Found '$pattern' in $relPath",
                    content.contains(pattern.lowercase())
                )
            }
        }
    }

    private fun collectFiles(dir: File, extension: String): List<File> {
        val result = mutableListOf<File>()
        for (entry in dir.listFiles() ?: emptyArray()) {
            if (entry.isDirectory) {
                result.addAll(collectFiles(entry, extension))
            } else if (entry.name.endsWith(extension)) {
                result.add(entry)
            }
        }
        return result
    }
}
