package com.jixue.backend.common;

import java.util.List;

/**
 * Extracts source-marked text spans from stored Tiptap JSON.
 * The returned offsets are plain-text offsets aligned with the textual content
 * reconstructed from the document tree.
 */
public final class TiptapSourceExtractor {

    public record SourceSpan(String sourceType, String sourceRefId, int start, int end, short unsourced) {}

    private TiptapSourceExtractor() {}

    public static List<SourceSpan> extract(String json) {
        TiptapDocumentProjection.Projection projection = TiptapDocumentProjection.project(json);
        if (!projection.success()) {
            return List.of();
        }
        return projection.sourceSpans().stream()
                .map(span -> new SourceSpan(span.sourceType(), span.sourceRefId(), span.start(), span.end(), span.unsourced()))
                .toList();
    }
}
