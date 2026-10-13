package com.jixue.backend.teacher;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.jixue.backend.common.Json;
import com.jixue.backend.domain.RiskSegmentEntity;
import com.jixue.backend.domain.RiskTagEntity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class TeacherRiskOverviewMapper {

    private static final TypeReference<Map<String, Object>> MAP_REF = new TypeReference<>() {};
    private static final ObjectMapper FALLBACK_MAPPER = new ObjectMapper();

    private TeacherRiskOverviewMapper() {
    }

    static Map<String, Object> build(int totalTextLength, List<RiskSegmentEntity> segments, List<RiskTagEntity> tags) {
        Map<Long, List<RiskTagEntity>> tagsBySegment = new HashMap<>();
        for (RiskTagEntity tag : tags) {
            tagsBySegment.computeIfAbsent(tag.getSegmentId(), key -> new ArrayList<>()).add(tag);
        }

        List<RiskScoreCalculator.SegmentScore> scoreSegments = new ArrayList<>();
        List<SegmentRowDraft> rowDrafts = new ArrayList<>();
        for (RiskSegmentEntity segment : segments) {
            List<RiskScoreCalculator.TagScore> scoreTags = new ArrayList<>();
            for (RiskTagEntity tag : tagsBySegment.getOrDefault(segment.getId(), List.of())) {
                Map<String, Object> evidence = parseEvidence(tag.getEvidenceJson(), tag.getRuleCode());
                double effectiveScore = RiskScoreCalculator.effectiveScore(tag.getScore(), evidence);
                List<Map<String, Object>> compensations = compensationsOf(evidence);
                String scope = RiskScoreCalculator.scopeOf(tag.getRuleCode(), evidence);
                String displayMode = displayModeOf(scope, tag.getSeverity(), evidence);
                scoreTags.add(new RiskScoreCalculator.TagScore(
                        String.valueOf(tag.getId()),
                        tag.getRuleCode(),
                        scope,
                        tag.getStatus(),
                        effectiveScore,
                        RiskScoreCalculator.styleThirdSelectionThreshold(evidence)
                ));

                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", String.valueOf(tag.getId()));
                row.put("rule", tag.getRuleCode());
                row.put("severity", tag.getSeverity());
                row.put("status", tag.getStatus());
                row.put("quote", segment.getExcerptText());
                row.put("range", List.of(
                        segment.getStartPos() == null ? 0 : segment.getStartPos(),
                        segment.getEndPos() == null ? 0 : segment.getEndPos()
                ));
                row.put("scope", scope);
                row.put("displayMode", displayMode);
                row.put("evidence", evidence);
                row.put("compensations", compensations);
                row.put("score", tag.getScore() == null ? 0D : tag.getScore().doubleValue());
                row.put("note", tag.getTeacherNote());
                rowDrafts.add(new SegmentRowDraft(row, scoreTags.get(scoreTags.size() - 1)));
            }
            scoreSegments.add(new RiskScoreCalculator.SegmentScore(
                    segment.getStartPos() == null ? 0 : segment.getStartPos(),
                    segment.getEndPos() == null ? 0 : segment.getEndPos(),
                    scoreTags
            ));
        }

        Set<String> selectedStyleTagIds = RiskScoreCalculator.selectActiveStyleTagIds(scoreSegments);
        List<Map<String, Object>> segmentRows = new ArrayList<>();
        Map<String, Double> ruleScores = new HashMap<>();
        double compensationTotal = 0D;
        for (SegmentRowDraft draft : rowDrafts) {
            if (suppressedActiveStyleJump(draft.scoreTag(), selectedStyleTagIds)) {
                continue;
            }
            Map<String, Object> row = draft.row();
            segmentRows.add(row);
            compensationTotal += listSize(row.get("compensations"));
            if (!"DISMISSED".equalsIgnoreCase(String.valueOf(row.get("status")))) {
                ruleScores.merge(
                        String.valueOf(row.getOrDefault("rule", "")),
                        effectiveScore((Map<String, Object>) row.get("evidence"), row.get("score")),
                        Math::max
                );
            }
        }

        segmentRows.sort((left, right) -> {
            int groupDelta = cardGroupWeight(String.valueOf(left.get("scope")), String.valueOf(left.get("displayMode")))
                    - cardGroupWeight(String.valueOf(right.get("scope")), String.valueOf(right.get("displayMode")));
            if (groupDelta != 0) {
                return groupDelta;
            }
            int severityDelta = severityWeight(String.valueOf(right.get("severity")))
                    - severityWeight(String.valueOf(left.get("severity")));
            if (severityDelta != 0) {
                return severityDelta;
            }
            double leftEffectiveScore = effectiveScore((Map<String, Object>) left.get("evidence"), left.get("score"));
            double rightEffectiveScore = effectiveScore((Map<String, Object>) right.get("evidence"), right.get("score"));
            int scoreDelta = Double.compare(rightEffectiveScore, leftEffectiveScore);
            if (scoreDelta != 0) {
                return scoreDelta;
            }
            return ruleWeight(String.valueOf(right.get("rule"))) - ruleWeight(String.valueOf(left.get("rule")));
        });

        double overall = RiskScoreCalculator.overallScore(totalTextLength, scoreSegments);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("overallScore", overall);
        resp.put("ruleScores", ruleScores);
        resp.put("segments", segmentRows);
        resp.put("compensationTotal", compensationTotal);
        return resp;
    }

    static String displayModeOf(String scope, String severity) {
        return displayModeOf(scope, severity, Map.of());
    }

    static String displayModeOf(String scope, String severity, Map<String, Object> evidence) {
        if ("SENTENCE".equalsIgnoreCase(scope)
                && Boolean.parseBoolean(String.valueOf(evidence.getOrDefault("inlinePreferred", false)))) {
            return "INLINE";
        }
        if ("SENTENCE".equalsIgnoreCase(scope) && Set.of("HIGH", "MID").contains(String.valueOf(severity).toUpperCase())) {
            return "INLINE";
        }
        return "CARD_ONLY";
    }

    private static boolean suppressedActiveStyleJump(RiskScoreCalculator.TagScore tag,
                                                     Set<String> selectedStyleTagIds) {
        return "STYLE_JUMP".equalsIgnoreCase(tag.ruleCode())
                && !"DISMISSED".equalsIgnoreCase(tag.status())
                && !selectedStyleTagIds.contains(tag.tagId());
    }

    private static Map<String, Object> parseEvidence(String evidenceJson, String ruleCode) {
        Map<String, Object> evidence;
        try {
            ObjectMapper mapper = Json.mapper() == null ? FALLBACK_MAPPER : Json.mapper();
            evidence = mapper.readValue(evidenceJson == null ? "{}" : evidenceJson, MAP_REF);
        } catch (Exception e) {
            evidence = Map.of();
        }
        if (!"STYLE_JUMP".equalsIgnoreCase(ruleCode)) {
            return evidence;
        }
        return normalizeStyleJumpEvidence(evidence);
    }

    private static List<Map<String, Object>> compensationsOf(Map<String, Object> evidence) {
        if (!(evidence.get("compensations") instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .filter(item -> item instanceof Map<?, ?>)
                .map(item -> {
                    Map<String, Object> compensation = new LinkedHashMap<>();
                    ((Map<?, ?>) item).forEach((key, value) -> compensation.put(String.valueOf(key), value));
                    return compensation;
                })
                .toList();
    }

    private static double effectiveScore(Map<String, Object> evidence, Object rawScore) {
        java.math.BigDecimal score = rawScore instanceof Number number ? java.math.BigDecimal.valueOf(number.doubleValue()) : null;
        return RiskScoreCalculator.effectiveScore(score, evidence);
    }

    private static int listSize(Object value) {
        return value instanceof List<?> list ? list.size() : 0;
    }

    private static Map<String, Object> normalizeStyleJumpEvidence(Map<String, Object> evidence) {
        Map<String, Object> normalized = new LinkedHashMap<>();
        copyIfPresent(evidence, normalized, "scope");
        copyIfPresent(evidence, normalized, "effectiveScore");
        copyIfPresent(evidence, normalized, "compensations");
        copyIfPresent(evidence, normalized, "windowStart");
        copyIfPresent(evidence, normalized, "windowEnd");
        copyIfPresent(evidence, normalized, "pairIndex");
        copyIfPresent(evidence, normalized, "confidence");
        copyIfPresent(evidence, normalized, "heuristicScore");
        copyIfPresent(evidence, normalized, "aiScore");
        copyIfPresent(evidence, normalized, "aiMode");
        copyIfPresent(evidence, normalized, "thresholdProfile");
        copyIfPresent(evidence, normalized, "scoreThreshold");
        copyIfPresent(evidence, normalized, "heuristicThreshold");
        copyIfPresent(evidence, normalized, "aiThreshold");
        copyIfPresent(evidence, normalized, "minSignalCount");
        copyIfPresent(evidence, normalized, "activeSignalThreshold");

        String dominantDiff = localizeStyleDominantDiff(String.valueOf(evidence.getOrDefault("dominantDiff", "")));
        if (!dominantDiff.isBlank()) {
            normalized.put("dominantDiff", dominantDiff);
        }

        Object reasons = evidence.get("reasons");
        if (reasons instanceof List<?> list) {
            List<String> localized = list.stream()
                    .map(String::valueOf)
                    .map(TeacherRiskOverviewMapper::localizeStyleReasonText)
                    .filter(reason -> !reason.isBlank())
                    .distinct()
                    .toList();
            if (!localized.isEmpty()) {
                normalized.put("reasons", localized);
            }
        } else {
            String reasonText = String.valueOf(evidence.getOrDefault("reasons", ""));
            if (!reasonText.isBlank()) {
                List<String> localized = java.util.Arrays.stream(reasonText.split("\\s*\\|\\s*|[,，、]"))
                        .map(String::trim)
                        .filter(part -> !part.isBlank())
                        .map(TeacherRiskOverviewMapper::localizeStyleReasonText)
                        .filter(reason -> !reason.isBlank())
                        .distinct()
                        .toList();
                if (!localized.isEmpty()) {
                    normalized.put("reasons", localized);
                }
            }
        }
        return normalized;
    }

    private static void copyIfPresent(Map<String, Object> source, Map<String, Object> target, String key) {
        if (source.containsKey(key)) {
            target.put(key, source.get(key));
        }
    }

    private static String localizeStyleDominantDiff(String raw) {
        String normalized = raw == null ? "" : raw.trim();
        if (normalized.isBlank()) {
            return "";
        }
        String lowered = normalized.toLowerCase(java.util.Locale.ROOT);
        if (containsAny(lowered, "topic")) {
            return "主题切换";
        }
        if (containsAny(lowered, "structure", "list", "outline")) {
            return "结构与组织方式";
        }
        if (containsAny(lowered, "rhythm")) {
            return "句式节奏";
        }
        if (containsAny(lowered, "punctuation")) {
            return "标点密度";
        }
        if (containsAny(lowered, "length", "density")) {
            return "句长与展开密度";
        }
        if (containsAny(lowered, "script", "symbol")) {
            return "字符与符号使用";
        }
        return isAsciiOnly(normalized) ? "风格差异" : normalized;
    }

    private static String localizeStyleReasonText(String raw) {
        String normalized = raw == null ? "" : raw.trim();
        if (normalized.isBlank()) {
            return "";
        }
        String lowered = normalized.toLowerCase(java.util.Locale.ROOT);
        if (containsAny(lowered, "style_judge_unavailable", "style_judge_fallback_or_unavailable", "fallback")) {
            return "风格判定服务未提供稳定依据";
        }
        if (containsAny(lowered, "weak style evidence")) {
            return "风格证据不足";
        }
        if (containsAny(lowered, "style discontinuity")) {
            return "相邻段落写法不连贯";
        }
        if (containsAny(lowered, "length contrast", "sentence-length")) {
            return "句长与展开密度差异明显";
        }
        if (containsAny(lowered, "punctuation contrast", "punctuation-density")) {
            return "标点密度差异明显";
        }
        if (containsAny(lowered, "sentence-rhythm", "rhythm")) {
            return "句式节奏差异明显";
        }
        if (containsAny(lowered, "discourse-marker", "connector")) {
            return "连接词与衔接方式差异明显";
        }
        if (containsAny(lowered, "script-and-symbol", "script ratio", "symbol ratio")) {
            return "字符与符号使用差异明显";
        }
        if (containsAny(lowered, "no stable multi-feature style anomaly")) {
            return "未形成稳定的多特征风格异常";
        }
        return isAsciiOnly(normalized) ? "风格差异线索" : normalized;
    }

    private static boolean containsAny(String text, String... parts) {
        for (String part : parts) {
            if (text.contains(part)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAsciiOnly(String text) {
        return text.chars().allMatch(ch -> ch >= 0 && ch < 128);
    }

    private static int cardGroupWeight(String scope, String displayMode) {
        if ("INLINE".equalsIgnoreCase(displayMode)) {
            return 0;
        }
        if ("SENTENCE".equalsIgnoreCase(scope)) {
            return 1;
        }
        return 2;
    }

    private static int severityWeight(String severity) {
        return switch (String.valueOf(severity).toUpperCase()) {
            case "HIGH" -> 3;
            case "MID" -> 2;
            default -> 1;
        };
    }

    private static int ruleWeight(String ruleCode) {
        return switch (ruleCode) {
            case "DECLARATION_MISMATCH" -> 6;
            case "STYLE_JUMP" -> 5;
            case "UNSOURCED_LARGE" -> 4;
            case "BURST_INSERT" -> 3;
            case "VERSION_JUMP" -> 2;
            case "DEADLINE_RUSH" -> 1;
            default -> 0;
        };
    }

    private record SegmentRowDraft(Map<String, Object> row, RiskScoreCalculator.TagScore scoreTag) {}
}
