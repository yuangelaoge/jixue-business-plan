package com.jixue.backend.teacher;

import com.jixue.backend.analysis.TaskSimilarityService;
import com.jixue.backend.common.AnalyzeStatusResolver;
import com.jixue.backend.common.Json;
import com.jixue.backend.course.CourseService;
import com.jixue.backend.domain.CourseEntity;
import com.jixue.backend.domain.DocumentContentEntity;
import com.jixue.backend.domain.RiskSegmentEntity;
import com.jixue.backend.domain.RiskTagEntity;
import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.domain.TaskEntity;
import com.jixue.backend.domain.UserEntity;
import com.jixue.backend.repo.Repos.RiskSegmentRepo;
import com.jixue.backend.repo.Repos.RiskTagRepo;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import com.jixue.backend.repo.Repos.TaskRepo;
import com.jixue.backend.repo.Repos.UserRepo;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
public class TeacherSubmissionSummaryService {

    public record SubmissionSummary(
            Long submissionId,
            Long taskId,
            String taskTitle,
            Long courseId,
            String courseName,
            Long studentId,
            String studentName,
            String state,
            String analyzeStatus,
            Integer wordCount,
            LocalDateTime submittedAt,
            Integer riskScore,
            String riskSeverity,
            int pendingRiskCount,
            int riskCount,
            List<String> topRules,
            int maxPeerSimilarityScore,
            int similarPeerCount
    ) {}

    public record PageResult<T>(List<T> records, long total, int page, int size) {}

    private record RiskMetrics(
            Integer riskScore,
            String riskSeverity,
            int pendingRiskCount,
            int riskCount,
            List<String> topRules
    ) {}

    private final TaskRepo taskRepo;
    private final SubmissionRepo submissionRepo;
    private final com.jixue.backend.repo.Repos.DocumentContentRepo contentRepo;
    private final RiskSegmentRepo riskSegmentRepo;
    private final RiskTagRepo riskTagRepo;
    private final UserRepo userRepo;
    private final CourseService courseService;
    private final TaskSimilarityService taskSimilarityService;

    public TeacherSubmissionSummaryService(TaskRepo taskRepo,
                                           SubmissionRepo submissionRepo,
                                           com.jixue.backend.repo.Repos.DocumentContentRepo contentRepo,
                                           RiskSegmentRepo riskSegmentRepo,
                                           RiskTagRepo riskTagRepo,
                                           UserRepo userRepo,
                                           CourseService courseService,
                                           TaskSimilarityService taskSimilarityService) {
        this.taskRepo = taskRepo;
        this.submissionRepo = submissionRepo;
        this.contentRepo = contentRepo;
        this.riskSegmentRepo = riskSegmentRepo;
        this.riskTagRepo = riskTagRepo;
        this.userRepo = userRepo;
        this.courseService = courseService;
        this.taskSimilarityService = taskSimilarityService;
    }

