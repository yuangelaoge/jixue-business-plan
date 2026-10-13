package com.jixue.backend.analysis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.jixue.backend.common.Json;
import com.jixue.backend.common.SourceLinkCoverage;
import com.jixue.backend.domain.AiCallLogEntity;
import com.jixue.backend.domain.DeclarationEntity;
import com.jixue.backend.domain.RiskSegmentEntity;
import com.jixue.backend.domain.RiskTagEntity;
import com.jixue.backend.domain.SourceLinkEntity;
import com.jixue.backend.repo.Repos.RiskSegmentRepo;
import com.jixue.backend.repo.Repos.RiskTagRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class RiskMergeService {

    private static final double MID_THRESHOLD = 0.50D;
    private static final double STYLE_JUMP_MID_THRESHOLD = 0.40D;
    private static final double HIGH_THRESHOLD = 0.85D;
    private static final double MID_CAP_AFTER_COMPENSATION = HIGH_THRESHOLD - 0.01D;

    public record MergedRiskTag(
            String ruleCode,
            double rawScore,
            double effectiveScore,
            String severity,
            Map<String, Object> evidence,
            List<Map<String, Object>> compensations,
            LocalDateTime suspiciousFrom,
            LocalDateTime suspiciousTo
    ) {}

    public record MergedRiskSegment(
            Long id,
            int startPos,
            int endPos,
            String excerptText,
            List<MergedRiskTag> tags
    ) {}

    private static final TypeReference<Map<String, Object>> MAP_REF = new TypeReference<>() {};

    private final RiskSegmentRepo riskSegmentRepo;
    private final RiskTagRepo riskTagRepo;

    public RiskMergeService(RiskSegmentRepo riskSegmentRepo, RiskTagRepo riskTagRepo) {
        this.riskSegmentRepo = riskSegmentRepo;
        this.riskTagRepo = riskTagRepo;
    }

    public List<MergedRiskSegment> merge(BundleAssembler.SubmissionBundle bundle, List<RuleEngine.RiskCandidate> candidates) {
        if (candidates.isEmpty()) {
            return List.of();
        }

        Map<String, List<RuleEngine.RiskCandidate>> grouped = new LinkedHashMap<>();
        for (RuleEngine.RiskCandidate candidate : candidates) {
            grouped.computeIfAbsent(groupKey(candidate), key -> new ArrayList<>()).add(candidate);
        }

        List<MergedRiskSegment> merged = new ArrayList<>();
        for (List<RuleEngine.RiskCandidate> group : grouped.values()) {
            int start = group.stream().mapToInt(RuleEngine.RiskCandidate::startPos).min().orElse(0);
            int end = group.stream().mapToInt(RuleEngine.RiskCandidate::endPos).max().orElse(start);
            Map<String, RuleEngine.RiskCandidate> bestByRule = new LinkedHashMap<>();
            for (RuleEngine.RiskCandidate candidate : group) {
                RuleEngine.RiskCandidate existing = bestByRule.get(candidate.ruleCode());
                if (existing == null || candidate.rawScore() > existing.rawScore()) {
                    bestByRule.put(candidate.ruleCode(), candidate);
                }
            }

            List<MergedRiskTag> tags = bestByRule.values().stream()
                    .map(candidate -> applyCompensation(bundle, start, end, candidate))
                    .sorted(Comparator.comparingInt((MergedRiskTag tag) -> ruleWeight(tag.ruleCode()))
                            .reversed()
                            .thenComparing(Comparator.comparingDouble(MergedRiskTag::effectiveScore).reversed()))
                    .toList();

            merged.add(new MergedRiskSegment(
                    null,
                    start,
                    end,
                    excerpt(bundle.finalText(), start, end),
                    tags
            ));
        }

        merged.sort(Comparator.comparingInt((MergedRiskSegment segment) -> {
                    MergedRiskTag tag = segment.tags().isEmpty() ? null : segment.tags().get(0);
                    return tag == null ? 0 : ruleWeight(tag.ruleCode());
                }).reversed()
                .thenComparing(Comparator.comparingDouble(
                        (MergedRiskSegment segment) -> segment.tags().isEmpty() ? 0D : segment.tags().get(0).effectiveScore()
                ).reversed()));
        return merged;
    }

    @Transactional
    public List<MergedRiskSegment> replaceSubmissionRisks(Long submissionId, List<MergedRiskSegment> merged) {
        List<RiskSegmentEntity> existing = riskSegmentRepo.findBySubmissionId(submissionId);
        List<Long> segmentIds = existing.stream().map(RiskSegmentEntity::getId).toList();
        if (!segmentIds.isEmpty()) {
            riskTagRepo.deleteBySegmentIdIn(segmentIds);
        }
        riskSegmentRepo.deleteBySubmissionId(submissionId);

        List<MergedRiskSegment> persisted = new ArrayList<>();
        for (MergedRiskSegment segment : merged) {
            RiskSegmentEntity entity = new RiskSegmentEntity();
            entity.setSubmissionId(submissionId);
            entity.setStartPos(segment.startPos());
            entity.setEndPos(segment.endPos());
            entity.setExcerptText(segment.excerptText());
            entity = riskSegmentRepo.save(entity);

            List<MergedRiskTag> tags = new ArrayList<>();
            for (MergedRiskTag tag : segment.tags()) {
                RiskTagEntity riskTag = new RiskTagEntity();
                riskTag.setSegmentId(entity.getId());
                riskTag.setRuleCode(tag.ruleCode());
                riskTag.setScore(BigDecimal.valueOf(tag.rawScore()));
                riskTag.setSeverity(tag.severity());
                riskTag.setEvidenceJson(Json.toStr(buildEvidence(tag)));
                riskTag = riskTagRepo.save(riskTag);
                tags.add(tag);
            }
            persisted.add(new MergedRiskSegment(entity.getId(), entity.getStartPos(), entity.getEndPos(), entity.getExcerptText(), tags));
        }
        return persisted;
    }

    @Transactional
    public void reapplyCompensation(BundleAssembler.SubmissionBundle bundle) {
        List<RiskSegmentEntity> segments = riskSegmentRepo.findBySubmissionId(bundle.submission().getId());
        if (segments.isEmpty()) {
            return;
        }
        for (RiskSegmentEntity segment : segments) {
            List<RiskTagEntity> tags = riskTagRepo.findBySegmentId(segment.getId());
            for (RiskTagEntity tag : tags) {
                Map<String, Object> evidence = Json.from(tag.getEvidenceJson() == null ? "{}" : tag.getEvidenceJson(), MAP_REF);
                RuleEngine.RiskCandidate candidate = new RuleEngine.RiskCandidate(
                        tag.getRuleCode(),
                        tag.getScore() == null ? 0D : tag.getScore().doubleValue(),
                        segment.getStartPos() == null ? 0 : segment.getStartPos(),
                        segment.getEndPos() == null ? 0 : segment.getEndPos(),
                        evidence,
                        parseTime(evidence.get("windowStart")),
                        parseTime(evidence.get("windowEnd"))
                );
                MergedRiskTag mergedTag = applyCompensation(bundle,
                        segment.getStartPos() == null ? 0 : segment.getStartPos(),
                        segment.getEndPos() == null ? 0 : segment.getEndPos(),
                        candidate);
                tag.setSeverity(mergedTag.severity());
                tag.setEvidenceJson(Json.toStr(buildEvidence(mergedTag)));
                riskTagRepo.save(tag);
            }
        }
    }

    private MergedRiskTag applyCompensation(BundleAssembler.SubmissionBundle bundle,
                                            int segmentStart,
                                            int segmentEnd,
                                            RuleEngine.RiskCandidate candidate) {
        List<Map<String, Object>> compensations = new ArrayList<>();
        String rawSeverity = severityOf(candidate.ruleCode(), candidate.rawScore());
        String severity = rawSeverity;
        double effectiveScore = candidate.rawScore();

        if (isPostEditHeavy(bundle, candidate)) {
            compensations.add(Map.of("key", "POST_EDIT_HEAVY", "delta", 1));
        }
        if (isAiPolishOnly(bundle, segmentStart, segmentEnd, candidate)) {
            compensations.add(Map.of("key", "AI_SCENE_POLISH_ONLY", "delta", 1));
        }
        if (isDeclaredConsistent(bundle, candidate)) {
            compensations.add(Map.of("key", "DECLARED_CONSISTENT", "delta", 1));
        }

        if ("HIGH".equals(rawSeverity) && !compensations.isEmpty()) {
            severity = "MID";
            effectiveScore = Math.min(candidate.rawScore(), MID_CAP_AFTER_COMPENSATION);
        } else if ("MID".equals(rawSeverity) && compensations.size() >= 2) {
            severity = "LOW";
            effectiveScore = Math.min(candidate.rawScore(), lowCapAfterCompensation(candidate.ruleCode()));
        }

        Map<String, Object> evidence = new LinkedHashMap<>(candidate.evidence());
        evidence.put("scope", resolveScope(candidate.ruleCode(), evidence.get("scope")));
        evidence.put("effectiveScore", round3(effectiveScore));
        return new MergedRiskTag(
                candidate.ruleCode(),
                round3(candidate.rawScore()),
                round3(effectiveScore),
                severity,
                evidence,
                compensations,
                candidate.suspiciousFrom(),
                candidate.suspiciousTo()
        );
    }

    private Map<String, Object> buildEvidence(MergedRiskTag tag) {
        Map<String, Object> evidence = new LinkedHashMap<>(tag.evidence());
        evidence.put("effectiveScore", round3(tag.effectiveScore()));
        evidence.put("compensations", tag.compensations());
        if (tag.suspiciousFrom() != null) {
            evidence.put("windowStart", tag.suspiciousFrom().toString());
        }
        if (tag.suspiciousTo() != null) {
            evidence.put("windowEnd", tag.suspiciousTo().toString());
        }
        return evidence;
    }

    private boolean isPostEditHeavy(BundleAssembler.SubmissionBundle bundle, RuleEngine.RiskCandidate candidate) {
        if (!Set.of("BURST_INSERT", "VERSION_JUMP", "STYLE_JUMP").contains(candidate.ruleCode())) {
            return false;
        }
        LocalDateTime from = candidate.suspiciousTo();
        LocalDateTime to;
        if (from != null) {
            to = from.plusMinutes(30);
        } else {
            LocalDateTime baseline = bundle.submission().getSubmittedAt() != null
                    ? bundle.submission().getSubmittedAt()
                    : bundle.content().getUpdatedAt();
            if (baseline == null) {
                return false;
            }
            to = baseline;
            from = baseline.minusMinutes(30);
        }
        LocalDateTime windowStart = from;
        LocalDateTime windowEnd = to;
        int editedChars = bundle.events().stream()
                .filter(event -> "KEYSTROKE_BATCH".equals(event.type()))
                .filter(event -> within(event.ts(), windowStart, windowEnd))
                .mapToInt(event -> intValue(event.payload().get("charDelta")))
                .sum();
        return editedChars >= 150;
    }

    private boolean isAiPolishOnly(BundleAssembler.SubmissionBundle bundle,
                                   int segmentStart,
                                   int segmentEnd,
                                   RuleEngine.RiskCandidate candidate) {
        if (!Set.of("VERSION_JUMP", "STYLE_JUMP").contains(candidate.ruleCode())) {
            return false;
        }
        List<SourceLinkEntity> overlapping = bundle.sourceLinks().stream()
                .filter(link -> "AI".equalsIgnoreCase(link.getSourceType()))
                .filter(link -> overlap(segmentStart, segmentEnd, link))
                .toList();
        if (overlapping.isEmpty()) {
            return false;
        }
        List<AiCallLogEntity> calls = overlapping.stream()
                .map(link -> findAiCall(bundle.aiCalls(), link.getSourceRefId()))
                .filter(Objects::nonNull)
                .toList();
        if (calls.isEmpty()) {
            return false;
        }
        boolean allPolish = calls.stream().allMatch(call -> "POLISH".equalsIgnoreCase(call.getScene()));
        if (!allPolish) {
            return false;
        }
        Object similarity = candidate.evidence().get("similarity");
        return similarity == null || doubleValue(similarity) >= 0.6D;
    }

    private boolean isDeclaredConsistent(BundleAssembler.SubmissionBundle bundle, RuleEngine.RiskCandidate candidate) {
        String ruleCode = candidate.ruleCode();
        DeclarationEntity declaration = bundle.declaration();
        if (declaration == null || declaration.getUsedAi() == null || declaration.getUsedAi() != 1) {
            return false;
        }
        if ("UNSOURCED_LARGE".equals(ruleCode)) {
            if (!candidateUsesAiSource(candidate)) {
                return false;
            }
            int declaredRatio = declaration.getEstimateRatioPercent() == null ? 0 : declaration.getEstimateRatioPercent();
            int actualRatio = (int) Math.round(estimateAiRatio(bundle) * 100D);
            return declaredRatio >= actualRatio - 10;
        }
        if ("STYLE_JUMP".equals(ruleCode)) {
            List<String> scenes = parseScenes(declaration);
            return scenes.stream().anyMatch(scene -> Set.of("POLISH", "REWRITE", "SUMMARY").contains(scene.toUpperCase(Locale.ROOT)));
        }
        return false;
    }

    private boolean candidateUsesAiSource(RuleEngine.RiskCandidate candidate) {
        Object sourceTypes = candidate.evidence().get("sourceTypes");
        if (sourceTypes instanceof List<?> list) {
            return list.stream().anyMatch(type -> "AI".equalsIgnoreCase(String.valueOf(type)));
        }
        if (sourceTypes instanceof String value) {
            for (String part : value.split(",")) {
                if ("AI".equalsIgnoreCase(part.trim())) {
                    return true;
                }
            }
        }
        return false;
    }

    private List<String> parseScenes(DeclarationEntity declaration) {
        if (declaration.getScenesJson() == null || declaration.getScenesJson().isBlank()) {
            return List.of();
        }
        try {
            return Json.from(declaration.getScenesJson(), new TypeReference<List<String>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private double estimateAiRatio(BundleAssembler.SubmissionBundle bundle) {
        if (bundle.finalText().isBlank()) {
            return 0D;
        }
        int chars = SourceLinkCoverage.coveredLength(
                bundle.sourceLinks(),
                0,
                bundle.finalText().length(),
                link -> "AI".equalsIgnoreCase(link.getSourceType())
        );
        return Math.min(1D, chars * 1D / bundle.finalText().length());
    }

    private AiCallLogEntity findAiCall(List<AiCallLogEntity> calls, String sourceRefId) {
        if (sourceRefId == null) {
            return null;
        }
        return calls.stream()
                .filter(call -> sourceRefId.equals(String.valueOf(call.getId())))
                .findFirst()
                .orElse(null);
    }

    private boolean overlap(int segmentStart, int segmentEnd, SourceLinkEntity link) {
        int start = safeStart(link);
        int end = safeEnd(link, Integer.MAX_VALUE);
        return Math.max(segmentStart, start) < Math.min(segmentEnd, end);
    }

    private String excerpt(String text, int start, int end) {
        if (text == null || text.isBlank()) {
            return "";
        }
        int safeStart = Math.max(0, Math.min(start, text.length()));
        int safeEnd = Math.max(safeStart, Math.min(end, text.length()));
        String slice = text.substring(safeStart, safeEnd);
        return slice.length() <= 220 ? slice : slice.substring(0, 220);
    }

    private int ruleWeight(String ruleCode) {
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

    private String severityOf(String ruleCode, double score) {
        if (score >= HIGH_THRESHOLD) {
            return "HIGH";
        }
        if (score >= midThreshold(ruleCode)) {
            return "MID";
        }
        return "LOW";
    }

    private double midThreshold(String ruleCode) {
        if ("STYLE_JUMP".equalsIgnoreCase(ruleCode)) {
            return STYLE_JUMP_MID_THRESHOLD;
        }
        return MID_THRESHOLD;
    }

    private double lowCapAfterCompensation(String ruleCode) {
        return midThreshold(ruleCode) - 0.01D;
    }

    private boolean within(LocalDateTime value, LocalDateTime from, LocalDateTime to) {
        if (value == null) {
            return false;
        }
        if (from != null && value.isBefore(from)) {
            return false;
        }
        if (to != null && value.isAfter(to)) {
            return false;
        }
        return true;
    }

    private LocalDateTime parseTime(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDateTime.parse(String.valueOf(value));
        } catch (Exception e) {
            return null;
        }
    }

    private int safeStart(SourceLinkEntity link) {
        return Math.max(0, link.getStartPos() == null ? 0 : link.getStartPos());
    }

    private int safeEnd(SourceLinkEntity link, int maxLength) {
        int start = safeStart(link);
        int end = link.getEndPos() == null ? start : link.getEndPos();
        end = Math.max(start, end);
        return maxLength == Integer.MAX_VALUE ? end : Math.min(maxLength, end);
    }

    private int intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (Exception e) {
            return 0;
        }
    }

    private double doubleValue(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value == null) {
            return 0D;
        }
        try {
            return Double.parseDouble(String.valueOf(value));
        } catch (Exception e) {
            return 0D;
        }
    }

    private String groupKey(RuleEngine.RiskCandidate candidate) {
        return resolveScope(candidate.ruleCode(), candidate.evidence().get("scope"))
                + ":"
                + candidate.startPos()
                + ":"
                + candidate.endPos();
    }

    private String resolveScope(String ruleCode, Object scopeValue) {
        if ("GLOBAL".equalsIgnoreCase(String.valueOf(scopeValue))) {
            return "GLOBAL";
        }
        if (Set.of("DEADLINE_RUSH", "DECLARATION_MISMATCH").contains(ruleCode)) {
            return "GLOBAL";
        }
        return "SENTENCE";
    }

    private double round3(double value) {
        return Math.round(value * 1000D) / 1000D;
    }
}
