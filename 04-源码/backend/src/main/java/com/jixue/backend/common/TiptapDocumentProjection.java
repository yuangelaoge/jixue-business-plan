package com.jixue.backend.common;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Builds a single canonical plain-text projection from stored Tiptap JSON and
 * keeps source spans aligned with the exact same traversal.
 */
public final class TiptapDocumentProjection {

    public record SourceSpan(String sourceType, String sourceRefId, int start, int end, short unsourced) {}

    public record Projection(String plainText, List<SourceSpan> sourceSpans, boolean success) {}

    private static final Set<String> SUPPORTED_SOURCE_TYPES = Set.of("AI", "SEARCH", "SELF", "EXTERNAL");

    private TiptapDocumentProjection() {
    }

    public static Projection project(String json) {
        if (json == null || json.isBlank()) {
            return new Projection("", List.of(), true);
        }
        try {
            JsonNode root = Json.mapper().readTree(json);
            StringBuilder plainText = new StringBuilder();
            List<SourceSpan> spans = new ArrayList<>();
            appendNode(root, plainText, false, spans);
            return new Projection(plainText.toString(), mergeAdjacent(spans), true);
        } catch (Exception e) {
            return new Projection("", List.of(), false);
        }
    }

    public static Projection require(String json) {
        Projection projection = project(json);
        if (!projection.success()) {
            throw new IllegalStateException("Failed to project Tiptap document");
        }
        return projection;
    }

    private static void appendNode(JsonNode node, StringBuilder plainText, boolean insideList, List<SourceSpan> spans) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return;
        }

        String type = node.path("type").asText("");
        if ("text".equals(type)) {
            appendTextNode(node, plainText, spans);
            return;
        }
        if ("hardBreak".equals(type)) {
            int start = plainText.length();
            plainText.append('\n');
            appendMarkedSpan(node, start, plainText.length(), spans);
            return;
        }

        boolean block = isBlockNode(type);
        if (block && plainText.length() > 0 && !insideList) {
            ensureLineBreak(plainText, 2);
        }
        if ("listItem".equals(type)) {
            if (plainText.length() > 0) {
                ensureLineBreak(plainText, 1);
            }
            plainText.append("- ");
        }

        JsonNode content = node.path("content");
        if (content.isArray()) {
            Iterator<JsonNode> iterator = content.elements();
            while (iterator.hasNext()) {
                appendNode(iterator.next(),
                        plainText,
                        insideList || "bulletList".equals(type) || "orderedList".equals(type),
                        spans);
            }
        }

        if (block) {
            if ("paragraph".equals(type) || "heading".equals(type) || "blockquote".equals(type)
                    || "codeBlock".equals(type) || "listItem".equals(type)) {
                ensureLineBreak(plainText, 1);
            }
            if ("bulletList".equals(type) || "orderedList".equals(type)) {
                ensureLineBreak(plainText, 2);
            }
        }
    }

    private static void appendTextNode(JsonNode node, StringBuilder plainText, List<SourceSpan> spans) {
        String value = sanitizeText(node.path("text").asText(""));
        if (value.isEmpty()) {
            return;
        }
        int start = plainText.length();
        plainText.append(value);
        appendMarkedSpan(node, start, plainText.length(), spans);
    }

    private static void appendMarkedSpan(JsonNode node, int start, int end, List<SourceSpan> spans) {
        if (end <= start) {
            return;
        }
        JsonNode marks = node.path("marks");
        if (!marks.isArray()) {
            return;
        }
        for (JsonNode mark : marks) {
            if (!"sourceMark".equals(mark.path("type").asText(""))) {
                continue;
            }
            JsonNode attrs = mark.path("attrs");
            String sourceType = readAttr(attrs, "sourceType");
            if (sourceType.isBlank()) {
                sourceType = readAttr(attrs, "sourcetype");
            }
            sourceType = sourceType.toUpperCase(Locale.ROOT);
            if (!SUPPORTED_SOURCE_TYPES.contains(sourceType)) {
                return;
            }
            String sourceRefId = readAttr(attrs, "sourceRefId");
            if (sourceRefId.isBlank()) {
                sourceRefId = readAttr(attrs, "sourcerefid");
            }
            String sourceDisplay = readAttr(attrs, "sourceDisplay");
            if (sourceDisplay.isBlank()) {
                sourceDisplay = readAttr(attrs, "sourcedisplay");
            }
            short unsourced = "paste-quote".equalsIgnoreCase(sourceDisplay) ? (short) 1 : (short) 0;
            spans.add(new SourceSpan(sourceType, sourceRefId.isBlank() ? null : sourceRefId, start, end, unsourced));
            return;
        }
    }

    private static String sanitizeText(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return value
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace("\u200B", "")
                .replace("\u200C", "")
                .replace("\u200D", "")
                .replace("\uFEFF", "");
    }

    private static String readAttr(JsonNode attrs, String key) {
        if (attrs == null || attrs.isMissingNode() || attrs.isNull()) {
            return "";
        }
        JsonNode value = attrs.path(key);
        return value.isMissingNode() || value.isNull() ? "" : value.asText("");
    }

    private static List<SourceSpan> mergeAdjacent(List<SourceSpan> spans) {
        if (spans.isEmpty()) {
            return List.of();
        }
        List<SourceSpan> merged = new ArrayList<>();
        for (SourceSpan span : spans) {
            if (span.end() <= span.start()) {
                continue;
            }
            if (merged.isEmpty()) {
                merged.add(span);
                continue;
            }
            SourceSpan prev = merged.get(merged.size() - 1);
            if (prev.end() == span.start()
                    && prev.sourceType().equals(span.sourceType())
                    && Objects.equals(prev.sourceRefId(), span.sourceRefId())
                    && prev.unsourced() == span.unsourced()) {
                merged.set(merged.size() - 1,
                        new SourceSpan(prev.sourceType(), prev.sourceRefId(), prev.start(), span.end(), prev.unsourced()));
            } else {
                merged.add(span);
            }
        }
        return merged;
    }

    private static boolean isBlockNode(String type) {
        return switch (type) {
            case "doc", "paragraph", "heading", "bulletList", "orderedList", "listItem",
                    "blockquote", "codeBlock" -> true;
            default -> false;
        };
    }

    private static void ensureLineBreak(StringBuilder sb, int count) {
        int trailing = 0;
        for (int i = sb.length() - 1; i >= 0 && sb.charAt(i) == '\n'; i--) {
            trailing++;
        }
        while (trailing < count) {
            sb.append('\n');
            trailing++;
        }
    }
}
