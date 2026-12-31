package com.ftapps.remft.ui.notes.editor

import com.ftapps.remft.data.voice.VoiceText
import com.ftapps.remft.ui.voice.VoiceMicButton
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.automirrored.outlined.Toc
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.VerticalSplit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ftapps.remft.R
import com.ftapps.remft.domain.notes.NoteText
import com.ftapps.remft.domain.notes.TextCounts
import com.ftapps.remft.domain.notes.editing.MdActionId
import com.ftapps.remft.domain.notes.editing.MdActions
import com.ftapps.remft.domain.notes.markdown.Outline
import com.ftapps.remft.domain.notes.markdown.OutlineHeading
import com.ftapps.remft.domain.text.fill
import com.ftapps.remft.ui.components.EmptyState
import com.ftapps.remft.ui.components.RemftDialog
import com.ftapps.remft.ui.components.RemftIconButton
import com.ftapps.remft.ui.components.RemftTextButton
import com.ftapps.remft.ui.components.RemftTopBar
import com.ftapps.remft.ui.files.FilesEnvironment
import com.ftapps.remft.ui.files.LocalFilesEnvironment
import com.ftapps.remft.ui.files.NoteAttachments
import com.ftapps.remft.ui.files.NoteAttachmentsSheet
import com.ftapps.remft.ui.files.NoteMediaButtons
import com.ftapps.remft.ui.files.PendingNoteLinks
import com.ftapps.remft.ui.files.UploadTarget
import com.ftapps.remft.ui.files.rememberAttachLauncher
import com.ftapps.remft.ui.notes.ExportMenuItems
import com.ftapps.remft.ui.notes.NotesDropdownMenu
import com.ftapps.remft.ui.notes.export.NoteExportHost
import com.ftapps.remft.ui.notes.export.NoteExportViewModel
import com.ftapps.remft.ui.notes.markdown.MarkdownView
import com.ftapps.remft.ui.notes.markdown.rememberMarkdownDocument
import com.ftapps.remft.ui.theme.Breakpoints
import com.ftapps.remft.ui.theme.MarkedShapes
import com.ftapps.remft.ui.theme.RemftTheme
import com.ftapps.remft.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    viewModel: NoteEditorViewModel,
    exportViewModel: NoteExportViewModel,
    onBack: () -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    val unsavedExternal = viewModel.isExternal && viewModel.dirty
    val requestClose = { if (viewModel.isExternal && viewModel.dirty) confirmLeave = true else onBack() }
    LaunchedEffect(viewModel.closed) { if (viewModel.closed) onBack() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { viewModel.flush() }
    if (viewModel.isExternal) BackHandler(onBack = requestClose)
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { EditorTopBar(viewModel, exportViewModel, requestClose) },
        modifier = Modifier.testTag("screen-note-editor"),
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            when (viewModel.load) {
                LoadState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                LoadState.NotFound -> EmptyState(
                    Icons.Outlined.Search,
                    stringResource(R.string.state_noteNotFound),
                    stringResource(R.string.state_notFoundBody),
                    Modifier.align(Alignment.Center).testTag("note-not-found"),
                )
                LoadState.Ready -> EditorBody(viewModel)
            }
        }
    }
    NoteExportHost(exportViewModel, snackbar)
    ExternalMessages(viewModel, snackbar)
    if (confirmLeave && unsavedExternal) {
        LeaveExternalDialog(
            viewModel,
            onSave = { asNote ->
                confirmLeave = false
                viewModel.saveExternalAndClose(asNote)
            },
            onDiscard = {
                confirmLeave = false
                viewModel.discardExternal()
                onBack()
            },
            onCancel = { confirmLeave = false },
        )
    }
}

