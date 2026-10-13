package com.jixue.backend.analysis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jixue.backend.ai.AiService;
import com.jixue.backend.common.BizException;
import com.jixue.backend.common.ErrorCode;
import com.jixue.backend.common.Json;
import com.jixue.backend.common.SourceLinkCoverage;
import com.jixue.backend.domain.AiCallLogEntity;
import com.jixue.backend.domain.SourceLinkEntity;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class RuleEngine {

    // 保留 UNSOURCED_LARGE 这个历史规则码，避免和既有报告/文档口径脱节；
    // 但当前实际语义已经不是“普通无来源正文”，而是“显式 AI / 合规外部粘贴内容后续人工改写不足”。
    private static final Set<String> UNSOURCED_LARGE_SOURCE_TYPES = Set.of("AI", "EXTERNAL");
    private static final Set<String> UNSOURCED_LARGE_STRICT_REWRITE_SCENES = Set.of("OUTLINE", "SUMMARY");
    private static final Set<String> EXPLICIT_SOURCE_TYPES = Set.of("AI", "SEARCH", "SELF", "EXTERNAL");
    private static final Set<String> VERSION_JUMP_FREE_REWRITE_SCENES = Set.of("POLISH", "REWRITE");
    private static final Set<String> VERSION_JUMP_REWRITE_REQUIRED_SCENES = Set.of("OUTLINE", "STRUCT", "SUMMARY");

    public record RiskCandidate(
            String ruleCode,
            double rawScore,
            int startPos,
            int endPos,
            Map<String, Object> evidence,
            LocalDateTime suspiciousFrom,
            LocalDateTime suspiciousTo
    ) {}

    private record VersionJumpSourceEvidence(
            double sourceCoverage,
            double nonAiSourceCoverage,
            double aiSourceCoverage,
            double qualifiedAiCoverage,
            double requiredModificationCoverage,
            double observedModificationCoverage,
            List<String> aiScenes
    ) {}

    private record AiRewriteAssessment(
            double modificationCoverage,
            double requiredCoverage,
            List<String> aiScenes
    ) {}

    private static final TypeReference<Map<String, Object>> MAP_REF = new TypeReference<>() {};
    private static final ObjectMapper FALLBACK_MAPPER = new ObjectMapper();

    private final AiService aiService;

    public RuleEngine(AiService aiService) {
        this.aiService = aiService;
    }

    public List<RiskCandidate> evaluate(BundleAssembler.SubmissionBundle bundle) {
        List<RiskCandidate> rows = new ArrayList<>();
        List<RiskCandidate> burstInsert = ruleBurstInsert(bundle);
        rows.addAll(burstInsert);
        rows.addAll(ruleDeadlineRush(bundle));
        rows.addAll(suppressVersionJumpOverlaps(ruleVersionJump(bundle), burstInsert));
        rows.addAll(ruleUnsourcedLarge(bundle));
        rows.addAll(ruleDeclarationMismatch(bundle));
        rows.addAll(ruleStyleJump(bundle));
        return rows;
    }

    // Keep the historical BURST_INSERT rule code for report compatibility.
    // Current semantics: only look at non-AI/non-paste/non-quote delta speed.
    // If eligible chars per minute is below threshold, do not report; otherwise report 0.8.
    private List<RiskCandidate> ruleBurstInsert(BundleAssembler.SubmissionBundle bundle) {
        List<RiskCandidate> rows = new ArrayList<>();
        List<BundleAssembler.VersionSnapshot> versions = bundle.versions();
        if (versions.isEmpty()) {
            return rows;
        }

        boolean legacyBurstConfig = isLegacyBurstInsertConfig(bundle);
        int winMin = intConfig(bundle, "BURST_INSERT", "winMin", 3);
        double charsPerMinuteTrig = doubleConfig(bundle, "BURST_INSERT", "charsPerMinute", 200D);
        int seedTextMax = Math.max(1, intConfig(bundle, "BURST_INSERT", "seedTextMax", 24));
        if (legacyBurstConfig) {
            charsPerMinuteTrig = Math.min(charsPerMinuteTrig, 200D);
        }

        BundleAssembler.VersionSnapshot first = versions.get(0);
        if (first.createdAt() != null) {
            LocalDateTime windowStart = bundle.submission().getCreatedAt();
            LocalDateTime fallbackStart = first.createdAt().minusMinutes(winMin);
            if (windowStart == null || windowStart.isBefore(fallbackStart)) {
                windowStart = fallbackStart;
            }

            int textDelta = Math.max(0, first.wordCount());
            if (textDelta > 0) {
                int keystrokeChars = keystrokeChars(bundle.events(), windowStart, first.createdAt());
                int excludedEventChars = nonManualInsertChars(bundle.events(), windowStart, first.createdAt());
                int manualTypedChars = Math.max(0, keystrokeChars - excludedEventChars);
                int legitInsertChars = explainedInsertChars(bundle.events(), windowStart, first.createdAt());
                int unexplained = Math.max(0, textDelta - manualTypedChars - legitInsertChars);
                long actionDurationMs = burstActionDurationMs(bundle.events(), windowStart, first.createdAt());
                TextDiffSupport.ChangedRange range = TextDiffSupport.changedRange("", first.text());
                addBurstInsertCandidate(
                        rows,
                        bundle,
                        windowStart,
                        first.createdAt(),
                        textDelta,
                        keystrokeChars,
                        excludedEventChars,
                        manualTypedChars,
                        legitInsertChars,
                        unexplained,
                        range,
                        "",
                        first.text(),
                        "EMPTY_DRAFT",
                        actionDurationMs,
                        charsPerMinuteTrig
                );
            }
        }

        for (int i = 0; i < versions.size() - 1; i++) {
            BundleAssembler.VersionSnapshot start = versions.get(i);
            if (start.createdAt() == null) {
                continue;
            }
            BundleAssembler.VersionSnapshot end = null;
            for (int j = i + 1; j < versions.size(); j++) {
                BundleAssembler.VersionSnapshot candidate = versions.get(j);
                if (candidate.createdAt() == null) {
                    continue;
                }
                long diffMinutes = Duration.between(start.createdAt(), candidate.createdAt()).toMinutes();
                if (diffMinutes <= winMin) {
                    end = candidate;
                } else {
                    break;
                }
            }
            if (end == null) {
                continue;
            }

            int textDelta = Math.max(0, end.wordCount() - start.wordCount());
            if (textDelta <= 0) {
                continue;
            }
            LocalDateTime eventWindowStart = burstSeedWindowStart(bundle, i, start, winMin, seedTextMax);
            int keystrokeChars = keystrokeChars(bundle.events(), eventWindowStart, end.createdAt());
            int excludedEventChars = nonManualInsertChars(bundle.events(), eventWindowStart, end.createdAt());
            int manualTypedChars = Math.max(0, keystrokeChars - excludedEventChars);
            int legitInsertChars = explainedInsertChars(bundle.events(), eventWindowStart, end.createdAt());
            int unexplained = Math.max(0, textDelta - manualTypedChars - legitInsertChars);
            long actionDurationMs = burstActionDurationMs(bundle.events(), eventWindowStart, end.createdAt());
            TextDiffSupport.ChangedRange range = TextDiffSupport.changedRange(start.text(), end.text());
            addBurstInsertCandidate(
                    rows,
                    bundle,
                    eventWindowStart,
                    end.createdAt(),
                    textDelta,
                    keystrokeChars,
                    excludedEventChars,
                    manualTypedChars,
                    legitInsertChars,
                    unexplained,
                    range,
                    start.text(),
                    end.text(),
                    null,
                    actionDurationMs,
                    charsPerMinuteTrig
            );
        }
        return dedupe(rows);
    }

    private List<RiskCandidate> ruleDeadlineRush(BundleAssembler.SubmissionBundle bundle) {
        // Teacher-requested revisions are allowed after the original deadline; do not flag that permission as misconduct.
        if (bundle.submission().getRevisionRound() != null && bundle.submission().getRevisionRound() > 0) {
            return List.of();
        }
        List<BundleAssembler.VersionSnapshot> versions = bundle.versions();
        if (versions.isEmpty() || bundle.task().getDeadlineAt() == null) {
            return List.of();
        }
        int finalWordCount = versions.get(versions.size() - 1).wordCount();
        if (finalWordCount <= 0) {
            return List.of();
        }
        double target = finalWordCount * 0.8D;
        LocalDateTime firstReach = versions.stream()
                .filter(version -> version.createdAt() != null && version.wordCount() >= target)
                .map(BundleAssembler.VersionSnapshot::createdAt)
                .findFirst()
                .orElse(null);
        if (firstReach == null) {
            return List.of();
        }
        double gapHours = Duration.between(firstReach, bundle.task().getDeadlineAt()).toMinutes() / 60D;
        if (gapHours >= 2D) {
            return List.of();
        }
        double score = Math.max(0D, Math.min(1D, (2D - gapHours) / 2D));
        return List.of(new RiskCandidate(
                "DEADLINE_RUSH",
                round3(score),
                0,
                bundle.finalText().length(),
                Map.of(
                        "firstReach80pct", firstReach.toString(),
                        "deadline", bundle.task().getDeadlineAt().toString(),
                        "gapHours", round2(gapHours)
                ),
                firstReach,
                bundle.task().getDeadlineAt()
        ));
    }

    // Keep the historical VERSION_JUMP rule code for report compatibility.
    // Current semantics: strong rewrite-dominant version jump remains reportable even when
    // manual rewrite evidence exists; compliant explicit sources still exempt it.
    // Scene-aware policy:
    // - POLISH / REWRITE: explicit AI overlap is explained directly
    // - OUTLINE / STRUCT / SUMMARY: explicit AI overlap must later be manually rewritten
    //   by at least the configured coverage before it counts as explained
    private List<RiskCandidate> ruleVersionJump(BundleAssembler.SubmissionBundle bundle) {
        List<RiskCandidate> rows = new ArrayList<>();
        List<BundleAssembler.VersionSnapshot> versions = bundle.versions();
        boolean legacyVersionConfig = isLegacyVersionJumpConfig(bundle);
        double distTrig = doubleConfig(bundle, "VERSION_JUMP", "distTrig", 0.4D);
        int changedLenTrig = intConfig(bundle, "VERSION_JUMP", "changedLen", intConfig(bundle, "VERSION_JUMP", "wordDelta", 200));
        double replaceRatioTrig = doubleConfig(bundle, "VERSION_JUMP", "replaceRatio", 0.45D);
        double rewriteEvidenceTrig = doubleConfig(bundle, "VERSION_JUMP", "rewriteEvidence", 0.35D);
        double sourceCoverageExempt = doubleConfig(bundle, "VERSION_JUMP", "sourceCoverageExempt", 0.85D);
        double aiRewriteRequiredCoverage = doubleConfig(bundle, "VERSION_JUMP", "aiRewriteRequiredCoverage", 0.4D);
        int durationMinMs = intConfig(bundle, "VERSION_JUMP", "durationMinMs", 30000);
        int durationMsPerChangedChar = intConfig(bundle, "VERSION_JUMP", "durationMsPerChangedChar", 250);
        int lookaheadVersions = Math.max(1, intConfig(bundle, "VERSION_JUMP", "lookaheadVersions", 3));
        int lookaheadMinutes = Math.max(1, intConfig(bundle, "VERSION_JUMP", "lookaheadMinutes", 15));
        double durationAssistFactor = clamp01(doubleConfig(bundle, "VERSION_JUMP", "durationAssistFactor", 0.25D));
        double intervalAssistFactor = clamp01(doubleConfig(bundle, "VERSION_JUMP", "intervalAssistFactor", 0.6D));
        double rewritePenaltyFactor = clamp01(doubleConfig(bundle, "VERSION_JUMP", "rewritePenaltyFactor", 0.7D));
        double scoreMin = clamp01(doubleConfig(bundle, "VERSION_JUMP", "scoreMin", 0.18D));
        if (legacyVersionConfig) {
            distTrig = Math.min(distTrig, 0.4D);
            changedLenTrig = Math.min(changedLenTrig, 200);
            replaceRatioTrig = Math.min(replaceRatioTrig, 0.45D);
            sourceCoverageExempt = Math.max(sourceCoverageExempt, 0.85D);
            lookaheadVersions = Math.max(lookaheadVersions, 3);
            lookaheadMinutes = Math.max(lookaheadMinutes, 15);
        }
        for (int i = 0; i < versions.size() - 1; i++) {
            BundleAssembler.VersionSnapshot prev = versions.get(i);
            int maxIndex = Math.min(versions.size() - 1, i + lookaheadVersions);
            for (int j = i + 1; j <= maxIndex; j++) {
                BundleAssembler.VersionSnapshot cur = versions.get(j);
                if (prev.createdAt() != null && cur.createdAt() != null) {
                    long diffMinutes = Duration.between(prev.createdAt(), cur.createdAt()).toMinutes();
                    if (diffMinutes > lookaheadMinutes) {
                        break;
                    }
                }
                RiskCandidate candidate = versionJumpCandidate(
                        bundle,
                        prev,
                        cur,
                        distTrig,
                        changedLenTrig,
                        replaceRatioTrig,
                        rewriteEvidenceTrig,
                        sourceCoverageExempt,
                        aiRewriteRequiredCoverage,
                        durationMinMs,
                        durationMsPerChangedChar,
                        durationAssistFactor,
                        lookaheadMinutes,
                        intervalAssistFactor,
                        rewritePenaltyFactor,
                        scoreMin
                );
                if (candidate != null) {
                    rows.add(candidate);
                }
            }
        }
        return dedupe(rows);
    }

    private List<RiskCandidate> ruleUnsourcedLarge(BundleAssembler.SubmissionBundle bundle) {
        String text = bundle.finalText();
        if (text.isBlank()) {
            return List.of();
        }
        int lenMin = intConfig(bundle, "UNSOURCED_LARGE", "lenMin", 120);
        // Keep the public config key unchanged, but interpret it as the default
        // minimum rewrite coverage required to clear a large AI span.
        double modificationThreshold = clamp01(doubleConfig(bundle, "UNSOURCED_LARGE", "keystrokeCoverage", 0.3D));
        double outlineSummaryRewriteThreshold = clamp01(
                doubleConfig(bundle, "UNSOURCED_LARGE", "outlineSummaryRewriteCoverage", 0.5D)
        );
        double actualInputMinRatio = clamp01(
                doubleConfig(bundle, "UNSOURCED_LARGE", "actualInputMinRatio", 0.35D)
        );
        double actualInputScoreFactor = clamp01(
                doubleConfig(bundle, "UNSOURCED_LARGE", "actualInputScoreFactor", 0.75D)
        );
        double manualEditFocusMin = clamp01(doubleConfig(bundle, "UNSOURCED_LARGE", "manualEditFocusMin", 0.6D));
        double actualInputRatio = actualInputRatio(bundle);
        double actualInputDeficit = unsourcedLargeActualInputDeficit(actualInputRatio, actualInputMinRatio);
        double actualInputScore = unsourcedLargeActualInputScore(actualInputDeficit, actualInputScoreFactor);
        List<RiskCandidate> rows = new ArrayList<>();
        for (SourcedSpanCandidate candidate : suspiciousSourceCandidates(bundle.sourceLinks(), text)) {
            int length = candidate.end() - candidate.start();
            if (length < lenMin) {
                continue;
            }
            double manualEditCoverage = bundle.versions().size() < 2
                    ? 0D
                    : manualEditCoverageForSpan(
                    bundle,
                    candidate.start(),
                    candidate.end(),
                    manualEditFocusMin
            );
            double aiRewriteCoverage = aiSourceRewriteCoverage(bundle, candidate);
            AiRewriteAssessment rewriteAssessment = aiRewriteAssessment(
                    bundle,
                    candidate,
                    modificationThreshold,
                    outlineSummaryRewriteThreshold,
                    manualEditFocusMin
            );
            double modificationCoverage = rewriteAssessment.modificationCoverage();
            double requiredCoverage = rewriteAssessment.requiredCoverage();
            double baseScore = clamp01(Math.min(1D, length / 500D) * (1D - modificationCoverage));
            if (modificationCoverage >= requiredCoverage) {
                continue;
            }

            Map<String, Object> evidence = new LinkedHashMap<>();
            evidence.put("length", length);
            evidence.put("manualEditCoverage", round2(manualEditCoverage));
            evidence.put("aiRewriteCoverage", round2(aiRewriteCoverage));
            evidence.put("modificationCoverage", round2(modificationCoverage));
            evidence.put("manualEditThreshold", round2(modificationThreshold));
            evidence.put("modificationThreshold", round2(requiredCoverage));
            evidence.put("manualEditFocusMin", round2(manualEditFocusMin));
            evidence.put("requiredModificationCoverage", round2(requiredCoverage));
            evidence.put("outlineSummaryRewriteThreshold", round2(outlineSummaryRewriteThreshold));
            evidence.put("sourceTypes", candidate.sourceTypes());
            evidence.put("aiScenes", rewriteAssessment.aiScenes());
            evidence.put("aiOnly", candidate.sourceTypes().stream().allMatch(type -> "AI".equalsIgnoreCase(type)));
            evidence.put("inlinePreferred", true);
            evidence.put("signalKind", "SOURCE_SPAN");
            evidence.put("baseScore", round2(baseScore));
            evidence.put("excerpt", clip(text.substring(candidate.start(), Math.min(candidate.end(), text.length())), 120));

            rows.add(new RiskCandidate(
                    "UNSOURCED_LARGE",
                    round3(baseScore),
                    candidate.start(),
                    candidate.end(),
                    evidence,
                    null,
                    bundle.submission().getSubmittedAt()
            ));
        }
        if (actualInputScore > 0D) {
            Map<String, Object> evidence = new LinkedHashMap<>();
            evidence.put("scope", "GLOBAL");
            evidence.put("signalKind", "ACTUAL_INPUT_RATIO");
            if (actualInputRatio >= 0D) {
                evidence.put("actualInputRatio", round2(actualInputRatio));
            }
            evidence.put("actualInputMinRatio", round2(actualInputMinRatio));
            evidence.put("actualInputDeficit", round2(actualInputDeficit));
            evidence.put("actualInputScoreFactor", round2(actualInputScoreFactor));
            evidence.put("actualInputScore", round2(actualInputScore));
            evidence.put("excerpt", clip(text, 120));
            rows.add(new RiskCandidate(
                    "UNSOURCED_LARGE",
                    round3(actualInputScore),
                    0,
                    text.length(),
                    evidence,
                    null,
                    bundle.submission().getSubmittedAt()
            ));
        }
        return dedupe(rows);
    }

    private double aiSourceRewriteCoverage(BundleAssembler.SubmissionBundle bundle,
                                           SourcedSpanCandidate candidate) {
        int weightedLength = 0;
        if (candidate.sourceTypes().isEmpty()) {
            return 0D;
        }

        double weightedRewrite = 0D;
        int textLength = bundle.finalText().length();
        for (SourceLinkEntity link : bundle.sourceLinks()) {
            if (!"AI".equalsIgnoreCase(normalizeSourceType(link))) {
                continue;
            }
            int overlapStart = Math.max(candidate.start(), safeStart(link));
            int overlapEnd = Math.min(candidate.end(), safeEnd(link, textLength));
            int overlapLength = Math.max(0, overlapEnd - overlapStart);
            if (overlapLength == 0) {
                continue;
            }
            weightedRewrite += aiTextRewriteCoverage(
                    bundle.finalText(),
                    link,
                    findAiCall(bundle.aiCalls(), link.getSourceRefId()),
                    overlapStart,
                    overlapEnd
            ) * overlapLength;
            weightedLength += overlapLength;
        }
        if (weightedLength == 0) {
            return 0D;
        }
        return clamp01(weightedRewrite / weightedLength);
    }

    private AiRewriteAssessment aiRewriteAssessment(BundleAssembler.SubmissionBundle bundle,
                                                    SourcedSpanCandidate candidate,
                                                    double defaultRequiredCoverage,
                                                    double outlineSummaryRequiredCoverage,
                                                    double manualEditFocusMin) {
        if (candidate.sourceTypes().isEmpty()) {
            return new AiRewriteAssessment(0D, defaultRequiredCoverage, List.of());
        }
        double weightedObserved = 0D;
        double weightedRequired = 0D;
        int weightedLength = 0;
        int textLength = bundle.finalText().length();
        LinkedHashSet<String> aiScenes = new LinkedHashSet<>();
        for (SourceLinkEntity link : bundle.sourceLinks()) {
            if (!isUnsourcedLargeSource(link)) {
                continue;
            }
            int overlapStart = Math.max(candidate.start(), safeStart(link));
            int overlapEnd = Math.min(candidate.end(), safeEnd(link, textLength));
            int overlapLength = Math.max(0, overlapEnd - overlapStart);
            if (overlapLength == 0) {
                continue;
            }
            String sourceType = normalizeSourceType(link);
            double requiredCoverage = defaultRequiredCoverage;
            double observedCoverage;
            double manualCoverage = bundle.versions().size() < 2
                    ? 0D
                    : manualEditCoverageForSpan(bundle, overlapStart, overlapEnd, manualEditFocusMin);
            if ("AI".equalsIgnoreCase(sourceType)) {
                AiCallLogEntity call = findAiCall(bundle.aiCalls(), link.getSourceRefId());
                String scene = normalizeScene(call == null ? null : call.getScene());
                if (scene.isBlank()) {
                    scene = "UNKNOWN";
                }
                aiScenes.add(scene);
                requiredCoverage = unsourcedLargeRequiredCoverage(
                        scene,
                        defaultRequiredCoverage,
                        outlineSummaryRequiredCoverage
                );
                double textRewriteCoverage = aiTextRewriteCoverage(bundle.finalText(), link, call, overlapStart, overlapEnd);
                observedCoverage = Math.max(manualCoverage, textRewriteCoverage);
            } else {
                observedCoverage = manualCoverage;
            }
            weightedObserved += observedCoverage * overlapLength;
            weightedRequired += requiredCoverage * overlapLength;
            weightedLength += overlapLength;
        }
        if (weightedLength == 0) {
            return new AiRewriteAssessment(0D, defaultRequiredCoverage, List.copyOf(aiScenes));
        }
        return new AiRewriteAssessment(
                clamp01(weightedObserved / weightedLength),
                clamp01(weightedRequired / weightedLength),
                List.copyOf(aiScenes)
        );
    }

    private double unsourcedLargeRequiredCoverage(String scene,
                                                  double defaultRequiredCoverage,
                                                  double outlineSummaryRequiredCoverage) {
        if (UNSOURCED_LARGE_STRICT_REWRITE_SCENES.contains(normalizeScene(scene))) {
            return outlineSummaryRequiredCoverage;
        }
        return defaultRequiredCoverage;
    }

    private double actualInputRatio(BundleAssembler.SubmissionBundle bundle) {
        if (bundle == null || bundle.finalText() == null || bundle.finalText().isBlank()) {
            return 0D;
        }
        if (!shouldEvaluateActualInputRatio(bundle)) {
            return -1D;
        }
        if (bundle.events() == null || bundle.events().isEmpty()) {
            return -1D;
        }
        return clamp01(manualEditChars(bundle.events(), null, null) * 1D / bundle.finalText().length());
    }

    private boolean shouldEvaluateActualInputRatio(BundleAssembler.SubmissionBundle bundle) {
        if (bundle == null) {
            return false;
        }
        boolean hasExplicitNonManualSource = bundle.sourceLinks() != null
                && bundle.sourceLinks().stream().anyMatch(link -> {
            String sourceType = normalizeSourceType(link);
            return safeEnd(link, Integer.MAX_VALUE) > safeStart(link)
                    && Set.of("AI", "SEARCH", "EXTERNAL").contains(sourceType);
        });
        if (hasExplicitNonManualSource) {
            return true;
        }
        return bundle.events() != null && nonManualInsertChars(bundle.events(), null, null) > 0;
    }

    private double unsourcedLargeActualInputDeficit(double actualInputRatio, double minRatio) {
        if (actualInputRatio < 0D || minRatio <= 0D) {
            return 0D;
        }
        if (actualInputRatio >= minRatio) {
            return 0D;
        }
        return clamp01((minRatio - actualInputRatio) / minRatio);
    }

    private double unsourcedLargeActualInputScore(double actualInputDeficit, double scoreFactor) {
        if (actualInputDeficit <= 0D || scoreFactor <= 0D) {
            return 0D;
        }
        return clamp01(actualInputDeficit * scoreFactor);
    }

    private List<RiskCandidate> ruleDeclarationMismatch(BundleAssembler.SubmissionBundle bundle) {
        Set<String> actualScenes = bundle.aiCalls().stream()
                .filter(call -> call.getInternal() == null || call.getInternal() == 0)
                .filter(call -> "DONE".equalsIgnoreCase(call.getStatus()))
                .map(AiCallLogEntity::getScene)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(HashSet::new));

        Set<String> declaredScenes = parseDeclaredScenes(bundle.declaration());
        Boolean usedClaim = bundle.declaration() == null || bundle.declaration().getUsedAi() == null
                ? null
                : bundle.declaration().getUsedAi() == 1;

        if (Boolean.FALSE.equals(usedClaim) && !actualScenes.isEmpty()) {
            return List.of(new RiskCandidate(
                    "DECLARATION_MISMATCH",
                    0.95D,
                    0,
                    bundle.finalText().length(),
                    Map.of(
                            "reason", "claim_none_but_called",
                            "actualScenes", String.join(", ", actualScenes)
                    ),
                    null,
                    bundle.submission().getSubmittedAt()
            ));
        }

        Set<String> missing = new HashSet<>(actualScenes);
        missing.removeAll(declaredScenes);
        if (!missing.isEmpty()) {
            double score = Math.min(0.9D, 0.3D + 0.2D * missing.size());
            return List.of(new RiskCandidate(
                    "DECLARATION_MISMATCH",
                    round3(score),
                    0,
                    bundle.finalText().length(),
                    Map.of(
                            "reason", "scene_underreport",
                            "missing", String.join(", ", missing),
                            "declared", String.join(", ", declaredScenes)
                    ),
                    null,
                    bundle.submission().getSubmittedAt()
            ));
        }

        double estimatedRatio = estimateAiRatio(bundle);
        Integer declaredRatio = bundle.declaration() == null ? null : bundle.declaration().getEstimateRatioPercent();
        double normalizedDeclaredRatio = declaredRatio == null
                ? 0D
                : Math.min(estimatedRatio, clamp01(declaredRatio / 100D));
        if (declaredRatio != null && estimatedRatio - normalizedDeclaredRatio > 0.3D) {
            return List.of(new RiskCandidate(
                    "DECLARATION_MISMATCH",
                    0.5D,
                    0,
                    bundle.finalText().length(),
                    Map.of(
                            "reason", "ratio_drift",
                            "estimatedRatio", round2(estimatedRatio * 100D),
                            "declaredRatio", declaredRatio,
                            "normalizedDeclaredRatio", round2(normalizedDeclaredRatio * 100D)
                    ),
                    null,
                    bundle.submission().getSubmittedAt()
            ));
        }

        return List.of();
    }

    private List<RiskCandidate> ruleStyleJump(BundleAssembler.SubmissionBundle bundle) {
        List<BundleAssembler.ParagraphSpan> paragraphs = bundle.paragraphs();
        if (paragraphs.size() < 2) {
            return List.of();
        }
        double scoreTrig = doubleConfig(bundle, "STYLE_JUMP", "scoreTrig", 0.38D);
        double heuristicTrig = doubleConfig(bundle, "STYLE_JUMP", "heuristicTrig", 0.30D);
        double aiTrig = doubleConfig(bundle, "STYLE_JUMP", "aiTrig", 0.30D);
        int minParagraphChars = intConfig(bundle, "STYLE_JUMP", "minParagraphChars", 36);
        int minSignalCount = intConfig(bundle, "STYLE_JUMP", "minSignalCount", 1);
        double activeSignalTrig = doubleConfig(bundle, "STYLE_JUMP", "signalDeltaMin", 0.18D);
        double sourceCoverageExempt = doubleConfig(bundle, "STYLE_JUMP", "sourceCoverageExempt", 0.85D);
        List<RiskCandidate> rows = new ArrayList<>();
        for (int i = 0; i < paragraphs.size() - 1; i++) {
            BundleAssembler.ParagraphSpan left = paragraphs.get(i);
            BundleAssembler.ParagraphSpan right = paragraphs.get(i + 1);
            StyleFeatures leftFeatures = styleFeatures(left.text());
            StyleFeatures rightFeatures = styleFeatures(right.text());
            StyleJumpThresholds thresholds = styleJumpThresholds(
                    left.text(),
                    right.text(),
                    scoreTrig,
                    heuristicTrig,
                    aiTrig,
                    minParagraphChars,
                    minSignalCount,
                    activeSignalTrig
            );
            if (shouldSkipStyleJump(bundle, left, right, leftFeatures, rightFeatures, thresholds.minParagraphChars(), sourceCoverageExempt)) {
                continue;
            }
            StyleJudge heuristic = heuristicStyleJudge(left, right, leftFeatures, rightFeatures, i, thresholds.activeSignalTrig());
            if (heuristic.signalCount() < thresholds.minSignalCount()) {
                continue;
            }
            if (heuristic.probDifferent() <= thresholds.heuristicTrig()) {
                continue;
            }
            StyleNarrative narrative = describeStyleJump(bundle, left, right, heuristic);
            if (!narrative.modelBacked()) {
                continue;
            }
            if (narrative.supportScore() <= thresholds.aiTrig()) {
                continue;
            }
            StyleJudge judge = combineStyleJudge(heuristic, narrative);
            if (judge.probDifferent() <= thresholds.scoreTrig()) {
                continue;
            }
            RiskCandidate current = new RiskCandidate(
                    "STYLE_JUMP",
                    round3(judge.probDifferent()),
                    left.start(),
                    right.end(),
                    Map.ofEntries(
                            Map.entry("pairIndex", i),
                            Map.entry("confidence", round3(judge.confidence())),
                            Map.entry("heuristicScore", round3(judge.heuristicScore())),
                            Map.entry("aiScore", round3(judge.aiScore())),
                            Map.entry("aiMode", narrative.mode()),
                            Map.entry("thresholdProfile", thresholds.profile()),
                            Map.entry("scoreThreshold", round3(thresholds.scoreTrig())),
                            Map.entry("heuristicThreshold", round3(thresholds.heuristicTrig())),
                            Map.entry("aiThreshold", round3(thresholds.aiTrig())),
                            Map.entry("minSignalCount", thresholds.minSignalCount()),
                            Map.entry("activeSignalThreshold", round3(thresholds.activeSignalTrig())),
                            Map.entry("thirdSelectionThreshold", round3(thresholds.thirdSelectionTrig())),
                            Map.entry("dominantDiff", clip(judge.dominantDiff(), 80)),
                            Map.entry("reasons", clip(String.join(" | ", judge.reasons()), 200))
                    ),
                    null,
                    bundle.submission().getSubmittedAt()
            );
            rows.add(current);
        }
        if (rows.isEmpty()) {
            return List.of();
        }
        rows.sort(Comparator.comparingDouble(RiskCandidate::rawScore).reversed()
                .thenComparingInt(RiskCandidate::startPos));
        List<RiskCandidate> selected = new ArrayList<>();
        for (RiskCandidate candidate : rows) {
            boolean overlaps = selected.stream().anyMatch(existing ->
                    Math.max(existing.startPos(), candidate.startPos()) < Math.min(existing.endPos(), candidate.endPos()));
            if (overlaps) {
                continue;
            }
            if (selected.size() >= 2) {
                double thirdSelectionTrig = doubleValue(candidate.evidence().get("thirdSelectionThreshold"));
                if (thirdSelectionTrig <= 0D) {
                    thirdSelectionTrig = 0.72D;
                }
                if (candidate.rawScore() < thirdSelectionTrig) {
                    continue;
                }
            }
            selected.add(candidate);
            if (selected.size() >= 3) {
                break;
            }
        }
        return selected;
    }

    private StyleJudge combineStyleJudge(StyleJudge heuristic, StyleNarrative narrative) {
        double agreementScore = Math.sqrt(clamp01(heuristic.probDifferent() * narrative.supportScore()));
        double blendedScore = clamp01(heuristic.probDifferent() * 0.6D + narrative.supportScore() * 0.4D);
        double agreementConfidence = Math.sqrt(clamp01(heuristic.confidence() * narrative.supportScore()));
        double blendedConfidence = clamp01(heuristic.confidence() * 0.65D + narrative.supportScore() * 0.35D);
        double combinedScore = round3(Math.max(agreementScore, blendedScore));
        double combinedConfidence = round3(Math.max(agreementConfidence, blendedConfidence));
        return new StyleJudge(
                combinedScore,
                combinedConfidence,
                heuristic.probDifferent(),
                narrative.supportScore(),
                narrative.dominantDiff(),
                narrative.reasons(),
                heuristic.signalCount()
        );
    }

    private StyleNarrative describeStyleJump(BundleAssembler.SubmissionBundle bundle,
                                             BundleAssembler.ParagraphSpan left,
                                             BundleAssembler.ParagraphSpan right,
                                             StyleJudge heuristic) {
        String prompt = """
                Compare the two passages only by authorial writing style, not by topic, argument quality, or normal section role changes.
                Treat title/body, body/conclusion, outline/list, quote, reference, and short transition differences as LOW unless there is a clear voice and syntax discontinuity.
                Return strict JSON:
                {"supportScore":0.0,"supportBand":"LOW|MEDIUM|HIGH","dominantDiff":"short phrase","reasons":["reason1","reason2"]}

                Use HIGH only when the style discontinuity is obvious.
                Use MEDIUM when the difference is real but not extreme.
                Use LOW when the difference is weak, explainable, or mostly topical.

                Heuristic clues:
                %s

                Passage A:
                %s

                Passage B:
                %s
                """.formatted(String.join("; ", heuristic.reasons()), left.text(), right.text());
        try {
            String raw = aiService.generateText(
                    new AiService.GenerateReq(
                            String.valueOf(bundle.submission().getId()),
                            "STYLE_JUDGE",
                            prompt,
                            null,
                            null
                    ),
                    true
            );
            Map<String, Object> obj = parseLooseJson(raw);
            String mode = styleNarrativeMode(obj);
            if (!"MODEL".equals(mode) && !"STRUCTURED".equals(mode)) {
                throw new BizException(ErrorCode.AI_UPSTREAM_FAIL, "风格判断未返回有效结构化结果，请稍后重试分析");
            }
            double supportScore = styleSupportScore(obj);
            String dominantDiff = localizeStyleDominantDiff(stringValue(firstPresent(
                    obj,
                    "dominantDiff",
                    "dominant_diff",
                    "styleDiff",
                    "style_diff",
                    "difference"
            )));
            List<String> reasons = styleNarrativeReasonValues(obj).stream()
                    .map(this::localizeStyleReasonText)
                    .filter(reason -> !reason.isBlank())
                    .distinct()
                    .toList();
            if (reasons.isEmpty()) {
                reasons = List.of("相邻段落写法不连贯");
            }
            if (dominantDiff.isBlank()) {
                dominantDiff = "风格差异";
            }
            return new StyleNarrative(supportScore, dominantDiff, reasons, mode);
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(ErrorCode.AI_UPSTREAM_FAIL, "风格判断服务不可用，请稍后重试分析");
        }
    }

    private StyleJudge heuristicStyleJudge(BundleAssembler.ParagraphSpan left,
                                           BundleAssembler.ParagraphSpan right,
                                           StyleFeatures leftFeatures,
                                           StyleFeatures rightFeatures,
                                           int pairIndex,
                                           double activeSignalTrig) {
        Map<String, Double> featureScores = new LinkedHashMap<>();
        featureScores.put("sentence_length_delta", scaledDelta(leftFeatures.averageSentenceLength(), rightFeatures.averageSentenceLength(), 28D));
        featureScores.put("sentence_variation_delta", scaledDelta(leftFeatures.sentenceLengthStd(), rightFeatures.sentenceLengthStd(), 18D));
        featureScores.put("punctuation_ratio_delta", scaledDelta(leftFeatures.punctuationRatio(), rightFeatures.punctuationRatio(), 0.08D));
        featureScores.put("connector_ratio_delta", scaledDelta(leftFeatures.connectorRatio(), rightFeatures.connectorRatio(), 0.025D));
        featureScores.put("script_ratio_delta", scaledDelta(leftFeatures.latinDigitRatio(), rightFeatures.latinDigitRatio(), 0.18D));

        List<Map.Entry<String, Double>> activeSignals = featureScores.entrySet().stream()
                .filter(entry -> entry.getValue() >= activeSignalTrig)
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .toList();
        int strongSignals = (int) activeSignals.stream().filter(entry -> entry.getValue() >= 0.6D).count();
        double strongestSignal = activeSignals.isEmpty() ? 0D : activeSignals.get(0).getValue();

        double weightedScore = 0D;
        double totalWeight = 0D;
        for (Map.Entry<String, Double> entry : featureScores.entrySet()) {
            double weight = styleFeatureWeight(entry.getKey());
            weightedScore += entry.getValue() * weight;
            totalWeight += weight;
        }
        double baseScore = totalWeight <= 0D ? 0D : weightedScore / totalWeight;
        double signalFactor;
        if (activeSignals.isEmpty()) {
            signalFactor = 0D;
        } else if (activeSignals.size() == 1) {
            signalFactor = strongestSignal >= 0.75D ? 0.95D : 0.8D;
        } else {
            signalFactor = Math.min(1D, 0.88D + strongSignals * 0.1D + Math.max(0, activeSignals.size() - 2) * 0.05D);
        }
        double delta = clamp01(baseScore * signalFactor);
        if (activeSignals.size() == 1) {
            delta = Math.max(delta, strongestSignal * 0.72D);
            delta = Math.min(delta, 0.68D);
        }

        List<String> reasons = activeSignals.stream()
                .limit(3)
                .map(entry -> styleFeatureReason(entry.getKey(), entry.getValue()))
                .toList();
        if (reasons.isEmpty()) {
            reasons = List.of("未形成稳定的多特征风格异常");
        }
        String dominantDiff = activeSignals.isEmpty()
                ? "句式与节奏"
                : styleFeatureLabel(activeSignals.get(0).getKey());

        double confidence = clamp01(Math.max(0.35D, delta * 0.75D + activeSignals.size() * 0.08D + strongSignals * 0.08D));
        return new StyleJudge(
                round3(delta),
                round3(confidence),
                round3(delta),
                0D,
                dominantDiff,
                reasons,
                activeSignals.size()
        );
    }

    private boolean shouldSkipStyleJump(BundleAssembler.SubmissionBundle bundle,
                                        BundleAssembler.ParagraphSpan left,
                                        BundleAssembler.ParagraphSpan right,
                                        StyleFeatures leftFeatures,
                                        StyleFeatures rightFeatures,
                                        int minParagraphChars,
                                        double sourceCoverageExempt) {
        if (leftFeatures.netChars() < minParagraphChars || rightFeatures.netChars() < minParagraphChars) {
            return true;
        }
        if (!leftFeatures.bodyLike() || !rightFeatures.bodyLike()) {
            return true;
        }
        double leftSourceCoverage = explicitSourceCoverage(bundle.sourceLinks(), left.start(), left.end());
        double rightSourceCoverage = explicitSourceCoverage(bundle.sourceLinks(), right.start(), right.end());
        return leftSourceCoverage >= sourceCoverageExempt || rightSourceCoverage >= sourceCoverageExempt;
    }

    private StyleJumpThresholds styleJumpThresholds(String leftText,
                                                    String rightText,
                                                    double scoreTrig,
                                                    double heuristicTrig,
                                                    double aiTrig,
                                                    int minParagraphChars,
                                                    int minSignalCount,
                                                    double activeSignalTrig) {
        if (!isMostlyCjkPair(leftText, rightText)) {
            return new StyleJumpThresholds(
                    round3(Math.min(scoreTrig, 0.38D)),
                    round3(Math.min(heuristicTrig, 0.30D)),
                    round3(Math.min(aiTrig, 0.30D)),
                    Math.max(1, Math.min(minParagraphChars, 42)),
                    Math.max(1, Math.min(minSignalCount, 1)),
                    round3(Math.min(activeSignalTrig, 0.22D)),
                    round3(0.74D),
                    "DEFAULT"
            );
        }
        return new StyleJumpThresholds(
                round3(Math.min(scoreTrig, 0.28D)),
                round3(Math.min(heuristicTrig, 0.22D)),
                round3(Math.min(aiTrig, 0.22D)),
                Math.max(1, Math.min(minParagraphChars, 24)),
                1,
                round3(Math.min(activeSignalTrig, 0.15D)),
                round3(0.68D),
                "CJK_RELAXED"
        );
    }

    private boolean isMostlyCjkPair(String leftText, String rightText) {
        return cjkRatio(leftText) >= 0.45D && cjkRatio(rightText) >= 0.45D;
    }

    private int keystrokeChars(List<BundleAssembler.EventRecord> events, LocalDateTime from, LocalDateTime to) {
        return events.stream()
                .filter(event -> "KEYSTROKE_BATCH".equals(event.type()))
                .filter(event -> within(event.ts(), from, to))
                .mapToInt(event -> intValue(event.payload().get("charDelta")))
                .sum();
    }

    private int explainedInsertChars(List<BundleAssembler.EventRecord> events, LocalDateTime from, LocalDateTime to) {
        return insertChars(events, Set.of("INSERT_FROM_SEARCH"), from, to)
                + explainedPastedChars(events, from, to);
    }

    private int nonManualInsertChars(List<BundleAssembler.EventRecord> events, LocalDateTime from, LocalDateTime to) {
        return insertChars(events, Set.of("INSERT_FROM_AI", "INSERT_FROM_SEARCH"), from, to)
                + pastedChars(events, from, to);
    }

    private int insertChars(List<BundleAssembler.EventRecord> events,
                            Set<String> eventTypes,
                            LocalDateTime from,
                            LocalDateTime to) {
        return events.stream()
                .filter(event -> eventTypes.contains(event.type()))
                .filter(event -> within(event.ts(), from, to))
                .mapToInt(event -> stringValue(event.payload().get("text")).length())
                .sum();
    }

    private void addBurstInsertCandidate(List<RiskCandidate> rows,
                                         BundleAssembler.SubmissionBundle bundle,
                                         LocalDateTime windowStart,
                                         LocalDateTime windowEnd,
                                         int textDelta,
                                         int keystrokeChars,
                                         int excludedEventChars,
                                         int manualTypedChars,
                                         int legitInsertChars,
                                         int unexplained,
                                         TextDiffSupport.ChangedRange range,
                                         String previousText,
                                         String currentText,
                                         String baseline,
                                         long actionDurationMs,
                                         double charsPerMinuteTrig) {
        int highlightEnd = burstInsertHighlightEnd(range, unexplained, currentText);
        double sourceCoverage = burstInsertExplainedSourceCoverage(bundle.sourceLinks(), range.start(), highlightEnd);
        int excludedSourceChars = burstInsertExcludedSourceChars(bundle.sourceLinks(), range.start(), highlightEnd);
        int excludedDeltaChars = Math.min(textDelta, Math.max(excludedEventChars, excludedSourceChars));
        int eligibleTextDelta = Math.max(0, textDelta - excludedDeltaChars);
        if (eligibleTextDelta <= 0) {
            return;
        }
        int observedInputChars = burstObservedInputChars(textDelta, manualTypedChars, legitInsertChars);
        double observedCharsPerMinute = charsPerMinute(observedInputChars, actionDurationMs);
        double eligibleCharsPerMinute = charsPerMinute(eligibleTextDelta, actionDurationMs);
        if (eligibleCharsPerMinute < charsPerMinuteTrig) {
            return;
        }
        double rawScore = 0.8D;

        Map<String, Object> evidence = new LinkedHashMap<>();
        if (windowStart != null) {
            evidence.put("windowStart", windowStart.toString());
        }
        if (windowEnd != null) {
            evidence.put("windowEnd", windowEnd.toString());
        }
        evidence.put("textDelta", textDelta);
        evidence.put("eligibleTextDelta", eligibleTextDelta);
        evidence.put("excludedDeltaChars", excludedDeltaChars);
        evidence.put("excludedEventChars", excludedEventChars);
        evidence.put("excludedSourceChars", excludedSourceChars);
        evidence.put("observedInputChars", observedInputChars);
        evidence.put("keystrokeChars", keystrokeChars);
        evidence.put("manualTypedChars", manualTypedChars);
        evidence.put("legitInsertChars", legitInsertChars);
        evidence.put("unexplainedChars", unexplained);
        evidence.put("actionDurationMs", actionDurationMs);
        evidence.put("charsPerMinute", round2(observedCharsPerMinute));
        evidence.put("eligibleCharsPerMinute", round2(eligibleCharsPerMinute));
        evidence.put("charsPerMinuteThreshold", round2(charsPerMinuteTrig));
        evidence.put("sourceCoverage", round3(sourceCoverage));
        evidence.put("scoreModel", "BINARY_CPM");
        if (baseline != null && !baseline.isBlank()) {
            evidence.put("baseline", baseline);
        }

        rows.add(new RiskCandidate(
                "BURST_INSERT",
                round3(rawScore),
                range.start(),
                highlightEnd,
                evidence,
                windowStart,
                windowEnd
        ));
    }

    private int burstObservedInputChars(int textDelta, int manualTypedChars, int legitInsertChars) {
        return Math.max(textDelta, Math.max(0, manualTypedChars) + Math.max(0, legitInsertChars));
    }

    private int burstInsertExcludedSourceChars(List<SourceLinkEntity> links, int start, int end) {
        return Math.min(Math.max(0, end - start), SourceLinkCoverage.coveredLength(links, start, end, this::isBurstInsertExcludedSource));
    }

    private LocalDateTime burstSeedWindowStart(BundleAssembler.SubmissionBundle bundle,
                                               int startIndex,
                                               BundleAssembler.VersionSnapshot start,
                                               int winMin,
                                               int seedTextMax) {
        if (start.createdAt() == null) {
            return null;
        }
        if (startIndex != 0 || start.wordCount() > seedTextMax) {
            return start.createdAt();
        }
        LocalDateTime windowStart = bundle.submission().getCreatedAt();
        LocalDateTime fallbackStart = start.createdAt().minusMinutes(winMin);
        if (windowStart == null || windowStart.isBefore(fallbackStart)) {
            windowStart = fallbackStart;
        }
        return windowStart == null || windowStart.isAfter(start.createdAt()) ? start.createdAt() : windowStart;
    }

    private int burstInsertHighlightEnd(TextDiffSupport.ChangedRange range, int unexplained, String currentText) {
        int textLength = stringValue(currentText).length();
        int maxAdded = Math.max(1, textLength - range.start());
        int suggestedEnd = range.start() + Math.min(unexplained, maxAdded);
        return Math.min(textLength, Math.max(range.end(), Math.max(range.start() + 1, suggestedEnd)));
    }

    private long keystrokeDurationMs(List<BundleAssembler.EventRecord> events, LocalDateTime from, LocalDateTime to) {
        return events.stream()
                .filter(event -> "KEYSTROKE_BATCH".equals(event.type()))
                .filter(event -> within(event.ts(), from, to))
                .mapToLong(event -> longValue(event.payload().get("durationMs")))
                .sum();
    }

    private long burstActionDurationMs(List<BundleAssembler.EventRecord> events, LocalDateTime from, LocalDateTime to) {
        long wallClockMs = positiveDurationMs(from, to);
        long keystrokeMs = keystrokeDurationMs(events, from, to);
        LocalDateTime firstAction = null;
        LocalDateTime lastAction = null;
        for (BundleAssembler.EventRecord event : events) {
            if (!within(event.ts(), from, to) || !isBurstActionEvent(event)) {
                continue;
            }
            if (firstAction == null || event.ts().isBefore(firstAction)) {
                firstAction = event.ts();
            }
            if (lastAction == null || event.ts().isAfter(lastAction)) {
                lastAction = event.ts();
            }
        }
        long eventSpanMs = positiveDurationMs(firstAction, lastAction);
        long observedMs = Math.max(keystrokeMs, eventSpanMs);
        if (wallClockMs > 0L && observedMs > 0L) {
            return Math.max(1000L, Math.min(wallClockMs, observedMs));
        }
        if (observedMs > 0L) {
            return Math.max(1000L, observedMs);
        }
        if (wallClockMs > 0L) {
            return Math.max(1000L, wallClockMs);
        }
        return 1000L;
    }

    private boolean isBurstActionEvent(BundleAssembler.EventRecord event) {
        if (event == null || event.type() == null) {
            return false;
        }
        return Set.of("KEYSTROKE_BATCH", "PASTE", "INSERT_FROM_AI", "INSERT_FROM_SEARCH").contains(event.type());
    }

    private long positiveDurationMs(LocalDateTime from, LocalDateTime to) {
        if (from == null || to == null || to.isBefore(from)) {
            return 0L;
        }
        return Math.max(0L, Duration.between(from, to).toMillis());
    }

    private double charsPerMinute(int chars, long durationMs) {
        if (chars <= 0) {
            return 0D;
        }
        if (durationMs <= 0L) {
            return chars;
        }
        return chars * 60000D / durationMs;
    }

    private double explicitSourceCoverage(List<SourceLinkEntity> links, int start, int end) {
        return SourceLinkCoverage.coverageRatio(links, start, end, this::isExplicitSource);
    }

    private double burstInsertExplainedSourceCoverage(List<SourceLinkEntity> links, int start, int end) {
        return SourceLinkCoverage.coverageRatio(links, start, end, this::isBurstInsertExplainedSource);
    }

    private boolean isExplicitSource(SourceLinkEntity link) {
        return EXPLICIT_SOURCE_TYPES.contains(normalizeSourceType(link));
    }

    private boolean isBurstInsertExplainedSource(SourceLinkEntity link) {
        String sourceType = normalizeSourceType(link);
        if (Set.of("SEARCH", "SELF").contains(sourceType)) {
            return true;
        }
        return "EXTERNAL".equals(sourceType) && isQuotedExternalSource(link);
    }

    private boolean isBurstInsertExcludedSource(SourceLinkEntity link) {
        return isExplicitSource(link);
    }

    private VersionJumpSourceEvidence versionJumpSourceEvidence(BundleAssembler.SubmissionBundle bundle,
                                                               int start,
                                                               int end,
                                                               double requiredModificationCoverage) {
        int spanLength = Math.max(0, end - start);
        if (spanLength == 0) {
            return new VersionJumpSourceEvidence(0D, 0D, 0D, 0D, requiredModificationCoverage, 0D, List.of());
        }

        List<int[]> explainedRanges = new ArrayList<>();
        List<int[]> nonAiRanges = new ArrayList<>();
        List<int[]> aiRanges = new ArrayList<>();
        List<int[]> qualifiedAiRanges = new ArrayList<>();
        LinkedHashSet<String> aiScenes = new LinkedHashSet<>();
        double weightedObservedModification = 0D;
        int weightedObservedLength = 0;
        int textLength = bundle.finalText().length();

        for (SourceLinkEntity link : bundle.sourceLinks()) {
            if (!isExplicitSource(link)) {
                continue;
            }
            int overlapStart = Math.max(start, safeStart(link));
            int overlapEnd = Math.min(end, safeEnd(link, textLength));
            int overlapLength = Math.max(0, overlapEnd - overlapStart);
            if (overlapLength == 0) {
                continue;
            }

            String sourceType = normalizeSourceType(link);
            if (!"AI".equals(sourceType)) {
                if (isVersionJumpExplainedNonAiSource(link)) {
                    int[] range = new int[]{overlapStart, overlapEnd};
                    nonAiRanges.add(range);
                    explainedRanges.add(range);
                }
                continue;
            }

            aiRanges.add(new int[]{overlapStart, overlapEnd});
            AiCallLogEntity call = findAiCall(bundle.aiCalls(), link.getSourceRefId());
            String scene = normalizeScene(call == null ? null : call.getScene());
            if (scene.isBlank()) {
                scene = "UNKNOWN";
            }
            aiScenes.add(scene);

            if (VERSION_JUMP_FREE_REWRITE_SCENES.contains(scene)) {
                int[] range = new int[]{overlapStart, overlapEnd};
                qualifiedAiRanges.add(range);
                explainedRanges.add(range);
                continue;
            }

            double observedModification = aiSpanModificationCoverage(bundle, link, call, overlapStart, overlapEnd);
            weightedObservedModification += observedModification * overlapLength;
            weightedObservedLength += overlapLength;
            if (observedModification >= requiredModificationCoverage) {
                int[] range = new int[]{overlapStart, overlapEnd};
                qualifiedAiRanges.add(range);
                explainedRanges.add(range);
            }
        }

        double sourceCoverage = clamp01(mergedRangeLength(explainedRanges) * 1D / spanLength);
        double nonAiSourceCoverage = clamp01(mergedRangeLength(nonAiRanges) * 1D / spanLength);
        double aiSourceCoverage = clamp01(mergedRangeLength(aiRanges) * 1D / spanLength);
        double qualifiedAiCoverage = clamp01(mergedRangeLength(qualifiedAiRanges) * 1D / spanLength);
        double observedModificationCoverage = weightedObservedLength == 0
                ? 0D
                : clamp01(weightedObservedModification / weightedObservedLength);
        return new VersionJumpSourceEvidence(
                sourceCoverage,
                nonAiSourceCoverage,
                aiSourceCoverage,
                qualifiedAiCoverage,
                requiredModificationCoverage,
                observedModificationCoverage,
                List.copyOf(aiScenes)
        );
    }

    private double aiSpanModificationCoverage(BundleAssembler.SubmissionBundle bundle,
                                              SourceLinkEntity link,
                                              AiCallLogEntity call,
                                              int overlapStart,
                                              int overlapEnd) {
        double manualCoverage = manualEditCoverageForSpan(bundle, overlapStart, overlapEnd);
        double textRewriteCoverage = aiTextRewriteCoverage(bundle.finalText(), link, call, overlapStart, overlapEnd);
        return Math.max(manualCoverage, textRewriteCoverage);
    }

    private double aiTextRewriteCoverage(String finalText,
                                         SourceLinkEntity link,
                                         AiCallLogEntity call,
                                         int overlapStart,
                                         int overlapEnd) {
        if (finalText == null || finalText.isEmpty()) {
            return 0D;
        }
        String sourceText = aiSourceTextForOverlap(link, call, overlapStart, overlapEnd);
        if (sourceText.isBlank()) {
            return 0D;
        }
        int safeStart = Math.max(0, Math.min(overlapStart, finalText.length()));
        int safeEnd = Math.max(safeStart, Math.min(overlapEnd, finalText.length()));
        if (safeEnd <= safeStart) {
            return 0D;
        }
        String currentText = finalText.substring(safeStart, safeEnd);
        return clamp01(TextDiffSupport.normalizedDistance(sourceText, currentText));
    }

    private String aiSourceTextForOverlap(SourceLinkEntity link,
                                          AiCallLogEntity call,
                                          int overlapStart,
                                          int overlapEnd) {
        String sourceText = stringValue(call == null ? null : call.getResponse());
        if (sourceText.isBlank()) {
            return "";
        }
        int linkStart = safeStart(link);
        int linkEnd = Math.max(linkStart, link.getEndPos() == null ? linkStart : link.getEndPos());
        int linkLength = Math.max(1, linkEnd - linkStart);
        int offsetStart = Math.max(0, overlapStart - linkStart);
        int offsetEnd = Math.max(offsetStart, overlapEnd - linkStart);
        double scale = sourceText.length() * 1D / linkLength;
        int sourceStart = Math.max(0, Math.min(sourceText.length(), (int) Math.floor(offsetStart * scale)));
        int sourceEnd = Math.max(sourceStart, Math.min(sourceText.length(), (int) Math.ceil(offsetEnd * scale)));
        if (sourceEnd <= sourceStart) {
            return "";
        }
        return sourceText.substring(sourceStart, sourceEnd);
    }

    private int mergedRangeLength(List<int[]> ranges) {
        if (ranges == null || ranges.isEmpty()) {
            return 0;
        }
        ranges.sort(Comparator.comparingInt(range -> range[0]));
        int covered = 0;
        int currentStart = ranges.get(0)[0];
        int currentEnd = ranges.get(0)[1];
        for (int i = 1; i < ranges.size(); i++) {
            int[] range = ranges.get(i);
            if (range[0] > currentEnd) {
                covered += currentEnd - currentStart;
                currentStart = range[0];
                currentEnd = range[1];
                continue;
            }
            currentEnd = Math.max(currentEnd, range[1]);
        }
        covered += currentEnd - currentStart;
        return covered;
    }

    private List<RiskCandidate> suppressVersionJumpOverlaps(List<RiskCandidate> versionJump,
                                                            List<RiskCandidate> burstInsert) {
        if (versionJump.isEmpty() || burstInsert.isEmpty()) {
            return versionJump;
        }
        List<RiskCandidate> kept = new ArrayList<>();
        for (RiskCandidate jump : versionJump) {
            boolean shadowed = burstInsert.stream().anyMatch(burst ->
                    rangesOverlap(jump.startPos(), jump.endPos(), burst.startPos(), burst.endPos())
                            && timeWindowsOverlap(jump, burst));
            if (!shadowed) {
                kept.add(jump);
            }
        }
        return kept;
    }

    private boolean rangesOverlap(int leftStart, int leftEnd, int rightStart, int rightEnd) {
        return Math.max(leftStart, rightStart) < Math.min(leftEnd, rightEnd);
    }

    private boolean timeWindowsOverlap(RiskCandidate left, RiskCandidate right) {
        if (left.suspiciousFrom() == null || left.suspiciousTo() == null
                || right.suspiciousFrom() == null || right.suspiciousTo() == null) {
            return true;
        }
        return left.suspiciousFrom().isBefore(right.suspiciousTo())
                && right.suspiciousFrom().isBefore(left.suspiciousTo());
    }

    private boolean within(LocalDateTime ts, LocalDateTime from, LocalDateTime to) {
        if (ts == null) {
            return false;
        }
        if (from != null && ts.isBefore(from)) {
            return false;
        }
        if (to != null && ts.isAfter(to)) {
            return false;
        }
        return true;
    }

    private double manualEditCoverageForSpan(BundleAssembler.SubmissionBundle bundle, int start, int end) {
        return manualEditCoverageForSpan(bundle, start, end, 0D);
    }

    private double manualEditCoverageForSpan(BundleAssembler.SubmissionBundle bundle,
                                             int start,
                                             int end,
                                             double focusedOverlapMin) {
        int spanLength = Math.max(0, end - start);
        if (spanLength == 0) {
            return 0D;
        }

        if (bundle.versions().size() < 2) {
            return Math.min(1D, manualEditChars(bundle.events(), null, null) * 1D / spanLength);
        }

        int editedChars = 0;
        BundleAssembler.VersionSnapshot first = bundle.versions().get(0);
        if (first.createdAt() != null) {
            TextDiffSupport.ChangedRange initialRange = TextDiffSupport.changedRange("", first.text());
            LocalDateTime from = bundle.submission().getCreatedAt();
            if (from == null || from.isAfter(first.createdAt())) {
                from = first.createdAt();
            }
            editedChars += manualEditCharsForOverlap(
                    bundle.events(),
                    start,
                    end,
                    initialRange,
                    from,
                    first.createdAt(),
                    focusedOverlapMin
            );
        }

        for (int i = 1; i < bundle.versions().size(); i++) {
            BundleAssembler.VersionSnapshot prev = bundle.versions().get(i - 1);
            BundleAssembler.VersionSnapshot cur = bundle.versions().get(i);
            if (prev.createdAt() != null && cur.createdAt() != null) {
                TextDiffSupport.ChangedRange changedRange = TextDiffSupport.changedRange(prev.text(), cur.text());
                editedChars += manualEditCharsForOverlap(
                        bundle.events(),
                        start,
                        end,
                        changedRange,
                        prev.createdAt(),
                        cur.createdAt(),
                        focusedOverlapMin
                );
            }
        }
        return Math.min(1D, editedChars * 1D / spanLength);
    }

    private double estimateAiRatio(BundleAssembler.SubmissionBundle bundle) {
        if (bundle.finalText().isEmpty()) {
            return 0D;
        }
        int aiChars = SourceLinkCoverage.coveredLength(
                bundle.sourceLinks(),
                0,
                bundle.finalText().length(),
                link -> "AI".equalsIgnoreCase(link.getSourceType())
        );
        return Math.min(1D, aiChars * 1D / bundle.finalText().length());
    }

    private int manualEditCharsForOverlap(List<BundleAssembler.EventRecord> events,
                                          int start,
                                          int end,
                                          TextDiffSupport.ChangedRange changedRange,
                                          LocalDateTime from,
                                          LocalDateTime to) {
        return manualEditCharsForOverlap(events, start, end, changedRange, from, to, 0D);
    }

    private int manualEditCharsForOverlap(List<BundleAssembler.EventRecord> events,
                                          int start,
                                          int end,
                                          TextDiffSupport.ChangedRange changedRange,
                                          LocalDateTime from,
                                          LocalDateTime to,
                                          double focusedOverlapMin) {
        int overlapStart = Math.max(start, changedRange.start());
        int overlapEnd = Math.min(end, changedRange.end());
        int overlapLen = Math.max(0, overlapEnd - overlapStart);
        if (overlapLen == 0) {
            return 0;
        }
        int changedRangeLen = Math.max(1, changedRange.end() - changedRange.start());
        double overlapShare = overlapLen * 1D / changedRangeLen;
        if (focusedOverlapMin > 0D && overlapShare < focusedOverlapMin) {
            return 0;
        }
        int weightedManualChars = (int) Math.round(manualEditChars(events, from, to) * (overlapLen * 1D / changedRangeLen));
        return Math.min(overlapLen, Math.max(0, weightedManualChars));
    }

    private int manualEditChars(List<BundleAssembler.EventRecord> events, LocalDateTime from, LocalDateTime to) {
        int keystrokeChars = keystrokeChars(events, from, to);
        int explicitInsertChars = nonManualInsertChars(events, from, to);
        return Math.max(0, keystrokeChars - explicitInsertChars);
    }

    private List<SourcedSpanCandidate> suspiciousSourceCandidates(List<SourceLinkEntity> links, String text) {
        int textLength = text == null ? 0 : text.length();
        List<SourceLinkEntity> relevantLinks = links.stream()
                .filter(this::isUnsourcedLargeRelevantSource)
                .sorted(Comparator.comparing(this::safeStart).thenComparing(link -> safeEnd(link, textLength)))
                .toList();
        if (relevantLinks.isEmpty()) {
            return List.of();
        }

        List<SourcedSpanCandidate> candidates = new ArrayList<>();
        int currentStart = -1;
        int currentEnd = -1;
        boolean currentSuspicious = false;
        LinkedHashSet<String> currentTypes = new LinkedHashSet<>();
        for (SourceLinkEntity link : relevantLinks) {
            int start = safeStart(link);
            int end = safeEnd(link, textLength);
            if (end <= start) {
                continue;
            }
            String sourceType = normalizeSourceType(link);
            boolean suspicious = isUnsourcedLargeSource(link);
            if (currentStart < 0) {
                currentStart = start;
                currentEnd = end;
                currentSuspicious = suspicious;
                currentTypes.add(sourceType);
                continue;
            }
            if (start <= currentEnd || shouldBridgeUnsourcedCluster(text, currentEnd, start)) {
                currentEnd = Math.max(currentEnd, end);
                currentSuspicious = currentSuspicious || suspicious;
                currentTypes.add(sourceType);
                continue;
            }
            if (currentSuspicious) {
                candidates.add(new SourcedSpanCandidate(currentStart, currentEnd, List.copyOf(currentTypes)));
            }
            currentStart = start;
            currentEnd = end;
            currentSuspicious = suspicious;
            currentTypes = new LinkedHashSet<>();
            currentTypes.add(sourceType);
        }
        if (currentStart >= 0 && currentSuspicious) {
            candidates.add(new SourcedSpanCandidate(currentStart, currentEnd, List.copyOf(currentTypes)));
        }
        return candidates;
    }

    private boolean isUnsourcedLargeRelevantSource(SourceLinkEntity link) {
        return isUnsourcedLargeSource(link);
    }

    private boolean isUnsourcedLargeSource(SourceLinkEntity link) {
        String sourceType = normalizeSourceType(link);
        if (sourceType.isBlank() || !UNSOURCED_LARGE_SOURCE_TYPES.contains(sourceType)) {
            return false;
        }
        if ("AI".equals(sourceType)) {
            return true;
        }
        return "EXTERNAL".equals(sourceType) && !isQuotedExternalSource(link);
    }

    private boolean shouldBridgeUnsourcedCluster(String text, int currentEnd, int nextStart) {
        if (text == null || nextStart <= currentEnd) {
            return true;
        }
        int gapLength = nextStart - currentEnd;
        if (gapLength > 12) {
            return false;
        }
        for (int i = currentEnd; i < nextStart && i < text.length(); i++) {
            char ch = text.charAt(i);
            if (!Character.isWhitespace(ch) && !isBridgePunctuation(ch)) {
                return false;
            }
        }
        return true;
    }

    private boolean isBridgePunctuation(char ch) {
        return switch (ch) {
            case ',', '.', '!', '?', ';', ':', '\'', '"', '(', ')', '[', ']', '{', '}', '-', '_', '/', '\\',
                    '，', '。', '！', '？', '；', '：', '、', '“', '”', '‘', '’', '（', '）', '《', '》', '【', '】' -> true;
            default -> Character.getType(ch) == Character.DASH_PUNCTUATION
                    || Character.getType(ch) == Character.START_PUNCTUATION
                    || Character.getType(ch) == Character.END_PUNCTUATION
                    || Character.getType(ch) == Character.OTHER_PUNCTUATION
                    || Character.getType(ch) == Character.CONNECTOR_PUNCTUATION;
        };
    }

    private boolean isVersionJumpExplainedNonAiSource(SourceLinkEntity link) {
        String sourceType = normalizeSourceType(link);
        if (Set.of("SEARCH", "SELF").contains(sourceType)) {
            return true;
        }
        return "EXTERNAL".equals(sourceType) && isQuotedExternalSource(link);
    }

    private boolean isQuotedExternalSource(SourceLinkEntity link) {
        return "EXTERNAL".equals(normalizeSourceType(link))
                && link != null
                && link.getUnsourced() != null
                && link.getUnsourced() == 1;
    }

    private AiCallLogEntity findAiCall(List<AiCallLogEntity> calls, String sourceRefId) {
        if (sourceRefId == null || calls == null || calls.isEmpty()) {
            return null;
        }
        return calls.stream()
                .filter(Objects::nonNull)
                .filter(call -> sourceRefId.equals(String.valueOf(call.getId())))
                .findFirst()
                .orElse(null);
    }

    private String normalizeScene(String scene) {
        if (scene == null) {
            return "";
        }
        return scene.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private String normalizeSourceType(SourceLinkEntity link) {
        if (link == null || link.getSourceType() == null) {
            return "";
        }
        return link.getSourceType().trim().toUpperCase(java.util.Locale.ROOT);
    }

    private double styleSupportScore(Map<String, Object> obj) {
        // A model score is evidence. Explanatory keywords must never manufacture a higher score.
        Object explicit = firstPresent(obj, "supportScore", "support_score");
        if (explicit != null) {
            return requireModelScore(explicit);
        }
        Object probability = firstPresent(obj, "probDifferent", "prob_different", "score", "styleScore", "style_score");
        if (probability != null) {
            return requireModelScore(probability);
        }
        String band = stringValue(firstPresent(obj, "supportBand", "support_band", "band"))
                .trim().toUpperCase(java.util.Locale.ROOT);
        return switch (band) {
            case "HIGH", "STRONG", "高" -> 0.85D;
            case "MEDIUM", "MID", "中" -> 0.65D;
            case "LOW", "WEAK", "低" -> 0.25D;
            default -> throw new BizException(ErrorCode.AI_UPSTREAM_FAIL, "风格判断缺少有效评分，请稍后重试分析");
        };
    }

    private double requireModelScore(Object value) {
        if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())
                || number.doubleValue() < 0D || number.doubleValue() > 1D) {
            throw new BizException(ErrorCode.AI_UPSTREAM_FAIL, "风格判断评分格式无效，请稍后重试分析");
        }
        return number.doubleValue();
    }

    private String styleNarrativeMode(Map<String, Object> obj) {
        if (obj == null || obj.isEmpty()) {
            return "UNAVAILABLE";
        }
        if (styleNarrativeLooksUnavailable(obj)) {
            return "FALLBACK";
        }
        if (hasAnyValue(obj, "supportScore", "support_score")
                || !stringValue(firstPresent(obj, "supportBand", "support_band", "band")).isBlank()) {
            return "MODEL";
        }
        if (hasAnyValue(obj, "probDifferent", "prob_different", "score", "styleScore", "style_score")
                || hasAnyValue(obj, "confidence", "conf")) {
            return "STRUCTURED";
        }
        return "UNAVAILABLE";
    }

    private Object firstPresent(Map<String, Object> obj, String... keys) {
        if (obj == null || obj.isEmpty() || keys == null) {
            return null;
        }
        for (String key : keys) {
            if (key == null || key.isBlank()) {
                continue;
            }
            if (obj.containsKey(key) && obj.get(key) != null) {
                return obj.get(key);
            }
        }
        return null;
    }

    private boolean hasAnyValue(Map<String, Object> obj, String... keys) {
        return firstPresent(obj, keys) != null;
    }

    private List<String> styleNarrativeReasonValues(Map<String, Object> obj) {
        Object reasonsValue = firstPresent(obj, "reasons", "reasonList", "reason", "analysis");
        if (reasonsValue instanceof List<?> list) {
            return list.stream()
                    .map(String::valueOf)
                    .map(String::trim)
                    .filter(reason -> !reason.isBlank())
                    .toList();
        }
        String reasonText = stringValue(reasonsValue).trim();
        if (reasonText.isBlank()) {
            return List.of();
        }
        return Arrays.stream(reasonText.split("[\\r\\n;；|]+"))
                .map(String::trim)
                .filter(reason -> !reason.isBlank())
                .toList();
    }

    private boolean styleNarrativeLooksUnavailable(Map<String, Object> obj) {
        String marker = (
                stringValue(firstPresent(obj, "mode", "status"))
                        + " "
                        + stringValue(firstPresent(obj, "dominantDiff", "dominant_diff"))
                        + " "
                        + String.join(" ", styleNarrativeReasonValues(obj))
        ).toLowerCase(java.util.Locale.ROOT);
        return containsAny(
                marker,
                "style_judge_unavailable",
                "style_judge_fallback_or_unavailable",
                "fallback",
                "unavailable"
        );
    }

    private Set<String> parseDeclaredScenes(com.jixue.backend.domain.DeclarationEntity declaration) {
        if (declaration == null || declaration.getScenesJson() == null || declaration.getScenesJson().isBlank()) {
            return Set.of();
        }
        try {
            List<String> scenes = Json.from(declaration.getScenesJson(), new TypeReference<List<String>>() {});
            return scenes == null ? Set.of() : new HashSet<>(scenes);
        } catch (Exception e) {
            return Set.of();
        }
    }

    private Map<String, Object> parseLooseJson(String raw) {
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        String trimmed = raw.trim();
        int start = trimmed.indexOf('{');
        int end = trimmed.lastIndexOf('}');
        if (start >= 0 && end > start) {
            trimmed = trimmed.substring(start, end + 1);
        }
        try {
            ObjectMapper mapper = Json.mapper() == null ? FALLBACK_MAPPER : Json.mapper();
            return mapper.readValue(trimmed, MAP_REF);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private int intConfig(BundleAssembler.SubmissionBundle bundle, String rule, String key, int defaultValue) {
        Map<String, Object> config = bundle.riskConfig().get(rule);
        if (config == null) {
            return defaultValue;
        }
        return config.get(key) instanceof Number number ? number.intValue() : defaultValue;
    }

    private double doubleConfig(BundleAssembler.SubmissionBundle bundle, String rule, String key, double defaultValue) {
        Map<String, Object> config = bundle.riskConfig().get(rule);
        if (config == null) {
            return defaultValue;
        }
        return config.get(key) instanceof Number number ? number.doubleValue() : defaultValue;
    }

    private boolean isLegacyBurstInsertConfig(BundleAssembler.SubmissionBundle bundle) {
        return isLegacyRuleConfig(
                bundle,
                "BURST_INSERT",
                "charsPerMinute",
                "seedTextMax"
        );
    }

    private boolean isLegacyVersionJumpConfig(BundleAssembler.SubmissionBundle bundle) {
        return isLegacyRuleConfig(
                bundle,
                "VERSION_JUMP",
                "intervalAssistFactor",
                "rewritePenaltyFactor",
                "scoreMin"
        );
    }

    private boolean isLegacyRuleConfig(BundleAssembler.SubmissionBundle bundle, String rule, String... modernKeys) {
        Map<String, Object> config = bundle.riskConfig().get(rule);
        if (config == null || config.isEmpty()) {
            return false;
        }
        for (String key : modernKeys) {
            if (config.containsKey(key)) {
                return false;
            }
        }
        return true;
    }

    private int safeStart(SourceLinkEntity link) {
        return Math.max(0, link.getStartPos() == null ? 0 : link.getStartPos());
    }

    private int safeEnd(SourceLinkEntity link, String text) {
        return safeEnd(link, text.length());
    }

    private int safeEnd(SourceLinkEntity link, int textLength) {
        return Math.min(textLength, Math.max(safeStart(link), link.getEndPos() == null ? safeStart(link) : link.getEndPos()));
    }

    private int pastedChars(List<BundleAssembler.EventRecord> events, LocalDateTime from, LocalDateTime to) {
        return events.stream()
                .filter(event -> "PASTE".equals(event.type()))
                .filter(event -> within(event.ts(), from, to))
                .filter(event -> !"BLOCKED".equalsIgnoreCase(stringValue(event.payload().get("fallback"))))
                .mapToInt(event -> intValue(event.payload().get("size")))
                .sum();
    }

    private int explainedPastedChars(List<BundleAssembler.EventRecord> events, LocalDateTime from, LocalDateTime to) {
        return events.stream()
                .filter(event -> "PASTE".equals(event.type()))
                .filter(event -> within(event.ts(), from, to))
                .filter(event -> !"BLOCKED".equalsIgnoreCase(stringValue(event.payload().get("fallback"))))
                .filter(this::isExplainedPasteEvent)
                .mapToInt(event -> intValue(event.payload().get("size")))
                .sum();
    }

    private boolean isExplainedPasteEvent(BundleAssembler.EventRecord event) {
        if (event == null || event.payload() == null) {
            return false;
        }
        if (Boolean.parseBoolean(String.valueOf(event.payload().get("tokenOk")))) {
            return true;
        }
        return "QUOTE".equalsIgnoreCase(stringValue(event.payload().get("fallback")));
    }

    private RiskCandidate versionJumpCandidate(BundleAssembler.SubmissionBundle bundle,
                                               BundleAssembler.VersionSnapshot prev,
                                               BundleAssembler.VersionSnapshot cur,
                                               double distTrig,
                                               int changedLenTrig,
                                               double replaceRatioTrig,
                                               double rewriteEvidenceTrig,
                                               double sourceCoverageExempt,
                                               double aiRewriteRequiredCoverage,
                                               int durationMinMs,
                                               int durationMsPerChangedChar,
                                               double durationAssistFactor,
                                               int lookaheadMinutes,
                                               double intervalAssistFactor,
                                               double rewritePenaltyFactor,
                                               double scoreMin) {
        double dist = TextDiffSupport.normalizedDistance(prev.text(), cur.text());
        int wordDelta = Math.abs(cur.wordCount() - prev.wordCount());
        TextDiffSupport.ChangedRange range = TextDiffSupport.changedRange(prev.text(), cur.text());
        int changedLen = Math.max(1, range.end() - range.start());
        if (dist < distTrig || changedLen < changedLenTrig) {
            return null;
        }

        int positiveNetCharDelta = Math.max(0, stringValue(cur.text()).length() - stringValue(prev.text()).length());
        double insertRatio = clamp01(positiveNetCharDelta * 1D / changedLen);
        double replaceRatio = clamp01(1D - insertRatio);
        if (replaceRatio < replaceRatioTrig) {
            return null;
        }

        int manualRewriteChars = 0;
        long keystrokeDurationMs = 0L;
        if (prev.createdAt() != null && cur.createdAt() != null) {
            manualRewriteChars = manualEditCharsForOverlap(bundle.events(), range.start(), range.end(), range, prev.createdAt(), cur.createdAt());
            keystrokeDurationMs = keystrokeDurationMs(bundle.events(), prev.createdAt(), cur.createdAt());
        }
        double manualRewriteCoverage = clamp01(manualRewriteChars * 1D / changedLen);
        double durationBaseline = Math.max(durationMinMs, changedLen * 1D * durationMsPerChangedChar);
        double durationCoverage = durationBaseline <= 0D ? 0D : clamp01(keystrokeDurationMs / durationBaseline);
        double rewriteEvidence = clamp01(manualRewriteCoverage + durationCoverage * durationAssistFactor * (1D - manualRewriteCoverage));
        VersionJumpSourceEvidence sourceEvidence = versionJumpSourceEvidence(
                bundle,
                range.start(),
                range.end(),
                aiRewriteRequiredCoverage
        );
        double sourceCoverage = sourceEvidence.sourceCoverage();
        if (sourceCoverage >= sourceCoverageExempt) {
            return null;
        }
        long versionGapMs = positiveDurationMs(prev.createdAt(), cur.createdAt());
        double intervalSignal = versionIntervalSignal(prev.createdAt(), cur.createdAt(), lookaheadMinutes);
        double abruptnessSignal = Math.max(1D - durationCoverage, intervalSignal);
        double magnitudeSignal = clamp01(Math.max(
                dist / Math.max(0.0001D, distTrig),
                changedLen * 1D / Math.max(1, changedLenTrig)
        ));
        double rewriteRelief = clamp01(rewriteEvidence / Math.max(0.0001D, rewriteEvidenceTrig));
        double rewritePenalty = clamp01(1D - rewritePenaltyFactor * rewriteRelief);
        double jumpStrength = dist * replaceRatio * magnitudeSignal;
        double processPenalty = (1D - intervalAssistFactor) + intervalAssistFactor * abruptnessSignal;
        double score = clamp01(jumpStrength * processPenalty * rewritePenalty * (1D - sourceCoverage));
        if (score < scoreMin) {
            return null;
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("verFrom", prev.versionNo());
        evidence.put("verTo", cur.versionNo());
        evidence.put("distance", round3(dist));
        evidence.put("similarity", round3(1D - dist));
        evidence.put("wordDelta", wordDelta);
        evidence.put("changedLen", changedLen);
        evidence.put("insertRatio", round3(insertRatio));
        evidence.put("replaceRatio", round3(replaceRatio));
        evidence.put("manualRewriteCoverage", round3(manualRewriteCoverage));
        evidence.put("keystrokeDurationMs", keystrokeDurationMs);
        evidence.put("versionGapMs", versionGapMs);
        evidence.put("durationCoverage", round3(durationCoverage));
        evidence.put("durationAssistFactor", round3(durationAssistFactor));
        evidence.put("intervalSignal", round3(intervalSignal));
        evidence.put("intervalAssistFactor", round3(intervalAssistFactor));
        evidence.put("abruptnessSignal", round3(abruptnessSignal));
        evidence.put("magnitudeSignal", round3(magnitudeSignal));
        evidence.put("rewriteEvidence", round3(rewriteEvidence));
        evidence.put("rewriteEvidenceThreshold", round3(rewriteEvidenceTrig));
        evidence.put("rewritePenaltyFactor", round3(rewritePenaltyFactor));
        evidence.put("rewritePenalty", round3(rewritePenalty));
        evidence.put("scoreMin", round3(scoreMin));
        evidence.put("sourceCoverage", round3(sourceCoverage));
        evidence.put("sourceCoverageExempt", round3(sourceCoverageExempt));
        evidence.put("nonAiSourceCoverage", round3(sourceEvidence.nonAiSourceCoverage()));
        evidence.put("aiSourceCoverage", round3(sourceEvidence.aiSourceCoverage()));
        evidence.put("qualifiedAiCoverage", round3(sourceEvidence.qualifiedAiCoverage()));
        evidence.put("aiScenes", sourceEvidence.aiScenes());
        evidence.put("aiRewriteFreeScenes", List.copyOf(VERSION_JUMP_FREE_REWRITE_SCENES));
        evidence.put("aiRewriteRequiredScenes", List.copyOf(VERSION_JUMP_REWRITE_REQUIRED_SCENES));
        evidence.put("aiRewriteRequiredCoverage", round3(sourceEvidence.requiredModificationCoverage()));
        evidence.put("aiObservedModificationCoverage", round3(sourceEvidence.observedModificationCoverage()));
        evidence.put("changeStart", range.start());
        evidence.put("changeEnd", range.end());
        return new RiskCandidate(
                "VERSION_JUMP",
                round3(score),
                range.start(),
                Math.max(range.end(), range.start() + 1),
                evidence,
                prev.createdAt(),
                cur.createdAt()
        );
    }

    private double versionIntervalSignal(LocalDateTime from, LocalDateTime to, int lookaheadMinutes) {
        long gapMs = positiveDurationMs(from, to);
        if (gapMs <= 0L || lookaheadMinutes <= 0) {
            return 0D;
        }
        long windowMs = Math.max(1L, Duration.ofMinutes(lookaheadMinutes).toMillis());
        return clamp01(1D - gapMs * 1D / windowMs);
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

    private long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (Exception e) {
            return 0L;
        }
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream().map(String::valueOf).toList();
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private StyleFeatures styleFeatures(String text) {
        String safeText = stringValue(text);
        List<SentenceSpanSupport.SentenceSpan> sentences = SentenceSpanSupport.split(safeText);
        List<Integer> sentenceLengths = sentences.stream()
                .map(sentence -> SentenceSpanSupport.netLength(sentence.text()))
                .filter(length -> length > 0)
                .toList();
        int netChars = SentenceSpanSupport.netLength(safeText);
        double avgSentenceLength = sentenceLengths.isEmpty()
                ? netChars
                : sentenceLengths.stream().mapToInt(Integer::intValue).average().orElse(0D);
        double variance = 0D;
        if (!sentenceLengths.isEmpty()) {
            for (int length : sentenceLengths) {
                double delta = length - avgSentenceLength;
                variance += delta * delta;
            }
            variance /= sentenceLengths.size();
        }
        boolean listLike = isListLikeParagraph(safeText);
        boolean quoteLike = isQuoteLikeParagraph(safeText);
        boolean headingLike = isHeadingLikeParagraph(safeText, netChars, sentenceLengths.size());
        boolean referenceLike = isReferenceLikeParagraph(safeText);
        String shapeLabel = headingLike ? "HEADING"
                : listLike ? "LIST"
                : quoteLike ? "QUOTE"
                : referenceLike ? "REFERENCE"
                : "BODY";
        return new StyleFeatures(
                netChars,
                sentenceLengths.size(),
                round3(avgSentenceLength),
                round3(Math.sqrt(variance)),
                round3(punctuationRatio(safeText)),
                round3(connectorRatio(safeText)),
                round3(latinDigitRatio(safeText)),
                listLike,
                quoteLike,
                headingLike,
                referenceLike,
                shapeLabel
        );
    }

    private double averageSentenceLength(String text) {
        if (text == null || text.isBlank()) {
            return 0D;
        }
        String[] sentences = text.split("[。！？!?；;]");
        int chars = text.replaceAll("\\s+", "").length();
        int count = (int) java.util.Arrays.stream(sentences).filter(part -> !part.isBlank()).count();
        return count == 0 ? chars : chars * 1D / count;
    }

    private double punctuationRatio(String text) {
        if (text == null || text.isBlank()) {
            return 0D;
        }
        long punctuation = text.chars().filter(ch -> "，。！？；：、“”‘’,.!?;:\"'()（）".indexOf(ch) >= 0).count();
        return punctuation * 1D / Math.max(1, text.length());
    }

    private double connectorRatio(String text) {
        if (text == null || text.isBlank()) {
            return 0D;
        }
        String normalized = text.toLowerCase(java.util.Locale.ROOT);
        String[] connectors = {
                "however", "therefore", "because", "first", "second", "finally", "for example", "in conclusion",
                "但是", "然而", "因此", "所以", "因为", "于是", "并且", "而且", "同时", "首先", "其次", "最后",
                "例如", "比如", "此外", "另外", "换言之", "一方面", "另一方面", "进一步", "总体来看", "总之"
        };
        int hits = 0;
        for (String connector : connectors) {
            hits += countOccurrences(normalized, connector);
        }
        return hits * 1D / Math.max(1, SentenceSpanSupport.netLength(text));
    }

    private double latinDigitRatio(String text) {
        if (text == null || text.isBlank()) {
            return 0D;
        }
        long latinDigits = text.chars().filter(ch -> Character.isLetterOrDigit(ch) && ch < 128).count();
        return latinDigits * 1D / Math.max(1, SentenceSpanSupport.netLength(text));
    }

    private double cjkRatio(String text) {
        if (text == null || text.isBlank()) {
            return 0D;
        }
        int netLength = Math.max(1, SentenceSpanSupport.netLength(text));
        long cjkChars = text.codePoints()
                .filter(cp -> {
                    Character.UnicodeScript script = Character.UnicodeScript.of(cp);
                    return script == Character.UnicodeScript.HAN
                            || script == Character.UnicodeScript.HIRAGANA
                            || script == Character.UnicodeScript.KATAKANA
                            || script == Character.UnicodeScript.HANGUL;
                })
                .count();
        return cjkChars * 1D / netLength;
    }

    private boolean isListLikeParagraph(String text) {
        List<String> lines = text.lines()
                .map(String::trim)
                .filter(line -> !line.isBlank())
                .toList();
        if (lines.size() < 2) {
            return false;
        }
        long bulletLines = lines.stream().filter(this::isBulletLine).count();
        return bulletLines * 1D / lines.size() >= 0.5D;
    }

    private boolean isBulletLine(String line) {
        if (line.isBlank()) {
            return false;
        }
        char first = line.charAt(0);
        if ("-*+".indexOf(first) >= 0) {
            return true;
        }
        if (line.length() >= 2 && Character.isDigit(first) && ".)".indexOf(line.charAt(1)) >= 0) {
            return true;
        }
        return line.matches("^[IVXLCMivxlcm]+[\\).].*")
                || line.matches("^\\(?\\d+[\\).].*");
    }

    private boolean isQuoteLikeParagraph(String text) {
        String trimmed = text.stripLeading();
        if (trimmed.isBlank()) {
            return false;
        }
        char first = trimmed.charAt(0);
        return first == '>' || first == '"' || first == '\'';
    }

    private boolean isHeadingLikeParagraph(String text, int netChars, int sentenceCount) {
        String trimmed = text.trim();
        if (trimmed.isBlank()) {
            return true;
        }
        if (trimmed.matches("^[0-9A-Za-z][\\).:].*")) {
            return true;
        }
        return netChars <= 40 && sentenceCount <= 1 && punctuationRatio(trimmed) < 0.08D;
    }

    private boolean isReferenceLikeParagraph(String text) {
        String normalized = stringValue(text).toLowerCase(java.util.Locale.ROOT);
        if (normalized.contains("references") || normalized.contains("bibliography") || normalized.contains("works cited")) {
            return true;
        }
        int bracketHits = countOccurrences(normalized, "[");
        int yearHits = countYearLikeTokens(normalized);
        return bracketHits >= 2 && yearHits >= 2;
    }

    private int countYearLikeTokens(String text) {
        int count = 0;
        for (int year = 1990; year <= 2035; year++) {
            if (text.contains(String.valueOf(year))) {
                count += 1;
            }
        }
        return count;
    }

    private int countOccurrences(String text, String token) {
        if (text == null || text.isBlank() || token == null || token.isBlank()) {
            return 0;
        }
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(token, index)) >= 0) {
            count += 1;
            index += token.length();
        }
        return count;
    }

    private double scaledDelta(double left, double right, double scale) {
        if (scale <= 0D) {
            return 0D;
        }
        return clamp01(Math.abs(left - right) / scale);
    }

    private double styleFeatureWeight(String featureKey) {
        return switch (featureKey) {
            case "sentence_length_delta", "punctuation_ratio_delta" -> 1.1D;
            case "sentence_variation_delta" -> 1.0D;
            case "connector_ratio_delta" -> 0.9D;
            case "script_ratio_delta" -> 0.8D;
            default -> 1D;
        };
    }

    private String styleFeatureReason(String featureKey, double score) {
        String severity = score >= 0.75D ? "强" : score >= 0.55D ? "明显" : "轻度";
        return severity + switch (featureKey) {
            case "sentence_length_delta" -> "句长与展开密度变化";
            case "sentence_variation_delta" -> "句式节奏变化";
            case "punctuation_ratio_delta" -> "标点密度变化";
            case "connector_ratio_delta" -> "连接词与衔接方式变化";
            case "script_ratio_delta" -> "字符与符号使用变化";
            default -> "风格变化";
        };
    }

    private String styleFeatureLabel(String featureKey) {
        return switch (featureKey) {
            case "sentence_length_delta" -> "句长与展开密度";
            case "sentence_variation_delta" -> "句式节奏";
            case "punctuation_ratio_delta" -> "标点密度";
            case "connector_ratio_delta" -> "连接词与衔接方式";
            case "script_ratio_delta" -> "字符与符号使用";
            default -> "风格差异";
        };
    }

    private String localizeStyleDominantDiff(String raw) {
        String normalized = stringValue(raw).trim();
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
        if (containsAny(lowered, "rhythm", "sentence rhythm")) {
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

    private String localizeStyleReasonText(String raw) {
        String normalized = stringValue(raw).trim();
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

    private boolean containsAny(String text, String... parts) {
        for (String part : parts) {
            if (text.contains(part)) {
                return true;
            }
        }
        return false;
    }

    private boolean isAsciiOnly(String text) {
        return text.chars().allMatch(ch -> ch >= 0 && ch < 128);
    }

    private double clamp01(double value) {
        return Math.max(0D, Math.min(1D, value));
    }

    private double round2(double value) {
        return Math.round(value * 100D) / 100D;
    }

    private double round3(double value) {
        return Math.round(value * 1000D) / 1000D;
    }

    private String clip(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private List<RiskCandidate> dedupe(List<RiskCandidate> rows) {
        Map<String, RiskCandidate> best = new LinkedHashMap<>();
        for (RiskCandidate row : rows) {
            String scope = row.evidence() == null ? "" : String.valueOf(row.evidence().get("scope"));
            String key = row.ruleCode()
                    + ":"
                    + scope.trim().toUpperCase(java.util.Locale.ROOT)
                    + ":"
                    + row.startPos()
                    + ":"
                    + row.endPos();
            RiskCandidate existing = best.get(key);
            if (existing == null || row.rawScore() > existing.rawScore()) {
                best.put(key, row);
            }
        }
        return new ArrayList<>(best.values());
    }

    private record StyleJudge(double probDifferent,
                              double confidence,
                              double heuristicScore,
                              double aiScore,
                              String dominantDiff,
                              List<String> reasons,
                              int signalCount) {}

    private record StyleNarrative(double supportScore,
                                  String dominantDiff,
                                  List<String> reasons,
                                  String mode) {
        private boolean modelBacked() {
            return "MODEL".equalsIgnoreCase(mode) || "STRUCTURED".equalsIgnoreCase(mode);
        }
    }

    private record StyleFeatures(int netChars,
                                 int sentenceCount,
                                 double averageSentenceLength,
                                 double sentenceLengthStd,
                                 double punctuationRatio,
                                 double connectorRatio,
                                 double latinDigitRatio,
                                 boolean listLike,
                                 boolean quoteLike,
                                 boolean headingLike,
                                 boolean referenceLike,
                                 String shapeLabel) {
        private boolean bodyLike() {
            return !listLike && !quoteLike && !headingLike && !referenceLike && sentenceCount >= 1;
        }
    }

    private record StyleJumpThresholds(double scoreTrig,
                                       double heuristicTrig,
                                       double aiTrig,
                                       int minParagraphChars,
                                       int minSignalCount,
                                       double activeSignalTrig,
                                       double thirdSelectionTrig,
                                       String profile) {}

    private record SourcedSpanCandidate(int start, int end, List<String> sourceTypes) {}
}
