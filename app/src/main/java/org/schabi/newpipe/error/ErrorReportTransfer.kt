/*
 * SPDX-FileCopyrightText: 2026 NewPipe contributors <https://newpipe.net>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.error

import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Keeps error-report text that is placed on Binder transactions (share intents, email extras,
 * clipboard) under a conservative size limit. Larger reports are written to a cache file instead.
 */
object ErrorReportTransfer {
    /**
     * Stay well below the ~1 MB Binder limit. Android parcels strings as UTF-16, so 80_000
     * characters are about 160 KB plus Intent overhead.
     */
    const val MAX_BINDER_CHARS = 80_000

    const val SHARE_DIR_NAME = "error_reports"
    const val TRUNCATION_NOTE =
        "\n\n[Report truncated because it was too large to share directly.]"

    @JvmStatic
    fun exceedsBinderLimit(text: String): Boolean = text.length > MAX_BINDER_CHARS

    /**
     * Returns [text] unchanged when it is safe to put in an [android.content.Intent] extra or on
     * the clipboard, otherwise a truncated prefix plus a note.
     */
    @JvmStatic
    fun limitForBinder(text: String): String {
        if (!exceedsBinderLimit(text)) {
            return text
        }
        val keep = (MAX_BINDER_CHARS - TRUNCATION_NOTE.length).coerceAtLeast(0)
        return text.take(keep) + TRUNCATION_NOTE
    }

    /**
     * Writes [content] to a uniquely named file under [cacheDir]/[SHARE_DIR_NAME].
     */
    @JvmStatic
    fun writeShareFile(cacheDir: File, fileName: String, content: String): File {
        val dir = File(cacheDir, SHARE_DIR_NAME)
        if (!dir.exists() && !dir.mkdirs()) {
            throw IllegalStateException("Unable to create error report share directory")
        }
        val file = File(dir, fileName)
        file.writeText(content, StandardCharsets.UTF_8)
        return file
    }
}
