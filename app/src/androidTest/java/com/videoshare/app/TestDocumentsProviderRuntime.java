package com.videoshare.app;

import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.DocumentsProvider;
import android.util.Base64;
import android.util.Log;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Java-backed test DocumentsProvider.
 *
 * The provider is loaded by Android as a content-provider component from the
 * instrumentation APK. Keeping this component in Java avoids requiring the
 * Kotlin runtime from the provider process class loader.
 */
public final class TestDocumentsProviderRuntime extends DocumentsProvider {
    private static final String TAG = "VideoShareTestProvider";
    public static final String AUTHORITY = "com.videoshare.app.test.documents";
    public static final String ROOT_ID = "videoshare-test-root";
    public static final String DOCUMENT_ID = "handoff-fixture";
    public static final String FIXTURE_NAME = "videoshare-picker-fixture.mp4";

    private static final String FIXTURE_ASSET = "handoff_fixture.mp4.b64";

    private static final String[] DEFAULT_ROOT_PROJECTION = {
            DocumentsContract.Root.COLUMN_ROOT_ID,
            DocumentsContract.Root.COLUMN_DOCUMENT_ID,
            DocumentsContract.Root.COLUMN_TITLE,
            DocumentsContract.Root.COLUMN_FLAGS,
            DocumentsContract.Root.COLUMN_MIME_TYPES,
            DocumentsContract.Root.COLUMN_AVAILABLE_BYTES
    };

    private static final String[] DEFAULT_DOCUMENT_PROJECTION = {
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_FLAGS
    };

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor queryRoots(String[] projection) {
        Log.i(TAG, "queryRoots projection=" + java.util.Arrays.toString(projection));
        String[] columns = normalizeProjection(projection, DEFAULT_ROOT_PROJECTION);
        MatrixCursor cursor = new MatrixCursor(columns);
        MatrixCursor.RowBuilder row = cursor.newRow();
        addProjectedValue(row, columns, DocumentsContract.Root.COLUMN_ROOT_ID, ROOT_ID);
        addProjectedValue(row, columns, DocumentsContract.Root.COLUMN_DOCUMENT_ID, ROOT_ID);
        addProjectedValue(row, columns, DocumentsContract.Root.COLUMN_TITLE, "VideoShare Test Provider");
        addProjectedValue(
                row,
                columns,
                DocumentsContract.Root.COLUMN_FLAGS,
                DocumentsContract.Root.FLAG_LOCAL_ONLY);
        addProjectedValue(row, columns, DocumentsContract.Root.COLUMN_MIME_TYPES, "video/*");
        addProjectedValue(row, columns, DocumentsContract.Root.COLUMN_AVAILABLE_BYTES, 1_000_000L);
        return cursor;
    }

    @Override
    public Cursor queryDocument(String documentId, String[] projection)
            throws FileNotFoundException {
        Log.i(TAG, "queryDocument id=" + documentId + " projection=" + java.util.Arrays.toString(projection));
        if (!ROOT_ID.equals(documentId) && !DOCUMENT_ID.equals(documentId)) {
            throw new FileNotFoundException("Unknown test document: " + documentId);
        }

        String[] columns = normalizeProjection(projection, DEFAULT_DOCUMENT_PROJECTION);
        MatrixCursor cursor = new MatrixCursor(columns);
        MatrixCursor.RowBuilder row = cursor.newRow();
        if (ROOT_ID.equals(documentId)) {
            addRootDocumentRow(row, columns);
        } else {
            addFixtureRow(row, columns);
        }
        return cursor;
    }

