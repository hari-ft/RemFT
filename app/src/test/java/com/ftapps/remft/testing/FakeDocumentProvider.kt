package com.ftapps.remft.testing

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import org.robolectric.Robolectric
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

class FakeDocumentProvider : ContentProvider() {
    lateinit var file: File
    var flags = 0
    var refusesWriting = false
    val modes = CopyOnWriteArrayList<String>()

    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val columns = projection.orEmpty().toList()
        return MatrixCursor(columns.toTypedArray()).apply { addRow(columns.map(::valueOf)) }
    }

    private fun valueOf(column: String): Any? = when (column) {
        DocumentsContract.Document.COLUMN_FLAGS -> flags
        OpenableColumns.DISPLAY_NAME -> file.name
        OpenableColumns.SIZE -> file.length()
        else -> null
    }

    override fun getType(uri: Uri): String = "text/markdown"

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        modes += mode
        if (refusesWriting && mode != "r") throw IllegalArgumentException("Media is read-only")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        fun uri(authority: String): Uri = Uri.parse("content://$authority/document/42")

        fun install(authority: String, file: File, flags: Int, refusesWriting: Boolean = false): FakeDocumentProvider =
            Robolectric.buildContentProvider(FakeDocumentProvider::class.java).create(ProviderInfo().apply { this.authority = authority }).get().also {
                it.file = file
                it.flags = flags
                it.refusesWriting = refusesWriting
            }
    }
}
