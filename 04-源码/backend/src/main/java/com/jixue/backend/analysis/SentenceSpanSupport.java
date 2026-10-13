package com.jixue.backend.analysis;

import java.util.ArrayList;
import java.util.List;

public final class SentenceSpanSupport {

    public record SentenceSpan(
            int index,
            int start,
            int end,
            String text
    ) {}

    private static final int SHORT_FRAGMENT_LENGTH = 12;
    private static final String SENTENCE_ENDINGS = "。！？!?；;";
    private static final String TRAILING_CLOSERS = "\"'”’」』》）】〕〉]";

    private SentenceSpanSupport() {
    }

    public static List<SentenceSpan> split(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }

        List<SentenceSpan> raw = new ArrayList<>();
        int currentStart = 0;
        int index = 0;
        while (index < text.length()) {
            char ch = text.charAt(index);
            if (isLineBreak(ch)) {
                addSpan(raw, text, currentStart, index);
                index = skipLineBreaks(text, index);
                currentStart = index;
                continue;
            }
            if (isSentenceEnding(ch)) {
                int end = consumeTrailingClosers(text, index + 1);
                addSpan(raw, text, currentStart, end);
                index = skipInlineWhitespace(text, end);
                currentStart = index;
                continue;
            }
            index += 1;
        }
        addSpan(raw, text, currentStart, text.length());
        return mergeShortFragments(text, raw);
    }

    public static SentenceSpan firstOverlap(List<SentenceSpan> sentences, int start, int end) {
        return sentences.stream()
                .filter(sentence -> overlaps(sentence.start(), sentence.end(), start, end))
                .findFirst()
                .orElse(null);
    }

    public static SentenceSpan lastOverlap(List<SentenceSpan> sentences, int start, int end) {
        SentenceSpan match = null;
        for (SentenceSpan sentence : sentences) {
            if (overlaps(sentence.start(), sentence.end(), start, end)) {
                match = sentence;
            }
        }
        return match;
    }

    public static boolean overlaps(int startA, int endA, int startB, int endB) {
        return Math.max(startA, startB) < Math.min(endA, endB);
    }

    public static int overlapChars(SentenceSpan sentence, int start, int end) {
        return Math.max(0, Math.min(sentence.end(), end) - Math.max(sentence.start(), start));
    }

    public static int netLength(SentenceSpan sentence) {
        return netLength(sentence.text());
    }

    public static int netLength(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        return text.replaceAll("\\s+", "").length();
    }

    private static List<SentenceSpan> mergeShortFragments(String text, List<SentenceSpan> raw) {
        if (raw.isEmpty()) {
            return List.of();
        }

        List<SentenceSpan> merged = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            SentenceSpan span = raw.get(i);
            if (netLength(span) < SHORT_FRAGMENT_LENGTH) {
                if (!merged.isEmpty()) {
                    SentenceSpan previous = merged.remove(merged.size() - 1);
                    merged.add(buildSpan(text, previous.start(), span.end(), merged.size()));
                    continue;
                }
                if (i + 1 < raw.size()) {
                    SentenceSpan next = raw.get(i + 1);
                    raw.set(i + 1, buildSpan(text, span.start(), next.end(), next.index()));
                    continue;
                }
            }
            merged.add(buildSpan(text, span.start(), span.end(), merged.size()));
        }
        return reindex(merged);
    }

    private static List<SentenceSpan> reindex(List<SentenceSpan> spans) {
        List<SentenceSpan> result = new ArrayList<>(spans.size());
        for (int i = 0; i < spans.size(); i++) {
            SentenceSpan span = spans.get(i);
            result.add(new SentenceSpan(i, span.start(), span.end(), span.text()));
        }
        return result;
    }

    private static SentenceSpan buildSpan(String text, int start, int end, int index) {
        int safeStart = Math.max(0, Math.min(start, text.length()));
        int safeEnd = Math.max(safeStart, Math.min(end, text.length()));
        while (safeStart < safeEnd && Character.isWhitespace(text.charAt(safeStart))) {
            safeStart += 1;
        }
        while (safeEnd > safeStart && Character.isWhitespace(text.charAt(safeEnd - 1))) {
            safeEnd -= 1;
        }
        return new SentenceSpan(index, safeStart, safeEnd, text.substring(safeStart, safeEnd));
    }

    private static void addSpan(List<SentenceSpan> spans, String text, int start, int end) {
        SentenceSpan span = buildSpan(text, start, end, spans.size());
        if (span.end() > span.start()) {
            spans.add(span);
        }
    }

    private static boolean isSentenceEnding(char ch) {
        return SENTENCE_ENDINGS.indexOf(ch) >= 0;
    }

    private static boolean isLineBreak(char ch) {
        return ch == '\n' || ch == '\r';
    }

    private static int consumeTrailingClosers(String text, int start) {
        int index = start;
        while (index < text.length() && TRAILING_CLOSERS.indexOf(text.charAt(index)) >= 0) {
            index += 1;
        }
        return index;
    }

    private static int skipInlineWhitespace(String text, int start) {
        int index = start;
        while (index < text.length() && Character.isWhitespace(text.charAt(index)) && !isLineBreak(text.charAt(index))) {
            index += 1;
        }
        return index;
    }

    private static int skipLineBreaks(String text, int start) {
        int index = start;
        while (index < text.length() && isLineBreak(text.charAt(index))) {
            index += 1;
        }
        return index;
    }
}