@Composable
private fun LeaveExternalDialog(viewModel: NoteEditorViewModel, onSave: (Boolean) -> Unit, onDiscard: () -> Unit, onCancel: () -> Unit) {
    val session by viewModel.externalSession.collectAsStateWithLifecycle()
    val writable = session?.writable == true
    val name = session?.handle?.displayName.orEmpty()
    RemftDialog(
        onDismissRequest = onCancel,
        modifier = Modifier.testTag("leave-dialog"),
        title = stringResource(R.string.note_extUnsaved),
        text = { Text(stringResource(R.string.noteLeave_body).fill("name" to name), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Row {
                RemftTextButton(
                    stringResource(R.string.noteLeave_discard),
                    onClick = onDiscard,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("leave-discard"),
                )
                RemftTextButton(
                    stringResource(if (writable) R.string.note_extSave else R.string.note_extSaveAsNote),
                    onClick = { onSave(!writable) },
                    modifier = Modifier.testTag("leave-save"),
                )
            }
        },
        dismissButton = { RemftTextButton(stringResource(R.string.common_cancel), onClick = onCancel, modifier = Modifier.testTag("leave-cancel")) },
    )
}

@Composable
private fun ExternalMessages(viewModel: NoteEditorViewModel, snackbar: SnackbarHostState) {
    val message = viewModel.externalMessage
    val text = when (message) {
        ExternalMessage.Saved -> stringResource(R.string.note_extSaved)
        ExternalMessage.SavedAsNote -> stringResource(R.string.note_extSavedAsNote)
        ExternalMessage.SaveFailed -> stringResource(R.string.note_extSaveFailed)
        ExternalMessage.LostAccess -> stringResource(R.string.note_extLostAccess)
        ExternalMessage.CopySaved -> stringResource(R.string.note_exportSaved)
        ExternalMessage.NoteFull -> stringResource(R.string.notes_full)
        ExternalMessage.NoteFailed -> stringResource(R.string.notes_saveAsNoteFailed)
        ExternalMessage.TooBigForNote -> stringResource(R.string.notes_tooBigForNote)
        null -> null
    }
    LaunchedEffect(message) {
        if (text != null) {
            snackbar.showSnackbar(text)
            viewModel.externalMessage = null
        }
    }
    if (viewModel.conflict) ConflictDialog(viewModel)
}

@Composable
private fun ConflictDialog(viewModel: NoteEditorViewModel) {
    val session by viewModel.externalSession.collectAsStateWithLifecycle()
    val name = session?.handle?.displayName.orEmpty()
    val copyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) viewModel.saveExternalCopy(uri) else viewModel.dismissConflict()
    }
    val rowColors = ListItemDefaults.colors(containerColor = Color.Transparent)
    RemftDialog(
        onDismissRequest = viewModel::dismissConflict,
        confirmButton = { RemftTextButton(stringResource(R.string.common_cancel), onClick = viewModel::dismissConflict) },
        title = stringResource(R.string.note_extConflictTitle),
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.note_extConflictBody).fill("name" to name), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(Space.x2))
                ListItem(
                    headlineContent = { Text(stringResource(R.string.note_extReload), style = MaterialTheme.typography.titleMedium) },
                    supportingContent = { Text(stringResource(R.string.note_extReloadHint)) },
                    colors = rowColors,
                    modifier = Modifier.clip(MarkedShapes.small).clickableRow { viewModel.reloadExternal() }.testTag("conflict-reload"),
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.note_extSaveCopy), style = MaterialTheme.typography.titleMedium) },
                    supportingContent = { Text(stringResource(R.string.note_extSaveCopyHint)) },
                    colors = rowColors,
                    modifier = Modifier.clip(MarkedShapes.small).clickableRow { copyLauncher.launch(name.ifBlank { "document.md" }) }.testTag("conflict-copy"),
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.note_extOverwrite), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error) },
                    supportingContent = { Text(stringResource(R.string.note_extOverwriteHint)) },
                    colors = rowColors,
                    modifier = Modifier.clip(MarkedShapes.small).clickableRow { viewModel.saveExternal(force = true) }.testTag("conflict-overwrite"),
                )
            }
        },
    )
}

private fun Modifier.foldedAway(folded: Boolean): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    if (folded) layout(0, 0) {} else layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

private fun Modifier.clickableRow(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)

