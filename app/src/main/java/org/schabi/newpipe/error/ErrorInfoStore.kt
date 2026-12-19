/*
 * SPDX-FileCopyrightText: 2026 NewPipe contributors <https://newpipe.net>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.error

import android.content.Context
import android.util.Log
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Persists [ErrorInfo] in UUID-named cache files so activity launches and pending intents only
 * carry a small key. [ErrorInfo.stackTraces] can grow without bound when many extractor errors
 * are collected, which previously caused `TransactionTooLargeException` on Report.
 */
object ErrorInfoStore {
    const val DIR_NAME = "error_reports"
    const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

    private const val TAG = "ErrorInfoStore"
    private val KEY_PATTERN = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @JvmStatic
    fun put(context: Context, errorInfo: ErrorInfo): String? {
        return put(context.cacheDir, errorInfo)
    }

    @JvmStatic
    fun get(context: Context, key: String?): ErrorInfo? {
        return get(context.cacheDir, key)
    }

    @JvmStatic
    fun delete(context: Context, key: String?) {
        delete(context.cacheDir, key)
    }

    @JvmStatic
    fun sweepStale(context: Context) {
        sweepStale(context.cacheDir, System.currentTimeMillis())
    }

    @JvmStatic
    fun put(cacheDir: File, errorInfo: ErrorInfo): String? {
        val key = UUID.randomUUID().toString()
        return if (put(cacheDir, key, errorInfo)) key else null
    }

    @JvmStatic
    fun put(cacheDir: File, key: String, errorInfo: ErrorInfo): Boolean {
        if (!isValidKey(key)) {
            return false
        }
        return try {
            val file = fileFor(cacheDir, key)
            file.parentFile?.mkdirs()
            val stored = StoredErrorInfo.from(errorInfo.withCompactedStackTraces())
            file.writeText(json.encodeToString(StoredErrorInfo.serializer(), stored), StandardCharsets.UTF_8)
            true
        } catch (error: Exception) {
            Log.e(TAG, "Unable to store error report", error)
            false
        }
    }

    @JvmStatic
    fun get(cacheDir: File, key: String?): ErrorInfo? {
        if (key.isNullOrEmpty() || !isValidKey(key)) {
            return null
        }
        return try {
            val file = fileFor(cacheDir, key)
            if (!file.isFile) {
                return null
            }
            val stored = json.decodeFromString(
                StoredErrorInfo.serializer(),
                file.readText(StandardCharsets.UTF_8)
            )
            stored.toErrorInfo()
        } catch (error: Exception) {
            Log.e(TAG, "Unable to read error report $key", error)
            null
        }
    }

    @JvmStatic
    fun delete(cacheDir: File, key: String?) {
        if (key.isNullOrEmpty() || !isValidKey(key)) {
            return
        }
        fileFor(cacheDir, key).delete()
    }

    @JvmStatic
    @JvmOverloads
    fun sweepStale(cacheDir: File, nowMs: Long = System.currentTimeMillis()) {
        val dir = File(cacheDir, DIR_NAME)
        val files = dir.listFiles() ?: return
        for (file in files) {
            if (nowMs - file.lastModified() > MAX_AGE_MS) {
                file.delete()
            }
        }
    }

    @JvmStatic
    fun isValidKey(key: String): Boolean = KEY_PATTERN.matches(key)

    /**
     * Size in UTF-8 bytes of the only payload placed in the launch [android.content.Intent].
     */
    @JvmStatic
    fun launchKeyUtf8Size(key: String): Int {
        return ErrorActivity.ERROR_INFO_KEY.toByteArray(StandardCharsets.UTF_8).size +
            key.toByteArray(StandardCharsets.UTF_8).size
    }

    private fun fileFor(cacheDir: File, key: String): File {
        return File(File(cacheDir, DIR_NAME), "$key.json")
    }

    @Serializable
    internal data class StoredErrorInfo(
        val stackTraces: List<String>,
        val userAction: String,
        val request: String,
        val serviceId: Int? = null,
        val messageStringRes: Int,
        val messageFormatArgs: List<String> = emptyList(),
        val isReportable: Boolean,
        val isRetryable: Boolean,
        val recaptchaUrl: String? = null,
        val openInBrowserUrl: String? = null
    ) {
        fun toErrorInfo(): ErrorInfo {
            val action = UserAction.entries.firstOrNull { it.name == userAction }
                ?: UserAction.UI_ERROR
            return ErrorInfo.restore(
                stackTraces.toTypedArray(),
                action,
                request,
                serviceId,
                messageStringRes,
                messageFormatArgs.toTypedArray(),
                isReportable,
                isRetryable,
                recaptchaUrl,
                openInBrowserUrl
            )
        }

        companion object {
            fun from(errorInfo: ErrorInfo): StoredErrorInfo {
                return StoredErrorInfo(
                    stackTraces = errorInfo.stackTraces.toList(),
                    userAction = errorInfo.userAction.name,
                    request = errorInfo.request,
                    serviceId = errorInfo.serviceId,
                    messageStringRes = errorInfo.messageStringRes(),
                    messageFormatArgs = errorInfo.messageFormatArgs().toList(),
                    isReportable = errorInfo.isReportable,
                    isRetryable = errorInfo.isRetryable,
                    recaptchaUrl = errorInfo.recaptchaUrl,
                    openInBrowserUrl = errorInfo.openInBrowserUrl
                )
            }
        }
    }
}
