package com.jixue.backend.teacher;

import com.fasterxml.jackson.core.type.TypeReference;
import com.jixue.backend.common.AnalyzeStatusResolver;
import com.jixue.backend.common.Json;
import com.jixue.backend.course.CourseService;
import com.jixue.backend.domain.*;
import com.jixue.backend.repo.Repos.*;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

@Service
public class TeacherAnalyticsService {

    private static final DateTimeFormatter TREND_LABEL_FORMAT = DateTimeFormatter.ofPattern("MM/dd");
    private static final List<String> REVIEWED_DECISIONS = List.of("PASS", "NEED_REVISION", "REJECT");
    private static final List<String> AI_SOURCE_TYPES = List.of("AI");

    private final TaskRepo taskRepo;
    private final SubmissionRepo submissionRepo;
    private final DocumentContentRepo contentRepo;
    private final ReviewLogRepo reviewLogRepo;
    private final DeclarationRepo declarationRepo;
    private final SourceLinkRepo sourceLinkRepo;
    private final RiskSegmentRepo riskSegmentRepo;
    private final RiskTagRepo riskTagRepo;
    private final TaskSimilarityPairRepo similarityPairRepo;
    private final CourseMemberRepo courseMemberRepo;
    private final CourseService courseService;

    public TeacherAnalyticsService(TaskRepo taskRepo,
                                   SubmissionRepo submissionRepo,
                                   DocumentContentRepo contentRepo,
                                   ReviewLogRepo reviewLogRepo,
                                   DeclarationRepo declarationRepo,
                                   SourceLinkRepo sourceLinkRepo,
                                   RiskSegmentRepo riskSegmentRepo,
                                   RiskTagRepo riskTagRepo,
                                   TaskSimilarityPairRepo similarityPairRepo,
                                   CourseMemberRepo courseMemberRepo,
                                   CourseService courseService) {
        this.taskRepo = taskRepo;
        this.submissionRepo = submissionRepo;
        this.contentRepo = contentRepo;
        this.reviewLogRepo = reviewLogRepo;
        this.declarationRepo = declarationRepo;
        this.sourceLinkRepo = sourceLinkRepo;
        this.riskSegmentRepo = riskSegmentRepo;
        this.riskTagRepo = riskTagRepo;
        this.similarityPairRepo = similarityPairRepo;
        this.courseMemberRepo = courseMemberRepo;
        this.courseService = courseService;
    }

    public Map<String, Object> buildOverview(Long teacherId) {
        Scope scope = loadScope(teacherId);
        List<SubmissionProfile> profiles = buildProfiles(scope);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("updatedAt", LocalDateTime.now().toString());
        response.put("summary", buildSummary(scope, profiles));
        response.put("trend", buildTrend(scope, profiles));
        response.put("taskCompletion", buildTaskCompletion(scope, profiles));
        response.put("scoreDistribution", buildScoreDistribution(profiles));
        response.put("reviewFlow", buildReviewFlow(scope, profiles));
        response.put("integrity", buildIntegrity(scope, profiles));
        response.put("courseComparison", buildCourseComparison(scope, profiles));
        return response;
    }

    private Scope loadScope(Long teacherId) {
        List<CourseEntity> teacherCourses = courseService.listTeacherCourses(teacherId);
        Map<Long, CourseEntity> coursesById = new LinkedHashMap<>();
        Map<Long, Integer> courseStudentCountByCourseId = new LinkedHashMap<>();
        Set<Long> studentIds = new LinkedHashSet<>();

        for (CourseEntity course : teacherCourses) {
            coursesById.put(course.getId(), course);
            List<CourseMemberEntity> members = courseMemberRepo.findByCourseId(course.getId());
            courseStudentCountByCourseId.put(course.getId(), members.size());
            for (CourseMemberEntity member : members) {
                if (member.getUserId() != null) {
                    studentIds.add(member.getUserId());
                }
            }
        }

        Set<Long> courseIds = new LinkedHashSet<>(coursesById.keySet());
        Map<Long, TaskEntity> tasksById = new LinkedHashMap<>();
        if (!courseIds.isEmpty()) {
            for (TaskEntity task : taskRepo.findByCourseIdIn(new ArrayList<>(courseIds))) {
                tasksById.put(task.getId(), task);
            }
        }
        for (TaskEntity task : taskRepo.findByOwnerId(teacherId)) {
            tasksById.put(task.getId(), task);
        }

        List<Long> taskIds = new ArrayList<>(tasksById.keySet());
        List<SubmissionEntity> submissions = taskIds.isEmpty()
                ? List.of()
                : submissionRepo.findByTaskIdIn(taskIds);

        for (SubmissionEntity submission : submissions) {
            if (submission.getStudentId() != null) {
                studentIds.add(submission.getStudentId());
            }
        }

        List<Long> submissionIds = submissions.stream()
                .map(SubmissionEntity::getId)
                .filter(Objects::nonNull)
                .toList();

        Map<Long, ReviewLogEntity> latestReviewLogBySubmissionId = latestReviewLogs(submissionIds);
        Map<Long, DeclarationEntity> declarationBySubmissionId = new HashMap<>();
        if (!submissionIds.isEmpty()) {
            for (DeclarationEntity declaration : declarationRepo.findBySubmissionIdIn(submissionIds)) {
                declarationBySubmissionId.put(declaration.getSubmissionId(), declaration);
            }
        }

        Map<Long, List<SourceLinkEntity>> sourceLinksBySubmissionId = new HashMap<>();
        if (!submissionIds.isEmpty()) {
            for (SourceLinkEntity link : sourceLinkRepo.findBySubmissionIdIn(submissionIds)) {
                if ("DELETED".equals(link.getState())) {
                    continue;
                }
                sourceLinksBySubmissionId.computeIfAbsent(link.getSubmissionId(), key -> new ArrayList<>()).add(link);
            }
        }

        Map<Long, RiskSnapshot> riskBySubmissionId = buildRiskSnapshots(submissions);
        Set<Long> readySubmissionIds = submissions.stream()
                .filter(AnalyzeStatusResolver::isReady)
                .map(SubmissionEntity::getId)
                .filter(Objects::nonNull)
                .collect(LinkedHashSet::new, Set::add, Set::addAll);
        List<TaskSimilarityPairEntity> similarityPairs = taskIds.isEmpty()
                ? List.of()
                : similarityPairRepo.findByTaskIdIn(taskIds);
        Map<Long, SimilaritySnapshot> similarityBySubmissionId = buildSimilaritySnapshots(similarityPairs, readySubmissionIds);

        return new Scope(
                coursesById,
                courseStudentCountByCourseId,
                tasksById,
                submissions,
                latestReviewLogBySubmissionId,
                declarationBySubmissionId,
                sourceLinksBySubmissionId,
                riskBySubmissionId,
                similarityPairs,
                similarityBySubmissionId,
                studentIds
        );
    }

