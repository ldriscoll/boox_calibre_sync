package com.booxsync.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.booxsync.data.SyncSettings
import com.booxsync.data.calibre.ServerCertificateInfo
import com.booxsync.model.BackgroundSyncWorkStatus
import com.booxsync.model.CalibreColumnInfo
import com.booxsync.sync.SyncScheduler
import com.booxsync.ui.MainUiState
import com.booxsync.ui.theme.EInkColors
import com.booxsync.ui.theme.eInkOutlinedButtonColors
import com.booxsync.ui.theme.eInkPrimaryButtonColors
import java.text.DateFormat
import java.util.Date

@Composable
fun SettingsScreen(
    settings: SyncSettings,
    uiState: MainUiState,
    bgWorkStatus: BackgroundSyncWorkStatus,
    onSave: (SyncSettings) -> Unit,
    onTestConnection: (SyncSettings) -> Unit,
    onInspectCertificate: (SyncSettings) -> Unit,
    onTrustPendingCertificate: () -> Unit,
    onDismissCertificatePrompt: () -> Unit,
    onClearTrustedCertificate: () -> Unit,
    onPickMetadataCalibre: (Uri) -> Unit,
    onClearMetadataCalibre: () -> Unit,
    onDismissBanner: () -> Unit,
    onUnsavedDraftChanged: (SyncSettings?) -> Unit
) {
    val context = LocalContext.current

    var serverUrl by remember(settings.serverUrl) { mutableStateOf(settings.serverUrl) }
    var username by remember(settings.username) { mutableStateOf(settings.username) }
    var password by remember(settings.password) { mutableStateOf(settings.password) }
    var showPassword by remember { mutableStateOf(false) }
    var libraryId by remember(settings.libraryId) { mutableStateOf(settings.libraryId) }

    var progressColumn by remember(settings.progressColumn) { mutableStateOf(settings.progressColumn) }
    var progressDatatype by remember(settings.progressColumnDatatype) { mutableStateOf(settings.progressColumnDatatype) }
    var readColumn by remember(settings.readColumn) { mutableStateOf(settings.readColumn) }
    var readDatatype by remember(settings.readColumnDatatype) { mutableStateOf(settings.readColumnDatatype) }
    var statusColumn by remember(settings.statusColumn) { mutableStateOf(settings.statusColumn) }
    var statusDatatype by remember(settings.statusColumnDatatype) { mutableStateOf(settings.statusColumnDatatype) }
    var lastReadColumn by remember(settings.lastReadColumn) { mutableStateOf(settings.lastReadColumn) }

    var finishedThreshold by remember(settings.finishedThresholdPercent) {
        mutableStateOf(settings.finishedThresholdPercent.toString())
    }
    var onlySyncOpened by remember(settings.onlySyncOpenedBooks) { mutableStateOf(settings.onlySyncOpenedBooks) }
    var neverDowngrade by remember(settings.neverDowngradeReadStatus) { mutableStateOf(settings.neverDowngradeReadStatus) }
    var bgSyncEnabled by remember(settings.backgroundSyncEnabled) { mutableStateOf(settings.backgroundSyncEnabled) }
    var bgIntervalHours by remember(settings.backgroundSyncIntervalHours) {
        mutableStateOf(settings.backgroundSyncIntervalHours)
    }
    var bgOnlyWhenCharging by remember(settings.backgroundSyncOnlyWhenCharging) {
        mutableStateOf(settings.backgroundSyncOnlyWhenCharging)
    }
    var downloadFolder by remember(settings.downloadFolder) { mutableStateOf(settings.downloadFolder) }
    var preferredFormat by remember(settings.preferredFormat) { mutableStateOf(settings.preferredFormat) }
    var showCovers by remember(settings.showCoversInLibrary) { mutableStateOf(settings.showCoversInLibrary) }

    var isIgnoringBatteryOpt by remember {
        mutableStateOf(SyncScheduler.isIgnoringBatteryOptimizations(context))
    }
    var hasNotificationPermission by remember {
        mutableStateOf(SyncScheduler.hasNotificationPermission(context))
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isIgnoringBatteryOpt = SyncScheduler.isIgnoringBatteryOptimizations(context)
                hasNotificationPermission = SyncScheduler.hasNotificationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted || SyncScheduler.hasNotificationPermission(context)
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onPickMetadataCalibre(uri)
    }

    uiState.pendingCertificatePrompt?.let { certInfo ->
        UntrustedCertificateDialog(
            certInfo = certInfo,
            onTrust = onTrustPendingCertificate,
            onDismiss = onDismissCertificatePrompt
        )
    }

    fun currentDraft(): SyncSettings = settings.copy(
        serverUrl = serverUrl,
        username = username,
        password = password,
        libraryId = libraryId,
        progressColumn = progressColumn,
        progressColumnDatatype = progressDatatype,
        readColumn = readColumn,
        readColumnDatatype = readDatatype,
        statusColumn = statusColumn,
        statusColumnDatatype = statusDatatype,
        lastReadColumn = lastReadColumn,
        finishedThresholdPercent = finishedThreshold.toIntOrNull()?.coerceIn(50, 100) ?: 98,
        onlySyncOpenedBooks = onlySyncOpened,
        neverDowngradeReadStatus = neverDowngrade,
        backgroundSyncEnabled = bgSyncEnabled,
        backgroundSyncIntervalHours = bgIntervalHours,
        backgroundSyncOnlyWhenCharging = bgOnlyWhenCharging,
        downloadFolder = downloadFolder,
        preferredFormat = preferredFormat,
        showCoversInLibrary = showCovers
    )

    val draft = currentDraft()
    val hasUnsavedChanges = draft.hasEditableChangesComparedTo(settings)

    LaunchedEffect(draft, settings) {
        onUnsavedDraftChanged(if (hasUnsavedChanges) draft else null)
    }

    LaunchedEffect(uiState.discoveredLibraries) {
        if (libraryId.isBlank() && uiState.discoveredLibraries.isNotEmpty()) {
            libraryId = uiState.discoveredLibraries.keys.first()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(EInkColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (uiState.settingsSavedBanner != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.5.dp, EInkColors.SuccessGreen, RoundedCornerShape(8.dp))
                    .background(EInkColors.SuccessBg, RoundedCornerShape(8.dp))
                    .clickable { onDismissBanner() }
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(uiState.settingsSavedBanner, color = EInkColors.SuccessGreen, fontWeight = FontWeight.SemiBold)
                Text("Dismiss", style = MaterialTheme.typography.labelMedium, color = EInkColors.InkBlack)
            }
        }

        // Section 1: Calibre Content Server
        SettingsSectionCard("1. Calibre Content Server") {
            OutlinedTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it },
                label = { Text("Server URL (e.g. https://192.168.1.50:8080)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (settings.trustedCertSha256.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, EInkColors.SuccessGreen, RoundedCornerShape(6.dp))
                        .background(EInkColors.SuccessBg, RoundedCornerShape(6.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Pinned HTTPS Certificate (SHA-256):",
                        style = MaterialTheme.typography.labelMedium,
                        color = EInkColors.SuccessGreen
                    )
                    Text(
                        text = settings.trustedCertSha256,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        color = EInkColors.InkBlack
                    )
                    OutlinedButton(
                        onClick = onClearTrustedCertificate,
                        colors = eInkOutlinedButtonColors(),
                        border = BorderStroke(1.dp, EInkColors.BorderLight),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Forget Pinned Certificate", color = EInkColors.InkBlack)
                    }
                }
            } else if (serverUrl.trim().startsWith("https://", ignoreCase = true)) {
                OutlinedButton(
                    onClick = { onInspectCertificate(currentDraft()) },
                    enabled = !uiState.isTestingConnection,
                    colors = eInkOutlinedButtonColors(),
                    border = BorderStroke(1.dp, EInkColors.BorderLight),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Inspect & Pin Self-Signed HTTPS Cert", color = EInkColors.InkBlack)
                }
            }
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("Username (must have write permission)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    Text(
                        text = if (showPassword) "Hide" else "Show",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .clickable { showPassword = !showPassword }
                            .padding(horizontal = 10.dp)
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )

            val testEnabled = !uiState.isTestingConnection && serverUrl.isNotBlank()
            OutlinedButton(
                onClick = { onTestConnection(currentDraft()) },
                enabled = testEnabled,
                colors = eInkOutlinedButtonColors(),
                border = BorderStroke(1.5.dp, if (testEnabled) EInkColors.Border else EInkColors.BorderLight),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(
                    text = if (uiState.isTestingConnection) "Testing Connection…" else "Test Connection & Load Columns",
                    color = if (testEnabled) EInkColors.InkBlack else EInkColors.DisabledText,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (uiState.connectionMessage != null) {
                val ok = uiState.connectionSuccess == true
                Text(
                    text = uiState.connectionMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (ok) EInkColors.SuccessGreen else EInkColors.ErrorRed
                )
            }

            OutlinedTextField(
                value = libraryId,
                onValueChange = { libraryId = it },
                label = { Text("Library ID (blank = server default)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (uiState.discoveredLibraries.isNotEmpty()) {
                Text("Available libraries:", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    uiState.discoveredLibraries.forEach { (id, name) ->
                        SelectableChip(
                            label = "$name ($id)",
                            selected = libraryId == id,
                            onClick = { libraryId = id }
                        )
                    }
                }
            }
        }

        // Section 2: Custom Columns
        SettingsSectionCard("2. Calibre Custom Columns") {
            Text(
                text = "Leave any column blank to skip updating it. Tap 'Test Connection' above to pick from your library's columns.",
                style = MaterialTheme.typography.bodyMedium
            )

            if (uiState.connectionSuccess == true) {
                val availableLookups = uiState.discoveredColumns.map { it.lookupName.lowercase() }.toSet()
                val configuredCols = listOf(progressColumn, readColumn, statusColumn, lastReadColumn)
                    .map { com.booxsync.data.SettingsRepository.normalizeColumnName(it) }
                    .filter { it.isNotEmpty() }
                val missingCols = configuredCols.filter { it.lowercase() !in availableLookups }
                if (missingCols.isNotEmpty()) {
                    Text(
                        text = "Not found in Calibre: ${missingCols.joinToString(", ")}. " +
                            "Create them in Calibre (Preferences → Add your own columns, then restart Calibre) or leave blank to skip.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = EInkColors.ErrorRed,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            ColumnFieldWithSuggestions(
                label = "Progress Column (e.g. #progress)",
                value = progressColumn,
                datatype = progressDatatype,
                onValueChange = { progressColumn = it },
                onPickSuggestion = { col ->
                    progressColumn = col.lookupName
                    progressDatatype = col.datatype
                },
                suggestions = uiState.discoveredColumns.filter { it.datatype in setOf("int", "float", "text") }
            )

            ColumnFieldWithSuggestions(
                label = "Read Flag Column (e.g. #read)",
                value = readColumn,
                datatype = readDatatype,
                onValueChange = { readColumn = it },
                onPickSuggestion = { col ->
                    readColumn = col.lookupName
                    readDatatype = col.datatype
                },
                suggestions = uiState.discoveredColumns.filter { it.datatype in setOf("bool", "text", "enumeration") }
            )

            ColumnFieldWithSuggestions(
                label = "Reading Status Column (optional, e.g. #reading_status)",
                value = statusColumn,
                datatype = statusDatatype,
                onValueChange = { statusColumn = it },
                onPickSuggestion = { col ->
                    statusColumn = col.lookupName
                    statusDatatype = col.datatype
                },
                suggestions = uiState.discoveredColumns.filter { it.datatype in setOf("text", "enumeration") }
            )

            ColumnFieldWithSuggestions(
                label = "Last Read Date Column (optional, e.g. #last_read)",
                value = lastReadColumn,
                datatype = "datetime",
                onValueChange = { lastReadColumn = it },
                onPickSuggestion = { col -> lastReadColumn = col.lookupName },
                suggestions = uiState.discoveredColumns.filter { it.datatype == "datetime" }
            )
        }

        // Section 3: Wi-Fi Downloads & Library Browser
        SettingsSectionCard("3. Wi-Fi Library & Downloads") {
            OutlinedTextField(
                value = downloadFolder,
                onValueChange = { downloadFolder = it },
                label = { Text("Download folder inside internal storage (e.g. Books/Calibre)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Text("Preferred download format:", style = MaterialTheme.typography.labelMedium)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("EPUB", "PDF", "AZW3", "MOBI", "CBZ").forEach { fmt ->
                    SelectableChip(
                        label = fmt,
                        selected = preferredFormat.equals(fmt, ignoreCase = true),
                        onClick = { preferredFormat = fmt }
                    )
                }
            }
            ToggleRow(
                title = "Show book cover thumbnails",
                subtitle = "Displays color cover thumbnails in the Library tab (great on Kaleido 3 color e-ink).",
                checked = showCovers,
                onCheckedChange = { showCovers = it }
            )
        }

        // Section 4: Matching & metadata.calibre
        SettingsSectionCard("4. USB metadata.calibre Matching") {
            Text(
                text = "When you send books via Calibre USB, Calibre writes metadata.calibre to your Boox storage for exact 1-to-1 book matching.",
                style = MaterialTheme.typography.bodyMedium
            )
            val hasAllFiles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Environment.isExternalStorageManager()
            } else {
                true
            }
            Text(
                text = when {
                    settings.metadataCalibreUri.isNotBlank() -> "Linked file: ${settings.metadataCalibreUri}"
                    hasAllFiles -> "Auto-detect enabled (All Files Access granted)."
                    else -> "Pick metadata.calibre manually or grant All Files Access for automatic detection."
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { documentPicker.launch(arrayOf("*/*")) },
                    border = BorderStroke(1.5.dp, EInkColors.Border),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Pick metadata.calibre", color = EInkColors.InkBlack)
                }
                if (settings.metadataCalibreUri.isNotBlank()) {
                    OutlinedButton(
                        onClick = onClearMetadataCalibre,
                        border = BorderStroke(1.dp, EInkColors.BorderLight)
                    ) {
                        Text("Reset", color = EInkColors.InkBlack)
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !hasAllFiles) {
                OutlinedButton(
                    onClick = {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:${context.packageName}")
                        )
                        runCatching { context.startActivity(intent) }
                    },
                    border = BorderStroke(1.dp, EInkColors.BorderLight),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Grant All Files Access (Auto-Detect)", color = EInkColors.InkBlack)
                }
            }
        }

        // Section 5: Sync Rules & Background Sync
        SettingsSectionCard("5. Sync Behavior & Background Sync") {
            OutlinedTextField(
                value = finishedThreshold,
                onValueChange = { value -> finishedThreshold = value.filter(Char::isDigit).take(3) },
                label = { Text("Mark as Finished at % (default 98)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            ToggleRow(
                title = "Only sync opened books",
                subtitle = "Skip 0% unread books so you don't overwrite manually tracked books in Calibre.",
                checked = onlySyncOpened,
                onCheckedChange = { onlySyncOpened = it }
            )

            ToggleRow(
                title = "Never downgrade already-Read books",
                subtitle = "If Calibre already marks a book as Read, keep it Read even if NeoReader was reset.",
                checked = neverDowngrade,
                onCheckedChange = { neverDowngrade = it }
            )

            ToggleRow(
                title = "Periodic background sync (Wi-Fi)",
                subtitle = "Wakes briefly via WorkManager when connected and battery is not low. Skips network access if NeoReader progress hasn't changed.",
                checked = bgSyncEnabled,
                onCheckedChange = { enabled ->
                    bgSyncEnabled = enabled
                    if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
            )

            if (bgSyncEnabled) {
                Text("Background sync interval:", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(1L, 3L, 6L, 12L, 24L).forEach { hours ->
                        SelectableChip(
                            label = "Every ${hours}h",
                            selected = bgIntervalHours == hours,
                            onClick = { bgIntervalHours = hours }
                        )
                    }
                }

                ToggleRow(
                    title = "Only sync while charging",
                    subtitle = "Zero battery impact: waits until your Boox is plugged in before running background sync.",
                    checked = bgOnlyWhenCharging,
                    onCheckedChange = { bgOnlyWhenCharging = it }
                )

                BackgroundSyncBooxCard(
                    settings = settings,
                    bgWorkStatus = bgWorkStatus,
                    isIgnoringBatteryOpt = isIgnoringBatteryOpt,
                    hasNotificationPermission = hasNotificationPermission,
                    onRequestBatteryExemption = {
                        requestBatteryOptimizationExemption(context)
                    },
                    onOpenAppInfo = {
                        openAppDetailsSettings(context)
                    },
                    onRequestNotifications = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )
            }
        }

        if (hasUnsavedChanges) {
            Text(
                text = "You have unsaved changes — tap Save Settings below to apply them.",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = EInkColors.WarningAmber
            )
        }

        Button(
            onClick = { onSave(draft) },
            colors = eInkPrimaryButtonColors(),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text(
                text = if (hasUnsavedChanges) "Save Settings *" else "Save Settings",
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, EInkColors.Border, RoundedCornerShape(8.dp))
            .background(EInkColors.Surface, RoundedCornerShape(8.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun ColumnFieldWithSuggestions(
    label: String,
    value: String,
    datatype: String,
    onValueChange: (String) -> Unit,
    onPickSuggestion: (CalibreColumnInfo) -> Unit,
    suggestions: List<CalibreColumnInfo>
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text("$label [$datatype]") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        if (suggestions.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                suggestions.forEach { col ->
                    SelectableChip(
                        label = "${col.lookupName} (${col.datatype})",
                        selected = value.equals(col.lookupName, ignoreCase = true),
                        onClick = { onPickSuggestion(col) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun UntrustedCertificateDialog(
    certInfo: ServerCertificateInfo,
    onTrust: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = EInkColors.Surface,
        title = {
            Text(
                text = "Trust Self-Signed Certificate?",
                style = MaterialTheme.typography.titleMedium,
                color = EInkColors.InkBlack
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Only this exact certificate will be pinned for ${certInfo.host}:${certInfo.port}. Verify the SHA-256 fingerprint matches your Calibre server:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = EInkColors.InkBlack
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, EInkColors.Border, RoundedCornerShape(6.dp))
                        .background(EInkColors.SurfaceMuted, RoundedCornerShape(6.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("SHA-256 Fingerprint:", style = MaterialTheme.typography.labelMedium, color = EInkColors.InkBlack)
                    Text(
                        text = certInfo.sha256Fingerprint,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        color = EInkColors.InkBlack
                    )
                }
                Text("Subject: ${certInfo.subject}", style = MaterialTheme.typography.bodyMedium, color = EInkColors.InkSecondary)
                Text("Issuer: ${certInfo.issuer}", style = MaterialTheme.typography.bodyMedium, color = EInkColors.InkSecondary)
                Text("Valid: ${certInfo.validFrom} to ${certInfo.validUntil}", style = MaterialTheme.typography.bodyMedium, color = EInkColors.InkSecondary)
                if (certInfo.subjectAltNames.isNotEmpty()) {
                    Text(
                        text = "SANs: ${certInfo.subjectAltNames.joinToString(", ")}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = EInkColors.InkSecondary
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onTrust,
                colors = eInkPrimaryButtonColors()
            ) {
                Text("Trust & Pin", color = Color.White, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = EInkColors.InkBlack)
            }
        }
    )
}

@Composable
private fun BackgroundSyncBooxCard(
    settings: SyncSettings,
    bgWorkStatus: BackgroundSyncWorkStatus,
    isIgnoringBatteryOpt: Boolean,
    hasNotificationPermission: Boolean,
    onRequestBatteryExemption: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onRequestNotifications: () -> Unit
) {
    val df = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, EInkColors.BorderLight, RoundedCornerShape(6.dp))
            .background(EInkColors.SurfaceMuted, RoundedCornerShape(6.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "Background Sync Status & Boox Setup",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = EInkColors.InkBlack
        )

        val scheduleText = when {
            !settings.backgroundSyncEnabled -> "Schedule: Tap Save Settings below to activate."
            bgWorkStatus.nextScheduleTimeMillis != null ->
                "Schedule: ${bgWorkStatus.stateLabel} (next window ~${df.format(Date(bgWorkStatus.nextScheduleTimeMillis))})"
            else -> "Schedule: ${bgWorkStatus.stateLabel}"
        }
        Text(text = scheduleText, style = MaterialTheme.typography.bodyMedium, color = EInkColors.InkBlack)

        if (settings.lastBgRunTimestampMillis > 0L) {
            Text(
                text = "Last background check (${df.format(Date(settings.lastBgRunTimestampMillis))}): ${settings.lastBgRunStatus}",
                style = MaterialTheme.typography.bodyMedium,
                color = EInkColors.InkSecondary
            )
        }

        Text(
            text = if (isIgnoringBatteryOpt) {
                "Battery optimization: Unrestricted"
            } else {
                "Battery optimization: Restricted (may delay scheduled syncs)"
            },
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (isIgnoringBatteryOpt) EInkColors.SuccessGreen else EInkColors.WarningAmber
        )

        Text(
            text = "Onyx Boox freezes third-party apps in the background by default, which holds sync until you reopen the app. " +
                "To allow background sync without heavy battery drain:\n" +
                "• Long-press Boox Calibre Sync on your Apps screen → Unfreeze (or Apps → App Management → Freeze Settings → exclude Boox Calibre Sync).\n" +
                "• Leave Boox's sleep Wi-Fi disconnect setting as-is — the app stays completely idle between runs and only syncs briefly while your Boox is awake on Wi-Fi.",
            style = MaterialTheme.typography.bodyMedium,
            color = EInkColors.InkSecondary
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!isIgnoringBatteryOpt) {
                OutlinedButton(
                    onClick = onRequestBatteryExemption,
                    colors = eInkOutlinedButtonColors(),
                    border = BorderStroke(1.5.dp, EInkColors.Border),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Allow Background Runs", color = EInkColors.InkBlack, fontWeight = FontWeight.SemiBold)
                }
            }
            OutlinedButton(
                onClick = onOpenAppInfo,
                colors = eInkOutlinedButtonColors(),
                border = BorderStroke(1.dp, EInkColors.BorderLight),
                modifier = if (isIgnoringBatteryOpt) Modifier.fillMaxWidth() else Modifier
            ) {
                Text("App Info", color = EInkColors.InkBlack)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
            OutlinedButton(
                onClick = onRequestNotifications,
                colors = eInkOutlinedButtonColors(),
                border = BorderStroke(1.dp, EInkColors.BorderLight),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Allow Sync Notifications", color = EInkColors.InkBlack)
            }
        }
    }
}

@SuppressLint("BatteryLife")
private fun requestBatteryOptimizationExemption(context: android.content.Context) {
    val requestIntent = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}")
    )
    if (runCatching { context.startActivity(requestIntent) }.isFailure) {
        openAppDetailsSettings(context)
    }
}

private fun openAppDetailsSettings(context: android.content.Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}")
    )
    runCatching { context.startActivity(intent) }
}

@Composable
private fun SelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) EInkColors.InkBlack else EInkColors.BorderLight,
                shape = RoundedCornerShape(6.dp)
            )
            .background(
                color = if (selected) EInkColors.InkBlack else EInkColors.Surface,
                shape = RoundedCornerShape(6.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else EInkColors.InkBlack,
            style = MaterialTheme.typography.labelMedium
        )
    }
}
