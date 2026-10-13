package com.jixue.backend.common;

/**
 * Converts stored Tiptap/ProseMirror JSON into plain text.
 * This keeps version snapshots useful for server-side analysis without adding
 * extra snapshot columns.
 */
public final class TiptapText {
    private TiptapText() {}

    public static String fromJson(String json) {
        if (json == null || json.isBlank()) {
            return "";
        }
        TiptapDocumentProjection.Projection projection = TiptapDocumentProjection.project(json);
        return projection.success() ? projection.plainText() : "";
    }
}
