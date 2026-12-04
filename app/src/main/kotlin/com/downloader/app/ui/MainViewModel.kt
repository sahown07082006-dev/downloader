package com.downloader.app.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.downloader.adapters.api.AdapterRegistry
import com.downloader.core.download.DownloadRepository
import com.downloader.core.media.AudioExtractor
import com.downloader.core.model.DownloadTask
import com.downloader.core.model.MediaFormat
import com.downloader.core.model.MediaMetadata
import com.downloader.core.model.UnsupportedPlatformException
import com.downloader.core.network.NetworkMonitor
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class HomeUiState(
    val urlInput: String = "",
    val isLoading: Boolean = false,
    val extractedMetadata: MediaMetadata? = null,
    val errorMessage: String? = null,
    val unsupportedNotice: UnsupportedPlatformException? = null,
    val wifiOnly: Boolean = false,
    val statusBanner: String? = null,
)

@HiltViewModel
class MainViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val adapterRegistry: AdapterRegistry,
    private val downloadRepository: DownloadRepository,
    private val audioExtractor: AudioExtractor,
    private val networkMonitor: NetworkMonitor,
) : ViewModel() {

    private val _homeState = MutableStateFlow(HomeUiState())
    val homeState: StateFlow<HomeUiState> = _homeState.asStateFlow()

    val allDownloads: StateFlow<List<DownloadTask>> = downloadRepository.observeAllTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val completedDownloads: StateFlow<List<DownloadTask>> = downloadRepository.observeCompletedTasks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun onUrlChanged(newUrl: String) {
        _homeState.update {
            it.copy(urlInput = newUrl, errorMessage = null, unsupportedNotice = null, statusBanner = null)
        }
    }

    fun onToggleWifiOnly(enabled: Boolean) {
        _homeState.update { it.copy(wifiOnly = enabled) }
    }

    fun inspectUrl(rawUrl: String = _homeState.value.urlInput) {
        val url = rawUrl.trim()
        if (url.isBlank()) {
            _homeState.update { it.copy(errorMessage = "Please enter or paste a valid URL.") }
            return
        }
        viewModelScope.launch {
            _homeState.update {
                it.copy(
                    urlInput = url,
                    isLoading = true,
                    extractedMetadata = null,
                    errorMessage = null,
                    unsupportedNotice = null,
                    statusBanner = null,
                )
            }
            adapterRegistry.extractMetadata(url).fold(
                onSuccess = { metadata ->
                    _homeState.update { it.copy(isLoading = false, extractedMetadata = metadata) }
                },
                onFailure = { error ->
                    if (error is UnsupportedPlatformException) {
                        _homeState.update { it.copy(isLoading = false, unsupportedNotice = error) }
                    } else {
                        _homeState.update {
                            it.copy(isLoading = false, errorMessage = error.message ?: "Failed to inspect URL")
                        }
                    }
                },
            )
        }
    }

    fun startDownload(metadata: MediaMetadata, format: MediaFormat) {
        viewModelScope.launch {
            val wifiOnly = _homeState.value.wifiOnly
            if (wifiOnly && !networkMonitor.isUnmetered()) {
                _homeState.update {
                    it.copy(statusBanner = "Queued for Wi-Fi. Download will start automatically on an unmetered network.")
                }
            } else {
                _homeState.update { it.copy(statusBanner = "Added '${metadata.title}' to download queue.") }
            }
            downloadRepository.enqueue(metadata, format, requireUnmetered = wifiOnly)
            _homeState.update { it.copy(extractedMetadata = null) }
        }
    }

    fun dismissFormatSheet() {
        _homeState.update { it.copy(extractedMetadata = null) }
    }

    fun pauseDownload(taskId: String) = viewModelScope.launch { downloadRepository.pause(taskId) }
    fun resumeDownload(taskId: String) = viewModelScope.launch { downloadRepository.resume(taskId) }
    fun cancelDownload(taskId: String) = viewModelScope.launch { downloadRepository.cancel(taskId) }
    fun deleteDownload(taskId: String) = viewModelScope.launch { downloadRepository.delete(taskId) }

    fun extractAudio(task: DownloadTask) {
        val uriString = task.outputUri ?: return
        viewModelScope.launch {
            val outDir = File(context.getExternalFilesDir(null), "extracted_audio")
            val outFile = File(outDir, "${task.fileName.substringBeforeLast('.')}.m4a")
            val result = audioExtractor.extractAudio(Uri.parse(uriString), outFile)
            _homeState.update {
                it.copy(
                    statusBanner = result.fold(
                        onSuccess = { file -> "Audio extracted to ${file.name}" },
                        onFailure = { err -> "Audio extraction failed: ${err.message}" },
                    )
                )
            }
        }
    }
}