    private Map<Long, ReviewLogEntity> latestReviewLogs(List<Long> submissionIds) {
        if (submissionIds == null || submissionIds.isEmpty()) {
            return Map.of();
        }

        Map<Long, ReviewLogEntity> latest = new HashMap<>();
        for (ReviewLogEntity log : reviewLogRepo.findBySubmissionIdIn(submissionIds)) {
            if (log.getSubmissionId() == null || log.getDecision() == null || !REVIEWED_DECISIONS.contains(log.getDecision())) {
                continue;
            }
            latest.merge(log.getSubmissionId(), log, (left, right) -> {
                LocalDateTime leftTs = left.getCreatedAt();
                LocalDateTime rightTs = right.getCreatedAt();
                if (leftTs == null) {
                    return right;
                }
                if (rightTs == null) {
                    return left;
                }
                return rightTs.isAfter(leftTs) ? right : left;
            });
        }
        return latest;
    }

    private Map<Long, RiskSnapshot> buildRiskSnapshots(List<SubmissionEntity> submissions) {
        if (submissions == null || submissions.isEmpty()) {
            return Map.of();
        }
        List<Long> submissionIds = submissions.stream().map(SubmissionEntity::getId).toList();

        Map<Long, Integer> textLengthBySubmissionId = new HashMap<>();
        for (DocumentContentEntity content : contentRepo.findAllById(submissionIds)) {
            textLengthBySubmissionId.put(content.getSubmissionId(),
                    content.getContentText() == null ? 0 : content.getContentText().length());
        }

        List<RiskSegmentEntity> segments = riskSegmentRepo.findBySubmissionIdIn(submissionIds);

        Map<Long, List<RiskSegmentEntity>> segmentsBySubmissionId = new HashMap<>();
        Map<Long, RiskSegmentEntity> segmentsById = new HashMap<>();
        for (RiskSegmentEntity segment : segments) {
            segmentsBySubmissionId.computeIfAbsent(segment.getSubmissionId(), key -> new ArrayList<>()).add(segment);
            segmentsById.put(segment.getId(), segment);
        }

        List<Long> segmentIds = segments.stream().map(RiskSegmentEntity::getId).toList();
        List<RiskTagEntity> tags = segmentIds.isEmpty() ? List.of() : riskTagRepo.findBySegmentIdIn(segmentIds);
        Map<Long, List<RiskTagEntity>> tagsBySegmentId = new HashMap<>();
        for (RiskTagEntity tag : tags) {
            if (!segmentsById.containsKey(tag.getSegmentId())) {
                continue;
            }
            tagsBySegmentId.computeIfAbsent(tag.getSegmentId(), key -> new ArrayList<>()).add(tag);
        }

        Map<Long, RiskSnapshot> result = new HashMap<>();
        for (SubmissionEntity submission : submissions) {
            Long submissionId = submission.getId();
            if (!AnalyzeStatusResolver.isReady(submission)) {
                result.put(submissionId, new RiskSnapshot(0, "LOW", 0, 0, 0, List.of()));
                continue;
            }
            List<RiskSegmentEntity> submissionSegments = segmentsBySubmissionId.getOrDefault(submissionId, List.of());
            List<RiskTagEntity> submissionTags = submissionSegments.stream()
                    .flatMap(segment -> tagsBySegmentId.getOrDefault(segment.getId(), List.of()).stream())
                    .toList();
            if (submissionTags.isEmpty()) {
                result.put(submissionId, new RiskSnapshot(0, "LOW", 0, 0, 0, List.of()));
                continue;
            }

            List<RiskScoreCalculator.SegmentScore> scoreSegments = submissionSegments.stream()
                    .map(segment -> new RiskScoreCalculator.SegmentScore(
                            segment.getStartPos() == null ? 0 : segment.getStartPos(),
                            segment.getEndPos() == null ? 0 : segment.getEndPos(),
                            tagsBySegmentId.getOrDefault(segment.getId(), List.of()).stream()
                                    .map(tag -> {
                                        Map<String, Object> evidence = parseEvidence(tag);
                                        return new RiskScoreCalculator.TagScore(
                                                String.valueOf(tag.getId()),
                                                tag.getRuleCode(),
                                                RiskScoreCalculator.scopeOf(tag.getRuleCode(), evidence),
                                                tag.getStatus(),
                                                RiskScoreCalculator.effectiveScore(tag.getScore(), evidence),
                                                RiskScoreCalculator.styleThirdSelectionThreshold(evidence)
                                        );
                                    })
                                    .toList()
                    ))
                    .toList();
            java.util.Set<String> selectedStyleTagIds = RiskScoreCalculator.selectActiveStyleTagIds(scoreSegments);
            List<RiskTagEntity> activeSubmissionTags = submissionTags.stream()
                    .filter(tag -> !"DISMISSED".equalsIgnoreCase(tag.getStatus()))
                    .filter(tag -> !"STYLE_JUMP".equalsIgnoreCase(tag.getRuleCode())
                            || selectedStyleTagIds.contains(String.valueOf(tag.getId())))
                    .toList();

            int riskScore = RiskScoreCalculator.riskScore(
                    textLengthBySubmissionId.getOrDefault(submissionId, 0),
                    scoreSegments
            );
            int pendingRiskCount = (int) activeSubmissionTags.stream()
                    .filter(tag -> "PENDING".equals(tag.getStatus()))
                    .count();
            int confirmedRiskCount = (int) activeSubmissionTags.stream()
                    .filter(tag -> "CONFIRMED".equals(tag.getStatus()))
                    .count();

            Map<String, Double> maxScoreByRule = new HashMap<>();
            for (RiskTagEntity tag : activeSubmissionTags) {
                if (tag.getRuleCode() == null || tag.getRuleCode().isBlank()) {
                    continue;
                }
                maxScoreByRule.merge(tag.getRuleCode(),
                        RiskScoreCalculator.effectiveScore(tag.getScore(), parseEvidence(tag)),
                        Math::max);
            }

            List<String> topRules = maxScoreByRule.entrySet().stream()
                    .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                    .map(Map.Entry::getKey)
                    .limit(4)
                    .toList();

            result.put(submissionId, new RiskSnapshot(
                    riskScore,
                    resolveSeverity(riskScore),
                    pendingRiskCount,
                    confirmedRiskCount,
                    activeSubmissionTags.size(),
                    topRules
            ));
        }
        return result;
    }

