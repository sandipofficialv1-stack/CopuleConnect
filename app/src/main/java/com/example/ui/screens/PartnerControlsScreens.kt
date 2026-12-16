package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.text.format.Formatter
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.material.icons.rounded.Refresh
import com.example.data.CallDetectionEntry
import com.example.data.LivePartnerStateHub
import com.example.data.PartnerConnection
import com.example.data.PartnerEvent
import com.example.data.PartnerMessage
import com.example.data.PermissionKey
import com.example.data.SharedFileEntry
import com.example.data.TelemetryBundle
import com.example.data.UiState
import com.example.data.UserProfile
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import com.example.ui.components.CopuleCard
import com.example.ui.components.CopuleFilterChip
import com.example.ui.components.CopuleTextField
import com.example.ui.components.DualPhonesArtBanner
import com.example.ui.components.GradientPinkButton
import com.example.ui.components.InsufficientLovePointsGate
import com.example.ui.components.NoPartnerConnectedCard
import com.example.ui.components.OutlinedRoseButton
import com.example.ui.components.PillTone
import com.example.ui.components.PremiumAvatarCircle
import com.example.ui.components.PremiumIconBadge
import com.example.ui.components.StatusPill
import com.example.ui.theme.BgDeep
import com.example.ui.theme.BgInput
import com.example.ui.theme.BgSurface
import com.example.ui.theme.BgSurfaceElevated
import com.example.ui.theme.BorderRose
import com.example.ui.theme.DividerWine
import com.example.ui.theme.PinkMutedFill
import com.example.ui.theme.PinkPrimary
import com.example.ui.theme.RedAlert
import com.example.ui.theme.RedPillBg
import com.example.ui.theme.RedPillBorder
import com.example.ui.theme.RoseLabel
import com.example.ui.theme.RoseMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.FileViewerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ContactsScreen(
    myProfile: UserProfile?,
    activeConnection: PartnerConnection?,
    partnerProfile: UserProfile?,
    partnerTelemetry: TelemetryBundle,
    currentUserId: String,
    onAddConnection: () -> Unit,
    onOpenRewards: () -> Unit,
    onRefresh: () -> Unit = {}
) {
    val myPointsOk = myProfile?.hasActiveLovePoints() == true
    val partnerPointsOk = partnerProfile?.hasActiveLovePoints() == true
    var search by rememberSaveable { mutableStateOf("") }
    var selectedStorage by rememberSaveable { mutableStateOf("All") }

    if (!myPointsOk) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        }
        return
    }
    if (activeConnection == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            NoPartnerConnectedCard(
                subtitle = "Connect using a partner's Connection Code to view all synced device, SIM, and Google contacts.",
                onAddConnection = onAddConnection
            )
        }
        return
    }
    if (!partnerPointsOk && partnerProfile != null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        }
        return
    }

    val partnerName = activeConnection.partnerDisplayNameFor(currentUserId)
    val q = search.trim().lowercase()
    val storageChips = remember(partnerTelemetry.contacts) {
        val base = mutableListOf("All", "Device", "SIM", "Google")
        if (partnerTelemetry.contacts.any { it.accountCategory == "WhatsApp" || it.savedIn.contains("WhatsApp", ignoreCase = true) }) {
            base.add("WhatsApp")
        }
        if (partnerTelemetry.contacts.any { it.accountCategory == "Other" }) {
            base.add("Other")
        }
        base
    }
    val filtered = remember(partnerTelemetry.contacts, selectedStorage, q) {
        partnerTelemetry.contacts.filter { c ->
            val savedLower = c.savedIn.lowercase()
            val matchesStorage = when (selectedStorage) {
                "All" -> true
                "Device" -> c.accountCategory == "Device" || savedLower.contains("device") || savedLower.contains("phone")
                "SIM" -> c.accountCategory == "SIM" || savedLower.contains("sim")
                "Google" -> c.accountCategory == "Google" || savedLower.contains("google")
                "WhatsApp" -> c.accountCategory == "WhatsApp" || savedLower.contains("whatsapp")
                else -> c.accountCategory == "Other"
            }
            matchesStorage && (
                q.isEmpty() ||
                    c.name.lowercase().contains(q) ||
                    c.phone.lowercase().contains(q) ||
                    savedLower.contains(q) ||
                    c.source.lowercase().contains(q)
                )
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "contacts_header") {
            CopuleCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        PremiumIconBadge(icon = Icons.Rounded.Contacts)
                        Text("$partnerName's Contacts", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier.size(36.dp).testTag("refresh_contacts_btn")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh contacts", tint = PinkPrimary, modifier = Modifier.size(20.dp))
                        }
                        StatusPill(text = "${partnerTelemetry.contacts.size} Contacts", tone = PillTone.GREEN)
                    }
                }

                Text(
                    text = "Showing all contacts from $partnerName's device along with where each contact is saved.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )

                CopuleTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = "Search name, number, Google, SIM, or Device",
                    testTag = "contacts_search_input"
                )

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    storageChips.forEach { chip ->
                        CopuleFilterChip(
                            selected = selectedStorage == chip,
                            onClick = { selectedStorage = chip },
                            label = chip
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "contacts_empty") {
                CopuleCard {
                    Text(
                        text = if (partnerTelemetry.contacts.isEmpty()) "No Contacts Yet" else "No Matching Contacts",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = if (partnerTelemetry.contacts.isEmpty()) {
                            "Have $partnerName grant Contacts permission in CopuleConnect Permissions to view all contacts."
                        } else {
                            "Try clearing the storage filter or search query."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = RoseMuted
                    )
                }
            }
        } else {
            itemsIndexed(
                items = filtered,
                key = { idx, contact -> "${idx}_${contact.name}_${contact.phone}_${contact.savedIn}" }
            ) { _, contact ->
                val storageLabel = contact.savedIn.ifBlank { "Device / Phone" }
                val storageIcon = when {
                    storageLabel.contains("SIM", ignoreCase = true) -> Icons.Rounded.SimCard
                    storageLabel.contains("Google", ignoreCase = true) -> Icons.Rounded.Cloud
                    storageLabel.contains("Device", ignoreCase = true) || storageLabel.contains("Phone", ignoreCase = true) -> Icons.Rounded.PhoneAndroid
                    else -> Icons.Rounded.Storage
                }
                CopuleCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(contact.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(contact.phone, style = MaterialTheme.typography.labelMedium, color = RoseLabel)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = storageIcon,
                                    contentDescription = "Saved location",
                                    tint = PinkPrimary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Saved in: $storageLabel",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PinkPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        StatusPill(text = contact.source, tone = PillTone.ROSE, showDot = false)
                    }
                }
            }
        }
    }
}

private enum class FileCategoryFilter(val label: String) {
    ALL("All"),
    IMAGES("Images"),
    DOCS("Docs & PDF"),
    MEDIA("Audio/Video"),
    OTHER("Other")
}

