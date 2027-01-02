package com.ftapps.remft.ui.notes.editor

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ftapps.remft.data.alarm.AppLogs
import com.ftapps.remft.data.db.DatabaseReplaced
import com.ftapps.remft.data.db.entity.NoteEntity
import com.ftapps.remft.data.notes.ExternalDocumentStore
import com.ftapps.remft.data.notes.ExternalOpenResult
import com.ftapps.remft.data.notes.ExternalSaveOutcome
import com.ftapps.remft.data.notes.ExternalSession
import com.ftapps.remft.data.notes.NoteTooBig
import com.ftapps.remft.data.notes.NotesRepository
import com.ftapps.remft.data.prefs.SettingsStore
import com.ftapps.remft.domain.notes.NoteText
import com.ftapps.remft.domain.notes.editing.MdActionId
import com.ftapps.remft.domain.notes.editing.MdActions
import com.ftapps.remft.domain.notes.editing.MdEdit
import com.ftapps.remft.domain.notes.editing.MdEditing
import com.ftapps.remft.domain.settings.NoteSourceStyling
import com.ftapps.remft.domain.settings.SettingKeys
import com.ftapps.remft.ui.tasks.TasksEnvironment
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject

enum class EditorMode { Source, Reading }

enum class SaveState { Idle, Saving, Saved, Failed }

enum class LoadState { Loading, Ready, NotFound }

enum class ExternalMessage { Saved, SavedAsNote, SaveFailed, LostAccess, CopySaved, NoteFull, NoteFailed, TooBigForNote }

