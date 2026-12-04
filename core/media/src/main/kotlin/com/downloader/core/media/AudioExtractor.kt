package com.downloader.core.media

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Uses AndroidX Media3 Transformer to extract audio tracks from downloaded videos
 * via hardware-accelerated transmuxing (no bundled FFmpeg binary needed).
 */
@Singleton
class AudioExtractor @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    @OptIn(UnstableApi::class)
    suspend fun extractAudio(sourceUri: Uri, outputFile: File): Result<File> =
        suspendCancellableCoroutine { cont ->
            val mediaItem = MediaItem.Builder().setUri(sourceUri).build()
            val editedMediaItem = EditedMediaItem.Builder(mediaItem)
                .setRemoveVideo(true)
                .build()

            val transformer = Transformer.Builder(context)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(Result.success(outputFile))
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        if (cont.isActive) cont.resume(Result.failure(exportException))
                    }
                })
                .build()

            cont.invokeOnCancellation { transformer.cancel() }
            outputFile.parentFile?.mkdirs()
            transformer.start(editedMediaItem, outputFile.absolutePath)
        }
}
