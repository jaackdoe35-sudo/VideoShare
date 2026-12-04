package com.videoshare.app;

/** Small, Android-independent helpers for honoring provider column projections. */
final class DocumentProjection {
    private DocumentProjection() {
        throw new AssertionError("No instances");
    }

    static String[] normalize(String[] requested, String[] defaults) {
        return requested == null ? defaults : requested;
    }

    static boolean includes(String[] projection, String column) {
        if (projection == null || column == null) {
            return false;
        }
        for (String requestedColumn : projection) {
            if (column.equals(requestedColumn)) {
                return true;
            }
        }
        return false;
    }
}
