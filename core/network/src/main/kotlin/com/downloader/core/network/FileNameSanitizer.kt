package com.downloader.core.network

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Sanitizes untrusted remote filenames and Content-Disposition headers
 * to prevent path traversal or invalid filesystem characters.
 */
object FileNameSanitizer {

    private val INVALID_CHARS = Regex("[\\\\/:*?\"<>|\\x00-\\x1F]")
    private val CONTENT_DISPOSITION_FILENAME = Regex("filename\\*?=(?:UTF-8''|\"?)([^\";]+)\"?", RegexOption.IGNORE_CASE)

    fun extractFromContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val match = CONTENT_DISPOSITION_FILENAME.find(header) ?: return null
        val raw = match.groupValues.getOrNull(1)?.trim() ?: return null
        return runCatching { URLDecoder.decode(raw, StandardCharsets.UTF_8.name()) }
            .getOrDefault(raw)
            .let(::sanitize)
    }

    fun sanitize(raw: String, fallback: String = "media_download"): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
            .replace("..", "_")
            .replace(INVALID_CHARS, "_")
            .trim()
            .take(180)
        return base.ifBlank { fallback }
    }
}