private fun SharedFileEntry.matchesCategory(filter: FileCategoryFilter): Boolean {
    val mime = mimeType.lowercase()
    val ext = name.substringAfterLast('.', "").lowercase()
    return when (filter) {
        FileCategoryFilter.ALL -> true
        FileCategoryFilter.IMAGES -> mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
        FileCategoryFilter.DOCS -> mime == "application/pdf" || mime.startsWith("text/") ||
            ext in setOf("pdf", "txt", "csv", "json", "xml", "md", "log", "doc", "docx", "xls", "xlsx", "ppt", "pptx")
        FileCategoryFilter.MEDIA -> mime.startsWith("video/") || mime.startsWith("audio/") ||
            ext in setOf("mp4", "mkv", "mov", "avi", "webm", "3gp", "mp3", "m4a", "wav", "ogg", "aac", "flac")
        FileCategoryFilter.OTHER -> !matchesCategory(FileCategoryFilter.IMAGES) &&
            !matchesCategory(FileCategoryFilter.DOCS) &&
            !matchesCategory(FileCategoryFilter.MEDIA)
    }
}

private fun iconForFile(file: SharedFileEntry) = when {
    file.matchesCategory(FileCategoryFilter.IMAGES) -> Icons.Rounded.Image
    file.mimeType.equals("application/pdf", ignoreCase = true) || file.name.endsWith(".pdf", ignoreCase = true) -> Icons.Rounded.PictureAsPdf
    file.mimeType.startsWith("video/", ignoreCase = true) -> Icons.Rounded.VideoFile
    file.mimeType.startsWith("audio/", ignoreCase = true) -> Icons.Rounded.AudioFile
    file.matchesCategory(FileCategoryFilter.DOCS) -> Icons.Rounded.Description
    else -> Icons.AutoMirrored.Rounded.InsertDriveFile
}