@Composable
private fun EditorTopBar(viewModel: NoteEditorViewModel, exportViewModel: NoteExportViewModel, onBack: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var binOn by remember { mutableStateOf(true) }
    var attachmentsFor by rememberSaveable { mutableStateOf<String?>(null) }
    val filesEnv = LocalFilesEnvironment.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session by viewModel.externalSession.collectAsStateWithLifecycle()
    val pickFailed = stringResource(R.string.file_pickFailed)
    val deletedTemplate = stringResource(R.string.note_deleted)
    val attachLauncher = rememberAttachLauncher(
        onPicked = { picks ->
            scope.launch {
                val env = filesEnv ?: return@launch
                val id = viewModel.ensureNoteId() ?: return@launch
                env.uploads.uploadAll(UploadTarget(env.files.workspace(), "note", id), picks)
            }
        },
        onFailed = { toast(context, pickFailed) },
    )
    RemftTopBar(
        title = stringResource(if (viewModel.isExternal) R.string.note_extTitle else R.string.note_detailTitle),
        navigationIcon = {
            RemftIconButton(label = stringResource(R.string.common_close), onClick = onBack, modifier = Modifier.testTag("back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_close))
            }
        },
        actions = {
            if (viewModel.isExternal) {
                if (session?.writable == true) {
                    RemftIconButton(label = stringResource(R.string.note_extSave), onClick = { viewModel.saveExternal(force = false) }, modifier = Modifier.testTag("external-save")) {
                        Icon(Icons.Outlined.Save, contentDescription = stringResource(R.string.note_extSave))
                    }
                }
                RemftIconButton(label = stringResource(R.string.note_extSaveAsNote), onClick = viewModel::saveExternalAsNote, modifier = Modifier.testTag("external-save-as-note")) {
                    Icon(Icons.AutoMirrored.Outlined.NoteAdd, contentDescription = stringResource(R.string.note_extSaveAsNote))
                }
            } else {
                RemftIconButton(label = stringResource(if (viewModel.isPinned) R.string.note_unpin else R.string.note_pin), onClick = viewModel::togglePinned, modifier = Modifier.testTag("note-pin")) {
                    Icon(
                        if (viewModel.isPinned) Icons.Outlined.Star else Icons.Outlined.StarBorder,
                        contentDescription = stringResource(if (viewModel.isPinned) R.string.note_unpin else R.string.note_pin),
                        tint = if (viewModel.isPinned) RemftTheme.colors.note.color else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                RemftIconButton(label = stringResource(if (viewModel.isArchived) R.string.note_unarchive else R.string.note_archive), onClick = viewModel::toggleArchived, modifier = Modifier.testTag("note-archive")) {
                    Icon(
                        if (viewModel.isArchived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                        contentDescription = stringResource(if (viewModel.isArchived) R.string.note_unarchive else R.string.note_archive),
                    )
                }
                RemftIconButton(label = stringResource(R.string.note_deleteTooltip), onClick = {
                    scope.launch {
                        binOn = viewModel.binEnabled()
                        confirmDelete = true
                    }
                }, modifier = Modifier.testTag("note-delete")) {
                    Icon(Icons.Outlined.Delete, contentDescription = stringResource(R.string.note_deleteTooltip))
                }
                Box {
                    RemftIconButton(label = stringResource(R.string.note_actions), onClick = { menu = true }, modifier = Modifier.testTag("note-quick-menu")) {
                        Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.note_actions))
                    }
                    NotesDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        ExportMenuItems { format ->
                            menu = false
                            exportViewModel.exportContent(format, viewModel.titleForExport(), viewModel.source.text, viewModel.updatedAt)
                        }
                        if (filesEnv != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.task_attachments)) },
                                leadingIcon = { Icon(Icons.Outlined.AttachFile, contentDescription = null) },
                                onClick = {
                                    menu = false
                                    scope.launch { attachmentsFor = viewModel.ensureNoteId() }
                                },
                                modifier = Modifier.testTag("note-attachments"),
                            )
                        }
                    }
                }
            }
        },
    )
    attachmentsFor?.let { id ->
        NoteAttachmentsSheet(id, onDismiss = { attachmentsFor = null }, launcher = attachLauncher) { toast(context, it) }
    }
    if (confirmDelete) {
        RemftDialog(
            onDismissRequest = { confirmDelete = false },
            title = stringResource(R.string.note_deleteTitle),
            text = { Text(stringResource(if (binOn) R.string.bin_toBin else R.string.note_deleteBody), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                RemftTextButton(
                    stringResource(R.string.common_delete),
                    onClick = {
                        confirmDelete = false
                        viewModel.delete(deletedTemplate.fill("title" to viewModel.titleForExport()))
                    },
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("note-delete-confirm"),
                )
            },
            dismissButton = { RemftTextButton(stringResource(R.string.common_cancel), onClick = { confirmDelete = false }) },
        )
    }
}