    @Override
    public Cursor queryChildDocuments(
            String parentDocumentId,
            String[] projection,
            String sortOrder) throws FileNotFoundException {
        Log.i(TAG, "queryChildDocuments parent=" + parentDocumentId + " projection=" + java.util.Arrays.toString(projection));
        if (!ROOT_ID.equals(parentDocumentId)) {
            throw new FileNotFoundException("Unknown test folder: " + parentDocumentId);
        }

        String[] columns = normalizeProjection(projection, DEFAULT_DOCUMENT_PROJECTION);
        MatrixCursor cursor = new MatrixCursor(columns);
        try {
            addFixtureRow(cursor.newRow(), columns);
            Log.i(TAG, "queryChildDocuments returned fixture " + FIXTURE_NAME + " columns=" + java.util.Arrays.toString(columns));
        } catch (FileNotFoundException error) {
            Log.e(TAG, "queryChildDocuments could not build fixture row", error);
            throw error;
        }
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openDocument(
            String documentId,
            String mode,
            CancellationSignal signal) throws FileNotFoundException {
        if (!DOCUMENT_ID.equals(documentId)) {
            throw new FileNotFoundException("Unknown test document: " + documentId);
        }
        if (!"r".equals(mode)) {
            throw new FileNotFoundException("Test document is read-only");
        }

        final ParcelFileDescriptor[] pipe;
        try {
            pipe = ParcelFileDescriptor.createReliablePipe();
        } catch (IOException error) {
            Log.e(TAG, "Unable to load fixture asset " + FIXTURE_ASSET, error);
            FileNotFoundException failure =
                    new FileNotFoundException("Unable to create fixture pipe");
            failure.initCause(error);
            throw failure;
        }

        final ParcelFileDescriptor readEnd = pipe[0];
        final ParcelFileDescriptor writeEnd = pipe[1];
        Thread writer = new Thread(() -> {
            try {
                OutputStream output =
                        new ParcelFileDescriptor.AutoCloseOutputStream(writeEnd);
                output.write(fixtureBytes());
                output.flush();
                output.close();
            } catch (Exception error) {
                // Signal the read side that fixture streaming failed. Do this
                // before closing the descriptor so consumers receive a pipe
                // error instead of a misleading successful end-of-file.
                try {
                    String message = error.getMessage();
                    writeEnd.closeWithError(
                            message != null ? message : "Unable to stream the bundled test fixture");
                } catch (IOException alreadyClosed) {
                    try {
                        writeEnd.close();
                    } catch (IOException ignored) {
                        // The peer may already have closed the pipe.
                    }
                }
            }
        }, "VideoShareTestFixture");
        writer.setDaemon(true);
        writer.start();
        return readEnd;
    }

    private static void addProjectedValue(
            MatrixCursor.RowBuilder row,
            String[] columns,
            String column,
            Object value) {
        if (includesColumn(columns, column)) {
            row.add(column, value);
        }
    }

    private void addRootDocumentRow(MatrixCursor.RowBuilder row, String[] columns) {
        addProjectedValue(row, columns, DocumentsContract.Document.COLUMN_DOCUMENT_ID, ROOT_ID);
        addProjectedValue(
                row,
                columns,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                "VideoShare Test Provider");
        addProjectedValue(
                row,
                columns,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.MIME_TYPE_DIR);
        addProjectedValue(row, columns, DocumentsContract.Document.COLUMN_FLAGS, 0);
    }

    private void addFixtureRow(MatrixCursor.RowBuilder row, String[] columns)
            throws FileNotFoundException {
        addProjectedValue(
                row, columns, DocumentsContract.Document.COLUMN_DOCUMENT_ID, DOCUMENT_ID);
        addProjectedValue(
                row, columns, DocumentsContract.Document.COLUMN_DISPLAY_NAME, FIXTURE_NAME);
        addProjectedValue(
                row, columns, DocumentsContract.Document.COLUMN_MIME_TYPE, "video/mp4");
        if (includesColumn(columns, DocumentsContract.Document.COLUMN_SIZE)) {
            addProjectedValue(
                    row,
                    columns,
                    DocumentsContract.Document.COLUMN_SIZE,
                    (long) fixtureBytes().length);
        }
        addProjectedValue(row, columns, DocumentsContract.Document.COLUMN_FLAGS, 0);
    }

    static String[] normalizeProjection(String[] requested, String[] defaults) {
        return requested == null ? defaults : requested;
    }

    static boolean includesColumn(String[] projection, String column) {
        if (projection == null || column == null) return false;
        for (String requestedColumn : projection) {
            if (column.equals(requestedColumn)) return true;
        }
        return false;
    }

    private byte[] fixtureBytes() throws FileNotFoundException {
        Context providerContext = getContext();
        if (providerContext == null) {
            throw new FileNotFoundException("Test provider context is unavailable");
        }

        try (InputStream input = providerContext.getAssets().open(FIXTURE_ASSET);
             InputStreamReader inputReader =
                     new InputStreamReader(input, StandardCharsets.US_ASCII);
             BufferedReader reader = new BufferedReader(inputReader);
             ByteArrayOutputStream encoded = new ByteArrayOutputStream()) {
            char[] chars = new char[4096];
            int count;
            while ((count = reader.read(chars)) != -1) {
                for (int index = 0; index < count; index++) {
                    encoded.write((byte) chars[index]);
                }
            }
            return Base64.decode(encoded.toByteArray(), Base64.DEFAULT);
        } catch (IOException error) {
            FileNotFoundException failure =
                    new FileNotFoundException("Unable to read the bundled test fixture");
            failure.initCause(error);
            throw failure;
        }
    }
}
