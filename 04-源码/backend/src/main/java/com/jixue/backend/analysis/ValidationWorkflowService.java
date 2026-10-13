package com.jixue.backend.analysis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.huaban.analysis.jieba.JiebaSegmenter;
import com.huaban.analysis.jieba.SegToken;
import com.jixue.backend.ai.AiService;
import com.jixue.backend.common.BizException;
import com.jixue.backend.common.Json;
import com.jixue.backend.common.SubmissionStatePolicy;
import com.jixue.backend.security.CurrentUser;
import com.jixue.backend.domain.RiskSegmentEntity;
import com.jixue.backend.domain.RiskTagEntity;
import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.domain.ValidationAnswerEntity;
import com.jixue.backend.domain.ValidationTaskEntity;
import com.jixue.backend.repo.Repos.RiskSegmentRepo;
import com.jixue.backend.repo.Repos.RiskTagRepo;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import com.jixue.backend.repo.Repos.ValidationAnswerRepo;
import com.jixue.backend.repo.Repos.ValidationTaskRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class ValidationWorkflowService {

    private static final TypeReference<Map<String, Object>> MAP_REF = new TypeReference<>() {};
    private static final TypeReference<List<String>> LIST_REF = new TypeReference<>() {};
    private static final String STYLE_JUMP_RULE = "STYLE_JUMP";
    private static final String STYLE_JUMP_PROMPT = "这一段与前文相比变化较大。请说明这部分想表达什么、为什么会在这里出现，以及它是如何形成的。";
    private static final List<String> DEFAULT_RUBRIC_POINTS = List.of(
            "说明这段想表达什么",
            "说明它和前文或全文的关系",
            "说明这段是如何形成的"
    );
    private static final List<String> RELATION_HINTS = List.of(
            "前文", "上文", "下文", "全文", "这里", "这一段", "这部分", "承接", "呼应", "过渡", "转到", "为了", "因此", "所以", "总结", "展开"
    );
    private static final List<String> FORMATION_HINTS = List.of(
            "我", "自己", "写", "修改", "调整", "补充", "重写", "润色", "改写", "整理", "提纲", "资料", "搜索", "ai", "AI"
    );

    private final ValidationTaskRepo validationTaskRepo;
    private final ValidationAnswerRepo validationAnswerRepo;
    private final RiskSegmentRepo riskSegmentRepo;
    private final RiskTagRepo riskTagRepo;
    private final SubmissionRepo submissionRepo;
    private final AiService aiService;
    private final BundleAssembler bundleAssembler;
    private final RiskMergeService riskMergeService;

    public ValidationWorkflowService(ValidationTaskRepo validationTaskRepo,
                                     ValidationAnswerRepo validationAnswerRepo,
                                     RiskSegmentRepo riskSegmentRepo,
                                     RiskTagRepo riskTagRepo,
                                     SubmissionRepo submissionRepo,
                                     AiService aiService,
                                     BundleAssembler bundleAssembler,
                                     RiskMergeService riskMergeService) {
        this.validationTaskRepo = validationTaskRepo;
        this.validationAnswerRepo = validationAnswerRepo;
        this.riskSegmentRepo = riskSegmentRepo;
        this.riskTagRepo = riskTagRepo;
        this.submissionRepo = submissionRepo;
        this.aiService = aiService;
        this.bundleAssembler = bundleAssembler;
        this.riskMergeService = riskMergeService;
    }

    @Transactional
    public void retireAutoTasks(Long submissionId) {
        for (ValidationTaskEntity task : validationTaskRepo.findBySubmissionId(submissionId)) {
            if (!"AUTO".equalsIgnoreCase(task.getOrigin())) {
                continue;
            }
            if ("PENDING".equalsIgnoreCase(task.getStatus())) {
                task.setStatus("EXPIRED");
            } else if (!"EXPIRED".equalsIgnoreCase(task.getStatus()) && !"SUPERSEDED".equalsIgnoreCase(task.getStatus())) {
                task.setStatus("SUPERSEDED");
            }
            validationTaskRepo.save(task);
        }
    }

    public record PreparedAutoTask(int startPos, int endPos, String type, String prompt,
                                   List<String> focusTerms, List<String> rubricPoints, String ruleCode) {}

    /** Calculation only: the analysis worker persists these with its other artifacts. */
    public List<PreparedAutoTask> prepareAutoTasks(BundleAssembler.SubmissionBundle bundle,
                                                  List<RiskMergeService.MergedRiskSegment> segments) {
        return segments.stream()
                .map(segment -> new StyleJumpCandidate(segment, primaryStyleJumpTag(segment)))
                .filter(candidate -> candidate.tag() != null)
                .filter(candidate -> Set.of("MID", "HIGH").contains(candidate.tag().severity()))
                .sorted((left, right) -> {
                    int scoreDelta = Double.compare(right.tag().effectiveScore(), left.tag().effectiveScore());
                    if (scoreDelta != 0) return scoreDelta;
                    int startDelta = Integer.compare(left.segment().startPos(), right.segment().startPos());
                    return startDelta != 0 ? startDelta : Integer.compare(left.segment().endPos(), right.segment().endPos());
                })
                .limit(1)
                .map(candidate -> {
                    GeneratedTask generated = generateTask(bundle, candidate.segment(), candidate.tag());
                    return new PreparedAutoTask(candidate.segment().startPos(), candidate.segment().endPos(),
                            generated.type(), generated.prompt(), generated.focusTerms(),
                            generated.rubricPoints(), generated.ruleCode());
                }).toList();
    }

    @Transactional
    public List<ValidationTaskEntity> persistAutoTasks(Long submissionId, List<PreparedAutoTask> prepared,
                                                       List<RiskMergeService.MergedRiskSegment> persistedSegments) {
        List<ValidationTaskEntity> created = new ArrayList<>();
        for (PreparedAutoTask spec : prepared) {
            Long segmentId = persistedSegments.stream()
                    .filter(segment -> segment.startPos() == spec.startPos() && segment.endPos() == spec.endPos())
                    .map(RiskMergeService.MergedRiskSegment::id).filter(Objects::nonNull).findFirst()
                    .orElseThrow(() -> BizException.stateInvalid("Validation risk segment was not persisted"));
            if (hasActiveTask(segmentId)) continue;
            ValidationTaskEntity entity = new ValidationTaskEntity();
            entity.setSubmissionId(submissionId);
            entity.setSegmentId(segmentId);
            entity.setOrigin("AUTO");
            entity.setType(spec.type());
            entity.setPromptText(spec.prompt());
            entity.setExpectedKeywordsJson(Json.toStr(Map.of(
                    "ruleCode", spec.ruleCode(), "focusTerms", spec.focusTerms(), "rubricPoints", spec.rubricPoints())));
            entity.setStatus("PENDING");
            created.add(validationTaskRepo.save(entity));
        }
        return created;
    }

    @Transactional
    public List<ValidationTaskEntity> generateAutoTasks(BundleAssembler.SubmissionBundle bundle,
                                                       List<RiskMergeService.MergedRiskSegment> segments) {
        return persistAutoTasks(bundle.submission().getId(), prepareAutoTasks(bundle, segments), segments);
    }

    /** Old questions belong to the reviewed version, including teacher-created questions. */
    @Transactional
    public void retireTasksForRevision(Long submissionId) {
        for (ValidationTaskEntity task : validationTaskRepo.findBySubmissionId(submissionId)) {
            if (Set.of("EXPIRED", "SUPERSEDED").contains(SubmissionStatePolicy.normalize(task.getStatus()))) continue;
            task.setStatus("PENDING".equalsIgnoreCase(task.getStatus()) ? "EXPIRED" : "SUPERSEDED");
            validationTaskRepo.save(task);
        }
    }

    @Transactional
    public void evaluateAnswer(Long taskId, String content) {
        Long submissionId = validationTaskRepo.findSubmissionIdById(taskId)
                .orElseThrow(() -> BizException.notFound("Validation task not found"));
        SubmissionEntity submission = submissionRepo.findByIdForUpdate(submissionId)
                .orElseThrow(() -> BizException.notFound("Submission not found"));
        if (!CurrentUser.isStudent() || CurrentUser.id() == null
                || !Objects.equals(submission.getStudentId(), CurrentUser.id())) {
            throw BizException.forbidden("You do not have access to this validation task");
        }
        ValidationTaskEntity task = validationTaskRepo.findById(taskId)
                .orElseThrow(() -> BizException.notFound("Validation task not found"));
        String answerText = content == null ? "" : content.trim();
        if ("ANSWERED".equalsIgnoreCase(task.getStatus())) {
            if (validationAnswerRepo.findByTaskId(taskId)
                    .filter(answer -> Objects.equals(answer.getContent(), answerText)).isPresent()) return;
            throw BizException.stateInvalid("补充说明已提交，不可覆盖已有回答");
        }
        SubmissionStatePolicy.requireReviewable(submission);
        if (!"PENDING".equalsIgnoreCase(task.getStatus())) {
            throw BizException.stateInvalid("Validation task already handled");
        }
        if (task.getDeadlineAt() != null && !task.getDeadlineAt().isAfter(LocalDateTime.now())) {
            throw BizException.stateInvalid("补充说明已截止，请联系教师");
        }
        RiskSegmentEntity segment = task.getSegmentId() == null ? null : riskSegmentRepo.findById(task.getSegmentId()).orElse(null);
        String excerpt = segment == null || segment.getExcerptText() == null ? "" : segment.getExcerptText();
        if (answerText.isBlank()) {
            throw BizException.invalidParam("Answer content is required");
        }
        TaskSpec taskSpec = parseTaskSpec(task.getExpectedKeywordsJson(), excerpt);
        String ruleCode = resolveRuleCode(task, taskSpec);
        EvalResult result = STYLE_JUMP_RULE.equalsIgnoreCase(ruleCode)
                ? evaluateStyleJumpAnswer(excerpt, answerText, taskSpec)
                : evaluateLegacy(task.getType(), excerpt, answerText, taskSpec.focusTerms());

        ValidationAnswerEntity answer = validationAnswerRepo.findByTaskId(taskId).orElseGet(ValidationAnswerEntity::new);
        answer.setTaskId(taskId);
        answer.setContent(answerText);
        answer.setSimilarityScore(BigDecimal.valueOf(result.similarity()));
        answer.setKeywordHit(BigDecimal.valueOf(result.keywordHit()));
        answer.setPassed((short) (result.passed() ? 1 : 0));
        answer.setFlagged((short) (result.flagged() ? 1 : 0));
        answer.setReason(result.reason());
        answer.setEvaluatedAt(LocalDateTime.now());
        validationAnswerRepo.save(answer);

        task.setStatus("ANSWERED");
        validationTaskRepo.save(task);

        if (result.passed() && STYLE_JUMP_RULE.equalsIgnoreCase(ruleCode)) {
            dismissStyleJumpRisks(task.getSubmissionId(), task.getId());
        }
        refreshSubmissionState(task.getSubmissionId());
    }

    @Transactional
    public void refreshSubmissionState(Long submissionId) {
        SubmissionEntity submission = submissionRepo.findByIdForUpdate(submissionId)
                .orElseThrow(() -> BizException.notFound("Submission not found"));
        // An answer cannot reopen drafts/final decisions or race an unfinished analysis.
        if (!SubmissionStatePolicy.isReviewable(submission.getState())
                || !com.jixue.backend.common.AnalyzeStatusResolver.isReady(submission)) return;
        submission.setState(hasPendingValidationTask(submissionId) ? "VALIDATION_REQUIRED" : "UNDER_REVIEW");
        submission.setUpdatedAt(LocalDateTime.now());
        submissionRepo.save(submission);
    }

    boolean hasPendingValidationTask(Long submissionId) {
        return validationTaskRepo.findBySubmissionId(submissionId).stream()
                .anyMatch(task -> "PENDING".equalsIgnoreCase(task.getStatus()));
    }

    private boolean hasActiveTask(Long segmentId) {
        return validationTaskRepo.findBySegmentIdIn(List.of(segmentId)).stream()
                .anyMatch(task -> "PENDING".equalsIgnoreCase(task.getStatus()));
    }

    private RiskMergeService.MergedRiskTag primaryStyleJumpTag(RiskMergeService.MergedRiskSegment segment) {
        return segment.tags().stream()
                .filter(tag -> STYLE_JUMP_RULE.equalsIgnoreCase(tag.ruleCode()))
                .max((left, right) -> Double.compare(left.effectiveScore(), right.effectiveScore()))
                .orElse(null);
    }

    private GeneratedTask generateTask(BundleAssembler.SubmissionBundle bundle,
                                       RiskMergeService.MergedRiskSegment segment,
                                       RiskMergeService.MergedRiskTag tag) {
        List<String> focusTerms = fallbackKeywords(segment.excerptText());
        return new GeneratedTask("EXPLAIN", STYLE_JUMP_PROMPT, focusTerms, DEFAULT_RUBRIC_POINTS, tag.ruleCode());
    }

    private EvalResult evaluateLegacy(String type, String base, String answer, List<String> expectedKeywords) {
        double similarity = tfidfCosine(base, answer);
        double keywordHit = expectedKeywords.isEmpty()
                ? 0D
                : expectedKeywords.stream().filter(keyword -> answer.contains(keyword)).count() * 1D / expectedKeywords.size();

        boolean flaggedHigh = false;
        boolean flaggedLow = false;
        boolean passed;
        String normalizedType = type == null ? "EXPLAIN" : type.toUpperCase(Locale.ROOT);
        switch (normalizedType) {
            case "REWRITE" -> {
                flaggedHigh = similarity > 0.92D;
                flaggedLow = similarity < 0.35D;
                passed = similarity >= 0.40D && similarity <= 0.85D;
            }
            case "SUMMARY" -> {
                boolean lengthOk = answer.length() <= base.length() * 0.4D;
                flaggedHigh = similarity > 0.88D;
                flaggedLow = keywordHit < 0.5D;
                passed = lengthOk && keywordHit >= 0.5D;
            }
            default -> {
                flaggedHigh = similarity > 0.90D;
                flaggedLow = similarity < 0.20D && keywordHit < 0.3D;
                passed = similarity >= 0.25D && similarity <= 0.80D && keywordHit >= 0.4D;
            }
        }

        String reason;
        if (flaggedHigh) {
            reason = "sim=" + round3(similarity) + " direct_rephrase";
        } else if (flaggedLow) {
            reason = "sim=" + round3(similarity) + " keyword_hit=" + round3(keywordHit) + " off_topic";
        } else if (passed) {
            reason = "passed";
        } else {
            reason = "sim=" + round3(similarity) + " keyword_hit=" + round3(keywordHit) + " insufficient";
        }

        return new EvalResult(round4(similarity), round4(keywordHit), passed, flaggedHigh || flaggedLow, reason);
    }

    private EvalResult evaluateStyleJumpAnswer(String excerpt, String answer, TaskSpec taskSpec) {
        double excerptSimilarity = tfidfCosine(excerpt, answer);
        double focusHit = hitRatio(taskSpec.focusTerms(), answer);
        double relatedness = round4(Math.max(excerptSimilarity * 0.7D, focusHit));

        boolean meaningCovered = excerptSimilarity >= 0.14D || focusHit >= 0.2D;
        boolean relationCovered = containsAny(answer, RELATION_HINTS);
        boolean formationCovered = containsAny(answer, FORMATION_HINTS);
        int coverageCount = (meaningCovered ? 1 : 0) + (relationCovered ? 1 : 0) + (formationCovered ? 1 : 0);
        double coverageRatio = round4(coverageCount / 3D);

        boolean offTopic = answer.length() < 24
                || (!meaningCovered && coverageCount <= 1)
                || (relatedness < 0.08D && !relationCovered);
        boolean passed = !offTopic && meaningCovered && coverageCount >= 2;
        boolean flagged = offTopic || coverageCount <= 1;

        List<String> missing = new ArrayList<>();
        if (!meaningCovered) {
            missing.add("meaning");
        }
        if (!relationCovered) {
            missing.add("relation");
        }
        if (!formationCovered) {
            missing.add("formation");
        }

        String reason;
        if (passed) {
            reason = "cleared_r6 coverage=" + coverageCount + "/3";
        } else if (offTopic) {
            reason = "off_topic coverage=" + coverageCount + "/3";
        } else {
            reason = "insufficient_coverage coverage=" + coverageCount + "/3 missing=" + String.join(",", missing);
        }
        return new EvalResult(relatedness, coverageRatio, passed, flagged, reason);
    }

    private double tfidfCosine(String left, String right) {
        List<String> leftTokens = tokenize(left);
        List<String> rightTokens = tokenize(right);
        if (leftTokens.isEmpty() || rightTokens.isEmpty()) {
            return 0D;
        }

        Set<String> vocab = new LinkedHashSet<>();
        vocab.addAll(leftTokens);
        vocab.addAll(rightTokens);

        Map<String, Integer> leftFreq = freq(leftTokens);
        Map<String, Integer> rightFreq = freq(rightTokens);
        int docCount = 2;
        double dot = 0D;
        double leftNorm = 0D;
        double rightNorm = 0D;

        for (String term : vocab) {
            int df = 0;
            if (leftFreq.containsKey(term)) {
                df++;
            }
            if (rightFreq.containsKey(term)) {
                df++;
            }
            double idf = Math.log((docCount + 1D) / (df + 1D)) + 1D;
            double leftWeight = (leftFreq.getOrDefault(term, 0) * 1D / leftTokens.size()) * idf;
            double rightWeight = (rightFreq.getOrDefault(term, 0) * 1D / rightTokens.size()) * idf;
            dot += leftWeight * rightWeight;
            leftNorm += leftWeight * leftWeight;
            rightNorm += rightWeight * rightWeight;
        }

        if (leftNorm == 0D || rightNorm == 0D) {
            return 0D;
        }
        return Math.max(0D, Math.min(1D, dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm))));
    }

    private Map<String, Integer> freq(List<String> tokens) {
        Map<String, Integer> freq = new LinkedHashMap<>();
        for (String token : tokens) {
            freq.merge(token, 1, Integer::sum);
        }
        return freq;
    }

    private List<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        try {
            JiebaSegmenter segmenter = new JiebaSegmenter();
            List<SegToken> tokens = segmenter.process(text, JiebaSegmenter.SegMode.SEARCH);
            List<String> rows = new ArrayList<>();
            for (SegToken token : tokens) {
                String word = token.word == null ? "" : token.word.trim();
                if (word.isBlank() || word.length() == 1 && !Character.isLetterOrDigit(word.charAt(0))
                        && word.charAt(0) < 128) {
                    continue;
                }
                rows.add(word);
            }
            if (!rows.isEmpty()) {
                return rows;
            }
        } catch (Exception ignored) {
        }

        List<String> fallback = new ArrayList<>();
        StringBuilder latin = new StringBuilder();
        for (char ch : text.toCharArray()) {
            if (Character.isLetterOrDigit(ch)) {
                latin.append(Character.toLowerCase(ch));
                continue;
            }
            if (latin.length() > 0) {
                fallback.add(latin.toString());
                latin.setLength(0);
            }
            if (Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN) {
                fallback.add(String.valueOf(ch));
            }
        }
        if (latin.length() > 0) {
            fallback.add(latin.toString());
        }
        return fallback;
    }

    private String fallbackType(String ruleCode) {
        return switch (ruleCode) {
            case "VERSION_JUMP" -> "REWRITE";
            case "STYLE_JUMP" -> "EXPLAIN";
            default -> "EXPLAIN";
        };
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

    private String fallbackPrompt(String type, String excerpt) {
        return switch (type) {
            case "REWRITE" -> "请不看原文，重新改写这段内容，保持核心观点一致但表达方式不同。";
            case "SUMMARY" -> "请用简洁语言概括这段内容的核心意思和关键论点。";
            default -> "请解释这段内容在你的文章中想表达什么，以及它如何服务你的论证。";
        };
    }

    private List<String> fallbackKeywords(String excerpt) {
        List<String> tokens = tokenize(excerpt);
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String token : tokens) {
            if (token.length() < 2) {
                continue;
            }
            unique.add(token);
            if (unique.size() >= 5) {
                break;
            }
        }
        return new ArrayList<>(unique);
    }

    private TaskSpec parseTaskSpec(String json, String excerpt) {
        if (json == null || json.isBlank()) {
            return new TaskSpec("", fallbackKeywords(excerpt), DEFAULT_RUBRIC_POINTS);
        }
        try {
            String trimmed = json.trim();
            if (trimmed.startsWith("[")) {
                List<String> values = Json.from(trimmed, LIST_REF);
                return new TaskSpec("", values == null ? fallbackKeywords(excerpt) : values, DEFAULT_RUBRIC_POINTS);
            }
            Map<String, Object> parsed = Json.from(trimmed, MAP_REF);
            List<String> focusTerms = stringList(parsed.get("focusTerms"));
            if (focusTerms.isEmpty()) {
                focusTerms = stringList(parsed.get("expectedKeywords"));
            }
            if (focusTerms.isEmpty()) {
                focusTerms = stringList(parsed.get("expected_keywords"));
            }
            if (focusTerms.isEmpty()) {
                focusTerms = fallbackKeywords(excerpt);
            }
            List<String> rubricPoints = stringList(parsed.get("rubricPoints"));
            if (rubricPoints.isEmpty()) {
                rubricPoints = DEFAULT_RUBRIC_POINTS;
            }
            return new TaskSpec(stringValue(parsed.get("ruleCode")), focusTerms, rubricPoints);
        } catch (Exception e) {
            return new TaskSpec("", fallbackKeywords(excerpt), DEFAULT_RUBRIC_POINTS);
        }
    }

    private String resolveRuleCode(ValidationTaskEntity task, TaskSpec taskSpec) {
        if (!taskSpec.ruleCode().isBlank()) {
            return taskSpec.ruleCode();
        }
        if (task.getSegmentId() == null) {
            return "";
        }
        return riskTagRepo.findBySegmentId(task.getSegmentId()).stream()
                .map(RiskTagEntity::getRuleCode)
                .filter(Objects::nonNull)
                .sorted((left, right) -> STYLE_JUMP_RULE.equalsIgnoreCase(left) ? -1 : STYLE_JUMP_RULE.equalsIgnoreCase(right) ? 1 : 0)
                .findFirst()
                .orElse("");
    }

    private void dismissStyleJumpRisks(Long submissionId, Long answeredTaskId) {
        if (submissionId == null) {
            return;
        }
        for (RiskSegmentEntity segment : riskSegmentRepo.findBySubmissionId(submissionId)) {
            for (RiskTagEntity tag : riskTagRepo.findBySegmentId(segment.getId()).stream()
                    .filter(existing -> STYLE_JUMP_RULE.equalsIgnoreCase(existing.getRuleCode()))
                    .filter(existing -> !"CONFIRMED".equalsIgnoreCase(existing.getStatus()))
                    .filter(existing -> !"DISMISSED".equalsIgnoreCase(existing.getStatus()))
                    .toList()) {
                tag.setStatus("DISMISSED");
                riskTagRepo.save(tag);
            }
        }
        for (ValidationTaskEntity task : validationTaskRepo.findBySubmissionId(submissionId)) {
            if (Objects.equals(task.getId(), answeredTaskId)) {
                continue;
            }
            if (!"PENDING".equalsIgnoreCase(task.getStatus()) || !"AUTO".equalsIgnoreCase(task.getOrigin())) {
                continue;
            }
            if (!isStyleJumpTask(task)) {
                continue;
            }
            task.setStatus("SUPERSEDED");
            validationTaskRepo.save(task);
        }
    }

    private boolean isStyleJumpTask(ValidationTaskEntity task) {
        if (task == null) {
            return false;
        }
        TaskSpec spec = parseTaskSpec(task.getExpectedKeywordsJson(), "");
        if (STYLE_JUMP_RULE.equalsIgnoreCase(spec.ruleCode())) {
            return true;
        }
        if (task.getSegmentId() == null) {
            return false;
        }
        return riskTagRepo.findBySegmentId(task.getSegmentId()).stream()
                .anyMatch(tag -> STYLE_JUMP_RULE.equalsIgnoreCase(tag.getRuleCode()));
    }

    private double hitRatio(List<String> terms, String text) {
        if (terms == null || terms.isEmpty() || text == null || text.isBlank()) {
            return 0D;
        }
        String normalized = text.toLowerCase(Locale.ROOT);
        long hits = terms.stream()
                .map(String::trim)
                .filter(term -> !term.isBlank())
                .map(term -> term.toLowerCase(Locale.ROOT))
                .filter(normalized::contains)
                .count();
        return hits * 1D / terms.size();
    }

    private boolean containsAny(String text, List<String> candidates) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String normalized = text.toLowerCase(Locale.ROOT);
        return candidates.stream().anyMatch(candidate -> normalized.contains(candidate.toLowerCase(Locale.ROOT)));
    }

    private String normalizePrompt(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        if (value.startsWith("{") && value.endsWith("}")) {
            try {
                Map<String, Object> parsed = parseLooseJson(value);
                value = stringValue(parsed.get("prompt"));
            } catch (Exception ignored) {
            }
        }
        value = value
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace("“", "")
                .replace("”", "")
                .replace("\"", "")
                .trim();
        if (value.length() > 80) {
            value = value.substring(0, 80).trim();
        }
        return value;
    }

    private List<String> parseKeywords(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> values = Json.from(json, LIST_REF);
            return values == null ? List.of() : values;
        } catch (Exception e) {
            return List.of();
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
        return Json.from(trimmed, MAP_REF);
    }

    private List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream().map(String::valueOf).filter(s -> !s.isBlank()).toList();
    }

    private String stringValue(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private double round3(double value) {
        return Math.round(value * 1000D) / 1000D;
    }

    private double round4(double value) {
        return Math.round(value * 10000D) / 10000D;
    }

    private record GeneratedTask(String type,
                                 String prompt,
                                 List<String> focusTerms,
                                 List<String> rubricPoints,
                                 String ruleCode) {}
    private record TaskSpec(String ruleCode, List<String> focusTerms, List<String> rubricPoints) {}
    private record StyleJumpCandidate(RiskMergeService.MergedRiskSegment segment, RiskMergeService.MergedRiskTag tag) {}
    private record EvalResult(double similarity, double keywordHit, boolean passed, boolean flagged, String reason) {}
}