    private Map<Long, SimilaritySnapshot> buildSimilaritySnapshots(List<TaskSimilarityPairEntity> pairs,
                                                                   Set<Long> readySubmissionIds) {
        if (pairs == null || pairs.isEmpty()) {
            return Map.of();
        }

        Map<Long, SimilarityAccumulator> accumulators = new HashMap<>();
        for (TaskSimilarityPairEntity pair : pairs) {
            if (!readyForSimilarity(pair, readySubmissionIds)) {
                continue;
            }
            int score = percent(pair.getPairScore());
            mergeSimilarityAccumulator(accumulators, pair.getLeftSubmissionId(), pair, score);
            mergeSimilarityAccumulator(accumulators, pair.getRightSubmissionId(), pair, score);
        }

        Map<Long, SimilaritySnapshot> result = new HashMap<>();
        for (Map.Entry<Long, SimilarityAccumulator> entry : accumulators.entrySet()) {
            SimilarityAccumulator acc = entry.getValue();
            result.put(entry.getKey(), new SimilaritySnapshot(
                    acc.maxScore,
                    acc.pendingCount,
                    acc.confirmedCount,
                    acc.dismissedCount
            ));
        }
        return result;
    }

    private boolean readyForSimilarity(TaskSimilarityPairEntity pair, Set<Long> readySubmissionIds) {
        if (pair == null || readySubmissionIds == null || readySubmissionIds.isEmpty()) {
            return false;
        }
        return readySubmissionIds.contains(pair.getLeftSubmissionId())
                && readySubmissionIds.contains(pair.getRightSubmissionId());
    }

    private void mergeSimilarityAccumulator(Map<Long, SimilarityAccumulator> accumulators,
                                            Long submissionId,
                                            TaskSimilarityPairEntity pair,
                                            int score) {
        if (submissionId == null) {
            return;
        }
        SimilarityAccumulator acc = accumulators.computeIfAbsent(submissionId, key -> new SimilarityAccumulator());
        acc.maxScore = Math.max(acc.maxScore, score);
        String status = pair.getStatus() == null ? "PENDING" : pair.getStatus();
        if ("CONFIRMED".equals(status)) {
            acc.confirmedCount++;
        } else if ("DISMISSED".equals(status)) {
            acc.dismissedCount++;
        } else {
            acc.pendingCount++;
        }
    }

