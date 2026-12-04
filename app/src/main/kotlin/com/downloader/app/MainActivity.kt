package com.downloader.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.downloader.app.ui.MainViewModel
import com.downloader.app.ui.screens.DownloadsScreen
import com.downloader.app.ui.screens.HomeScreen
import com.downloader.app.ui.screens.LibraryScreen
import com.downloader.app.ui.theme.OpenMediaTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        handleIncomingShareIntent(intent)

        setContent {
            OpenMediaTheme {
                var selectedTab by rememberSaveable { mutableIntStateOf(0) }
                val homeState by viewModel.homeState.collectAsStateWithLifecycle()
                val allDownloads by viewModel.allDownloads.collectAsStateWithLifecycle()
                val completedDownloads by viewModel.completedDownloads.collectAsStateWithLifecycle()

                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = selectedTab == 0,
                                onClick = { selectedTab = 0 },
                                icon = { Icon(Icons.Default.Home, contentDescription = null) },
                                label = { Text("Home") },
                            )
                            NavigationBarItem(
                                selected = selectedTab == 1,
                                onClick = { selectedTab = 1 },
                                icon = { Icon(Icons.Default.Download, contentDescription = null) },
                                label = { Text("Downloads") },
                            )
                            NavigationBarItem(
                                selected = selectedTab == 2,
                                onClick = { selectedTab = 2 },
                                icon = { Icon(Icons.Default.VideoLibrary, contentDescription = null) },
                                label = { Text("Library") },
                            )
                        }
                    },
                ) { innerPadding ->
                    when (selectedTab) {
                        0 -> HomeScreen(
                            state = homeState,
                            onUrlChange = viewModel::onUrlChanged,
                            onInspectUrl = { viewModel.inspectUrl() },
                            onToggleWifiOnly = viewModel::onToggleWifiOnly,
                            onSelectFormat = viewModel::startDownload,
                            onDismissSheet = viewModel::dismissFormatSheet,
                            modifier = Modifier.padding(innerPadding),
                        )
                        1 -> DownloadsScreen(
                            tasks = allDownloads,
                            onPause = viewModel::pauseDownload,
                            onResume = viewModel::resumeDownload,
                            onCancel = viewModel::cancelDownload,
                            onDelete = viewModel::deleteDownload,
                            modifier = Modifier.padding(innerPadding),
                        )
                        2 -> LibraryScreen(
                            completedTasks = completedDownloads,
                            onExtractAudio = viewModel::extractAudio,
                            modifier = Modifier.padding(innerPadding),
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            val extractedUrl = Regex("https?://\\S+").find(sharedText)?.value ?: sharedText
            viewModel.inspectUrl(extractedUrl)
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
