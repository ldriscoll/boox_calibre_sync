package com.booxsync.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.booxsync.data.SettingsRepository
import com.booxsync.data.SyncSettings
import com.booxsync.data.calibre.BookDownloader
import com.booxsync.model.BookSortOption
import com.booxsync.model.CalibreLibraryBook
import com.booxsync.model.DownloadedBookRecord
import com.booxsync.ui.LibraryUiState
import com.booxsync.ui.theme.EInkColors
import com.booxsync.ui.theme.eInkOutlinedButtonColors
import com.booxsync.ui.theme.eInkPrimaryButtonColors
import com.booxsync.ui.theme.eInkSuccessButtonColors
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.math.roundToInt

@Composable
fun LibraryScreen(
    settings: SyncSettings,
    libraryState: LibraryUiState,
    onSearch: (query: String, sort: BookSortOption, unreadOnly: Boolean) -> Unit,
    onLoadMore: () -> Unit,
    onRequestCover: (Int) -> Unit,
    onDownloadBook: (CalibreLibraryBook, String?) -> Unit,
    onOpenBook: (DownloadedBookRecord) -> Unit,
    onDismissMessage: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    var searchInput by remember(libraryState.query) { mutableStateOf(libraryState.query) }
    var formatPickerBook by remember { mutableStateOf<CalibreLibraryBook?>(null) }
    val hasWritePermission = BookDownloader.hasStorageWriteAccess()

    LaunchedEffect(settings.isServerConfigured, libraryState.hasLoadedOnce) {
        if (settings.isServerConfigured && !libraryState.hasLoadedOnce && !libraryState.isLoading) {
            onSearch(libraryState.query, libraryState.sort, libraryState.unreadOnly)
        }
    }

    formatPickerBook?.let { book ->
        FormatPickerDialog(
            book = book,
            preferredFormat = settings.preferredFormat,
            onDismiss = { formatPickerBook = null },
            onSelectFormat = { chosen ->
                formatPickerBook = null
                onDownloadBook(book, chosen)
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
        if (!settings.isServerConfigured) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.5.dp, EInkColors.Border, RoundedCornerShape(8.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Calibre Server Not Configured", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Enter your Calibre Content Server URL and credentials in Settings to browse and download books directly over Wi-Fi.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(
                        onClick = onOpenSettings,
                        colors = eInkPrimaryButtonColors(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Open Settings", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
            return@LazyColumn
        }

        if (!hasWritePermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.5.dp, EInkColors.WarningAmber, RoundedCornerShape(8.dp))
                        .background(EInkColors.WarningBg, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Storage permission required to download into /${settings.downloadFolder}",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = EInkColors.WarningAmber
                    )
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(
                                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                            runCatching { context.startActivity(intent) }
                        },
                        border = BorderStroke(1.5.dp, EInkColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Grant All Files Access", color = EInkColors.InkBlack, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Search & Sort Controls
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.5.dp, EInkColors.Border, RoundedCornerShape(8.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = searchInput,
                        onValueChange = { searchInput = it },
                        placeholder = { Text("Search title, author, series, tag…") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                onSearch(searchInput, libraryState.sort, libraryState.unreadOnly)
                            }
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    val searchEnabled = !libraryState.isLoading
                    Button(
                        onClick = { onSearch(searchInput, libraryState.sort, libraryState.unreadOnly) },
                        enabled = searchEnabled,
                        colors = eInkPrimaryButtonColors(),
                        modifier = Modifier.height(52.dp)
                    ) {
                        Text(
                            text = "Go",
                            color = if (searchEnabled) Color.White else EInkColors.DisabledText,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BookSortOption.entries.forEach { option ->
                        LibraryChip(
                            label = option.label,
                            selected = libraryState.sort == option,
                            onClick = { onSearch(searchInput, option, libraryState.unreadOnly) }
                        )
                    }
                    if (SettingsRepository.normalizeColumnName(settings.readColumn).isNotEmpty()) {
                        LibraryChip(
                            label = "Unread Only",
                            selected = libraryState.unreadOnly,
                            onClick = { onSearch(searchInput, libraryState.sort, !libraryState.unreadOnly) }
                        )
                    }
                    if (searchInput.isNotBlank() || libraryState.query.isNotBlank()) {
                        LibraryChip(
                            label = "Clear",
                            selected = false,
                            onClick = {
                                searchInput = ""
                                onSearch("", libraryState.sort, libraryState.unreadOnly)
                            }
                        )
                    }
                }

                if (libraryState.isLoading) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = EInkColors.AccentNavy,
                        trackColor = EInkColors.SurfaceMuted
                    )
                } else if (libraryState.hasLoadedOnce) {
                    Text(
                        text = "Showing ${libraryState.books.size} of ${libraryState.totalCount} books" +
                            "  •  Preferred: ${settings.preferredFormat}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        if (libraryState.error != null) {
            item {
                LibraryBanner(
                    message = libraryState.error,
                    borderColor = EInkColors.ErrorRed,
                    backgroundColor = EInkColors.ErrorBg,
                    onDismiss = onDismissMessage
                )
            }
        }

        if (libraryState.notice != null) {
            item {
                LibraryBanner(
                    message = libraryState.notice,
                    borderColor = EInkColors.SuccessGreen,
                    backgroundColor = EInkColors.SuccessBg,
                    onDismiss = onDismissMessage
                )
            }
        }

        if (libraryState.books.isEmpty() && !libraryState.isLoading && libraryState.hasLoadedOnce) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, EInkColors.BorderLight, RoundedCornerShape(8.dp))
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No matching books found in Calibre.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            items(libraryState.books, key = { it.bookId }) { book ->
                if (settings.showCoversInLibrary) {
                    LaunchedEffect(book.bookId, libraryState.activeLibraryId) {
                        onRequestCover(book.bookId)
                    }
                }

                LibraryBookCard(
                    book = book,
                    settings = settings,
                    showCover = settings.showCoversInLibrary,
                    coverBitmap = libraryState.coverBitmaps[book.bookId],
                    downloadProgress = libraryState.downloadingProgress[book.bookId],
                    downloadedRecord = libraryState.downloadedByBookId[book.bookId],
                    onDownloadDefault = { onDownloadBook(book, null) },
                    onPickFormat = { formatPickerBook = book },
                    onOpen = { rec -> onOpenBook(rec) }
                )
            }

            if (libraryState.canLoadMore || libraryState.isLoadingMore) {
                item {
                    OutlinedButton(
                        onClick = onLoadMore,
                        enabled = !libraryState.isLoadingMore,
                        border = BorderStroke(1.5.dp, EInkColors.Border),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text(
                            text = if (libraryState.isLoadingMore) {
                                "Loading more books…"
                            } else {
                                "Load More (${libraryState.books.size} / ${libraryState.totalCount})"
                            },
                            color = EInkColors.InkBlack,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryBookCard(
    book: CalibreLibraryBook,
    settings: SyncSettings,
    showCover: Boolean,
    coverBitmap: Bitmap?,
    downloadProgress: Float?,
    downloadedRecord: DownloadedBookRecord?,
    onDownloadDefault: () -> Unit,
    onPickFormat: () -> Unit,
    onOpen: (DownloadedBookRecord) -> Unit
) {
    val bestFormat = BookDownloader.chooseBestFormat(book.formats, settings.preferredFormat)
    val readBadge = extractReadBadge(book, settings)
    val progressText = extractProgressText(book, settings)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, EInkColors.Border, RoundedCornerShape(8.dp))
            .background(EInkColors.Surface, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            if (showCover) {
                CoverThumbnail(bitmap = coverBitmap, title = book.title)
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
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

                if (!book.series.isNullOrBlank()) {
                    val indexStr = book.seriesIndex?.let { idx ->
                        if (idx % 1.0 == 0.0) "#${idx.toInt()}" else "#$idx"
                    }.orEmpty()
                    Text(
                        text = "${book.series} $indexStr".trim(),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Status & format metadata row
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (downloadedRecord != null) {
                        StatusPill("On Boox (${downloadedRecord.format})", EInkColors.SuccessGreen)
                    }
                    if (readBadge != null) {
                        val color = if (readBadge.equals("Read", ignoreCase = true)) {
                            EInkColors.SuccessGreen
                        } else {
                            EInkColors.AccentNavy
                        }
                        StatusPill(readBadge, color)
                    }
                    if (progressText != null) {
                        StatusPill(progressText, EInkColors.AccentNavy)
                    }
                    if (book.formats.isNotEmpty()) {
                        StatusPill(book.formats.joinToString(" / "), EInkColors.InkSecondary)
                    }
                }
            }
        }

        if (downloadProgress != null) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (downloadProgress >= 0f) {
                    LinearProgressIndicator(
                        progress = { downloadProgress.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = EInkColors.AccentNavy,
                        trackColor = EInkColors.SurfaceMuted
                    )
                    Text(
                        text = "Downloading… ${(downloadProgress * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = EInkColors.AccentNavy
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = EInkColors.AccentNavy,
                        trackColor = EInkColors.SurfaceMuted
                    )
                    Text(
                        text = "Downloading…",
                        style = MaterialTheme.typography.labelMedium,
                        color = EInkColors.AccentNavy
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (downloadedRecord != null) {
                    Button(
                        onClick = { onOpen(downloadedRecord) },
                        colors = eInkSuccessButtonColors(),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                    ) {
                        Text("Open in NeoReader", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    if (book.formats.isNotEmpty()) {
                        OutlinedButton(
                            onClick = if (book.formats.size > 1) onPickFormat else onDownloadDefault,
                            colors = eInkOutlinedButtonColors(),
                            border = BorderStroke(1.dp, EInkColors.BorderLight),
                            modifier = Modifier.height(42.dp)
                        ) {
                            Text("Re-download", color = EInkColors.InkBlack)
                        }
                    }
                } else if (bestFormat != null) {
                    Button(
                        onClick = onDownloadDefault,
                        colors = eInkPrimaryButtonColors(),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                    ) {
                        Text("Download $bestFormat", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    if (book.formats.size > 1) {
                        OutlinedButton(
                            onClick = onPickFormat,
                            colors = eInkOutlinedButtonColors(),
                            border = BorderStroke(1.5.dp, EInkColors.Border),
                            modifier = Modifier.height(42.dp)
                        ) {
                            Text("Formats", color = EInkColors.InkBlack)
                        }
                    }
                } else {
                    Text(
                        text = "No downloadable ebook file in Calibre",
                        style = MaterialTheme.typography.bodyMedium,
                        color = EInkColors.WarningAmber
                    )
                }
            }
        }
    }
}

@Composable
private fun CoverThumbnail(bitmap: Bitmap?, title: String) {
    val modifier = Modifier
        .width(68.dp)
        .height(100.dp)
        .border(1.dp, EInkColors.Border, RoundedCornerShape(4.dp))
        .background(EInkColors.SurfaceMuted, RoundedCornerShape(4.dp))

    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier.padding(4.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = title.take(24),
                fontSize = 10.sp,
                lineHeight = 12.sp,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                color = EInkColors.InkSecondary
            )
        }
    }
}

@Composable
private fun FormatPickerDialog(
    book: CalibreLibraryBook,
    preferredFormat: String,
    onDismiss: () -> Unit,
    onSelectFormat: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = EInkColors.Surface,
        title = { Text("Choose Format", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(book.title, style = MaterialTheme.typography.bodyMedium)
                book.formats.forEach { fmt ->
                    val isPreferred = fmt.equals(preferredFormat, ignoreCase = true)
                    OutlinedButton(
                        onClick = { onSelectFormat(fmt) },
                        border = BorderStroke(if (isPreferred) 2.dp else 1.dp, EInkColors.Border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (isPreferred) "$fmt (Preferred)" else fmt,
                            color = EInkColors.InkBlack,
                            fontWeight = if (isPreferred) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = EInkColors.InkBlack)
            }
        }
    )
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Box(
        modifier = Modifier
            .border(1.dp, color, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = color
        )
    }
}

@Composable
private fun LibraryChip(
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

@Composable
private fun LibraryBanner(
    message: String,
    borderColor: Color,
    backgroundColor: Color,
    onDismiss: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, borderColor, RoundedCornerShape(8.dp))
            .background(backgroundColor, RoundedCornerShape(8.dp))
            .clickable { onDismiss() }
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = EInkColors.InkBlack,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        Text("Dismiss", style = MaterialTheme.typography.labelMedium, color = borderColor)
    }
}

private fun extractReadBadge(book: CalibreLibraryBook, settings: SyncSettings): String? {
    val readCol = SettingsRepository.normalizeColumnName(settings.readColumn)
    if (readCol.isEmpty()) return null
    val prim = book.customValues[readCol] as? JsonPrimitive ?: return null
    prim.booleanOrNull?.let { return if (it) "Read" else null }
    val text = prim.content.trim()
    return text.takeIf { it.isNotEmpty() && !it.equals("false", ignoreCase = true) && !it.equals("unread", ignoreCase = true) }
}

private fun extractProgressText(book: CalibreLibraryBook, settings: SyncSettings): String? {
    val progressCol = SettingsRepository.normalizeColumnName(settings.progressColumn)
    if (progressCol.isEmpty()) return null
    val prim = book.customValues[progressCol] as? JsonPrimitive ?: return null
    prim.intOrNull?.let { if (it > 0) return "$it%" else return null }
    prim.doubleOrNull?.let { if (it > 0.0) return "${it.roundToInt()}%" else return null }
    val text = prim.content.trim()
    return text.takeIf { it.isNotEmpty() && it != "0" && it != "0%" }
}