    private List<SubmissionProfile> buildProfiles(Scope scope) {
        List<SubmissionProfile> profiles = new ArrayList<>();
        for (SubmissionEntity submission : scope.submissions()) {
            TaskEntity task = scope.tasksById().get(submission.getTaskId());
            RiskSnapshot risk = scope.riskBySubmissionId().getOrDefault(
                    submission.getId(),
                    new RiskSnapshot(0, "LOW", 0, 0, 0, List.of())
            );
            SimilaritySnapshot similarity = scope.similarityBySubmissionId().getOrDefault(
                    submission.getId(),
                    new SimilaritySnapshot(0, 0, 0, 0)
            );
            DeclarationEntity declaration = scope.declarationBySubmissionId().get(submission.getId());
            List<SourceLinkEntity> sourceLinks = scope.sourceLinksBySubmissionId().getOrDefault(submission.getId(), List.of());
            ReviewLogEntity latestReview = scope.latestReviewLogBySubmissionId().get(submission.getId());

            String analyzeStatus = AnalyzeStatusResolver.normalize(submission);
            boolean analysisReady = "DONE".equals(analyzeStatus);
            boolean submitted = submission.getSubmittedAt() != null;
            boolean declaredAi = declaration != null && declaration.getUsedAi() != null && declaration.getUsedAi() == 1;
            boolean hasAiSources = sourceLinks.stream().anyMatch(link -> AI_SOURCE_TYPES.contains(link.getSourceType()));
            boolean hasUnsourced = sourceLinks.stream().anyMatch(link -> link.getUnsourced() != null && link.getUnsourced() == 1);
            boolean suspicious = analysisReady && (risk.confirmedRiskCount() > 0
                    || similarity.confirmedCount() > 0
                    || risk.riskScore() >= 65
                    || similarity.maxScore() >= 85);
            boolean onTime = submitted
                    && task != null
                    && task.getDeadlineAt() != null
                    && !submission.getSubmittedAt().isAfter(task.getDeadlineAt());

            BigDecimal score = submission.getScore() != null
                    ? submission.getScore()
                    : latestReview == null ? null : latestReview.getScore();

            profiles.add(new SubmissionProfile(
                    submission,
                    task,
                    risk,
                    similarity,
                    analyzeStatus,
                    analysisReady,
                    submitted,
                    suspicious,
                    onTime,
                    declaredAi,
                    hasAiSources,
                    hasUnsourced,
                    score
            ));
        }
        return profiles;
    }

    private Map<String, Object> buildSummary(Scope scope, List<SubmissionProfile> profiles) {
        List<SubmissionProfile> submittedProfiles = profiles.stream()
                .filter(SubmissionProfile::submitted)
                .toList();
        List<SubmissionProfile> scoredProfiles = submittedProfiles.stream()
                .filter(profile -> profile.score() != null)
                .toList();

        int reviewBacklogCount = (int) profiles.stream()
                .filter(profile -> TeacherSubmissionStates.isDefaultReviewInboxState(profile.submission().getState()))
                .count();
        int highRiskSubmissionCount = (int) submittedProfiles.stream()
                .filter(SubmissionProfile::suspicious)
                .count();
        Set<Long> flaggedStudentIds = new LinkedHashSet<>();
        for (SubmissionProfile profile : submittedProfiles) {
            if (profile.suspicious() && profile.submission().getStudentId() != null) {
                flaggedStudentIds.add(profile.submission().getStudentId());
            }
        }

        int totalExpected = scope.tasksById().values().stream()
                .filter(task -> task.getCourseId() != null)
                .mapToInt(task -> scope.courseStudentCountByCourseId().getOrDefault(task.getCourseId(), 0))
                .sum();
        int submittedCount = submittedProfiles.size();
        double completionRate = totalExpected == 0 ? 0D : percentage(submittedCount, totalExpected);
        double onTimeRate = percentage(
                submittedProfiles.stream().filter(SubmissionProfile::onTime).count(),
                submittedCount
        );
        double flaggedSubmissionRate = percentage(highRiskSubmissionCount, submittedCount);
        double flaggedStudentRate = percentage(flaggedStudentIds.size(), scope.studentIds().size());
        double averageScore = averageBigDecimal(scoredProfiles.stream().map(SubmissionProfile::score).toList());
        double avgRiskScore = round1(submittedProfiles.stream()
                .filter(SubmissionProfile::analysisReady)
                .mapToInt(profile -> profile.risk().riskScore())
                .average()
                .orElse(0D));
        int reviewedCount = (int) profiles.stream()
                .filter(profile -> List.of("PASSED", "NEED_REVISION", "REJECTED").contains(profile.submission().getState()))
                .count();
        int declaredAiCount = (int) submittedProfiles.stream()
                .filter(SubmissionProfile::declaredAi)
                .count();
        int analysisPendingCount = (int) submittedProfiles.stream()
                .filter(profile -> List.of("PENDING", "RUNNING").contains(profile.analyzeStatus()))
                .count();
        int analysisFailedCount = (int) submittedProfiles.stream()
                .filter(profile -> "FAILED".equals(profile.analyzeStatus()))
                .count();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("courseCount", scope.coursesById().size());
        summary.put("studentCount", scope.studentIds().size());
        summary.put("taskCount", scope.tasksById().size());
        summary.put("submissionCount", profiles.size());
        summary.put("reviewBacklogCount", reviewBacklogCount);
        summary.put("completionRate", completionRate);
        summary.put("onTimeRate", onTimeRate);
        summary.put("flaggedSubmissionRate", flaggedSubmissionRate);
        summary.put("flaggedStudentRate", flaggedStudentRate);
        summary.put("averageScore", scoredProfiles.isEmpty() ? null : averageScore);
        summary.put("avgRiskScore", avgRiskScore);
        summary.put("highRiskSubmissionCount", highRiskSubmissionCount);
        summary.put("confirmedIssueCount", (int) submittedProfiles.stream()
                .filter(SubmissionProfile::analysisReady)
                .filter(profile -> profile.risk().confirmedRiskCount() > 0 || profile.similarity().confirmedCount() > 0)
                .count());
        summary.put("reviewedCount", reviewedCount);
        summary.put("aiDeclarationRate", percentage(declaredAiCount, submittedCount));
        summary.put("analysisPendingCount", analysisPendingCount);
        summary.put("analysisFailedCount", analysisFailedCount);
        return summary;
    }

