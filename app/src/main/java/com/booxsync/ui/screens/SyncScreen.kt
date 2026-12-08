package com.booxsync.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.booxsync.data.SyncSettings
import com.booxsync.model.BooxBook
import com.booxsync.model.ReadingStatus
import com.booxsync.model.SyncAction
import com.booxsync.model.SyncPlanItem
import com.booxsync.ui.MainUiState
import com.booxsync.ui.theme.EInkColors
import com.booxsync.ui.theme.eInkOutlinedButtonColors
import com.booxsync.ui.theme.eInkPrimaryButtonColors
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

private enum class BookFilter(val label: String) {
    ALL("All"),
    UPDATES("Updates"),
    READING("Reading"),
    FINISHED("Finished"),
    UNMATCHED("Unmatched")
}

@Composable
fun SyncScreen(
    settings: SyncSettings,
    uiState: MainUiState,
    onSyncNow: () -> Unit,
    onPreviewSync: () -> Unit,
    onRefreshLocal: () -> Unit,
    onDismissMissingColumnsAlert: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var selectedFilter by remember { mutableStateOf(BookFilter.ALL) }

    uiState.missingColumnsAlert?.let { missingErr ->
        AlertDialog(
            onDismissRequest = onDismissMissingColumnsAlert,
            containerColor = EInkColors.Surface,
            title = {
                Text(
                    text = "Calibre Columns Not Configured",
                    style = MaterialTheme.typography.titleMedium,
                    color = EInkColors.ErrorRed
                )
            },
            text = {
                Text(
                    text = missingErr.message ?: "One or more configured custom columns do not exist in Calibre.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = EInkColors.InkBlack
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDismissMissingColumnsAlert()
                        onOpenSettings()
                    },
                    colors = eInkPrimaryButtonColors()
                ) {
                    Text("Open Settings", color = Color.White, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissMissingColumnsAlert) {
                    Text("Dismiss", color = EInkColors.InkBlack)
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(EInkColors.Background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            StatusHeaderCard(
                settings = settings,
                uiState = uiState,
                onSyncNow = onSyncNow,
                onPreviewSync = onPreviewSync,
                onRefreshLocal = onRefreshLocal,
                onOpenSettings = onOpenSettings
            )
        }

        if (uiState.syncError != null) {
            item {
                MessageBox(
                    title = if (uiState.syncError.contains("custom column", ignoreCase = true)) {
                        "Calibre Columns Not Configured"
                    } else {
                        "Sync Error"
                    },
                    message = uiState.syncError,
                    borderColor = EInkColors.ErrorRed,
                    backgroundColor = EInkColors.ErrorBg,
                    actionLabel = if (uiState.syncError.contains("custom column", ignoreCase = true)) {
                        "Open Settings"
                    } else {
                        null
                    },
                    onAction = onOpenSettings
                )
            }
        }

        if (uiState.localError != null) {
            item {
                MessageBox(
                    title = "NeoReader Access Notice",
                    message = uiState.localError,
                    borderColor = EInkColors.WarningAmber,
                    backgroundColor = EInkColors.WarningBg
                )
            }
        }

        uiState.syncReport?.let { report ->
            item {
                SyncReportSummaryCard(
                    dryRun = report.dryRun,
                    updated = report.updatedCount,
                    unchanged = report.unchangedCount,
                    skipped = report.skippedCount,
                    unmatched = report.unmatchedCount,
                    errors = report.errorCount,
                    metadataSource = report.metadataCalibreSource,
                    metadataCount = report.metadataCalibreCount
                )
            }
        }

        item {
            FilterChipRow(
                selected = selectedFilter,
                onSelect = { selectedFilter = it }
            )
        }

        val report = uiState.syncReport
        if (report != null) {
            val filtered = report.items.filter { item ->
                when (selectedFilter) {
                    BookFilter.ALL -> true
                    BookFilter.UPDATES -> item.action == SyncAction.UPDATE || item.action == SyncAction.ERROR
                    BookFilter.READING -> item.booxBook.readingStatus == ReadingStatus.READING
                    BookFilter.FINISHED -> item.booxBook.readingStatus == ReadingStatus.FINISHED
                    BookFilter.UNMATCHED -> item.action == SyncAction.UNMATCHED
                }
            }
            if (filtered.isEmpty()) {
                item {
                    EmptyListNotice("No books match the '${selectedFilter.label}' filter.")
                }
            } else {
                items(filtered, key = { it.booxBook.id + it.booxBook.filePath }) { item ->
                    SyncPlanBookRow(item = item)
                }
            }
        } else {
            val filteredLocal = uiState.localBooks.filter { book ->
                when (selectedFilter) {
                    BookFilter.ALL, BookFilter.UPDATES, BookFilter.UNMATCHED -> true
                    BookFilter.READING -> book.readingStatus == ReadingStatus.READING
                    BookFilter.FINISHED -> book.readingStatus == ReadingStatus.FINISHED
                }
            }
            if (filteredLocal.isEmpty() && !uiState.isLoadingLocal) {
                item {
                    EmptyListNotice(
                        "No NeoReader books found yet. Open a book in NeoReader on your Boox, " +
                            "or check the Diagnostics tab."
                    )
                }
            } else {
                items(filteredLocal, key = { it.id + it.filePath }) { book ->
                    LocalBooxBookRow(book = book)
                }
            }
        }
    }
}

@Composable
private fun StatusHeaderCard(
    settings: SyncSettings,
    uiState: MainUiState,
    onSyncNow: () -> Unit,
    onPreviewSync: () -> Unit,
    onRefreshLocal: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, EInkColors.Border, RoundedCornerShape(8.dp))
            .background(EInkColors.Surface, RoundedCornerShape(8.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Calibre Sync", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "${uiState.localBooks.size} NeoReader books",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
        }

        if (!settings.isServerConfigured) {
            Text(
                text = "Calibre Content Server is not configured yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = EInkColors.WarningAmber
            )
            OutlinedButton(
                onClick = onOpenSettings,
                colors = eInkOutlinedButtonColors(),
                border = BorderStroke(1.5.dp, EInkColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Configure Calibre Server", color = EInkColors.InkBlack, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Text(
                text = "Server: ${settings.serverUrl}",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val dateFormat = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
            val lastSyncLine = if (settings.lastSyncTimestampMillis > 0L) {
                val formattedDate = dateFormat.format(Date(settings.lastSyncTimestampMillis))
                val sourceTag = when (settings.lastSyncSource) {
                    com.booxsync.data.SettingsRepository.SOURCE_BACKGROUND -> " • Background"
                    com.booxsync.data.SettingsRepository.SOURCE_MANUAL -> " • Manual"
                    else -> ""
                }
                "Last sync ($formattedDate$sourceTag): ${settings.lastSyncSummary}"
            } else {
                "Not synced yet"
            }
            Text(text = lastSyncLine, style = MaterialTheme.typography.bodyMedium)

            if (settings.backgroundSyncEnabled &&
                settings.lastBgRunTimestampMillis > 0L &&
                settings.lastBgRunTimestampMillis > settings.lastSyncTimestampMillis
            ) {
                val bgDate = dateFormat.format(Date(settings.lastBgRunTimestampMillis))
                Text(
                    text = "Last background check ($bgDate): ${settings.lastBgRunStatus}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = EInkColors.InkSecondary
                )
            }
        }

        if (uiState.isSyncing || uiState.isLoadingLocal) {
            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                color = EInkColors.AccentNavy,
                trackColor = EInkColors.SurfaceMuted
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val syncEnabled = !uiState.isSyncing && settings.isServerConfigured
            Button(
                onClick = onSyncNow,
                enabled = syncEnabled,
                colors = eInkPrimaryButtonColors(),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text(
                    text = "Sync Now",
                    color = if (syncEnabled) Color.White else EInkColors.DisabledText,
                    fontWeight = FontWeight.Bold
                )
            }
            OutlinedButton(
                onClick = onPreviewSync,
                enabled = syncEnabled,
                colors = eInkOutlinedButtonColors(),
                border = BorderStroke(1.5.dp, if (syncEnabled) EInkColors.Border else EInkColors.BorderLight),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
            ) {
                Text(
                    text = "Preview",
                    color = if (syncEnabled) EInkColors.InkBlack else EInkColors.DisabledText,
                    fontWeight = FontWeight.SemiBold
                )
            }
            val reloadEnabled = !uiState.isLoadingLocal && !uiState.isSyncing
            OutlinedButton(
                onClick = onRefreshLocal,
                enabled = reloadEnabled,
                colors = eInkOutlinedButtonColors(),
                border = BorderStroke(1.dp, EInkColors.BorderLight),
                modifier = Modifier.height(48.dp)
            ) {
                Text(
                    text = "Reload",
                    color = if (reloadEnabled) EInkColors.InkBlack else EInkColors.DisabledText
                )
            }
        }
    }
}

@Composable
private fun SyncReportSummaryCard(
    dryRun: Boolean,
    updated: Int,
    unchanged: Int,
    skipped: Int,
    unmatched: Int,
    errors: Int,
    metadataSource: String?,
    metadataCount: Int
) {
    val header = if (dryRun) "Preview Complete (No Changes Sent)" else "Sync Complete"
    val bg = if (errors > 0) EInkColors.ErrorBg else EInkColors.SuccessBg
    val borderColor = if (errors > 0) EInkColors.ErrorRed else EInkColors.SuccessGreen

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, borderColor, RoundedCornerShape(8.dp))
            .background(bg, RoundedCornerShape(8.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(header, style = MaterialTheme.typography.titleMedium, color = borderColor)
        Text(
            text = "${if (dryRun) "Pending updates" else "Updated"}: $updated  •  Up to date: $unchanged  •  " +
                "Skipped: $skipped  •  Unmatched: $unmatched" +
                if (errors > 0) "  •  Errors: $errors" else "",
            style = MaterialTheme.typography.bodyMedium,
            color = EInkColors.InkBlack
        )
        val metaInfo = if (metadataSource != null) {
            "metadata.calibre: loaded ($metadataCount books)"
        } else {
            "metadata.calibre: not detected (using Title/Author matching)"
        }
        Text(text = metaInfo, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun FilterChipRow(
    selected: BookFilter,
    onSelect: (BookFilter) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BookFilter.entries.forEach { filter ->
            val isSelected = filter == selected
            Box(
                modifier = Modifier
                    .border(
                        width = if (isSelected) 2.dp else 1.dp,
                        color = if (isSelected) EInkColors.InkBlack else EInkColors.BorderLight,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .background(
                        color = if (isSelected) EInkColors.InkBlack else EInkColors.Surface,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .clickable { onSelect(filter) }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = filter.label,
                    color = if (isSelected) Color.White else EInkColors.InkBlack,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

@Composable
private fun LocalBooxBookRow(book: BooxBook) {
    BookCardFrame(
        book = book,
        badgeText = book.readingStatus.displayLabel,
        badgeColor = statusColor(book.readingStatus),
        footerText = null
    )
}

@Composable
private fun SyncPlanBookRow(item: SyncPlanItem) {
    val actionColor = when (item.action) {
        SyncAction.UPDATE -> EInkColors.AccentNavy
        SyncAction.UNCHANGED -> EInkColors.SuccessGreen
        SyncAction.ERROR -> EInkColors.ErrorRed
        SyncAction.UNMATCHED -> EInkColors.WarningAmber
        SyncAction.SKIPPED_UNREAD, SyncAction.SKIPPED_NO_DOWNGRADE -> EInkColors.InkSecondary
    }
    val footer = buildString {
        append(item.action.label)
        append(" • ")
        append(item.matchConfidence.label)
        if (item.detail.isNotBlank()) {
            append("\n")
            append(item.detail)
        }
    }
    BookCardFrame(
        book = item.booxBook,
        badgeText = item.booxBook.readingStatus.displayLabel,
        badgeColor = statusColor(item.booxBook.readingStatus),
        footerText = footer,
        footerColor = actionColor
    )
}

@Composable
private fun BookCardFrame(
    book: BooxBook,
    badgeText: String,
    badgeColor: Color,
    footerText: String?,
    footerColor: Color = EInkColors.InkSecondary
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, EInkColors.Border, RoundedCornerShape(8.dp))
            .background(EInkColors.Surface, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.authors.isNotEmpty()) {
                    Text(
                        text = book.authors.joinToString(", "),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .border(1.dp, badgeColor, RoundedCornerShape(4.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = badgeText,
                    style = MaterialTheme.typography.labelMedium,
                    color = badgeColor
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LinearProgressIndicator(
                progress = { (book.progressPercent / 100.0).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier
                    .weight(1f)
                    .height(6.dp),
                color = badgeColor,
                trackColor = EInkColors.SurfaceMuted
            )
            val pctText = buildString {
                append("${book.progressPercent.roundToInt()}%")
                if (book.currentPage != null && book.totalPages != null) {
                    append(" (${book.currentPage}/${book.totalPages})")
                }
            }
            Text(
                text = pctText,
                style = MaterialTheme.typography.labelMedium,
                color = EInkColors.InkBlack
            )
        }

        if (!footerText.isNullOrBlank()) {
            HorizontalDivider(color = EInkColors.BorderLight, thickness = 0.5.dp)
            Text(
                text = footerText,
                style = MaterialTheme.typography.bodyMedium,
                color = footerColor
            )
        }
    }
}

@Composable
private fun MessageBox(
    title: String,
    message: String,
    borderColor: Color,
    backgroundColor: Color,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, borderColor, RoundedCornerShape(8.dp))
            .background(backgroundColor, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = borderColor)
        Text(message, style = MaterialTheme.typography.bodyMedium, color = EInkColors.InkBlack)
        if (actionLabel != null && onAction != null) {
            OutlinedButton(
                onClick = onAction,
                colors = eInkOutlinedButtonColors(),
                border = BorderStroke(1.5.dp, EInkColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(actionLabel, color = EInkColors.InkBlack, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun EmptyListNotice(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, EInkColors.BorderLight, RoundedCornerShape(8.dp))
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun statusColor(status: ReadingStatus): Color = when (status) {
    ReadingStatus.FINISHED -> EInkColors.SuccessGreen
    ReadingStatus.READING -> EInkColors.AccentNavy
    ReadingStatus.UNREAD -> EInkColors.InkSecondary
}