@Composable
private fun SaveIndicator(state: SaveState, external: Boolean, dirty: Boolean, modifier: Modifier = Modifier) {
    val text = when {
        external && dirty -> stringResource(R.string.note_extUnsaved)
        external -> ""
        state == SaveState.Saving -> stringResource(R.string.note_saving)
        state == SaveState.Saved -> stringResource(R.string.note_saved)
        state == SaveState.Failed -> stringResource(R.string.note_saveFailed)
        else -> ""
    }
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = if (state == SaveState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.End,
        modifier = modifier.padding(horizontal = Space.x2).semantics { liveRegion = LiveRegionMode.Polite }.testTag("save-indicator"),
    )
}

@Composable
private fun NoteCounts(counts: TextCounts) {
    Text(
        countsText(counts),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(horizontal = Space.x2).testTag("note-counts"),
    )
}

@Composable
private fun countsText(counts: TextCounts): String = stringResource(R.string.note_counts).fill(
    "words" to pluralStringResource(R.plurals.note_wordCount, counts.words, counts.words),
    "characters" to pluralStringResource(R.plurals.note_characterCount, counts.characters, counts.characters),
)

@Composable
private fun placeFor(labels: List<String>, style: TextStyle): IntSize {
    val measurer = rememberTextMeasurer()
    val padding = with(LocalDensity.current) { (Space.x2 * 2).roundToPx() }
    return remember(labels, style, measurer, padding) {
        val sizes = labels.map { measurer.measure(it, style, maxLines = 1, softWrap = false).size }
        IntSize(sizes.maxOf { it.width } + padding, sizes.maxOf { it.height })
    }
}

@Composable
private fun placeForSaveLabel(external: Boolean): IntSize = placeFor(
    if (external) {
        listOf(stringResource(R.string.note_extUnsaved))
    } else {
        listOf(stringResource(R.string.note_saving), stringResource(R.string.note_saved), stringResource(R.string.note_saveFailed))
    },
    MaterialTheme.typography.labelMedium,
)

