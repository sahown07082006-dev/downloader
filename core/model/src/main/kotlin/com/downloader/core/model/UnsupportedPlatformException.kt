package com.downloader.core.model

/**
 * Represents a policy-restricted or unsupported platform notice so the UI can
 * explain *why* a URL cannot be downloaded instead of failing silently.
 */
data class UnsupportedPlatformException(
    val platformName: String,
    val reason: String,
) : Exception("$platformName is not supported: $reason")