    private List<Map<String, Object>> buildTrend(Scope scope, List<SubmissionProfile> profiles) {
        LocalDate currentWeek = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        Map<LocalDate, TrendAccumulator> buckets = new LinkedHashMap<>();
        for (int i = 7; i >= 0; i--) {
            buckets.put(currentWeek.minusWeeks(i), new TrendAccumulator());
        }

        for (SubmissionProfile profile : profiles) {
            if (!profile.submitted() || profile.submission().getSubmittedAt() == null) {
                continue;
            }
            LocalDate bucket = weekStart(profile.submission().getSubmittedAt().toLocalDate());
            TrendAccumulator acc = buckets.get(bucket);
            if (acc == null) {
                continue;
            }
            acc.submissionCount++;
            if (profile.analysisReady()) {
                acc.riskScoreSum += profile.risk().riskScore();
                acc.riskScoreCount++;
            }
            if (profile.suspicious()) {
                acc.flaggedCount++;
            }
        }

        for (ReviewLogEntity log : scope.latestReviewLogBySubmissionId().values()) {
            if (log.getCreatedAt() == null) {
                continue;
            }
            LocalDate bucket = weekStart(log.getCreatedAt().toLocalDate());
            TrendAccumulator acc = buckets.get(bucket);
            if (acc == null) {
                continue;
            }
            acc.reviewCount++;
            if (log.getScore() != null) {
                acc.scoreSum += log.getScore().doubleValue();
                acc.scoreCount++;
            }
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<LocalDate, TrendAccumulator> entry : buckets.entrySet()) {
            TrendAccumulator acc = entry.getValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("label", TREND_LABEL_FORMAT.format(entry.getKey()));
            row.put("submissionCount", acc.submissionCount);
            row.put("reviewCount", acc.reviewCount);
            row.put("flaggedCount", acc.flaggedCount);
            row.put("averageScore", acc.scoreCount == 0 ? null : round1(acc.scoreSum / acc.scoreCount));
            row.put("averageRiskScore", acc.riskScoreCount == 0 ? 0D : round1(acc.riskScoreSum / acc.riskScoreCount));
            rows.add(row);
        }
        return rows;
    }

