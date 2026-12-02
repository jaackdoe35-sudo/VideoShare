package com.videoshare.app

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import java.io.File

/**
 * Test-only DocumentsProvider used by instrumentation tests to exercise
 * persistable document URI permissions without depending on a cloud provider.
 */
class TestDocumentsProvider : DocumentsProvider() {
    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val columns = projection ?: DEFAULT_ROOT_PROJECTION
        return MatrixCursor(columns).apply {
            newRow().apply {
                add(DocumentsContract.Root.COLUMN_ROOT_ID, ROOT_ID)
                add(DocumentsContract.Root.COLUMN_DOCUMENT_ID, ROOT_ID)
                add(DocumentsContract.Root.COLUMN_TITLE, "VideoShare Test Provider")
                add(DocumentsContract.Root.COLUMN_FLAGS, DocumentsContract.Root.FLAG_LOCAL_ONLY)
                add(DocumentsContract.Root.COLUMN_MIME_TYPES, "video/*")
                add(DocumentsContract.Root.COLUMN_AVAILABLE_BYTES, 1_000_000L)
            }
        }
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        require(documentId == ROOT_ID || documentId == DOCUMENT_ID) {
            "Unknown test document: $documentId"
        }
        return MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION).apply {
            if (documentId == ROOT_ID) newRow().addRootRow() else newRow().addFixtureRow()
        }
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        require(parentDocumentId == ROOT_ID) { "Unknown test folder: $parentDocumentId" }
        return MatrixCursor(projection ?: DEFAULT_DOCUMENT_PROJECTION).apply {
            newRow().addFixtureRow()
        }
    }

    override fun openDocument(
        documentId: String,
        mode: String,
        signal: CancellationSignal?
    ): ParcelFileDescriptor {
        require(documentId == DOCUMENT_ID) { "Unknown test document: $documentId" }
        require(mode == "r") { "Test document is read-only" }
        val fixture = File(requireNotNull(context).cacheDir, FIXTURE_NAME)
        check(fixture.isFile) { "Test fixture has not been created: $fixture" }
        return ParcelFileDescriptor.open(fixture, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun MatrixCursor.RowBuilder.addRootRow() {
        add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, ROOT_ID)
        add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, "VideoShare Test Provider")
        add(DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.MIME_TYPE_DIR)
        add(DocumentsContract.Document.COLUMN_FLAGS, 0)
    }

    private fun MatrixCursor.RowBuilder.addFixtureRow() {
        add(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DOCUMENT_ID)
        add(DocumentsContract.Document.COLUMN_DISPLAY_NAME, FIXTURE_NAME)
        add(DocumentsContract.Document.COLUMN_MIME_TYPE, "video/mp4")
        add(DocumentsContract.Document.COLUMN_SIZE, File(requireNotNull(context).cacheDir, FIXTURE_NAME).length())
        add(DocumentsContract.Document.COLUMN_FLAGS, 0)
    }

    companion object {
        const val AUTHORITY = "com.videoshare.app.test.documents"
        const val ROOT_ID = "videoshare-test-root"
        const val DOCUMENT_ID = "handoff-fixture"
        const val FIXTURE_NAME = "videoshare-picker-fixture.mp4"

        private val DEFAULT_ROOT_PROJECTION = arrayOf(
            DocumentsContract.Root.COLUMN_ROOT_ID,
            DocumentsContract.Root.COLUMN_DOCUMENT_ID,
            DocumentsContract.Root.COLUMN_TITLE,
            DocumentsContract.Root.COLUMN_FLAGS,
            DocumentsContract.Root.COLUMN_MIME_TYPES,
            DocumentsContract.Root.COLUMN_AVAILABLE_BYTES
        )
        private val DEFAULT_DOCUMENT_PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_FLAGS
        )
    }
}
