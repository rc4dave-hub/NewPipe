package org.schabi.newpipe.error

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ErrorReportTransferTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `short reports are left unchanged`() {
        val report = "small error report"
        assertFalse(ErrorReportTransfer.exceedsBinderLimit(report))
        assertEquals(report, ErrorReportTransfer.limitForBinder(report))
    }

    @Test
    fun `oversized reports are truncated below the binder character cap`() {
        val report = "z".repeat(ErrorReportTransfer.MAX_BINDER_CHARS + 5_000)

        assertTrue(ErrorReportTransfer.exceedsBinderLimit(report))
        val limited = ErrorReportTransfer.limitForBinder(report)

        assertTrue(limited.length <= ErrorReportTransfer.MAX_BINDER_CHARS)
        assertTrue(limited.endsWith(ErrorReportTransfer.TRUNCATION_NOTE.trimStart()))
        assertTrue(limited.length < report.length)
    }

    @Test
    fun `share files are written under the cache error report directory`() {
        val cacheDir = temporaryFolder.newFolder("cache")
        val file = ErrorReportTransfer.writeShareFile(cacheDir, "report.json", "{\"ok\":true}")

        assertTrue(file.isFile)
        assertEquals("{\"ok\":true}", file.readText())
        assertEquals(ErrorReportTransfer.SHARE_DIR_NAME, file.parentFile?.name)
    }
}
