package com.videoshare.app

import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import android.provider.OpenableColumns
import java.io.File

/**
 * Test-only DocumentsProvider used to exercise the real ACTION_OPEN_DOCUMENT
 * permission-grant path in the Android system picker.
 */
class TestDocumentsProvider : DocumentsProvider() {
    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val columns = projection ?: DEFAULT_ROOT_PROJECTION
        return MatrixCursor(columns).apply {
            newRow().apply {
                add(Root.COLUMN_ROOT_ID, ROOT_ID)
                add(Root.COLUMN_DOCUMENT_ID, DOCUMENT_ID)
                add(Root.COLUMN_TITLE, "VideoShare Test Provider")
                add(Root.COLUMN_FLAGS, Root.FLAG_LOCAL_ONLY)
                add(Root.COLUMN_MIME_TYPES, "video/*")
                add(Root.COLUMN_AVAILABLE_BYTES, 1_000_000L)
            }
        }
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        require(documentId == DOCUMENT_ID) { "Unknown test document: $documentId" }
        val columns = projection ?: DEFAULT_DOCUMENT_PROJECTION
        return MatrixCursor(columns).apply { addDocumentRow(newRow()) }
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        require(parentDocumentId == DOCUMENT_ID || parentDocumentId == ROOT_ID)
        val columns = projection ?: DEFAULT_DOCUMENT_PROJECTION
        return MatrixCursor(columns).apply { addDocumentRow(newRow()) }
    }

    override fun openDocument(documentId: String, mode: String, signal: android.os.CancellationSignal?): ParcelFileDescriptor {
        require(documentId == DOCUMENT_ID) { "Unknown test document: $documentId" }
        require(mode == "r") { "Test document is read-only" }
        val file = File(requireNotNull(context).cacheDir, FIXTURE_NAME)
        check(file.isFile) { "Test fixture has not been created: $file" }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun MatrixCursor.RowBuilder.addDocumentRow(row: MatrixCursor.RowBuilder) {
        row.add(Document.COLUMN_DOCUMENT_ID, DOCUMENT_ID)
        row.add(Document.COLUMN_DISPLAY_NAME, FIXTURE_NAME)
        row.add(Document.COLUMN_MIME_TYPE, "video/mp4")
        row.add(Document.COLUMN_SIZE, File(requireNotNull(context).cacheDir, FIXTURE_NAME).length())
        row.add(Document.COLUMN_FLAGS, 0)
    }

    companion object {
        const val AUTHORITY = "com.videoshare.app.test.documents"
        const val ROOT_ID = "videoshare-test-root"
        const val DOCUMENT_ID = "handoff-fixture"
        const val FIXTURE_NAME = "videoshare-picker-fixture.mp4"

        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE,
            Root.COLUMN_FLAGS, Root.COLUMN_MIME_TYPES, Root.COLUMN_AVAILABLE_BYTES
        )
        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_FLAGS
        )
    }
}