@HiltViewModel
class NoteEditorViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val repository: NotesRepository,
    private val external: ExternalDocumentStore,
    settings: SettingsStore,
    private val tasks: TasksEnvironment,
) : ViewModel() {
    private val initialId: String? = savedState.get<String>(KEY_ID)
    val isExternal: Boolean = savedState.get<Boolean>("external") == true

    var noteId: String? by mutableStateOf(initialId)
        private set
    var load by mutableStateOf(if (initialId == null) LoadState.Ready else LoadState.Loading)
        private set
    var title by mutableStateOf(TextFieldValue(""))
        private set
    var source by mutableStateOf(TextFieldValue(""))
        private set
    var mode by mutableStateOf(EditorMode.Source)
    var saveState by mutableStateOf(SaveState.Idle)
        private set
    var isPinned by mutableStateOf(false)
        private set
    var isArchived by mutableStateOf(false)
        private set
    var updatedAt by mutableStateOf<String?>(null)
        private set
    var dirty by mutableStateOf(false)
        private set
    var conflict by mutableStateOf(false)
        private set
    var externalMessage by mutableStateOf<ExternalMessage?>(null)
    var closed by mutableStateOf(false)
        private set

    val externalSession get() = external.session

    val styling: StateFlow<NoteSourceStyling> = settings.flow(SettingKeys.NoteSourceStyling)
        .map { NoteSourceStyling.parse(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, NoteSourceStyling.MarkersOnly)

    private var debounce: Job? = null
    private var saving = false
    private var saveAgain = false
    private var closeWhenSaved = false

    @Volatile private var deleted = false

    @Volatile private var storedId: String? = initialId

    @Volatile private var persisted: Draft? = if (initialId == null) Draft("", "") else null
    private val writeLock = Mutex()

    @Volatile private var generation = repository.generation
    private var watching: Job? = null
    private var documentToken: String? = savedState.get<String>(KEY_DOCUMENT)

    init {
        if (!isExternal) addCloseable(repository.beforeRestore { storeTyping() })
        if (isExternal) {
            val token = documentToken
            val session = external.session.value
            when {
                token != null -> reopenDocument(token)
                session != null -> showDocument(session)
                else -> load = LoadState.NotFound
            }
        } else if (initialId != null) {
            watch(initialId)
        }
    }

    private fun watch(id: String) {
        if (watching != null) return
        watching = viewModelScope.launch {
            repository.observe(id).collect { stored -> onStored(stored.note, stored.generation) }
        }
    }

    private fun reopenDocument(token: String) {
        load = LoadState.Loading
        viewModelScope.launch {
            when (val result = external.open(token.toUri(), fresh = false)) {
                is ExternalOpenResult.Opened -> showDocument(result.session)
                is ExternalOpenResult.Refused -> load = LoadState.NotFound
            }
        }
    }

    private fun showDocument(session: ExternalSession) {
        documentToken = session.handle.token
        savedState[KEY_DOCUMENT] = session.handle.token
        title = TextFieldValue(session.handle.displayName)
        source = TextFieldValue(session.unsaved ?: session.markdown)
        dirty = session.unsaved != null
        load = LoadState.Ready
    }

    private fun onStored(note: NoteEntity?, from: Int) {
        if (deleted) return
        val replaced = from != generation
        if (replaced) leaveReplacedDatabase(from)
        if (note == null) {
            if (load == LoadState.Loading || !dirty) load = LoadState.NotFound
            return
        }
        val first = replaced || load == LoadState.Loading
        isPinned = note.isPinned
        isArchived = note.isArchived
        if (first || (!dirty && !saving && note.updatedAt != updatedAt)) {
            if (first) {
                title = TextFieldValue(note.title)
            } else if (repository.titleFor(title.text) != note.title) {
                title = TextFieldValue(note.title, title.selection.clampTo(note.title.length))
            }
            val content = note.contentMarkdown.orEmpty()
            if (first || source.text != content) source = TextFieldValue(content, TextRange(if (first) 0 else source.selection.start.coerceAtMost(content.length)))
            persisted = Draft(title.text, source.text)
        }
        updatedAt = note.updatedAt
        load = LoadState.Ready
    }

    private fun leaveReplacedDatabase(next: Int) {
        if (dirty && Draft(title.text, source.text) != persisted) AppLogs.warn(TYPING_DROPPED)
        dirty = false
        saveState = SaveState.Idle
        persisted = null
        generation = next
    }

    fun onTitleChange(value: TextFieldValue) {
        val changed = value.text != title.text
        if (changed && refused(value.text, source.text)) return
        title = value
        if (changed) markDirty()
    }

    fun onSourceChange(value: TextFieldValue) {
        val previous = source
        if (value.text == previous.text) {
            source = value
            return
        }
        val continued = MdEditing.newlineTyped(previous.text, value.text, value.selection.start)
            .takeIf { value.selection.collapsed }
        val next = if (continued != null) TextFieldValue(continued.text, TextRange(continued.selection)) else value
        if (refused(title.text, next.text)) return
        source = next
        markDirty()
    }

    private fun refused(nextTitle: String, nextSource: String): Boolean {
        if (isExternal || NoteText.fits(nextTitle, nextSource, title.text, source.text)) return false
        externalMessage = ExternalMessage.NoteFull
        return true
    }

    fun applyEdit(edit: MdEdit) {
        if (refused(title.text, edit.text)) return
        source = TextFieldValue(edit.text, TextRange(edit.selection.coerceIn(0, edit.text.length)))
        markDirty()
    }

    fun insertText(insert: String) {
        val selection = source.selection
        val text = source.text
        val start = selection.min.coerceIn(0, text.length)
        val end = selection.max.coerceIn(start, text.length)
        applyEdit(MdEdit(text.replaceRange(start, end, insert), start + insert.length))
    }

    suspend fun ensureNoteId(): String? = if (isExternal) null else ensureSaved()

    fun applyAction(id: MdActionId, tableHeader: String) {
        val selection = source.selection
        applyEdit(MdActions.apply(id, source.text, selection.min, selection.max, tableHeader))
    }

    fun applySlash(id: MdActionId, tableHeader: String) {
        applyEdit(MdActions.applySlash(id, source.text, source.selection.start, tableHeader))
    }

    fun indent(outdent: Boolean): Boolean {
        val edit = MdEditing.indentListItem(source.text, source.selection.start, outdent) ?: return false
        applyEdit(edit)
        return true
    }

    fun replaceSource(text: String, caret: Int) {
        applyEdit(MdEdit(text, caret))
    }

    fun select(start: Int, end: Int) {
        val length = source.text.length
        source = source.copy(selection = TextRange(start.coerceIn(0, length), end.coerceIn(0, length)))
    }

    private fun markDirty() {
        dirty = true
        debounce?.cancel()
        debounce = viewModelScope.launch {
            delay(AUTOSAVE_MS)
            if (isExternal) keepDraft() else save()
        }
    }

    fun flush() {
        if (!dirty || deleted) return
        debounce?.cancel()
        if (isExternal) keepDraft() else viewModelScope.launch { save() }
    }

    private fun keepDraft() {
        val token = documentToken ?: return
        if (dirty) external.keepDraft(token, source.text)
    }

    suspend fun save() {
        if (isExternal || deleted) return
        if (saving) {
            if (dirty) saveAgain = true
            return
        }
        if (!dirty) return
        saving = true
        try {
            do {
                saveAgain = false
                saveOnce()
            } while (saveAgain && dirty)
        } finally {
            saving = false
        }
    }

    private suspend fun saveOnce() {
        val draft = Draft(title.text, source.text)
        val from = generation
        dirty = false
        saveState = SaveState.Saving
        try {
            val id = repository.outliving { write(draft, from, createWhenUnchanged = true) }
            if (id != null && id != noteId) {
                noteId = id
                savedState[KEY_ID] = id
                watch(id)
            }
            saveState = SaveState.Saved
        } catch (e: CancellationException) {
            throw e
        } catch (_: DatabaseReplaced) {
            onTypingDropped(from)
        } catch (e: Exception) {
            AppLogs.warn("notes.save_failed", e)
            if (from != generation) return
            dirty = true
            saveState = SaveState.Failed
        }
    }

    private fun onTypingDropped(from: Int) {
        AppLogs.warn(TYPING_DROPPED)
        if (from != generation) return
        dirty = false
        saveState = SaveState.Idle
        if (noteId == null) closed = true
    }

    private suspend fun storeTyping() {
        if (deleted || persisted == null) return
        val from = generation
        val draft = Draft(title.text, source.text)
        repository.outliving { write(draft, from, createWhenUnchanged = false) }
    }

    private suspend fun write(
        draft: Draft,
        from: Int,
        createWhenUnchanged: Boolean,
        whenDeleted: Boolean = false,
    ): String? = writeLock.withLock {
        val id = storedId
        if (deleted && !whenDeleted) return@withLock id
        if (persisted == null) return@withLock id
        if (draft == persisted && (id != null || !createWhenUnchanged)) return@withLock id
        if (id == null) {
            storedId = repository.create(draft.title, draft.markdown, from = from)
        } else {
            repository.save(id, draft.title, draft.markdown, from)
        }
        if (from == generation) persisted = draft
        storedId
    }

    private suspend fun ensureSaved(): String? {
        if (noteId == null) {
            dirty = true
            save()
        }
        return noteId
    }

    fun togglePinned() {
        viewModelScope.launch {
            val id = ensureSaved() ?: return@launch
            val next = !isPinned
            isPinned = next
            repository.setPinned(id, next)
        }
    }

    fun toggleArchived() {
        viewModelScope.launch {
            val id = ensureSaved() ?: return@launch
            val next = !isArchived
            isArchived = next
            repository.setArchived(id, next)
        }
    }

    suspend fun binEnabled(): Boolean = repository.binEnabled()

    fun delete(message: String) {
        debounce?.cancel()
        val draft = Draft(title.text, source.text)
        val from = generation
        deleted = true
        dirty = false
        viewModelScope.launch {
            val id = runCatching { repository.outliving { write(draft, from, createWhenUnchanged = false, whenDeleted = true) } }.getOrElse { storedId }
            if (id != null) tasks.undo.post(id, message) { repository.delete(id) }
            closed = true
        }
    }

    fun titleForExport(): String = repository.titleFor(title.text)

    fun saveExternal(force: Boolean) {
        viewModelScope.launch {
            val text = source.text
            when (external.save(text, force)) {
                is ExternalSaveOutcome.Saved -> {
                    conflict = false
                    externalMessage = ExternalMessage.Saved
                    onDocumentStored(text)
                }
                ExternalSaveOutcome.Conflict -> conflict = true
                ExternalSaveOutcome.LostAccess -> {
                    closeWhenSaved = false
                    externalMessage = ExternalMessage.LostAccess
                }
                ExternalSaveOutcome.Failed -> {
                    closeWhenSaved = false
                    externalMessage = ExternalMessage.SaveFailed
                }
            }
        }
    }

    private fun onDocumentStored(text: String) {
        if (source.text != text) {
            closeWhenSaved = false
            keepDraft()
            return
        }
        dirty = false
        documentToken?.let(external::dropDraft)
        if (closeWhenSaved) closed = true
    }

    fun discardExternal() {
        dirty = false
        documentToken?.let(external::dropDraft)
    }

    fun saveExternalAndClose(asNote: Boolean) {
        closeWhenSaved = true
        if (asNote) saveExternalAsNote() else saveExternal(force = false)
    }

    fun reloadExternal() {
        closeWhenSaved = false
        viewModelScope.launch {
            conflict = false
            when (val result = external.reload()) {
                is ExternalOpenResult.Opened -> {
                    source = TextFieldValue(result.session.markdown)
                    dirty = false
                }
                is ExternalOpenResult.Refused -> externalMessage = ExternalMessage.LostAccess
                null -> Unit
            }
        }
    }

    fun saveExternalCopy(target: Uri) {
        closeWhenSaved = false
        viewModelScope.launch {
            conflict = false
            val text = source.text
            if (!external.saveCopy(target, text)) {
                externalMessage = ExternalMessage.SaveFailed
                return@launch
            }
            externalMessage = ExternalMessage.CopySaved
            if (external.session.value?.writable == false) onDocumentStored(text)
        }
    }

    fun dismissConflict() {
        closeWhenSaved = false
        conflict = false
    }

    fun saveExternalAsNote() {
        viewModelScope.launch {
            val text = source.text
            try {
                repository.create(title.text, text)
                externalMessage = ExternalMessage.SavedAsNote
                onDocumentStored(text)
            } catch (e: CancellationException) {
                throw e
            } catch (_: NoteTooBig) {
                closeWhenSaved = false
                externalMessage = ExternalMessage.TooBigForNote
            } catch (e: Exception) {
                AppLogs.warn("notes.save_failed", e)
                closeWhenSaved = false
                externalMessage = ExternalMessage.NoteFailed
            }
        }
    }

    override fun onCleared() {
        if (isExternal) keepDraft()
        if (isExternal || deleted || persisted == null) return
        val draft = Draft(title.text, source.text)
        val from = generation
        repository.detached {
            try {
                write(draft, from, createWhenUnchanged = false)
            } catch (_: DatabaseReplaced) {
                AppLogs.warn(TYPING_DROPPED)
            }
        }
    }

    private data class Draft(val title: String, val markdown: String)

    companion object {
        const val AUTOSAVE_MS = 1_500L
        const val KEY_ID = "id"
        const val KEY_DOCUMENT = "document"
        private const val TYPING_DROPPED = "notes.typing_dropped_by_restore"
    }
}

private fun TextRange.clampTo(length: Int): TextRange = TextRange(start.coerceIn(0, length), end.coerceIn(0, length))