@Composable
private fun ModeBar(
    external: Boolean,
    segments: @Composable () -> Unit,
    counts: @Composable () -> Unit,
    status: @Composable () -> Unit,
    actions: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusPlace = placeForSaveLabel(external)
    val countsPlace = placeFor(listOf(countsText(LARGEST_COUNTS)), MaterialTheme.typography.labelSmall)
    Layout(contents = listOf(segments, counts, status, actions), modifier = modifier) { (segmentParts, countParts, statusParts, actionParts), constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val segment = segmentParts.first().measure(loose)
        val actionRow = actionParts.first().measure(loose)
        val free = width - segment.width - actionRow.width
        val oneLine = countsPlace.width + statusPlace.width <= free
        val actionsBesideSegments = free >= 0
        val statusBesideActions = !actionsBesideSegments && actionRow.width + statusPlace.width <= width
        val countsBesideStatus = oneLine || (!statusBesideActions && countsPlace.width + statusPlace.width <= width)
        val statusWidth = when {
            countsBesideStatus -> statusPlace.width
            statusBesideActions -> width - actionRow.width
            else -> width
        }
        val countsWidth = when {
            oneLine -> free - statusWidth
            countsBesideStatus -> width - statusWidth
            else -> width
        }
        val label = statusParts.first().measure(Constraints(minWidth = statusWidth, maxWidth = statusWidth))
        val count = countParts.first().measure(Constraints(maxWidth = countsWidth))
        val labelHeight = maxOf(label.height, statusPlace.height)
        val countHeight = maxOf(count.height, countsPlace.height)
        if (oneLine) {
            val height = maxOf(segment.height, actionRow.height, maxOf(labelHeight, countHeight))
            layout(width, height) {
                segment.placeRelative(0, (height - segment.height) / 2)
                count.placeRelative(segment.width, (height - count.height) / 2)
                label.placeRelative(width - actionRow.width - label.width, (height - label.height) / 2)
                actionRow.placeRelative(width - actionRow.width, (height - actionRow.height) / 2)
            }
        } else {
            val firstRow = if (actionsBesideSegments) maxOf(segment.height, actionRow.height) else segment.height
            val secondRow = when {
                actionsBesideSegments -> 0
                statusBesideActions -> maxOf(actionRow.height, labelHeight)
                else -> actionRow.height
            }
            val textTop = firstRow + secondRow
            val statusRow = if (statusBesideActions) 0 else labelHeight
            val textRows = if (countsBesideStatus) maxOf(statusRow, countHeight) else statusRow + countHeight
            layout(width, textTop + textRows) {
                segment.placeRelative(0, (firstRow - segment.height) / 2)
                val actionsTop = if (actionsBesideSegments) (firstRow - actionRow.height) / 2 else firstRow + (secondRow - actionRow.height) / 2
                actionRow.placeRelative(width - actionRow.width, actionsTop)
                when {
                    statusBesideActions -> label.placeRelative(0, firstRow + (secondRow - label.height) / 2)
                    countsBesideStatus -> label.placeRelative(width - label.width, textTop + (textRows - label.height) / 2)
                    else -> label.placeRelative(0, textTop)
                }
                count.placeRelative(0, if (countsBesideStatus) textTop + (textRows - count.height) / 2 else textTop + statusRow)
            }
        }
    }
}

@Composable
private fun ExternalBand(viewModel: NoteEditorViewModel, onSaveCopy: (String) -> Unit) {
    val session by viewModel.externalSession.collectAsStateWithLifecycle()
    val current = session ?: return
    val notText = current.encoding == com.ftapps.remft.domain.notes.ExternalEncoding.NotText
    val text = when {
        notText -> stringResource(R.string.note_extNotUtf8)
        !current.writable -> stringResource(R.string.note_extReadOnly)
        else -> stringResource(R.string.note_extExternal)
    }
    val tone = RemftTheme.colors.file
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Space.x4, vertical = Space.x1)
            .clip(MarkedShapes.medium)
            .background(tone.container)
            .padding(horizontal = Space.x4, vertical = Space.x3)
            .testTag("external-band"),
    ) {
        Text(current.handle.displayName, style = MaterialTheme.typography.titleSmall, color = tone.onContainer)
        Text(text, style = MaterialTheme.typography.bodySmall, color = tone.onContainer)
        if (!current.writable && !notText) {
            Text(
                stringResource(R.string.notes_readOnlyKeep),
                style = MaterialTheme.typography.bodySmall,
                color = tone.onContainer,
                modifier = Modifier.testTag("external-read-only-help"),
            )
            RemftTextButton(
                stringResource(R.string.note_extSaveCopy),
                onClick = { onSaveCopy(current.handle.displayName) },
                color = tone.onContainer,
                modifier = Modifier.testTag("external-save-copy"),
            )
        }
    }
}

