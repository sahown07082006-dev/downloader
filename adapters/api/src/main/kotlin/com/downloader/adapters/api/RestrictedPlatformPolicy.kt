package com.downloader.adapters.api

import com.downloader.core.model.UnsupportedPlatformException
import java.net.URI

/**
 * Explicitly identifies platforms whose Terms of Service and Google Play's
 * Device & Network Abuse policy prohibit third-party downloading.
 */
object RestrictedPlatformPolicy {

    private val restrictedDomains = listOf(
        Triple(setOf("youtube.com", "youtu.be", "music.youtube.com"), "YouTube", "YouTube API Services Terms of Service and Google Play policies strictly prohibit downloading or audio-ripping YouTube content."),
        Triple(setOf("tiktok.com", "vm.tiktok.com"), "TikTok", "TikTok Developer Terms prohibit downloading raw video files outside official embeds."),
        Triple(setOf("instagram.com", "instagr.am"), "Instagram", "Meta Platform Terms prohibit extracting or persisting third-party Instagram media."),
        Triple(setOf("facebook.com", "fb.watch", "fb.com"), "Facebook", "Meta Platform Terms prohibit extracting or persisting third-party Facebook videos."),
    )

    fun check(url: String): UnsupportedPlatformException? {
        val host = runCatching { URI(url).host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") }
            .getOrNull() ?: return null
        val match = restrictedDomains.firstOrNull { (domains, _, _) ->
            domains.any { domain -> host == domain || host.endsWith(".$domain") }
        } ?: return null
        return UnsupportedPlatformException(platformName = match.second, reason = match.third)
    }
}
