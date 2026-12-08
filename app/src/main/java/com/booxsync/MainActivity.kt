package com.booxsync

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.booxsync.data.SyncSettings
import com.booxsync.ui.MainViewModel
import com.booxsync.ui.screens.DiagnosticsScreen
import com.booxsync.ui.screens.LibraryScreen
import com.booxsync.ui.screens.SettingsScreen
import com.booxsync.ui.screens.SyncScreen
import com.booxsync.ui.theme.BooxSyncTheme
import com.booxsync.ui.theme.EInkColors
import com.booxsync.ui.theme.eInkOutlinedButtonColors
import com.booxsync.ui.theme.eInkPrimaryButtonColors

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            BooxSyncTheme {
                BooxSyncRootScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BooxSyncRootScreen(viewModel: MainViewModel = viewModel()) {
    val settings by viewModel.settings.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val bgWorkStatus by viewModel.backgroundSyncStatus.collectAsState()
    var currentTab by rememberSaveable { mutableIntStateOf(0) }
    var unsavedSettingsDraft by remember { mutableStateOf<SyncSettings?>(null) }
    var pendingTabAfterPrompt by remember { mutableStateOf<Int?>(null) }

    fun navigateToTab(targetTab: Int) {
        if (targetTab == currentTab) return
        if (currentTab == 2 && unsavedSettingsDraft != null) {
            pendingTabAfterPrompt = targetTab
        } else {
            currentTab = targetTab
        }
    }

    BackHandler(enabled = currentTab == 2 && unsavedSettingsDraft != null) {
        pendingTabAfterPrompt = 0
    }

    val pendingTarget = pendingTabAfterPrompt
    val pendingDraft = unsavedSettingsDraft
    if (pendingTarget != null && pendingDraft != null) {
        AlertDialog(
            onDismissRequest = { pendingTabAfterPrompt = null },
            containerColor = EInkColors.Surface,
            title = {
                Text(
                    text = "Unsaved Settings",
                    style = MaterialTheme.typography.titleMedium,
                    color = EInkColors.InkBlack
                )
            },
            text = {
                Text(
                    text = "You changed settings without saving. Save your changes before leaving?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = EInkColors.InkBlack
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.saveSettings(pendingDraft)
                        unsavedSettingsDraft = null
                        pendingTabAfterPrompt = null
                        currentTab = pendingTarget
                    },
                    colors = eInkPrimaryButtonColors()
                ) {
                    Text("Save & Leave", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                androidx.compose.foundation.layout.Row(
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)
                ) {
                    TextButton(onClick = { pendingTabAfterPrompt = null }) {
                        Text("Stay", color = EInkColors.InkBlack)
                    }
                    OutlinedButton(
                        onClick = {
                            unsavedSettingsDraft = null
                            pendingTabAfterPrompt = null
                            currentTab = pendingTarget
                        },
                        colors = eInkOutlinedButtonColors(),
                        border = BorderStroke(1.dp, EInkColors.Border)
                    ) {
                        Text("Discard", color = EInkColors.InkBlack, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        )
    }

    val titles = listOf("Boox Calibre Sync", "Calibre Library", "Settings", "Diagnostics & Setup")

    Scaffold(
        containerColor = EInkColors.Background,
        topBar = {
            androidx.compose.foundation.layout.Column {
                TopAppBar(
                    title = {
                        Text(
                            text = titles[currentTab],
                            fontWeight = FontWeight.Bold,
                            color = EInkColors.InkBlack
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = EInkColors.Background
                    )
                )
                HorizontalDivider(color = EInkColors.Border, thickness = 1.dp)
            }
        },
        bottomBar = {
            androidx.compose.foundation.layout.Column {
                HorizontalDivider(color = EInkColors.Border, thickness = 1.dp)
                NavigationBar(containerColor = EInkColors.Background) {
                    val itemColors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color.White,
                        selectedTextColor = EInkColors.InkBlack,
                        indicatorColor = EInkColors.AccentNavy,
                        unselectedIconColor = EInkColors.InkSecondary,
                        unselectedTextColor = EInkColors.InkSecondary
                    )
                    NavigationBarItem(
                        selected = currentTab == 0,
                        onClick = { navigateToTab(0) },
                        icon = { Icon(Icons.Filled.Sync, contentDescription = "Sync") },
                        label = { Text("Sync") },
                        colors = itemColors
                    )
                    NavigationBarItem(
                        selected = currentTab == 1,
                        onClick = { navigateToTab(1) },
                        icon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = "Library") },
                        label = { Text("Library") },
                        colors = itemColors
                    )
                    NavigationBarItem(
                        selected = currentTab == 2,
                        onClick = { navigateToTab(2) },
                        icon = { Icon(Icons.Filled.Settings, contentDescription = "Settings") },
                        label = { Text("Settings") },
                        colors = itemColors
                    )
                    NavigationBarItem(
                        selected = currentTab == 3,
                        onClick = { navigateToTab(3) },
                        icon = { Icon(Icons.Filled.Build, contentDescription = "Diagnostics") },
                        label = { Text("Diagnostics") },
                        colors = itemColors
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(EInkColors.Background)
                .padding(innerPadding)
        ) {
            when (currentTab) {
                0 -> SyncScreen(
                    settings = settings,
                    uiState = uiState,
                    onSyncNow = { viewModel.runSync(dryRun = false) },
                    onPreviewSync = { viewModel.runSync(dryRun = true) },
                    onRefreshLocal = { viewModel.refreshLocalBooks() },
                    onDismissMissingColumnsAlert = { viewModel.dismissMissingColumnsAlert() },
                    onOpenSettings = { currentTab = 2 }
                )
                1 -> LibraryScreen(
                    settings = settings,
                    libraryState = uiState.library,
                    onSearch = { q, sort, unreadOnly -> viewModel.loadLibrary(q, sort, unreadOnly) },
                    onLoadMore = { viewModel.loadMoreLibrary() },
                    onRequestCover = { bookId -> viewModel.loadCoverIfNeeded(bookId) },
                    onDownloadBook = { book, fmt -> viewModel.downloadBook(book, fmt) },
                    onOpenBook = { record -> viewModel.openDownloadedBook(record) },
                    onDismissMessage = { viewModel.dismissLibraryMessage() },
                    onOpenSettings = { currentTab = 2 }
                )
                2 -> SettingsScreen(
                    settings = settings,
                    uiState = uiState,
                    bgWorkStatus = bgWorkStatus,
                    onSave = {
                        viewModel.saveSettings(it)
                        unsavedSettingsDraft = null
                    },
                    onTestConnection = { viewModel.testConnection(it) },
                    onInspectCertificate = { viewModel.inspectServerCertificate(it) },
                    onTrustPendingCertificate = { viewModel.trustPendingCertificate() },
                    onDismissCertificatePrompt = { viewModel.dismissCertificatePrompt() },
                    onClearTrustedCertificate = { viewModel.clearTrustedCertificate() },
                    onPickMetadataCalibre = { viewModel.onMetadataCalibrePicked(it) },
                    onClearMetadataCalibre = { viewModel.clearMetadataCalibreUri() },
                    onDismissBanner = { viewModel.clearSettingsBanner() },
                    onUnsavedDraftChanged = { unsavedSettingsDraft = it }
                )
                3 -> DiagnosticsScreen(
                    settings = settings,
                    bgWorkStatus = bgWorkStatus,
                    uiState = uiState,
                    onRunDiagnostics = { viewModel.loadDiagnostics() },
                    onFormatReport = { viewModel.buildDiagnosticsText(it) }
                )
            }
        }
    }
}
