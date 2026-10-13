package com.jixue.backend.analysis;

import org.apache.commons.text.similarity.LevenshteinDistance;

public final class TextDiffSupport {
    private static final LevenshteinDistance LEVENSHTEIN = LevenshteinDistance.getDefaultInstance();

    private TextDiffSupport() {}

    public record ChangedRange(int start, int end) {}

    public static double normalizedDistance(String left, String right) {
        String a = safe(left);
        String b = safe(right);
        if (a.equals(b)) {
            return 0D;
        }
        int max = Math.max(a.length(), b.length());
        if (max == 0) {
            return 0D;
        }
        Integer distance = LEVENSHTEIN.apply(a, b);
        if (distance == null) {
            return 0D;
        }
        return Math.min(1D, distance.doubleValue() / max);
    }

    public static double normalizedSimilarity(String left, String right) {
        return 1D - normalizedDistance(left, right);
    }

    public static ChangedRange changedRange(String left, String right) {
        String a = safe(left);
        String b = safe(right);
        if (a.equals(b)) {
            return new ChangedRange(0, 0);
        }

        int maxPrefix = Math.min(a.length(), b.length());
        int prefix = 0;
        while (prefix < maxPrefix && a.charAt(prefix) == b.charAt(prefix)) {
            prefix++;
        }

        int aSuffixIndex = a.length() - 1;
        int bSuffixIndex = b.length() - 1;
        while (aSuffixIndex >= prefix && bSuffixIndex >= prefix
                && a.charAt(aSuffixIndex) == b.charAt(bSuffixIndex)) {
            aSuffixIndex--;
            bSuffixIndex--;
        }

        int end = Math.max(prefix, bSuffixIndex + 1);
        return new ChangedRange(prefix, end);
    }

    public static int changedLength(String left, String right) {
        ChangedRange range = changedRange(left, right);
        return Math.max(0, range.end() - range.start());
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