@Composable
private fun EditorBody(viewModel: NoteEditorViewModel) {
    val styling by viewModel.styling.collectAsStateWithLifecycle()
    var finding by rememberSaveable { mutableStateOf(false) }
    var replacing by rememberSaveable { mutableStateOf(false) }
    var palette by remember { mutableStateOf(false) }
    var outline by remember { mutableStateOf(false) }
    var split by rememberSaveable { mutableStateOf(true) }
    var focusMode by rememberSaveable { mutableStateOf(false) }
    val tableHeader = stringResource(R.string.note_action_tableHeader)
    val context = LocalContext.current
    val filesEnv = LocalFilesEnvironment.current
    val copyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) viewModel.saveExternalCopy(uri)
    }
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var collapsed by rememberSaveable { mutableStateOf(setOf<Int>()) }
    val document = rememberMarkdownDocument(viewModel.source.text)
    val counts = rememberCounts(viewModel.source.text)
    val slashToken = remember(viewModel.source.text, viewModel.source.selection) {
        if (viewModel.source.selection.collapsed) MdActions.slashTokenAt(viewModel.source.text, viewModel.source.selection.start) else null
    }
    val slashMatches = remember(slashToken) { slashToken?.let(MdActions::matchSlash).orEmpty() }
    if (!viewModel.isExternal) {
        PendingNoteLinks(viewModel.noteId) { link -> viewModel.applyEdit(NoteAttachments.appendLink(viewModel.source.text, link)) }
    }

    val shortcuts = EditorShortcuts(
        onPalette = { palette = true },
        onFind = {
            finding = true
            replacing = false
        },
        onReplace = {
            finding = true
            replacing = true
        },
        onBold = { viewModel.applyAction(MdActionId.Bold, tableHeader) },
        onItalic = { viewModel.applyAction(MdActionId.Italic, tableHeader) },
        onLink = { viewModel.applyAction(MdActionId.Link, tableHeader) },
        onIndent = viewModel::indent,
        onPaste = { pasteImage(context, viewModel, filesEnv, scope) || smartPaste(context, viewModel) },
    )

    fun jumpTo(heading: OutlineHeading) {
        if (viewModel.mode == EditorMode.Reading || (split)) {
            collapsed = collapsed - heading.blockIndex
            scope.launch { listState.animateScrollToItem(heading.blockIndex + 1) }
        }
        if (viewModel.mode == EditorMode.Source) {
            val lines = viewModel.source.text.split('\n')
            val offset = lines.take(heading.startLine.coerceAtLeast(0)).sumOf { it.length + 1 }
            viewModel.select(offset, offset)
            runCatching { focusRequester.requestFocus() }
        }
    }

    val onAnchor: (String) -> Unit = { anchor ->
        document?.let { doc -> Outline.forAnchor(doc.headings, anchor)?.let(::jumpTo) }
    }

    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val keyboardOpen by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= Breakpoints.splitView
        val cramped = keyboardOpen && maxHeight < CRAMPED_HEIGHT
        Column(Modifier.fillMaxSize()) {
            if (viewModel.isExternal && !cramped) {
                ExternalBand(viewModel, onSaveCopy = { name -> copyLauncher.launch(name.ifBlank { "document.md" }) })
            }
            ModeBar(
                external = viewModel.isExternal,
                modifier = Modifier.foldedAway(cramped).fillMaxWidth().padding(horizontal = Space.x3, vertical = Space.x1).testTag("mode-bar"),
                segments = {
                    val segmentColors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        activeBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        inactiveContainerColor = RemftTheme.tonal.level1,
                        inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        inactiveBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    )
                    SingleChoiceSegmentedButtonRow {
                        EditorMode.entries.forEachIndexed { index, mode ->
                            SegmentedButton(
                                selected = viewModel.mode == mode,
                                onClick = { viewModel.mode = mode },
                                shape = SegmentedButtonDefaults.itemShape(index, EditorMode.entries.size, CircleShape),
                                colors = segmentColors,
                                modifier = Modifier.testTag("mode-${mode.name.lowercase()}"),
                            ) {
                                Text(
                                    stringResource(if (mode == EditorMode.Source) R.string.note_modeSource else R.string.note_modeReading),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                },
                counts = { NoteCounts(counts) },
                status = { SaveIndicator(viewModel.saveState, viewModel.isExternal, viewModel.dirty) },
                actions = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
                            if (viewModel.mode == EditorMode.Source) {
                                VoiceMicButton(
                                    tag = "voice-note",
                                    label = stringResource(R.string.voice_speakNote),
                                    onText = { spoken ->
                                        val current = viewModel.source
                                        val insert = VoiceText.insertion(current.text, current.selection.min, current.selection.max, spoken)
                                        if (insert.isNotEmpty()) viewModel.insertText(insert)
                                    },
                                )
                            }
                            RemftIconButton(label = stringResource(R.string.note_outline), onClick = { outline = true }, modifier = Modifier.testTag("open-outline")) {
                                Icon(Icons.AutoMirrored.Outlined.Toc, contentDescription = stringResource(R.string.note_outline))
                            }
                            if (viewModel.mode == EditorMode.Source) {
                                RemftIconButton(label = stringResource(R.string.note_find), onClick = {
                                    finding = !finding
                                    replacing = finding
                                }, modifier = Modifier.testTag("open-find")) {
                                    Icon(Icons.Outlined.FindReplace, contentDescription = stringResource(R.string.note_find))
                                }
                            }
                            if (wide) {
                                RemftIconButton(label = stringResource(if (split) R.string.note_splitOff else R.string.note_splitOn), onClick = { split = !split }, modifier = Modifier.testTag("toggle-split")) {
                                    Icon(Icons.Outlined.VerticalSplit, contentDescription = stringResource(if (split) R.string.note_splitOff else R.string.note_splitOn))
                                }
                                RemftIconButton(label = stringResource(if (focusMode) R.string.note_focusOff else R.string.note_focusOn), onClick = { focusMode = !focusMode }, modifier = Modifier.testTag("toggle-focus")) {
                                    Icon(Icons.Outlined.CenterFocusStrong, contentDescription = stringResource(if (focusMode) R.string.note_focusOff else R.string.note_focusOn))
                                }
                            }
                        }
                    }
                },
            )
            if (finding && viewModel.mode == EditorMode.Source) {
                FindReplaceBar(
                    text = viewModel.source.text,
                    showReplace = replacing,
                    onSelect = viewModel::select,
                    onReplaceText = viewModel::replaceSource,
                    onClose = { finding = false },
                )
            }
            if (viewModel.mode == EditorMode.Source) {
                SlashSuggestions(slashMatches) { viewModel.applySlash(it, tableHeader) }
                FormattingToolbar({ viewModel.applyAction(it, tableHeader) }, Modifier.foldedAway(cramped)) {
                    if (filesEnv != null && !viewModel.isExternal) {
                        NoteMediaButtons(viewModel::ensureNoteId, viewModel::insertText) { toast(context, it) }
                    }
                }
                HorizontalDivider(color = RemftTheme.extras.hairline)
            }
            val readingPane: @Composable (Modifier) -> Unit = { modifier ->
                MarkdownView(
                    document = document,
                    modifier = modifier,
                    listState = listState,
                    contentPadding = PaddingValues(start = Space.x5, end = Space.x5, top = Space.x2, bottom = 160.dp),
                    collapsed = collapsed,
                    onToggleFold = { index -> collapsed = if (index in collapsed) collapsed - index else collapsed + index },
                    onAnchor = onAnchor,
                    header = {
                        Text(
                            viewModel.title.text.ifBlank { stringResource(R.string.note_untitled) },
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.W700),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(bottom = Space.x4).testTag("reading-title"),
                        )
                    },
                )
            }
            val sourcePane: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier) {
                    TitleField(viewModel, cramped)
                    SourceEditor(
                        value = viewModel.source,
                        onValueChange = viewModel::onSourceChange,
                        styling = styling,
                        shortcuts = shortcuts,
                        focusRequester = focusRequester,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    viewModel.mode == EditorMode.Source && wide && split && !focusMode -> {
                        sourcePane(Modifier.weight(1f).fillMaxHeight())
                        VerticalDivider(color = RemftTheme.extras.hairline)
                        readingPane(Modifier.weight(1f).fillMaxHeight())
                    }
                    viewModel.mode == EditorMode.Source -> Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                        sourcePane(Modifier.widthIn(max = if (focusMode) Breakpoints.detailMaxWidth else 1400.dp).fillMaxHeight())
                    }
                    else -> {
                        if (wide && !focusMode && document != null) {
                            OutlineList(document.headings, ::jumpTo, Modifier.width(260.dp).fillMaxHeight().testTag("outline-panel"))
                            VerticalDivider(color = RemftTheme.extras.hairline)
                        }
                        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                            readingPane(Modifier.widthIn(max = Breakpoints.detailMaxWidth).fillMaxHeight())
                        }
                    }
                }
            }
        }
    }
    if (palette) {
        CommandPalette(onPick = {
            palette = false
            viewModel.applyAction(it, tableHeader)
        }, onDismiss = { palette = false })
    }
    if (outline) {
        OutlineSheet(document?.headings.orEmpty(), onPick = {
            outline = false
            jumpTo(it)
        }, onDismiss = { outline = false })
    }
}