@Composable
fun FileManagerScreen(
    myProfile: UserProfile?,
    activeConnection: PartnerConnection?,
    partnerProfile: UserProfile?,
    partnerTelemetry: TelemetryBundle,
    fileViewerState: FileViewerState,
    currentUserId: String,
    onOpenPartnerFile: (SharedFileEntry) -> Unit,
    onDismissFileViewer: () -> Unit,
    onOpenFileExternally: (File, String) -> Unit,
    onAddConnection: () -> Unit,
    onOpenRewards: () -> Unit,
    onRefresh: () -> Unit = {}
) {
    val context = LocalContext.current
    val myPointsOk = myProfile?.hasActiveLovePoints() == true
    val partnerPointsOk = partnerProfile?.hasActiveLovePoints() == true
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf(FileCategoryFilter.ALL) }
    var viewMode by rememberSaveable { mutableStateOf("Folders") } // "Folders" or "All Files"
    var selectedFolder by rememberSaveable { mutableStateOf<String?>(null) }

    if (fileViewerState !is FileViewerState.Idle) {
        InBuiltFileViewerDialog(
            state = fileViewerState,
            onDismiss = onDismissFileViewer,
            onOpenExternally = onOpenFileExternally
        )
    }

    if (!myPointsOk) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        }
        return
    }
    if (activeConnection == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            NoPartnerConnectedCard(
                subtitle = "Connect using a partner's Connection Code to browse their synced internal storage folders and open photos, PDFs, docs, audio, or videos right here.",
                onAddConnection = onAddConnection
            )
        }
        return
    }
    if (!partnerPointsOk && partnerProfile != null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        }
        return
    }

    val partnerName = activeConnection.partnerDisplayNameFor(currentUserId)
    val q = searchQuery.trim().lowercase()

    val folderGroups = remember(partnerTelemetry.files) {
        partnerTelemetry.files
            .groupBy { it.relativeFolder.ifBlank { "Internal Storage" } }
            .entries
            .sortedBy { it.key.lowercase() }
            .map { (folderName, files) -> Triple(folderName, files.size, files.sumOf { it.sizeBytes }) }
    }

    val showFolderList = viewMode == "Folders" &&
        selectedFolder == null &&
        q.isEmpty() &&
        selectedCategory == FileCategoryFilter.ALL

    val filteredPartnerFiles = remember(partnerTelemetry.files, selectedCategory, q, selectedFolder, viewMode) {
        partnerTelemetry.files.filter { file ->
            val folderTag = file.relativeFolder.ifBlank { "Internal Storage" }
            val matchesFolder = if (viewMode == "Folders" && selectedFolder != null) {
                folderTag == selectedFolder
            } else true

            matchesFolder && file.matchesCategory(selectedCategory) && (
                q.isEmpty() ||
                    file.name.lowercase().contains(q) ||
                    folderTag.lowercase().contains(q) ||
                    file.mimeType.lowercase().contains(q)
                )
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "file_manager_controls") {
            CopuleCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        PremiumIconBadge(icon = Icons.Rounded.FolderOpen)
                        Text("$partnerName's Files", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier.size(36.dp).testTag("refresh_files_btn")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh files", tint = PinkPrimary, modifier = Modifier.size(20.dp))
                        }
                        StatusPill(text = "${partnerTelemetry.files.size} Files", tone = PillTone.GREEN)
                    }
                }

                CopuleTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = "Search file name or folder (e.g. Download, DCIM)",
                    testTag = "file_manager_search_input"
                )

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("Folders", "All Files").forEach { mode ->
                        CopuleFilterChip(
                            selected = viewMode == mode,
                            onClick = {
                                viewMode = mode
                                if (mode == "All Files") selectedFolder = null
                            },
                            label = mode
                        )
                    }
                    FileCategoryFilter.entries.filter { it != FileCategoryFilter.ALL }.forEach { filter ->
                        CopuleFilterChip(
                            selected = selectedCategory == filter,
                            onClick = {
                                selectedCategory = if (selectedCategory == filter) FileCategoryFilter.ALL else filter
                            },
                            label = filter.label
                        )
                    }
                }

                if (selectedFolder != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = PinkMutedFill,
                        border = BorderStroke(1.dp, BorderRose),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { selectedFolder = null }
                            .testTag("file_manager_back_to_folders_btn")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to folders", tint = PinkPrimary)
                            Text(
                                text = "Folders / $selectedFolder (${filteredPartnerFiles.size})",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text("All Folders", style = MaterialTheme.typography.labelMedium, color = PinkPrimary)
                        }
                    }
                }
            }
        }

        if (partnerTelemetry.files.isEmpty()) {
            item(key = "file_manager_empty") {
                CopuleCard {
                    Text("Waiting for Partner Files", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        text = "No internal storage files available from $partnerName yet. Ask $partnerName to grant All Files Access permission in Permissions.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        } else if (showFolderList) {
            items(
                items = folderGroups,
                key = { (folderName, _, _) -> "folder_$folderName" }
            ) { (folderName, count, totalBytes) ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = BgSurface,
                    border = BorderStroke(1.dp, BorderRose),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { selectedFolder = folderName }
                        .testTag("partner_folder_$folderName")
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PremiumIconBadge(
                            icon = Icons.Rounded.Folder,
                            size = 42.dp,
                            iconSize = 21.dp
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = folderName,
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$count files • ${Formatter.formatShortFileSize(context, totalBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = RoseMuted
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = "Open folder", tint = RoseMuted)
                    }
                }
            }
        } else if (filteredPartnerFiles.isEmpty()) {
            item(key = "file_manager_no_match") {
                CopuleCard {
                    Text(
                        text = "No files match your search or category filter.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = RoseMuted
                    )
                }
            }
        } else {
            itemsIndexed(
                items = filteredPartnerFiles,
                key = { idx, file -> "${idx}_${file.id}" }
            ) { _, file ->
                val folderTag = file.relativeFolder.ifBlank { "Internal Storage" }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = BgSurfaceElevated,
                    border = BorderStroke(1.dp, BorderRose),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onOpenPartnerFile(file) }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(iconForFile(file), contentDescription = null, tint = PinkPrimary)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(file.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = "$folderTag • ${Formatter.formatShortFileSize(context, file.sizeBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = RoseLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = formatShortDateTime(file.modifiedMillis),
                                style = MaterialTheme.typography.labelSmall,
                                color = RoseMuted
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedRoseButton(
                            text = "Open",
                            borderColor = PinkPrimary,
                            contentColor = PinkPrimary,
                            onClick = { onOpenPartnerFile(file) },
                            testTag = "open_partner_file_btn_${file.id}"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InBuiltFileViewerDialog(
    state: FileViewerState,
    onDismiss: () -> Unit,
    onOpenExternally: (File, String) -> Unit
) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = BgDeep,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, BorderRose),
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 24.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                val title = when (state) {
                    is FileViewerState.Loading -> state.fileName
                    is FileViewerState.Ready -> state.fileName
                    is FileViewerState.Error -> state.fileName
                    FileViewerState.Idle -> ""
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(BgSurface)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (state is FileViewerState.Ready) {
                            Text(
                                text = "${Formatter.formatShortFileSize(context, state.localFile.length())} • ${state.mimeType}",
                                style = MaterialTheme.typography.labelSmall,
                                color = RoseMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (state is FileViewerState.Ready) {
                        IconButton(onClick = { onOpenExternally(state.localFile, state.mimeType) }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = "Open with external app",
                                tint = PinkPrimary
                            )
                        }
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close viewer",
                            tint = TextPrimary
                        )
                    }
                }

                HorizontalDivider(color = DividerWine)

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    when (state) {
                        FileViewerState.Idle -> Unit
                        is FileViewerState.Loading -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                CircularProgressIndicator(color = PinkPrimary)
                                Text(
                                    text = state.statusText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        is FileViewerState.Error -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                modifier = Modifier.padding(16.dp)
                            ) {
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = RedAlert,
                                    textAlign = TextAlign.Center
                                )
                                OutlinedRoseButton(
                                    text = "Close",
                                    onClick = onDismiss
                                )
                            }
                        }

                        is FileViewerState.Ready -> {
                            val mime = state.mimeType.lowercase()
                            val ext = state.localFile.extension.lowercase()
                            when {
                                mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic") -> {
                                    InBuiltImageViewer(file = state.localFile)
                                }
                                mime == "application/pdf" || ext == "pdf" -> {
                                    InBuiltPdfViewer(
                                        file = state.localFile,
                                        onOpenExternal = { onOpenExternally(state.localFile, state.mimeType) }
                                    )
                                }
                                mime.startsWith("video/") || mime.startsWith("audio/") ||
                                    ext in setOf("mp4", "mkv", "mov", "3gp", "webm", "mp3", "m4a", "wav", "ogg", "aac") -> {
                                    InBuiltMediaPlayer(
                                        file = state.localFile,
                                        isAudioOnly = mime.startsWith("audio/") || ext in setOf("mp3", "m4a", "wav", "ogg", "aac"),
                                        onOpenExternal = { onOpenExternally(state.localFile, state.mimeType) }
                                    )
                                }
                                mime.startsWith("text/") || ext in setOf("txt", "csv", "json", "xml", "md", "log", "kt", "java", "js", "html", "ini", "conf") -> {
                                    InBuiltTextViewer(file = state.localFile)
                                }
                                else -> {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(14.dp),
                                        modifier = Modifier.padding(16.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.InsertDriveFile,
                                            contentDescription = null,
                                            tint = PinkPrimary,
                                            modifier = Modifier.size(56.dp)
                                        )
                                        Text(
                                            text = state.fileName,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = TextPrimary,
                                            textAlign = TextAlign.Center
                                        )
                                        Text(
                                            text = "This file format can be opened directly using a compatible app on your device.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = RoseMuted,
                                            textAlign = TextAlign.Center
                                        )
                                        GradientPinkButton(
                                            text = "Open With Phone App",
                                            onClick = { onOpenExternally(state.localFile, state.mimeType) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InBuiltImageViewer(file: File) {
    var bitmap by remember(file.absolutePath) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(file.absolutePath) { mutableStateOf(false) }

    LaunchedEffect(file.absolutePath) {
        val decoded = withContext(Dispatchers.IO) {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.absolutePath, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
                var sampleSize = 1
                val maxDim = maxOf(bounds.outWidth, bounds.outHeight)
                while (maxDim / sampleSize > 1920) {
                    sampleSize *= 2
                }
                BitmapFactory.decodeFile(
                    file.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sampleSize }
                )
            } catch (_: Throwable) {
                null
            }
        }
        bitmap = decoded
        failed = decoded == null
    }

    when {
        failed -> Text("Could not decode image.", color = RedAlert)
        bitmap == null -> CircularProgressIndicator(color = PinkPrimary)
        else -> {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = file.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

private class PdfRenderHolder(
    val pfd: ParcelFileDescriptor,
    val renderer: PdfRenderer
) {
    val lock = Any()
    @Volatile
    var closed = false
}

@Composable
private fun InBuiltPdfViewer(
    file: File,
    onOpenExternal: () -> Unit
) {
    var pageIndex by remember(file.absolutePath) { mutableIntStateOf(0) }
    var pageCount by remember(file.absolutePath) { mutableIntStateOf(0) }
    var pageBitmap by remember(file.absolutePath) { mutableStateOf<Bitmap?>(null) }
    var pdfError by remember(file.absolutePath) { mutableStateOf<String?>(null) }

    val holder = remember(file.absolutePath) {
        try {
            val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = PdfRenderer(pfd)
            pageCount = renderer.pageCount
            if (renderer.pageCount <= 0) {
                pdfError = "PDF contains no readable pages."
            }
            PdfRenderHolder(pfd, renderer)
        } catch (t: Throwable) {
            pdfError = t.localizedMessage ?: "Unable to open PDF"
            null
        }
    }

    DisposableEffect(holder) {
        onDispose {
            if (holder != null) {
                synchronized(holder.lock) {
                    holder.closed = true
                    try {
                        holder.renderer.close()
                    } catch (_: Throwable) {
                    }
                    try {
                        holder.pfd.close()
                    } catch (_: Throwable) {
                    }
                }
            }
        }
    }

    LaunchedEffect(holder, pageIndex) {
        val activeHolder = holder ?: return@LaunchedEffect
        val count = activeHolder.renderer.pageCount
        if (count <= 0) return@LaunchedEffect
        val safeIdx = pageIndex.coerceIn(0, count - 1)
        val rendered = withContext(Dispatchers.IO) {
            synchronized(activeHolder.lock) {
                if (activeHolder.closed) return@withContext null
                var page: PdfRenderer.Page? = null
                try {
                    page = activeHolder.renderer.openPage(safeIdx)
                    val rawW = (page.width * 2).coerceAtLeast(1)
                    val rawH = (page.height * 2).coerceAtLeast(1)
                    val maxDim = 2048f
                    val downScale = if (rawW > maxDim || rawH > maxDim) {
                        maxDim / maxOf(rawW, rawH).toFloat()
                    } else {
                        1f
                    }
                    val targetW = (rawW * downScale).toInt().coerceIn(1, 2048)
                    val targetH = (rawH * downScale).toInt().coerceIn(1, 2048)
                    val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(android.graphics.Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                } catch (t: Throwable) {
                    pdfError = t.localizedMessage ?: "Unable to render PDF page"
                    null
                } finally {
                    try {
                        page?.close()
                    } catch (_: Throwable) {
                    }
                }
            }
        }
        if (rendered != null) {
            pageBitmap = rendered
        }
    }

    if (pdfError != null) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(pdfError ?: "PDF error", color = RedAlert)
            OutlinedRoseButton(text = "Open External PDF App", onClick = onOpenExternal)
        }
    } else {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.Center
            ) {
                val bmp = pageBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "PDF Page ${pageIndex + 1}",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    CircularProgressIndicator(color = PinkPrimary)
                }
            }
            if (pageCount > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedRoseButton(
                        text = "Prev",
                        enabled = pageIndex > 0,
                        onClick = { if (pageIndex > 0) pageIndex-- }
                    )
                    Text(
                        text = "Page ${pageIndex + 1} / $pageCount",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary
                    )
                    OutlinedRoseButton(
                        text = "Next",
                        enabled = pageIndex < pageCount - 1,
                        onClick = { if (pageIndex < pageCount - 1) pageIndex++ }
                    )
                }
            }
        }
    }
}

@Composable
private fun InBuiltTextViewer(file: File) {
    var content by remember(file.absolutePath) { mutableStateOf<String?>(null) }

    LaunchedEffect(file.absolutePath) {
        content = withContext(Dispatchers.IO) {
            try {
                val maxChars = 128_000
                file.bufferedReader().use { reader ->
                    val buf = CharArray(maxChars)
                    val read = reader.read(buf)
                    if (read <= 0) "(Empty file)"
                    else if (read == maxChars) String(buf, 0, read) + "\n\n... (truncated preview)"
                    else String(buf, 0, read)
                }
            } catch (e: Exception) {
                "Failed to read file: ${e.localizedMessage}"
            }
        }
    }

    val text = content
    if (text == null) {
        CircularProgressIndicator(color = PinkPrimary)
    } else {
        Surface(
            color = BgSurface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, BorderRose),
            modifier = Modifier.fillMaxSize()
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = TextPrimary,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp)
            )
        }
    }
}

@Composable
private fun InBuiltMediaPlayer(
    file: File,
    isAudioOnly: Boolean,
    onOpenExternal: () -> Unit
) {
    var mediaError by remember(file.absolutePath) { mutableStateOf<String?>(null) }
    var videoViewRef by remember(file.absolutePath) { mutableStateOf<VideoView?>(null) }

    DisposableEffect(file.absolutePath) {
        onDispose {
            try {
                videoViewRef?.stopPlayback()
            } catch (_: Throwable) {
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (isAudioOnly) {
            Spacer(Modifier.height(12.dp))
            Icon(
                imageVector = Icons.Rounded.AudioFile,
                contentDescription = null,
                tint = PinkPrimary,
                modifier = Modifier.size(64.dp)
            )
            Text(
                text = file.name,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                textAlign = TextAlign.Center
            )
        }

        if (mediaError != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = mediaError ?: "Playback error",
                    color = RedAlert,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        videoViewRef = this
                        val controller = MediaController(ctx)
                        controller.setAnchorView(this)
                        setMediaController(controller)
                        setOnErrorListener { _, _, _ ->
                            mediaError = "Unable to play this media file in-app."
                            true
                        }
                        setOnPreparedListener { mp ->
                            try {
                                mp.isLooping = false
                                start()
                            } catch (_: Throwable) {
                                mediaError = "Unable to start media playback."
                            }
                        }
                        try {
                            setVideoPath(file.absolutePath)
                        } catch (_: Throwable) {
                            mediaError = "Unable to load media file."
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }

        OutlinedRoseButton(
            text = "Open In External Player",
            onClick = onOpenExternal,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun CallListScreen(
    myProfile: UserProfile?,
    activeConnection: PartnerConnection?,
    partnerProfile: UserProfile?,
    partnerTelemetry: TelemetryBundle,
    currentUserId: String,
    onAddConnection: () -> Unit,
    onOpenRewards: () -> Unit,
    onRefresh: () -> Unit = {}
) {
    val myPointsOk = myProfile?.hasActiveLovePoints() == true
    val partnerPointsOk = partnerProfile?.hasActiveLovePoints() == true
    var search by rememberSaveable { mutableStateOf("") }
    var selectedType by rememberSaveable { mutableStateOf("All") }

    if (!myPointsOk) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        }
        return
    }
    if (activeConnection == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            NoPartnerConnectedCard(
                subtitle = "Connect using a partner's Connection Code to view their last 200 calls with saved contact names.",
                onAddConnection = onAddConnection
            )
        }
        return
    }
    if (!partnerPointsOk && partnerProfile != null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        }
        return
    }

    val partnerName = activeConnection.partnerDisplayNameFor(currentUserId)
    val q = search.trim().lowercase()
    val chronologicalCalls = remember(partnerTelemetry.callLog) {
        partnerTelemetry.callLog.sortedByDescending { it.timestampMillis }
    }
    val blockedCount = remember(chronologicalCalls) {
        chronologicalCalls.count { it.isBlocked || it.type.equals("Blocked", ignoreCase = true) }
    }
    val filtered = remember(chronologicalCalls, selectedType, q) {
        chronologicalCalls.filter { entry ->
            val isEntryBlocked = entry.isBlocked || entry.type.equals("Blocked", ignoreCase = true)
            val matchesType = when (selectedType) {
                "All" -> true
                "Blocked" -> isEntryBlocked
                else -> entry.type.equals(selectedType, ignoreCase = true)
            }
            matchesType && (
                q.isEmpty() ||
                    entry.name.lowercase().contains(q) ||
                    entry.number.lowercase().contains(q) ||
                    entry.type.lowercase().contains(q) ||
                    entry.blockReason.lowercase().contains(q) ||
                    (isEntryBlocked && "blocked".contains(q))
                )
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "call_list_header") {
            CopuleCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        PremiumIconBadge(icon = Icons.Rounded.Call)
                        Text("$partnerName's Calls", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier.size(36.dp).testTag("refresh_calls_btn")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh calls", tint = PinkPrimary, modifier = Modifier.size(20.dp))
                        }
                        if (blockedCount > 0) {
                            StatusPill(text = "$blockedCount Blocked", tone = PillTone.RED)
                        }
                        StatusPill(text = "${chronologicalCalls.size} Calls", tone = PillTone.GREEN)
                    }
                }
                Text(
                    text = "Last ${chronologicalCalls.size} recent calls • Real-time synced with contact names & blocked status from $partnerName's device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )

                CopuleTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = "Search name, number, Blocked, Incoming, Missed",
                    testTag = "call_list_search_input"
                )

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("All", "Incoming", "Outgoing", "Missed", "Rejected", "Blocked").forEach { chip ->
                        CopuleFilterChip(
                            selected = selectedType == chip,
                            onClick = { selectedType = chip },
                            label = chip
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "call_list_empty") {
                CopuleCard {
                    Text(
                        text = if (chronologicalCalls.isEmpty()) "No Call Entries Yet" else "No Matching Calls",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = if (chronologicalCalls.isEmpty()) {
                            "Have $partnerName grant Call List permission in Permissions to view the latest 200 calls in real time."
                        } else {
                            "No calls match the selected filter or search text."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = RoseMuted
                    )
                }
            }
        } else {
            itemsIndexed(
                items = filtered,
                key = { idx, call -> "${idx}_${call.timestampMillis}_${call.number}_${call.type}" }
            ) { _, call ->
                val durLabel = if (call.durationSeconds > 0) {
                    val m = call.durationSeconds / 60
                    val s = call.durationSeconds % 60
                    if (m > 0) " • ${m}m ${s}s" else " • ${s}s"
                } else ""
                val isBlockedEntry = call.isBlocked || call.type.equals("Blocked", ignoreCase = true)
                val tone = when {
                    isBlockedEntry -> PillTone.RED
                    call.type == "Incoming" -> PillTone.GREEN
                    call.type == "Rejected" || call.type == "Missed" -> PillTone.RED
                    else -> PillTone.ROSE
                }
                val pillLabel = when {
                    call.type.equals("Blocked", ignoreCase = true) -> "Blocked"
                    isBlockedEntry -> "${call.type} • Blocked"
                    else -> call.type
                }

                CopuleCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(call.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(call.number, style = MaterialTheme.typography.labelMedium, color = RoseLabel)
                            Text(
                                text = "${formatShortDateTime(call.timestampMillis)}$durLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = PinkPrimary
                            )
                            if (isBlockedEntry) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Block,
                                        contentDescription = "Blocked number",
                                        tint = RedAlert,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = call.blockReason.ifBlank { "Blocked on partner's device" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = RedAlert
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        StatusPill(text = pillLabel, tone = tone)
                    }
                }
            }
        }
    }
}

@Composable
fun RingPartnerScreen(
    myProfile: UserProfile?,
    activeConnection: PartnerConnection?,
    partnerProfile: UserProfile?,
    currentUserId: String,
    isRinging: Boolean,
    cooldownSeconds: Int,
    ringStatusMessage: String?,
    onTriggerRing: (Boolean) -> Unit,
    onStopRing: () -> Unit,
    onOpenRewards: () -> Unit,
    eventHistory: List<PartnerEvent> = emptyList(),
    serverClockOffsetMs: Long? = null
) {
    val context = LocalContext.current
    val ringPrefs = remember(context) {
        context.applicationContext.getSharedPreferences("copule_ring_prefs", Context.MODE_PRIVATE)
    }
    val myPointsOk = myProfile?.hasActiveLovePoints() == true
    val partnerPointsOk = partnerProfile?.hasActiveLovePoints() == true
    val partnerName = activeConnection?.partnerDisplayNameFor(currentUserId)
    var respectPartnerMode by rememberSaveable {
        mutableStateOf(ringPrefs.getBoolean("respect_partner_mode", true))
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(activeConnection?.id, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(2_000L)
                nowMs = System.currentTimeMillis()
            }
        }
    }
    val isPartnerDisconnected = activeConnection != null &&
        (partnerProfile == null || partnerProfile.isNetworkDisconnected(nowMs, myProfile, serverClockOffsetMs))
    val ringHistory = remember(eventHistory, activeConnection?.id) {
        eventHistory.filter { evt ->
            (activeConnection == null || evt.connectionId == activeConnection.id) &&
                (evt.eventType == "RING_START" || evt.eventType == "RING_STOP")
        }.take(25)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!myPointsOk || (activeConnection != null && partnerProfile != null && !partnerPointsOk)) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        } else {
            CopuleCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        PremiumIconBadge(icon = Icons.Rounded.NotificationsActive)
                        Text("Ring Partner", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    }
                    StatusPill(
                        text = when {
                            isRinging -> "Ringing..."
                            isPartnerDisconnected -> "Disconnected"
                            cooldownSeconds > 0 -> "Cooldown ${cooldownSeconds}s"
                            else -> "Ready"
                        },
                        tone = when {
                            isRinging -> PillTone.AMBER
                            isPartnerDisconnected || cooldownSeconds > 0 -> PillTone.RED
                            else -> PillTone.GREEN
                        }
                    )
                }

                Text(
                    text = if (respectPartnerMode) {
                        "Follows your partner's sound settings: rings + vibrates in Normal mode, vibrates in Vibrate mode, and stays silent in Silent or DND mode. Automatically stops after 2 minutes."
                    } else {
                        "Force Full Volume: plays your partner's ringtone at 100% full volume + vibrates even if their phone is in Silent, Vibrate, or Do Not Disturb mode. Automatically stops after 2 minutes."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = RoseMuted
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = BgSurfaceElevated,
                    border = BorderStroke(1.dp, BorderRose),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Follow Silent / Vibrate / DND",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                            Text(
                                text = if (respectPartnerMode) {
                                    "ON — Rings normally & follows Silent / Vibrate"
                                } else {
                                    "OFF — Full volume ring in Silent / Vibrate / any mode"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = RoseMuted
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(
                            checked = respectPartnerMode,
                            onCheckedChange = { enabled ->
                                respectPartnerMode = enabled
                                ringPrefs.edit().putBoolean("respect_partner_mode", enabled).apply()
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = BgDeep,
                                checkedTrackColor = PinkPrimary,
                                uncheckedThumbColor = RoseLabel,
                                uncheckedTrackColor = BgInput,
                                uncheckedBorderColor = BorderRose
                            ),
                            modifier = Modifier.testTag("ring_respect_mode_switch")
                        )
                    }
                }

                if (!ringStatusMessage.isNullOrBlank()) {
                    StatusPill(
                        text = ringStatusMessage,
                        tone = if (isRinging) PillTone.AMBER else PillTone.ROSE,
                        showDot = isRinging
                    )
                }

                if (isPartnerDisconnected && !isRinging) {
                    Text(
                        text = "${partnerName ?: "Partner"}'s network is currently disconnected. Ring Partner becomes available as soon as they reconnect.",
                        style = MaterialTheme.typography.bodySmall,
                        color = RedAlert
                    )
                }

                if (isRinging) {
                    OutlinedRoseButton(
                        text = "Stop Ring",
                        borderColor = PinkPrimary,
                        contentColor = PinkPrimary,
                        onClick = onStopRing,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "stop_ring_partner_btn"
                    )
                } else {
                    GradientPinkButton(
                        text = if (isPartnerDisconnected) {
                            "Partner Network Disconnected"
                        } else if (partnerName != null) {
                            "Ring $partnerName Now"
                        } else {
                            "Ring Partner Now"
                        },
                        enabled = activeConnection != null && cooldownSeconds == 0 && !isPartnerDisconnected,
                        onClick = { onTriggerRing(respectPartnerMode) },
                        testTag = "ring_partner_now_btn"
                    )
                }
            }

            PartnerActionHistoryCard(
                title = "Ring Activity History",
                emptyText = "Recent incoming and outgoing rings appear here.",
                events = ringHistory,
                currentUserId = currentUserId,
                testTag = "ring_history_card"
            )
        }
    }
}