    private List<Map<String, Object>> buildTaskCompletion(Scope scope, List<SubmissionProfile> profiles) {
        Map<Long, List<SubmissionProfile>> profilesByTaskId = new HashMap<>();
        for (SubmissionProfile profile : profiles) {
            profilesByTaskId.computeIfAbsent(profile.submission().getTaskId(), key -> new ArrayList<>()).add(profile);
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        for (TaskEntity task : scope.tasksById().values()) {
            List<SubmissionProfile> taskProfiles = profilesByTaskId.getOrDefault(task.getId(), List.of());
            int expectedCount = task.getCourseId() == null
                    ? taskProfiles.size()
                    : scope.courseStudentCountByCourseId().getOrDefault(task.getCourseId(), 0);
            int submittedCount = (int) taskProfiles.stream().filter(SubmissionProfile::submitted).count();
            int inProgressCount = (int) taskProfiles.stream()
                    .filter(profile -> !profile.submitted() && !"INIT".equals(profile.submission().getState()))
                    .count();
            int passedCount = (int) taskProfiles.stream()
                    .filter(profile -> "PASSED".equals(profile.submission().getState()))
                    .count();
            int revisionCount = (int) taskProfiles.stream()
                    .filter(profile -> List.of("NEED_REVISION", "REJECTED").contains(profile.submission().getState()))
                    .count();
            List<BigDecimal> scores = taskProfiles.stream()
                    .map(SubmissionProfile::score)
                    .filter(Objects::nonNull)
                    .toList();

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("taskId", String.valueOf(task.getId()));
            row.put("title", task.getTitle());
            row.put("courseName", task.getCourseId() == null
                    ? "自由任务"
                    : Optional.ofNullable(scope.coursesById().get(task.getCourseId())).map(CourseEntity::getName).orElse("未关联班级"));
            row.put("deadline", task.getDeadlineAt() == null ? null : task.getDeadlineAt().toString());
            row.put("expectedCount", expectedCount);
            row.put("submittedCount", submittedCount);
            row.put("inProgressCount", inProgressCount);
            row.put("passedCount", passedCount);
            row.put("revisionCount", revisionCount);
            row.put("completionRate", expectedCount == 0 ? 0D : percentage(submittedCount, expectedCount));
            row.put("averageScore", scores.isEmpty() ? null : averageBigDecimal(scores));
            row.put("averageRiskScore", round1(taskProfiles.stream()
                    .filter(SubmissionProfile::analysisReady)
                    .mapToInt(profile -> profile.risk().riskScore())
                    .average()
                    .orElse(0D)));
            rows.add(row);
        }

        rows.sort(Comparator
                .comparing((Map<String, Object> row) -> ((Number) row.get("completionRate")).doubleValue())
                .thenComparing(row -> {
                    String deadline = (String) row.get("deadline");
                    return deadline == null ? "9999-12-31T23:59:59" : deadline;
                }));
        return rows;
    }

    private List<Map<String, Object>> buildScoreDistribution(List<SubmissionProfile> profiles) {
        Map<String, Integer> buckets = new LinkedHashMap<>();
        buckets.put("90-100", 0);
        buckets.put("80-89", 0);
        buckets.put("70-79", 0);
        buckets.put("60-69", 0);
        buckets.put("<60", 0);
        buckets.put("未评分", 0);

        for (SubmissionProfile profile : profiles) {
            if (!profile.submitted()) {
                continue;
            }
            if (profile.score() == null) {
                buckets.computeIfPresent("未评分", (key, value) -> value + 1);
                continue;
            }
            double score = profile.score().doubleValue();
            if (score >= 90D) {
                buckets.computeIfPresent("90-100", (key, value) -> value + 1);
            } else if (score >= 80D) {
                buckets.computeIfPresent("80-89", (key, value) -> value + 1);
            } else if (score >= 70D) {
                buckets.computeIfPresent("70-79", (key, value) -> value + 1);
            } else if (score >= 60D) {
                buckets.computeIfPresent("60-69", (key, value) -> value + 1);
            } else {
                buckets.computeIfPresent("<60", (key, value) -> value + 1);
            }
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : buckets.entrySet()) {
            rows.add(Map.of(
                    "label", entry.getKey(),
                    "count", entry.getValue()
            ));
        }
        return rows;
    }

    private Map<String, Object> buildReviewFlow(Scope scope, List<SubmissionProfile> profiles) {
        int inProgressCount = (int) profiles.stream()
                .filter(profile -> List.of("DRAFT", "DECLARED", "REFLECTED").contains(profile.submission().getState()))
                .count();
        int submittedCount = (int) profiles.stream()
                .filter(profile -> "SUBMITTED".equals(profile.submission().getState()))
                .count();
        int underReviewCount = (int) profiles.stream()
                .filter(profile -> TeacherSubmissionStates.isReviewable(profile.submission().getState()))
                .count();
        int passedCount = (int) profiles.stream()
                .filter(profile -> "PASSED".equals(profile.submission().getState()))
                .count();
        int revisionCount = (int) profiles.stream()
                .filter(profile -> List.of("NEED_REVISION", "REJECTED").contains(profile.submission().getState()))
                .count();
        int resubmittedCount = (int) profiles.stream()
                .filter(profile -> profile.submission().getRevisionRound() != null && profile.submission().getRevisionRound() > 0)
                .filter(SubmissionProfile::submitted)
                .count();

        Map<String, Integer> decisionCounts = new LinkedHashMap<>();
        decisionCounts.put("通过", 0);
        decisionCounts.put("待修改", 0);
        for (SubmissionProfile profile : profiles) {
            String decision = profile.submission().getReviewDecision();
            if ("PASS".equals(decision)) {
                decisionCounts.computeIfPresent("通过", (key, value) -> value + 1);
            } else if ("NEED_REVISION".equals(decision) || "REJECT".equals(decision)) {
                decisionCounts.computeIfPresent("待修改", (key, value) -> value + 1);
            }
        }

        List<Map<String, Object>> stages = List.of(
                stageRow("draft", "进行中", inProgressCount),
                stageRow("submitted", "已提交", submittedCount),
                stageRow("reviewing", "复核中", underReviewCount),
                stageRow("passed", "已通过", passedCount),
                stageRow("revision", "待修改", revisionCount)
        );

        List<Map<String, Object>> links = new ArrayList<>();
        addFlowLink(links, "进行中", "已提交", submittedCount + underReviewCount + passedCount + revisionCount);
        addFlowLink(links, "已提交", "复核中", underReviewCount + passedCount + revisionCount);
        addFlowLink(links, "复核中", "已通过", passedCount);
        addFlowLink(links, "复核中", "待修改", revisionCount);
        addFlowLink(links, "待修改", "再次提交", resubmittedCount);

        List<Map<String, Object>> revisionRounds = List.of(
                Map.of("label", "首轮提交", "value", (int) profiles.stream()
                        .filter(profile -> profile.submission().getRevisionRound() == null || profile.submission().getRevisionRound() == 0)
                        .count()),
                Map.of("label", "二次提交", "value", (int) profiles.stream()
                        .filter(profile -> profile.submission().getRevisionRound() != null && profile.submission().getRevisionRound() == 1)
                        .count()),
                Map.of("label", "三次及以上", "value", (int) profiles.stream()
                        .filter(profile -> profile.submission().getRevisionRound() != null && profile.submission().getRevisionRound() >= 2)
                        .count())
        );

        List<Map<String, Object>> decisions = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : decisionCounts.entrySet()) {
            decisions.add(Map.of("label", entry.getKey(), "value", entry.getValue()));
        }

        Map<String, Object> flow = new LinkedHashMap<>();
        flow.put("stages", stages);
        flow.put("links", links);
        flow.put("revisionRounds", revisionRounds);
        flow.put("decisions", decisions);
        return flow;
    }

