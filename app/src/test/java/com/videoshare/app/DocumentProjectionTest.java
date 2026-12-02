package com.videoshare.app;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class DocumentProjectionTest {
    @Test
    public void includesOnlyColumnsRequestedByCaller() {
        String[] requested = {"document_id", "mime_type"};

        assertTrue(DocumentProjection.includes(requested, "document_id"));
        assertTrue(DocumentProjection.includes(requested, "mime_type"));
        assertFalse(DocumentProjection.includes(requested, "display_name"));
        assertFalse(DocumentProjection.includes(requested, "size"));
    }

    @Test
    public void emptyProjectionContainsNoColumns() {
        assertFalse(DocumentProjection.includes(new String[0], "document_id"));
    }

    @Test
    public void nullProjectionUsesDefaultColumns() {
        String[] defaults = {"document_id", "display_name"};
        assertSame(defaults, DocumentProjection.normalize(null, defaults));
    }

    @Test
    public void explicitProjectionIsPreserved() {
        String[] requested = {"mime_type"};
        assertSame(requested, DocumentProjection.normalize(requested, new String[] {"document_id"}));
    }
}