@Composable
fun NudgeScreen(
    myProfile: UserProfile?,
    activeConnection: PartnerConnection?,
    partnerProfile: UserProfile?,
    currentUserId: String,
    isBusy: Boolean,
    onSendNudge: (String) -> Unit,
    onOpenRewards: () -> Unit,
    eventHistory: List<PartnerEvent> = emptyList()
) {
    val myPointsOk = myProfile?.hasActiveLovePoints() == true
    val partnerPointsOk = partnerProfile?.hasActiveLovePoints() == true
    val partnerName = activeConnection?.partnerDisplayNameFor(currentUserId)
    var nudgeText by rememberSaveable { mutableStateOf("Sending you a warm CopuleConnect nudge!") }
    val nudgeHistory = remember(eventHistory, activeConnection?.id) {
        eventHistory.filter { evt ->
            (activeConnection == null || evt.connectionId == activeConnection.id) &&
                evt.eventType == "NUDGE"
        }.take(25)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!myPointsOk || (activeConnection != null && partnerProfile != null && !partnerPointsOk)) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        } else {
            CopuleCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PremiumIconBadge(icon = Icons.Rounded.TouchApp)
                    Text("Floating Nudge Popup", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                }
                Text(
                    text = "Shows an instant toast popup near the bottom of ${partnerName ?: "your partner"}'s screen over any app—no system notification is sent.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )

                CopuleTextField(
                    value = nudgeText,
                    onValueChange = { nudgeText = it },
                    label = "Nudge Popup Text",
                    testTag = "nudge_text_input"
                )

                GradientPinkButton(
                    text = if (partnerName != null) "Send Nudge to $partnerName" else "Send Nudge to Partner",
                    enabled = !isBusy && activeConnection != null && nudgeText.isNotBlank(),
                    onClick = { onSendNudge(nudgeText) },
                    testTag = "send_nudge_btn"
                )
            }

            val context = LocalContext.current
            if (!Settings.canDrawOverlays(context)) {
                CopuleCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Display Over Other Apps",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary
                            )
                            Text(
                                text = "Enable Display over other apps on this device so incoming Nudges float over any app without needing notification banners.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                    OutlinedRoseButton(
                        text = "Allow Floating Nudge Overlay",
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        },
                        testTag = "nudge_enable_overlay_btn"
                    )
                }
            }

            PartnerActionHistoryCard(
                title = "Nudge History",
                emptyText = "Sent and received nudge messages appear here.",
                events = nudgeHistory,
                currentUserId = currentUserId,
                testTag = "nudge_history_card"
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MessagesScreen(
    myProfile: UserProfile?,
    activeConnection: PartnerConnection?,
    partnerProfile: UserProfile?,
    messagesState: UiState<List<PartnerMessage>>,
    currentUserId: String,
    onSendMessage: (String) -> Unit,
    onMarkMessagesRead: () -> Unit,
    onAddConnection: () -> Unit,
    onOpenRewards: () -> Unit
) {
    val myPointsOk = myProfile?.hasActiveLovePoints() == true
    val partnerPointsOk = partnerProfile?.hasActiveLovePoints() == true
    val myCoins = myProfile?.lovePoints ?: 0
    val hasEnoughCoinsForMsg = myCoins >= 7
    var draft by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val imeVisible = WindowInsets.isImeVisible

    if (!myPointsOk) {
        Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        }
        return
    }
    if (activeConnection == null) {
        Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            NoPartnerConnectedCard(
                subtitle = "Connect with your partner to exchange live private messages.",
                onAddConnection = onAddConnection
            )
        }
        return
    }
    if (!partnerPointsOk && partnerProfile != null) {
        Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        }
        return
    }

    val partnerName = activeConnection.partnerDisplayNameFor(currentUserId)
    val messages = (messagesState as? UiState.Success)?.data.orEmpty()

    LaunchedEffect(messages.size, messages.lastOrNull()?.id, imeVisible) {
        onMarkMessagesRead()
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        Surface(
            color = if (hasEnoughCoinsForMsg) BgSurface else RedPillBg,
            border = BorderStroke(1.dp, if (hasEnoughCoinsForMsg) BorderRose else RedPillBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            shape = RoundedCornerShape(14.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val serverClockOffsetMs by LivePartnerStateHub.serverClockOffsetMs.collectAsState()
                val isPartnerOnline = partnerProfile?.resolvePresenceState(
                    nowMillis = System.currentTimeMillis(),
                    observerProfile = myProfile,
                    serverClockOffsetMs = serverClockOffsetMs
                ) != com.example.device.PresenceState.OFFLINE
                PremiumAvatarCircle(
                    size = 38.dp,
                    avatarBase64 = partnerProfile?.avatarBase64.orEmpty(),
                    showOnlineDot = true,
                    isOnline = isPartnerOnline,
                    contentDescription = partnerName
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = if (hasEnoughCoinsForMsg) {
                            "7 Love Points / message • Balance: $myCoins LP"
                        } else {
                            "Need 7 LP to send messages (Balance: $myCoins LP)"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (hasEnoughCoinsForMsg) TextSecondary else RedAlert
                    )
                    Text(
                        text = "Private disappearing space: chats auto-delete after 24 hours",
                        style = MaterialTheme.typography.labelSmall,
                        color = PinkPrimary.copy(alpha = 0.88f)
                    )
                }
                if (!hasEnoughCoinsForMsg) {
                    TextButton(onClick = onOpenRewards, modifier = Modifier.testTag("messages_get_rewards_btn")) {
                        Text("Earn LP", color = PinkPrimary, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        if (messages.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                CopuleCard {
                    DualPhonesArtBanner()
                    Text(
                        text = "No Messages Yet",
                        style = MaterialTheme.typography.titleLarge,
                        color = TextPrimary,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                    Text(
                        text = "Start a private conversation with $partnerName. Messages automatically disappear from both devices and servers after 24 hours.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = RoseMuted,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item { Spacer(Modifier.height(8.dp)) }
                items(messages, key = { it.id }) { msg ->
                    val isMine = msg.senderId == currentUserId
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = if (isMine) PinkMutedFill else BgSurface,
                            border = BorderStroke(1.dp, if (isMine) PinkPrimary.copy(alpha = 0.7f) else BorderRose),
                            modifier = Modifier.widthIn(max = 300.dp)
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Text(msg.text, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                                val ts = msg.createdAt?.toDate()?.time
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (ts != null) {
                                        Text(
                                            text = formatShortDateTime(ts),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = RoseMuted
                                        )
                                    }
                                    if (isMine) {
                                        val (receiptLabel, receiptColor) = when {
                                            msg.readAtMillis > 0L -> "✓✓ Read" to PinkPrimary
                                            msg.deliveredAtMillis > 0L -> "✓✓ Delivered" to RoseMuted
                                            else -> "✓ Sent" to RoseMuted
                                        }
                                        Text(
                                            text = receiptLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = receiptColor
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }

        HorizontalDivider(color = DividerWine)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(BgDeep)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text("Message $partnerName...", color = RoseMuted) },
                singleLine = false,
                maxLines = 4,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = PinkPrimary,
                    unfocusedBorderColor = BorderRose,
                    focusedContainerColor = BgInput,
                    unfocusedContainerColor = BgInput,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("message_input")
            )
            IconButton(
                onClick = {
                    val trimmed = draft.trim()
                    if (trimmed.isNotEmpty() && hasEnoughCoinsForMsg) {
                        onSendMessage(trimmed)
                        draft = ""
                    }
                },
                enabled = draft.isNotBlank() && hasEnoughCoinsForMsg,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (draft.isNotBlank() && hasEnoughCoinsForMsg) PinkPrimary else BgSurfaceElevated)
                    .testTag("send_message_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Send,
                    contentDescription = "Send Message",
                    tint = if (draft.isNotBlank() && hasEnoughCoinsForMsg) Color.White else RoseMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun LinkOpenerScreen(
    myProfile: UserProfile?,
    activeConnection: PartnerConnection?,
    partnerProfile: UserProfile?,
    currentUserId: String,
    isBusy: Boolean,
    onSendLink: (String) -> Unit,
    onOpenRewards: () -> Unit,
    eventHistory: List<PartnerEvent> = emptyList()
) {
    val myPointsOk = myProfile?.hasActiveLovePoints() == true
    val partnerPointsOk = partnerProfile?.hasActiveLovePoints() == true
    val partnerName = activeConnection?.partnerDisplayNameFor(currentUserId)
    var urlInput by rememberSaveable { mutableStateOf("") }
    val linkHistory = remember(eventHistory, activeConnection?.id) {
        eventHistory.filter { evt ->
            (activeConnection == null || evt.connectionId == activeConnection.id) &&
                evt.eventType == "OPEN_LINK"
        }.take(25)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!myPointsOk || (activeConnection != null && partnerProfile != null && !partnerPointsOk)) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        } else {
            CopuleCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PremiumIconBadge(icon = Icons.Rounded.Link)
                    Text("Authorized Link Opener", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                }
                Text(
                    text = "Type any link or website domain (with or without https://) to open it directly in ${partnerName ?: "your partner"}'s browser without showing any notification.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )

                CopuleTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = "Website or URL",
                    placeholder = "youtube.com or https://example.com",
                    testTag = "link_opener_url_input"
                )

                GradientPinkButton(
                    text = "Send & Open Link Directly",
                    enabled = !isBusy && activeConnection != null && urlInput.isNotBlank(),
                    onClick = {
                        onSendLink(urlInput)
                        urlInput = ""
                    },
                    testTag = "send_link_opener_btn"
                )
            }

            PartnerActionHistoryCard(
                title = "Sent & Opened Links History",
                emptyText = "Links dispatched to or from your partner appear here.",
                events = linkHistory,
                currentUserId = currentUserId,
                testTag = "link_opener_history_card"
            )
        }
    }
}

@Composable
private fun PartnerActionHistoryCard(
    title: String,
    emptyText: String,
    events: List<PartnerEvent>,
    currentUserId: String,
    testTag: String
) {
    CopuleCard(modifier = Modifier.testTag(testTag)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            StatusPill(
                text = "${events.size}",
                tone = if (events.isNotEmpty()) PillTone.ROSE else PillTone.AMBER,
                showDot = false
            )
        }
        if (events.isEmpty()) {
            Text(emptyText, style = MaterialTheme.typography.bodySmall, color = RoseMuted)
        } else {
            events.forEach { evt ->
                val isSent = evt.senderId == currentUserId
                val ts = evt.createdAt?.toDate()?.time
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = BgSurfaceElevated,
                    border = BorderStroke(1.dp, BorderRose),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isSent) "Sent • ${evt.eventType}" else "Received • ${evt.senderName}",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (isSent) PinkPrimary else TextPrimary
                            )
                            Text(
                                text = ts?.let(::formatShortDateTime) ?: "Just now",
                                style = MaterialTheme.typography.labelSmall,
                                color = RoseMuted
                            )
                        }
                        val detail = evt.url?.takeIf { it.isNotBlank() } ?: evt.payloadText
                        if (detail.isNotBlank()) {
                            Text(
                                text = detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CallDetectionScreen(
    myProfile: UserProfile?,
    activeConnection: PartnerConnection?,
    partnerProfile: UserProfile?,
    currentUserId: String,
    callDetectionEnabled: Boolean,
    isVibrationActive: Boolean,
    activeCall: CallDetectionEntry?,
    detectedCallsHistory: List<CallDetectionEntry>,
    onToggleCallDetection: (Boolean) -> Unit,
    onStopVibration: () -> Unit,
    onClearHistory: () -> Unit,
    onAddConnection: () -> Unit,
    onOpenRewards: () -> Unit
) {
    val myPointsOk = myProfile?.hasActiveLovePoints() == true
    val partnerPointsOk = partnerProfile?.hasActiveLovePoints() == true
    val partnerName = activeConnection?.partnerDisplayNameFor(currentUserId)
    val partnerPermMap = partnerProfile?.permissionsGrantedMap.orEmpty()
    val partnerPhoneStateReady = partnerPermMap[PermissionKey.PHONE_STATE.key] == true
    val partnerCallListenerReady = partnerPermMap[PermissionKey.CALL_DETECTION.key] == true

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!myPointsOk || (activeConnection != null && partnerProfile != null && !partnerPointsOk)) {
            InsufficientLovePointsGate(onOpenRewards = onOpenRewards)
        } else if (activeConnection == null) {
            NoPartnerConnectedCard(
                subtitle = "Connect with a partner using their code to receive live vibration-only call detection from all apps.",
                onAddConnection = onAddConnection
            )
        } else {
            CopuleCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        PremiumIconBadge(icon = Icons.Rounded.PhoneInTalk)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Call Detection", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                            Text(
                                text = "Monitoring ${partnerName ?: "Partner"} • Vibration Only",
                                style = MaterialTheme.typography.bodySmall,
                                color = RoseMuted
                            )
                        }
                    }
                    StatusPill(
                        text = when {
                            isVibrationActive -> if (activeCall?.direction.equals("OUTGOING", ignoreCase = true)) {
                                "Outgoing Call"
                            } else {
                                "Incoming Call"
                            }
                            callDetectionEnabled -> "Active"
                            else -> "Paused"
                        },
                        tone = when {
                            isVibrationActive -> PillTone.AMBER
                            callDetectionEnabled -> PillTone.GREEN
                            else -> PillTone.RED
                        }
                    )
                }

                Text(
                    text = "When enabled, any incoming or outgoing call on ${partnerName ?: "your partner"}'s phone (Phone Call, WhatsApp, Messenger, Telegram, IMO, Instagram, Meet, Discord, etc.) triggers vibration-only alerts on your device and logs call details below.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = BgSurfaceElevated,
                    border = BorderStroke(1.dp, BorderRose),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Vibration-Only Call Detection",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary
                            )
                            Text(
                                text = if (callDetectionEnabled) {
                                    "ON — Vibrates & records live incoming & outgoing calls"
                                } else {
                                    "OFF — Call alerts and vibration are paused"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = RoseMuted
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(
                            checked = callDetectionEnabled,
                            onCheckedChange = onToggleCallDetection,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = BgDeep,
                                checkedTrackColor = PinkPrimary,
                                uncheckedThumbColor = RoseLabel,
                                uncheckedTrackColor = BgInput,
                                uncheckedBorderColor = BorderRose
                            ),
                            modifier = Modifier.testTag("call_detection_toggle")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatusPill(
                        text = if (partnerPhoneStateReady) "Phone Call: Ready" else "Phone Call: Missing",
                        tone = if (partnerPhoneStateReady) PillTone.GREEN else PillTone.AMBER,
                        modifier = Modifier.weight(1f)
                    )
                    StatusPill(
                        text = if (partnerCallListenerReady) "All Apps: Ready" else "All Apps: Missing",
                        tone = if (partnerCallListenerReady) PillTone.GREEN else PillTone.AMBER,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (!partnerPhoneStateReady || !partnerCallListenerReady) {
                    Text(
                        text = "Ask ${partnerName ?: "your partner"} to grant Phone Call Status and Call Detection (All Apps) in their Permissions panel so calls across SIM and social apps sync reliably.",
                        style = MaterialTheme.typography.bodySmall,
                        color = RoseMuted
                    )
                }
            }

            if (isVibrationActive && activeCall != null) {
                CopuleCard(borderColor = PinkPrimary) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            PremiumIconBadge(
                                icon = Icons.Rounded.Vibration,
                                tint = PinkPrimary,
                                containerColor = PinkMutedFill,
                                borderColor = PinkPrimary.copy(alpha = 0.6f)
                            )
                            val isOutgoingActive = activeCall.direction.equals("OUTGOING", ignoreCase = true)
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = if (isOutgoingActive) "Live Outgoing Call" else "Live Incoming Call",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = PinkPrimary
                                )
                                Text(
                                    text = if (isOutgoingActive) {
                                        "${partnerName ?: "Partner"} is calling"
                                    } else {
                                        "${partnerName ?: "Partner"}'s device is ringing"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = RoseMuted
                                )
                            }
                        }
                        StatusPill(text = activeCall.platform, tone = PillTone.AMBER)
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = BgSurfaceElevated,
                        border = BorderStroke(1.dp, BorderRose),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = activeCall.callerName,
                                style = MaterialTheme.typography.titleLarge,
                                color = TextPrimary
                            )
                            Text(
                                text = "Number: ${activeCall.phoneNumber}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = RoseLabel
                            )
                            Text(
                                text = "Platform: ${activeCall.platform} • ${formatShortDateTime(activeCall.timestampMillis)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = PinkPrimary
                            )
                        }
                    }

                    OutlinedRoseButton(
                        text = "Stop Vibration",
                        borderColor = PinkPrimary,
                        contentColor = PinkPrimary,
                        onClick = onStopVibration,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "stop_call_vibration_btn"
                    )
                }
            }

            CopuleCard(modifier = Modifier.testTag("call_detection_history_card")) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Detected Calls", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        StatusPill(
                            text = "${detectedCallsHistory.size}",
                            tone = if (detectedCallsHistory.isNotEmpty()) PillTone.ROSE else PillTone.AMBER,
                            showDot = false
                        )
                    }
                    if (detectedCallsHistory.isNotEmpty()) {
                        TextButton(
                            onClick = onClearHistory,
                            modifier = Modifier.testTag("clear_call_detection_history_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Clear History",
                                tint = RoseLabel,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Clear", color = RoseLabel)
                        }
                    }
                }

                if (detectedCallsHistory.isEmpty()) {
                    Text(
                        text = "Incoming and outgoing SIM and messaging app calls detected on ${partnerName ?: "your partner"}'s phone will show caller name, number, and platform here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = RoseMuted
                    )
                } else {
                    detectedCallsHistory.forEach { call ->
                        val isRinging = call.status.equals("RINGING", ignoreCase = true)
                        val isOutgoing = call.direction.equals("OUTGOING", ignoreCase = true)
                        val dirLabel = if (isOutgoing) "Outgoing" else "Incoming"
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = BgSurfaceElevated,
                            border = BorderStroke(1.dp, if (isRinging) PinkPrimary.copy(alpha = 0.7f) else BorderRose),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = call.callerName.ifBlank { "Unknown Caller" },
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    StatusPill(
                                        text = "$dirLabel • ${if (isRinging) "Ringing" else "Ended"}",
                                        tone = if (isRinging) PillTone.AMBER else PillTone.GREEN,
                                        showDot = isRinging
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Number: ${call.phoneNumber.ifBlank { "Unavailable" }}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = RoseLabel,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    StatusPill(
                                        text = call.platform.ifBlank { "Phone Call" },
                                        tone = PillTone.ROSE,
                                        showDot = false
                                    )
                                }
                                Text(
                                    text = formatShortDateTime(call.timestampMillis),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = PinkPrimary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