    private Map<String, Object> buildIntegrity(Scope scope, List<SubmissionProfile> profiles) {
        Map<String, Integer> riskSeverityCounts = new LinkedHashMap<>();
        riskSeverityCounts.put("低风险", 0);
        riskSeverityCounts.put("中风险", 0);
        riskSeverityCounts.put("高风险", 0);

        for (SubmissionProfile profile : profiles) {
            if (!profile.submitted()) {
                continue;
            }
            if (!profile.analysisReady()) {
                continue;
            }
            String label = switch (profile.risk().riskSeverity()) {
                case "HIGH" -> "高风险";
                case "MID" -> "中风险";
                default -> "低风险";
            };
            riskSeverityCounts.computeIfPresent(label, (key, value) -> value + 1);
        }

        Map<String, Integer> similarityStatusCounts = new LinkedHashMap<>();
        similarityStatusCounts.put("待审查", 0);
        similarityStatusCounts.put("已确认", 0);
        similarityStatusCounts.put("已排除", 0);
        Set<Long> readySubmissionIds = profiles.stream()
                .filter(SubmissionProfile::analysisReady)
                .map(profile -> profile.submission().getId())
                .filter(Objects::nonNull)
                .collect(LinkedHashSet::new, Set::add, Set::addAll);
        for (TaskSimilarityPairEntity pair : scope.similarityPairs()) {
            if (!readyForSimilarity(pair, readySubmissionIds)) {
                continue;
            }
            String status = pair.getStatus() == null ? "PENDING" : pair.getStatus();
            if ("CONFIRMED".equals(status)) {
                similarityStatusCounts.computeIfPresent("已确认", (key, value) -> value + 1);
            } else if ("DISMISSED".equals(status)) {
                similarityStatusCounts.computeIfPresent("已排除", (key, value) -> value + 1);
            } else {
                similarityStatusCounts.computeIfPresent("待审查", (key, value) -> value + 1);
            }
        }

        Map<String, Integer> topRiskRules = new HashMap<>();
        for (SubmissionProfile profile : profiles) {
            if (!profile.analysisReady()) {
                continue;
            }
            for (String rule : profile.risk().topRules()) {
                topRiskRules.merge(rule, 1, Integer::sum);
            }
        }

        List<Map<String, Object>> topRuleRows = new ArrayList<>();
        topRiskRules.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(5)
                .forEach(entry -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("label", riskRuleLabel(entry.getKey()));
                    row.put("value", entry.getValue());
                    topRuleRows.add(row);
                });

        int aiDeclarationCount = (int) profiles.stream().filter(SubmissionProfile::declaredAi).count();
        int aiSourceSubmissionCount = (int) profiles.stream().filter(SubmissionProfile::hasAiSources).count();
        int unsourcedSubmissionCount = (int) profiles.stream().filter(SubmissionProfile::hasUnsourced).count();

