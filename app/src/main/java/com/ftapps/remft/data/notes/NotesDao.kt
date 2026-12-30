package com.ftapps.remft.data.notes

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.ftapps.remft.data.db.entity.FileRowEntity
import com.ftapps.remft.data.db.entity.NoteEntity
import com.ftapps.remft.data.db.entity.NoteLinkEntity
import com.ftapps.remft.data.db.entity.TrashItemEntity
import kotlinx.coroutines.flow.Flow

private const val NOTE_ROW =
    "SELECT id, workspace_id, title, " +
        "CASE WHEN length(CAST(content_markdown AS BLOB)) > :oneRead THEN NULL ELSE content_markdown END AS content_markdown, " +
        "plain_text, is_pinned, is_archived, title_fold, body_fold, created_at, updated_at, " +
        "COALESCE(length(CAST(content_markdown AS BLOB)) > :oneRead, 0) AS is_long " +
        "FROM notes WHERE id = :id"

data class NoteRowRead(
    @Embedded val note: NoteEntity,
    @ColumnInfo(name = "is_long") val isLong: Boolean,
)

@Dao
interface NotesDao {
    @Query(
        "SELECT id, workspace_id, title, NULL AS content_markdown, plain_text, is_pinned, is_archived, title_fold, body_fold, " +
            "created_at, updated_at FROM notes WHERE workspace_id = :workspaceId ORDER BY id DESC",
    )
    fun observeAllWithoutMarkdown(workspaceId: String): Flow<List<NoteEntity>>

    @Query(NOTE_ROW)
    fun observeRow(id: String, oneRead: Int = LongText.ONE_READ_BYTES): Flow<NoteRowRead?>

    @Query(NOTE_ROW)
    suspend fun row(id: String, oneRead: Int = LongText.ONE_READ_BYTES): NoteRowRead?

    @Query("SELECT substr(CAST(content_markdown AS BLOB), :start, :size) FROM notes WHERE id = :id")
    suspend fun markdownPart(id: String, start: Int, size: Int): ByteArray?

    suspend fun get(id: String): NoteEntity? {
        val row = row(id) ?: return null
        if (!row.isLong) return row.note
        return row.note.copy(contentMarkdown = LongText.read { start, size -> markdownPart(id, start, size) })
    }

    @Insert
    suspend fun insert(note: NoteEntity)

    @Update
    suspend fun update(note: NoteEntity)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteNote(id: String)

    @Query("SELECT * FROM note_link_rows WHERE note_id = :noteId")
    suspend fun links(noteId: String): List<NoteLinkEntity>

    @Query("DELETE FROM note_link_rows WHERE note_id = :noteId")
    suspend fun deleteLinks(noteId: String)

    @Query("SELECT * FROM file_rows WHERE target_type = 'note' AND target_id = :noteId")
    suspend fun files(noteId: String): List<FileRowEntity>

    @Query("DELETE FROM file_rows WHERE target_type = 'note' AND target_id = :noteId")
    suspend fun deleteFiles(noteId: String)

    @Query("SELECT * FROM file_rows WHERE id = :id")
    suspend fun file(id: String): FileRowEntity?

    @Insert
    suspend fun insertTrash(item: TrashItemEntity)
}
