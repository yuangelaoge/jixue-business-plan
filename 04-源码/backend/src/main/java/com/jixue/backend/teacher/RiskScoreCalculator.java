package com.jixue.backend.teacher;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class RiskScoreCalculator {

    static final double DEFAULT_STYLE_THIRD_SELECTION_THRESHOLD = 0.72D;

    record TagScore(String tagId,
                    String ruleCode,
                    String scope,
                    String status,
                    double effectiveScore,
                    double thirdSelectionThreshold) {}

    record SegmentScore(int startPos, int endPos, List<TagScore> tags) {}

    private static final Set<String> GLOBAL_RULES = Set.of("DEADLINE_RUSH", "DECLARATION_MISMATCH");

    private RiskScoreCalculator() {
    }

    static int riskScore(int totalTextLength, List<SegmentScore> segments) {
        return (int) Math.round(combinedScore(totalTextLength, segments) * 100D);
    }

    static double overallScore(int totalTextLength, List<SegmentScore> segments) {
        return Math.round(combinedScore(totalTextLength, segments) * 100D);
    }

    static double effectiveScore(BigDecimal rawScore, Map<String, Object> evidence) {
        Object effectiveScore = evidence.get("effectiveScore");
        if (effectiveScore instanceof Number number) {
            return clamp01(number.doubleValue());
        }
        return rawScore == null ? 0D : clamp01(rawScore.doubleValue());
    }

    static String scopeOf(String ruleCode, Map<String, Object> evidence) {
        String scope = evidence == null ? "" : String.valueOf(evidence.get("scope"));
        if ("GLOBAL".equalsIgnoreCase(scope)) {
            return "GLOBAL";
        }
        if (GLOBAL_RULES.contains(ruleCode)) {
            return "GLOBAL";
        }
        return "SENTENCE";
    }

    static double styleThirdSelectionThreshold(Map<String, Object> evidence) {
        if (evidence == null) {
            return DEFAULT_STYLE_THIRD_SELECTION_THRESHOLD;
        }
        Object threshold = evidence.get("thirdSelectionThreshold");
        if (threshold instanceof Number number) {
            return normalizeThirdSelectionThreshold(number.doubleValue());
        }
        if (threshold == null) {
            return DEFAULT_STYLE_THIRD_SELECTION_THRESHOLD;
        }
        try {
            return normalizeThirdSelectionThreshold(Double.parseDouble(String.valueOf(threshold)));
        } catch (Exception e) {
            return DEFAULT_STYLE_THIRD_SELECTION_THRESHOLD;
        }
    }

    private static double combinedScore(int totalTextLength, List<SegmentScore> segments) {
        int safeTotalTextLength = resolveTotalTextLength(totalTextLength, segments);
        Set<String> topStyleTagIds = selectActiveStyleTagIds(segments);
        double remaining = 1D;
        for (SegmentScore segment : segments) {
            double segmentScore = segmentScore(safeTotalTextLength, segment, topStyleTagIds);
            remaining *= (1D - segmentScore);
        }
        return clamp01(1D - remaining);
    }

    private static double segmentScore(int totalTextLength, SegmentScore segment, Set<String> topStyleTagIds) {
        int spanLength = Math.max(1, segment.endPos() - segment.startPos());
        double remaining = 1D;
        for (TagScore tag : segment.tags()) {
            if ("DISMISSED".equalsIgnoreCase(tag.status())) {
                continue;
            }
            if ("STYLE_JUMP".equalsIgnoreCase(tag.ruleCode()) && !topStyleTagIds.contains(tag.tagId())) {
                continue;
            }
            double contribution = clamp01(tag.effectiveScore()
                    * scopeFactor(tag.scope(), spanLength, totalTextLength)
                    * ruleFactor(tag.ruleCode()));
            remaining *= (1D - contribution);
        }
        return clamp01(1D - remaining);
    }

    static Set<String> selectActiveStyleTagIds(List<SegmentScore> segments) {
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        List<TagScore> activeStyleTags = segments.stream()
                .flatMap(segment -> segment.tags().stream())
                .filter(tag -> "STYLE_JUMP".equalsIgnoreCase(tag.ruleCode()))
                .filter(tag -> !"DISMISSED".equalsIgnoreCase(tag.status()))
                .filter(tag -> tag.tagId() != null)
                .sorted(Comparator.comparingDouble(TagScore::effectiveScore).reversed())
                .toList();

        for (int index = 0; index < activeStyleTags.size(); index++) {
            TagScore tag = activeStyleTags.get(index);
            if (index >= 3) {
                break;
            }
            if (index == 2 && tag.effectiveScore() < normalizeThirdSelectionThreshold(tag.thirdSelectionThreshold())) {
                break;
            }
            ids.add(tag.tagId());
        }
        return ids;
    }

    private static double scopeFactor(String scope, int spanLength, int totalTextLength) {
        if ("GLOBAL".equalsIgnoreCase(scope)) {
            return 1D;
        }
        double ratio = Math.max(0D, Math.min(1D, spanLength * 1D / Math.max(1, totalTextLength)));
        return 0.25D + 0.75D * Math.sqrt(ratio);
    }

    private static int resolveTotalTextLength(int providedLength, List<SegmentScore> segments) {
        int maxEnd = segments.stream().mapToInt(SegmentScore::endPos).max().orElse(0);
        return Math.max(1, Math.max(providedLength, maxEnd));
    }

    private static double ruleFactor(String ruleCode) {
        if ("STYLE_JUMP".equalsIgnoreCase(ruleCode)) {
            return 0.6D;
        }
        return 1D;
    }

    private static double normalizeThirdSelectionThreshold(double threshold) {
        if (!Double.isFinite(threshold)) {
            return DEFAULT_STYLE_THIRD_SELECTION_THRESHOLD;
        }
        return clamp01(threshold <= 0D ? DEFAULT_STYLE_THIRD_SELECTION_THRESHOLD : threshold);
    }

    private static double clamp01(double value) {
        return Math.max(0D, Math.min(1D, value));
    }
}