        Map<String, Object> integrity = new LinkedHashMap<>();
        integrity.put("riskSeverity", toValueRows(riskSeverityCounts));
        integrity.put("similarityStatus", toValueRows(similarityStatusCounts));
        integrity.put("topRiskRules", topRuleRows);
        integrity.put("aiDeclarations", aiDeclarationCount);
        integrity.put("aiSourceSubmissions", aiSourceSubmissionCount);
        integrity.put("unsourcedSubmissionCount", unsourcedSubmissionCount);
        return integrity;
    }

    private List<Map<String, Object>> buildCourseComparison(Scope scope, List<SubmissionProfile> profiles) {
        Map<Long, List<SubmissionProfile>> profilesByCourseId = new HashMap<>();
        for (SubmissionProfile profile : profiles) {
            if (profile.task() == null || profile.task().getCourseId() == null) {
                continue;
            }
            profilesByCourseId.computeIfAbsent(profile.task().getCourseId(), key -> new ArrayList<>()).add(profile);
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        for (CourseEntity course : scope.coursesById().values()) {
            List<SubmissionProfile> courseProfiles = profilesByCourseId.getOrDefault(course.getId(), List.of());
            int studentCount = scope.courseStudentCountByCourseId().getOrDefault(course.getId(), 0);
            long taskCount = scope.tasksById().values().stream()
                    .filter(task -> Objects.equals(task.getCourseId(), course.getId()))
                    .count();
            int expected = (int) (studentCount * taskCount);
            int submittedCount = (int) courseProfiles.stream().filter(SubmissionProfile::submitted).count();
            List<BigDecimal> scores = courseProfiles.stream()
                    .map(SubmissionProfile::score)
                    .filter(Objects::nonNull)
                    .toList();

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("courseId", String.valueOf(course.getId()));
            row.put("name", course.getName());
            row.put("term", course.getTerm());
            row.put("studentCount", studentCount);
            row.put("taskCount", (int) taskCount);
            row.put("submissionCount", courseProfiles.size());
            row.put("completionRate", expected == 0 ? 0D : percentage(submittedCount, expected));
            row.put("averageScore", scores.isEmpty() ? null : averageBigDecimal(scores));
            row.put("flaggedRate", percentage(
                    courseProfiles.stream().filter(SubmissionProfile::suspicious).count(),
                    submittedCount
            ));
            row.put("reviewBacklogCount", (int) courseProfiles.stream()
                    .filter(profile -> TeacherSubmissionStates.isDefaultReviewInboxState(profile.submission().getState()))
                    .count());
            row.put("onTimeRate", percentage(
                    courseProfiles.stream().filter(SubmissionProfile::onTime).count(),
                    submittedCount
            ));
            row.put("averageRiskScore", round1(courseProfiles.stream()
                    .filter(SubmissionProfile::analysisReady)
                    .mapToInt(profile -> profile.risk().riskScore())
                    .average()
                    .orElse(0D)));
            rows.add(row);
        }

        rows.sort(Comparator
                .comparing((Map<String, Object> row) -> ((Number) row.get("flaggedRate")).doubleValue(), Comparator.reverseOrder())
                .thenComparing(row -> ((Number) row.get("completionRate")).doubleValue()));
        return rows;
    }

    private Map<String, Object> parseEvidence(RiskTagEntity tag) {
        try {
            return Json.from(
                    tag.getEvidenceJson() == null ? "{}" : tag.getEvidenceJson(),
                    new TypeReference<Map<String, Object>>() {}
            );
        } catch (Exception ignored) {
            return Map.of();
        }
    }

    private String resolveSeverity(int riskScore) {
        if (riskScore >= 65) {
            return "HIGH";
        }
        if (riskScore >= 40) {
            return "MID";
        }
        return "LOW";
    }

    private String riskRuleLabel(String ruleCode) {
        return switch (ruleCode) {
            case "BURST_INSERT" -> "短时激增";
            case "DEADLINE_RUSH" -> "截止突击";
            case "VERSION_JUMP" -> "版本跳变";
            // 保留既有规则名称，避免和现有报告/文档口径脱节；
            // 当前实际语义已经调整为：显式 AI / 外部粘贴内容后续人工改写不足。
            case "UNSOURCED_LARGE" -> "AI/粘贴少改";
            case "DECLARATION_MISMATCH" -> "声明不符";
            case "STYLE_JUMP" -> "风格突变";
            default -> ruleCode;
        };
    }

    private List<Map<String, Object>> toValueRows(Map<String, Integer> counts) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            rows.add(Map.of("label", entry.getKey(), "value", entry.getValue()));
        }
        return rows;
    }

    private Map<String, Object> stageRow(String key, String label, int value) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("key", key);
        row.put("label", label);
        row.put("value", value);
        return row;
    }

    private void addFlowLink(List<Map<String, Object>> links, String source, String target, int value) {
        if (value <= 0) {
            return;
        }
        links.add(Map.of("source", source, "target", target, "value", value));
    }

    private LocalDate weekStart(LocalDate date) {
        return date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private double percentage(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0D;
        }
        return round1(numerator * 100D / denominator);
    }

    private double round1(double value) {
        return Math.round(value * 10D) / 10D;
    }

    private double averageBigDecimal(List<BigDecimal> values) {
        if (values == null || values.isEmpty()) {
            return 0D;
        }
        return round1(values.stream().mapToDouble(BigDecimal::doubleValue).average().orElse(0D));
    }

    private int percent(BigDecimal value) {
        return value == null ? 0 : (int) Math.round(value.doubleValue() * 100D);
    }

    private record Scope(
            Map<Long, CourseEntity> coursesById,
            Map<Long, Integer> courseStudentCountByCourseId,
            Map<Long, TaskEntity> tasksById,
            List<SubmissionEntity> submissions,
            Map<Long, ReviewLogEntity> latestReviewLogBySubmissionId,
            Map<Long, DeclarationEntity> declarationBySubmissionId,
            Map<Long, List<SourceLinkEntity>> sourceLinksBySubmissionId,
            Map<Long, RiskSnapshot> riskBySubmissionId,
            List<TaskSimilarityPairEntity> similarityPairs,
            Map<Long, SimilaritySnapshot> similarityBySubmissionId,
            Set<Long> studentIds
    ) {}

    private record SubmissionProfile(
            SubmissionEntity submission,
            TaskEntity task,
            RiskSnapshot risk,
            SimilaritySnapshot similarity,
            String analyzeStatus,
            boolean analysisReady,
            boolean submitted,
            boolean suspicious,
            boolean onTime,
            boolean declaredAi,
            boolean hasAiSources,
            boolean hasUnsourced,
            BigDecimal score
    ) {}

    private record RiskSnapshot(
            int riskScore,
            String riskSeverity,
            int pendingRiskCount,
            int confirmedRiskCount,
            int riskCount,
            List<String> topRules
    ) {}

    private record SimilaritySnapshot(
            int maxScore,
            int pendingCount,
            int confirmedCount,
            int dismissedCount
    ) {}

    private static class SimilarityAccumulator {
        int maxScore;
        int pendingCount;
        int confirmedCount;
        int dismissedCount;
    }

    private static class TrendAccumulator {
        int submissionCount;
        int reviewCount;
        int flaggedCount;
        double scoreSum;
        int scoreCount;
        double riskScoreSum;
        int riskScoreCount;
    }
}
