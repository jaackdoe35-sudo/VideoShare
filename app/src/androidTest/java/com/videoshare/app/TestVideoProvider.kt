package com.videoshare.app

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException

/** Test-only provider that supplies the media fixture through a persistable content URI. */
class TestVideoProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String = "video/mp4"

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r" || uri.lastPathSegment != FIXTURE_NAME) {
            throw FileNotFoundException(uri.toString())
        }
        val file = File(requireNotNull(context).cacheDir, FIXTURE_NAME)
        if (!file.isFile) throw FileNotFoundException(file.toString())
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    companion object {
        const val AUTHORITY = "com.videoshare.app.test.videoprovider"
        const val CONTENT_URI = "content://$AUTHORITY/videos"
        const val FIXTURE_NAME = "videoshare-handoff-fixture.mp4"
    }
}