    public PageResult<SubmissionSummary> listReviewInbox(Long teacherId,
                                                         Long courseId,
                                                         Long taskId,
                                                         String state,
                                                         int page,
                                                         int size) {
        List<SubmissionSummary> rows = loadSummaries(teacherId, courseId, taskId).stream()
                .filter(summary -> {
                    if (state == null || state.isBlank()) {
                        return TeacherSubmissionStates.isDefaultReviewInboxState(summary.state());
                    }
                    return state.equals(summary.state());
                })
                .sorted(Comparator
                        .comparing(SubmissionSummary::submittedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(summary -> summary.riskScore() == null ? -1 : summary.riskScore(), Comparator.reverseOrder()))
                .toList();
        return paginate(rows, page, size);
    }

    public PageResult<SubmissionSummary> listRiskBoard(Long teacherId,
                                                       Long courseId,
                                                       Long taskId,
                                                       String severity,
                                                       int page,
                                                       int size) {
        List<SubmissionSummary> rows = loadSummaries(teacherId, courseId, taskId).stream()
                .filter(summary -> summary.pendingRiskCount() > 0)
                .filter(summary -> severity == null || severity.isBlank() || severity.equals(summary.riskSeverity()))
                .sorted(Comparator
                        .comparing((SubmissionSummary summary) -> summary.riskScore() == null ? -1 : summary.riskScore(), Comparator.reverseOrder())
                        .thenComparing(SubmissionSummary::submittedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        return paginate(rows, page, size);
    }

    public PageResult<SubmissionSummary> listTaskSubmissions(Long teacherId,
                                                             Long taskId,
                                                             String state,
                                                             String riskLevel,
                                                             int page,
                                                             int size) {
        List<SubmissionSummary> rows = loadSummaries(teacherId, null, taskId).stream()
                .filter(summary -> state == null || state.isBlank() || state.equals(summary.state()))
                .filter(summary -> riskLevel == null || riskLevel.isBlank() || riskLevel.equals(summary.riskSeverity()))
                .sorted(Comparator
                        .comparing(SubmissionSummary::submittedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(SubmissionSummary::studentName, Comparator.nullsLast(String::compareTo)))
                .toList();
        return paginate(rows, page, size);
    }

    private List<SubmissionSummary> loadSummaries(Long teacherId, Long courseIdFilter, Long taskIdFilter) {
        List<CourseEntity> teacherCourses = courseService.listTeacherCourses(teacherId);
        Set<Long> teacherCourseIds = teacherCourses.stream()
                .map(CourseEntity::getId)
                .collect(LinkedHashSet::new, Set::add, Set::addAll);

        if (courseIdFilter != null && !teacherCourseIds.contains(courseIdFilter)) {
            return List.of();
        }

        Map<Long, TaskEntity> accessibleTasks = new LinkedHashMap<>();
        if (!teacherCourseIds.isEmpty()) {
            for (TaskEntity task : taskRepo.findByCourseIdIn(new ArrayList<>(teacherCourseIds))) {
                accessibleTasks.put(task.getId(), task);
            }
        }
        for (TaskEntity task : taskRepo.findByOwnerId(teacherId)) {
            accessibleTasks.put(task.getId(), task);
        }

        List<TaskEntity> scopedTasks = accessibleTasks.values().stream()
                .filter(task -> courseIdFilter == null || Objects.equals(task.getCourseId(), courseIdFilter))
                .filter(task -> taskIdFilter == null || Objects.equals(task.getId(), taskIdFilter))
                .toList();
        if (scopedTasks.isEmpty()) {
            return List.of();
        }

        Map<Long, TaskEntity> tasksById = scopedTasks.stream()
                .collect(LinkedHashMap::new, (map, task) -> map.put(task.getId(), task), Map::putAll);
        List<Long> taskIds = scopedTasks.stream().map(TaskEntity::getId).toList();
        List<SubmissionEntity> submissions = submissionRepo.findByTaskIdIn(taskIds);
        if (submissions.isEmpty()) {
            return List.of();
        }

        Map<Long, String> courseNames = courseService.courseNameMap(
                scopedTasks.stream()
                        .map(TaskEntity::getCourseId)
                        .filter(Objects::nonNull)
                        .toList()
        );

        Set<Long> studentIds = submissions.stream()
                .map(SubmissionEntity::getStudentId)
                .filter(Objects::nonNull)
                .collect(LinkedHashSet::new, Set::add, Set::addAll);
        Map<Long, String> studentNames = userRepo.findAllById(studentIds).stream()
                .collect(LinkedHashMap::new, (map, user) -> map.put(user.getId(), user.getName()), Map::putAll);

        Map<Long, RiskMetrics> metricsBySubmissionId = buildRiskMetrics(submissions);
        Map<Long, TaskSimilarityService.SubmissionSimilarityStats> similarityStatsBySubmissionId =
                taskSimilarityService.statsBySubmissionIds(
                        taskIds,
                        submissions.stream().map(SubmissionEntity::getId).toList()
                );

        return submissions.stream().map(submission -> {
            TaskEntity task = tasksById.get(submission.getTaskId());
            RiskMetrics metrics = metricsBySubmissionId.getOrDefault(submission.getId(), emptyRiskMetrics());
            TaskSimilarityService.SubmissionSimilarityStats similarityStats =
                    similarityStatsBySubmissionId.getOrDefault(submission.getId(),
                            new TaskSimilarityService.SubmissionSimilarityStats(0, 0));
            return new SubmissionSummary(
                    submission.getId(),
                    submission.getTaskId(),
                    task == null ? "" : task.getTitle(),
                    task == null ? null : task.getCourseId(),
                    task == null || task.getCourseId() == null ? "" : courseNames.getOrDefault(task.getCourseId(), ""),
                    submission.getStudentId(),
                    studentNames.getOrDefault(submission.getStudentId(), ""),
                    submission.getState(),
                    AnalyzeStatusResolver.normalize(submission),
                    submission.getWordCount() == null ? 0 : submission.getWordCount(),
                    submission.getSubmittedAt(),
                    metrics.riskScore(),
                    metrics.riskSeverity(),
                    metrics.pendingRiskCount(),
                    metrics.riskCount(),
                    metrics.topRules(),
                    similarityStats.maxPeerSimilarityScore(),
                    similarityStats.similarPeerCount()
            );
        }).toList();
    }

    private Map<Long, RiskMetrics> buildRiskMetrics(List<SubmissionEntity> submissions) {
        if (submissions == null || submissions.isEmpty()) {
            return Map.of();
        }
        List<Long> submissionIds = submissions.stream().map(SubmissionEntity::getId).toList();
        Map<Long, SubmissionEntity> submissionsById = submissions.stream()
                .collect(LinkedHashMap::new, (map, submission) -> map.put(submission.getId(), submission), Map::putAll);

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

        Map<Long, RiskMetrics> result = new HashMap<>();
        for (SubmissionEntity submission : submissions) {
            if (!AnalyzeStatusResolver.isReady(submission)) {
                result.put(submission.getId(), blockedRiskMetrics());
                continue;
            }
            List<RiskSegmentEntity> submissionSegments = segmentsBySubmissionId.getOrDefault(submission.getId(), List.of());
            List<RiskTagEntity> riskTags = submissionSegments.stream()
                    .flatMap(segment -> tagsBySegmentId.getOrDefault(segment.getId(), List.of()).stream())
                    .toList();
            if (riskTags.isEmpty()) {
                result.put(submission.getId(), emptyRiskMetrics());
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
            List<RiskTagEntity> activeRiskTags = riskTags.stream()
                    .filter(tag -> !"DISMISSED".equalsIgnoreCase(tag.getStatus()))
                    .filter(tag -> !"STYLE_JUMP".equalsIgnoreCase(tag.getRuleCode())
                            || selectedStyleTagIds.contains(String.valueOf(tag.getId())))
                    .toList();
            int riskScore = RiskScoreCalculator.riskScore(
                    textLengthBySubmissionId.getOrDefault(submission.getId(), 0),
                    scoreSegments
            );

            int pendingRiskCount = (int) activeRiskTags.stream()
                    .filter(tag -> "PENDING".equals(tag.getStatus()))
                    .count();

            Map<String, Double> maxScoreByRule = new HashMap<>();
            for (RiskTagEntity tag : activeRiskTags) {
                if (tag.getRuleCode() == null || tag.getRuleCode().isBlank()) {
                    continue;
                }
                double score = RiskScoreCalculator.effectiveScore(tag.getScore(), parseEvidence(tag));
                maxScoreByRule.merge(tag.getRuleCode(), score, Math::max);
            }

            List<String> topRules = maxScoreByRule.entrySet().stream()
                    .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                    .map(Map.Entry::getKey)
                    .limit(3)
                    .toList();

            result.put(submission.getId(), new RiskMetrics(
                    riskScore,
                    resolveSeverity(riskScore),
                    pendingRiskCount,
                    activeRiskTags.size(),
                    topRules
            ));
        }
        return result;
    }

    private Map<String, Object> parseEvidence(RiskTagEntity tag) {
        try {
            return Json.from(tag.getEvidenceJson() == null ? "{}" : tag.getEvidenceJson(),
                    new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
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

    private RiskMetrics emptyRiskMetrics() {
        return new RiskMetrics(0, "LOW", 0, 0, List.of());
    }

    private RiskMetrics blockedRiskMetrics() {
        return new RiskMetrics(null, null, 0, 0, List.of());
    }

    private <T> PageResult<T> paginate(List<T> rows, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = size > 0 ? size : 20;
        int from = Math.min((safePage - 1) * safeSize, rows.size());
        int to = Math.min(from + safeSize, rows.size());
        return new PageResult<>(rows.subList(from, to), rows.size(), safePage, safeSize);
    }
}
