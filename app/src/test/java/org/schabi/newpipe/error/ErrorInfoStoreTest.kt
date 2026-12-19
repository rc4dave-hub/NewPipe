package org.schabi.newpipe.error

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.schabi.newpipe.extractor.exceptions.ParsingException

class ErrorInfoStoreTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `store round-trip restores compacted error info`() {
        val cacheDir = temporaryFolder.newFolder("cache")
        val original = ErrorInfo(
            ParsingException("Could not get short view count"),
            UserAction.REQUESTED_FEED,
            "Loading feed"
        )

        val key = ErrorInfoStore.put(cacheDir, original)
        assertNotNull(key)
        assertTrue(ErrorInfoStore.isValidKey(key!!))

        val restored = ErrorInfoStore.get(cacheDir, key)
        assertNotNull(restored)
        assertEquals(original.userAction, restored!!.userAction)
        assertEquals(original.request, restored.request)
        assertEquals(original.serviceId, restored.serviceId)
        assertEquals(original.isReportable, restored.isReportable)
        assertTrue(restored.stackTraces.isNotEmpty())
        assertTrue(restored.stackTraces[0].contains("Could not get short view count"))
    }

    @Test
    fun `delete removes the cache file`() {
        val cacheDir = temporaryFolder.newFolder("cache")
        val key = ErrorInfoStore.put(
            cacheDir,
            ErrorInfo(ParsingException("gone"), UserAction.UI_ERROR, "request")
        )!!

        assertNotNull(ErrorInfoStore.get(cacheDir, key))
        ErrorInfoStore.delete(cacheDir, key)
        assertNull(ErrorInfoStore.get(cacheDir, key))
        assertFalse(File(File(cacheDir, ErrorInfoStore.DIR_NAME), "$key.json").exists())
    }

    @Test
    fun `missing or invalid keys return null`() {
        val cacheDir = temporaryFolder.newFolder("cache")

        assertNull(ErrorInfoStore.get(cacheDir, null as String?))
        assertNull(ErrorInfoStore.get(cacheDir, ""))
        assertNull(ErrorInfoStore.get(cacheDir, "../escape"))
        assertNull(ErrorInfoStore.get(cacheDir, "00000000-0000-0000-0000-000000000000"))
    }

    @Test
    fun `stale files are swept and recent files are kept`() {
        val cacheDir = temporaryFolder.newFolder("cache")
        val key = ErrorInfoStore.put(
            cacheDir,
            ErrorInfo(ParsingException("keep"), UserAction.UI_ERROR, "request")
        )!!
        val stored = File(File(cacheDir, ErrorInfoStore.DIR_NAME), "$key.json")
        val stale = File(File(cacheDir, ErrorInfoStore.DIR_NAME), "stale.json")
        stale.writeText("old")
        val now = System.currentTimeMillis()
        stale.setLastModified(now - ErrorInfoStore.MAX_AGE_MS - 1)
        stored.setLastModified(now)

        ErrorInfoStore.sweepStale(cacheDir, now)

        assertFalse(stale.exists())
        assertTrue(stored.exists())
    }

    @Test
    fun `large throwable lists compact on store and keep the launch key small`() {
        val cacheDir = temporaryFolder.newFolder("cache")
        val throwables = List(200) { index ->
            ParsingException("Could not get short view count for item $index " + "x".repeat(4_000))
        }
        val errorInfo = ErrorInfo(throwables, UserAction.REQUESTED_FEED, "")
        val unboundedChars = errorInfo.stackTraces.sumOf { it.length }

        val key = ErrorInfoStore.put(cacheDir, errorInfo)!!
        val restored = ErrorInfoStore.get(cacheDir, key)!!
        val storedChars = restored.stackTraces.sumOf { it.length }

        assertTrue(
            "unbounded traces should exceed the Binder budget, was $unboundedChars chars",
            unboundedChars > 500_000
        )
        assertTrue(ErrorInfoStore.launchKeyUtf8Size(key) < 128)
        assertTrue(storedChars <= ErrorStackTraceCompactor.MAX_TOTAL_CHARS + 200)
        assertTrue(restored.stackTraces.size <= ErrorStackTraceCompactor.MAX_STORED_TRACES + 1)
        assertTrue(restored.stackTraces.last().contains("additional exceptions omitted"))
    }
}