@Composable
private fun TitleField(viewModel: NoteEditorViewModel, cramped: Boolean) {
    var focused by remember { mutableStateOf(false) }
    val style = MaterialTheme.typography.headlineSmall.copy(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.W700)
    BasicTextField(
        value = viewModel.title,
        onValueChange = viewModel::onTitleChange,
        textStyle = style,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = Modifier
            .foldedAway(cramped && !focused)
            .onFocusChanged { focused = it.isFocused }
            .fillMaxWidth()
            .padding(start = Space.x5, end = Space.x5, top = Space.x2)
            .testTag("note-title"),
        decorationBox = { inner ->
            Box {
                if (viewModel.title.text.isEmpty()) Text(stringResource(R.string.note_titleHint), style = style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
                inner()
            }
        },
    )
}

private fun toast(context: android.content.Context, text: String) {
    android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()
}

private fun pasteImage(
    context: android.content.Context,
    viewModel: NoteEditorViewModel,
    env: FilesEnvironment?,
    scope: kotlinx.coroutines.CoroutineScope,
): Boolean {
    if (env == null || viewModel.isExternal) return false
    val pick = NoteAttachments.clipboardImage(context) ?: return false
    scope.launch {
        val noteId = viewModel.ensureNoteId() ?: return@launch
        NoteAttachments.store(env, noteId, pick)?.let(viewModel::insertText)
    }
    return true
}

private fun smartPaste(context: android.content.Context, viewModel: NoteEditorViewModel): Boolean {
    val manager = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager ?: return false
    val item = manager.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return false
    val html = item.htmlText
    val pasted = if (!html.isNullOrEmpty()) com.ftapps.remft.domain.notes.editing.MdEditing.htmlToMarkdown(html) else item.coerceToText(context)?.toString().orEmpty()
    if (pasted.isEmpty()) return false
    val selection = viewModel.source.selection
    viewModel.applyEdit(com.ftapps.remft.domain.notes.editing.MdEditing.pasteOverSelection(viewModel.source.text, selection.min, selection.max, pasted))
    return true
}

@Composable
private fun rememberCounts(text: String): TextCounts {
    val small = text.length <= COUNT_NOW_LIMIT
    val now = remember(text) { if (small) NoteText.countText(text) else null }
    val later by produceState<TextCounts?>(null, text) {
        if (small) return@produceState
        delay(COUNT_DEBOUNCE_MS)
        value = withContext(Dispatchers.Default) { NoteText.countText(text) }
    }
    return now ?: later ?: TextCounts(0, text.length)
}

private val CRAMPED_HEIGHT = 240.dp
private val LARGEST_COUNTS = TextCounts(words = 888_888, characters = 8_888_888)
private const val COUNT_NOW_LIMIT = 20_000
private const val COUNT_DEBOUNCE_MS = 400L
