package com.booxsync.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.booxsync.data.SettingsRepository
import com.booxsync.data.SyncSettings
import com.booxsync.model.BackgroundSyncWorkStatus
import com.booxsync.model.DiagnosticsSnapshot
import com.booxsync.sync.SyncScheduler
import com.booxsync.ui.MainUiState
import com.booxsync.ui.theme.EInkColors
import com.booxsync.ui.theme.eInkOutlinedButtonColors
import com.booxsync.ui.theme.eInkPrimaryButtonColors
import java.text.DateFormat
import java.util.Date

@Composable
fun DiagnosticsScreen(
    settings: SyncSettings,
    bgWorkStatus: BackgroundSyncWorkStatus,
    uiState: MainUiState,
    onRunDiagnostics: () -> Unit,
    onFormatReport: (DiagnosticsSnapshot) -> String
) {
    val context = LocalContext.current
    var copiedNotice by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (uiState.diagnostics == null) {
            onRunDiagnostics()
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
        // Card 1: Live NeoReader ContentProvider Inspector
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.5.dp, EInkColors.Border, RoundedCornerShape(8.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("NeoReader Provider Inspector", style = MaterialTheme.typography.titleMedium)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val inspectEnabled = !uiState.isLoadingDiagnostics
                Button(
                    onClick = {
                        copiedNotice = false
                        onRunDiagnostics()
                    },
                    enabled = inspectEnabled,
                    colors = eInkPrimaryButtonColors(),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                ) {
                    Text(
                        text = if (uiState.isLoadingDiagnostics) "Inspecting…" else "Re-inspect",
                        color = if (inspectEnabled) Color.White else EInkColors.DisabledText,
                        fontWeight = FontWeight.Bold
                    )
                }

                uiState.diagnostics?.let { snap ->
                    OutlinedButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Boox Sync Diagnostics", onFormatReport(snap)))
                            copiedNotice = true
                        },
                        colors = eInkOutlinedButtonColors(),
                        border = BorderStroke(1.5.dp, EInkColors.Border),
                        modifier = Modifier.height(44.dp)
                    ) {
                        Text(if (copiedNotice) "Copied!" else "Copy Report", color = EInkColors.InkBlack)
                    }
                }
            }

            uiState.diagnostics?.let { snap ->
                Text(
                    text = "Provider: ${if (snap.providerReachable) "Reachable (${snap.totalRowCount} rows)" else "Unreachable"}",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (snap.providerReachable) EInkColors.SuccessGreen else EInkColors.ErrorRed
                )
                if (snap.providerError != null) {
                    Text(snap.providerError, color = EInkColors.ErrorRed, style = MaterialTheme.typography.bodyMedium)
                }
                if (snap.columns.isNotEmpty()) {
                    Text(
                        text = "Columns: ${snap.columns.joinToString(", ")}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp
                    )
                }

                HorizontalDivider(color = EInkColors.BorderLight)

                Text(
                    text = "metadata.calibre: ${snap.metadataCalibreSource ?: "Not found"} (${snap.metadataCalibreCount} books)",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                if (snap.metadataCalibreError != null) {
                    Text(snap.metadataCalibreError, color = EInkColors.WarningAmber, style = MaterialTheme.typography.bodyMedium)
                }

                if (snap.sampleRows.isNotEmpty()) {
                    HorizontalDivider(color = EInkColors.BorderLight)
                    Text("Sample Rows (first ${snap.sampleRows.size}):", style = MaterialTheme.typography.labelMedium)
                    snap.sampleRows.forEachIndexed { index, row ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, EInkColors.BorderLight, RoundedCornerShape(6.dp))
                                .background(EInkColors.SurfaceMuted, RoundedCornerShape(6.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text("Row ${index + 1}", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            row.forEach { (k, v) ->
                                Text(
                                    text = "$k: $v",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // Card 2: Background Sync Status
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.5.dp, EInkColors.Border, RoundedCornerShape(8.dp))
                .background(EInkColors.Surface, RoundedCornerShape(8.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Background Sync Status", style = MaterialTheme.typography.titleMedium)
            val df = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
            val batteryUnrestricted = SyncScheduler.isIgnoringBatteryOptimizations(context)
            val notifGranted = SyncScheduler.hasNotificationPermission(context)

            val scheduleSummary = if (!settings.backgroundSyncEnabled) {
                "Disabled"
            } else {
                val chargingSuffix = if (settings.backgroundSyncOnlyWhenCharging) " (charging only)" else ""
                "Enabled — every ${settings.backgroundSyncIntervalHours}h$chargingSuffix"
            }
            Text("Setting: $scheduleSummary", style = MaterialTheme.typography.bodyMedium)
            val nextWindow = bgWorkStatus.nextScheduleTimeMillis?.let { " (next ~${df.format(Date(it))})" }.orEmpty()
            Text(
                text = "WorkManager: ${bgWorkStatus.stateLabel}$nextWindow",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = "Battery optimization: ${if (batteryUnrestricted) "Unrestricted" else "Restricted (may delay background sync)"}",
                style = MaterialTheme.typography.bodyMedium,
                color = if (batteryUnrestricted) EInkColors.SuccessGreen else EInkColors.WarningAmber
            )
            Text(
                text = "Notifications: ${if (notifGranted) "Allowed" else "Not allowed"}",
                style = MaterialTheme.typography.bodyMedium,
                color = if (notifGranted) EInkColors.InkBlack else EInkColors.WarningAmber
            )
            if (settings.lastSyncTimestampMillis > 0L) {
                val srcLabel = when (settings.lastSyncSource) {
                    SettingsRepository.SOURCE_BACKGROUND -> "Background"
                    SettingsRepository.SOURCE_MANUAL -> "Manual"
                    else -> "Unknown"
                }
                Text(
                    text = "Last full sync ($srcLabel, ${df.format(Date(settings.lastSyncTimestampMillis))}): ${settings.lastSyncSummary}",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (settings.lastBgRunTimestampMillis > 0L) {
                Text(
                    text = "Last background check (${df.format(Date(settings.lastBgRunTimestampMillis))}): ${settings.lastBgRunStatus}",
                    style = MaterialTheme.typography.bodyMedium
                )
            } else if (settings.backgroundSyncEnabled) {
                Text(
                    text = "No background check recorded yet. On Onyx Boox, make sure Boox Calibre Sync is unfrozen (long-press icon → Unfreeze).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = EInkColors.InkSecondary
                )
            }
        }

        // Card 3: Calibre Desktop Quick Setup Guide
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.5.dp, EInkColors.Border, RoundedCornerShape(8.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Calibre Desktop Setup Guide", style = MaterialTheme.typography.titleMedium)

            SetupStep(
                number = "1",
                title = "Create Custom Columns in Calibre",
                body = "Calibre has no built-in reading progress columns, so you need custom columns. Any lookup names work (e.g. progress, percentread, read_progress, read, last_read, lastread) — just pick yours in Settings.\n" +
                    "GUI: Preferences → Add your own columns:\n" +
                    "• progress (or percentread / read_progress) | Type: Integers (0–100, optional format {0:d}%)\n" +
                    "• read | Type: Yes/No\n" +
                    "• last_read (or lastread) | Type: Date (optional)\n" +
                    "CLI shortcut (while Calibre Desktop is closed):\n" +
                    "  calibredb add_custom_column --display '{\"number_format\": \"{0:d}%\"}' progress \"Progress\" int\n" +
                    "  calibredb add_custom_column read \"Read\" bool\n" +
                    "  calibredb add_custom_column last_read \"Last Read\" datetime\n" +
                    "Click Apply and RESTART Calibre so the Content Server loads the new columns."
            )
            SetupStep(
                number = "2",
                title = "Enable Calibre Content Server with Write Access",
                body = "Go to Preferences → Sharing over the net:\n" +
                    "• Check 'Require username and password to access the Content server'\n" +
                    "• Open the 'User accounts' tab → Add a user → Check 'Allow making changes (write)'\n" +
                    "• Click 'Start server' (or enable 'Run server automatically when calibre starts')."
            )
            SetupStep(
                number = "3",
                title = "Connect & Map Columns on Your Boox",
                body = "Enter your server URL (http:// or https://, e.g. https://192.168.1.50:8080) and credentials in Settings, then tap 'Test Connection & Load Columns'.\n" +
                    "• If using a self-signed HTTPS cert, review its SHA-256 fingerprint and tap 'Trust & Pin'.\n" +
                    "• Tap the discovered column chips to map your exact Calibre columns (leave unused ones blank) and tap 'Save Settings'."
            )
        }
    }
}

@Composable
private fun SetupStep(number: String, title: String, body: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("$number. $title", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
        Text(body, style = MaterialTheme.typography.bodyMedium)
    }
}
