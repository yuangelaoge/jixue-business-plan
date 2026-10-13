package com.jixue.backend.student;

import com.fasterxml.jackson.core.type.TypeReference;
import com.jixue.backend.common.Json;
import com.jixue.backend.common.CurrentReviewDto;
import com.jixue.backend.course.CourseService;
import com.jixue.backend.domain.CourseEntity;
import com.jixue.backend.domain.DeclarationEntity;
import com.jixue.backend.domain.KbDocEntity;
import com.jixue.backend.domain.ReflectionEntity;
import com.jixue.backend.domain.ReviewLogEntity;
import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.domain.TaskEntity;
import com.jixue.backend.domain.UserEntity;
import com.jixue.backend.repo.Repos.KbDocRepo;
import com.jixue.backend.repo.Repos.ReviewLogRepo;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import com.jixue.backend.repo.Repos.TaskRepo;
import com.jixue.backend.repo.Repos.UserRepo;
import com.jixue.backend.repo.Repos.DeclarationRepo;
import com.jixue.backend.repo.Repos.ReflectionRepo;
import com.jixue.backend.security.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/student/courses")
public class StudentCourseController {

    private final CourseService courseService;
    private final TaskRepo taskRepo;
    private final SubmissionRepo submissionRepo;
    private final UserRepo userRepo;
    private final KbDocRepo kbDocRepo;
    private final ReviewLogRepo reviewLogRepo;
    private final DeclarationRepo declarationRepo;
    private final ReflectionRepo reflectionRepo;
    private final com.jixue.backend.repo.Repos.ValidationTaskRepo validationTaskRepo;
    private final StudentTaskCategoryResolver taskCategoryResolver;

    public StudentCourseController(CourseService courseService,
                                   TaskRepo taskRepo,
                                   SubmissionRepo submissionRepo,
                                   UserRepo userRepo,
                                   KbDocRepo kbDocRepo,
                                   ReviewLogRepo reviewLogRepo,
                                   DeclarationRepo declarationRepo,
                                   ReflectionRepo reflectionRepo,
                                   com.jixue.backend.repo.Repos.ValidationTaskRepo validationTaskRepo,
                                   StudentTaskCategoryResolver taskCategoryResolver) {
        this.courseService = courseService;
        this.taskRepo = taskRepo;
        this.submissionRepo = submissionRepo;
        this.userRepo = userRepo;
        this.kbDocRepo = kbDocRepo;
        this.reviewLogRepo = reviewLogRepo;
        this.declarationRepo = declarationRepo;
        this.reflectionRepo = reflectionRepo;
        this.validationTaskRepo = validationTaskRepo;
        this.taskCategoryResolver = taskCategoryResolver;
    }

    private Map<Long, ReviewLogEntity> latestReviewLogs(List<Long> submissionIds) {
        if (submissionIds == null || submissionIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, ReviewLogEntity> latest = new LinkedHashMap<>();
        for (ReviewLogEntity log : reviewLogRepo.findBySubmissionIdIn(submissionIds)) {
            if (log.getSubmissionId() == null || log.getDecision() == null
                    || !List.of("PASS", "NEED_REVISION", "REJECT").contains(log.getDecision())) {
                continue;
            }
            latest.merge(log.getSubmissionId(), log, (left, right) -> {
                if (left.getCreatedAt() == null) {
                    return right;
                }
                if (right.getCreatedAt() == null) {
                    return left;
                }
                return right.getCreatedAt().isAfter(left.getCreatedAt()) ? right : left;
            });
        }
        return latest;
    }


    @GetMapping
    public List<Map<String, Object>> listCourses() {
        Long uid = CurrentUser.id();
        List<CourseEntity> courses = courseService.listStudentCourses(uid);
        if (courses.isEmpty()) {
            return List.of();
        }

        List<Long> courseIds = courses.stream()
                .map(CourseEntity::getId)
                .toList();
        LocalDateTime now = LocalDateTime.now();

        Map<Long, UserEntity> teachersById = userRepo.findAllById(
                        courses.stream()
                                .map(CourseEntity::getTeacherId)
                                .filter(Objects::nonNull)
                                .distinct()
                                .toList()
                ).stream()
                .collect(Collectors.toMap(UserEntity::getId, user -> user));

        Map<Long, SubmissionEntity> submissionsByTaskId = submissionRepo.findByStudentId(uid).stream()
                .collect(Collectors.toMap(
                        SubmissionEntity::getTaskId,
                        submission -> submission,
                        (left, right) -> {
                            LocalDateTime leftTs = left.getUpdatedAt() != null ? left.getUpdatedAt() : left.getCreatedAt();
                            LocalDateTime rightTs = right.getUpdatedAt() != null ? right.getUpdatedAt() : right.getCreatedAt();
                            if (leftTs == null) {
                                return right;
                            }
                            if (rightTs == null) {
                                return left;
                            }
                            return rightTs.isAfter(leftTs) ? right : left;
                        }
                ));

        Map<Long, List<TaskEntity>> tasksByCourseId = taskRepo.findByCourseIdIn(courseIds).stream()
                .filter(task -> "PUBLISHED".equals(task.getStatus()))
                .sorted(Comparator.comparing(TaskEntity::getDeadlineAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(TaskEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.groupingBy(TaskEntity::getCourseId, LinkedHashMap::new, Collectors.toList()));

        Map<Long, List<KbDocEntity>> docsByCourseId = kbDocRepo.findByCourseIdIn(courseIds).stream()
                .sorted(Comparator.comparing(KbDocEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.groupingBy(KbDocEntity::getCourseId, LinkedHashMap::new, Collectors.toList()));
        Map<Long, ReviewLogEntity> latestReviewLogs = latestReviewLogs(
                submissionsByTaskId.values().stream().map(SubmissionEntity::getId).toList()
        );
        List<Long> submissionIds = submissionsByTaskId.values().stream()
                .map(SubmissionEntity::getId)
                .toList();
        Map<Long, Long> pendingValidationCounts = validationTaskRepo.findBySubmissionIdIn(submissionIds).stream()
                .filter(task -> "PENDING".equalsIgnoreCase(task.getStatus()))
                .collect(Collectors.toMap(
                        com.jixue.backend.domain.ValidationTaskEntity::getSubmissionId,
                        task -> 1L,
                        Long::sum,
                        LinkedHashMap::new
                ));
        Set<Long> declarationSubmissionIds = declarationRepo.findBySubmissionIdIn(submissionIds).stream()
                .map(DeclarationEntity::getSubmissionId)
                .collect(Collectors.toSet());
        Set<Long> reflectionSubmissionIds = reflectionRepo.findBySubmissionIdIn(submissionIds).stream()
                .map(ReflectionEntity::getSubmissionId)
                .collect(Collectors.toSet());

        return courses.stream()
                .map(course -> toCourseRow(
                        course,
                        teachersById.get(course.getTeacherId()),
                        tasksByCourseId.getOrDefault(course.getId(), List.of()),
                        docsByCourseId.getOrDefault(course.getId(), List.of()),
                        submissionsByTaskId,
                        latestReviewLogs,
                        pendingValidationCounts,
                        declarationSubmissionIds,
                        reflectionSubmissionIds,
                        now
                ))
                .sorted(
                        Comparator.<Map<String, Object>, String>comparing(
                                        row -> (String) row.get("nextDeadline"),
                                        Comparator.nullsLast(String::compareTo)
                                )
                                .thenComparing(
                                        row -> (String) row.get("lastActivityAt"),
                                        Comparator.nullsLast(Comparator.reverseOrder())
                                )
                                .thenComparing(
                                        row -> (String) row.get("name"),
                                        Comparator.nullsLast(String::compareTo)
                                )
                )
                .toList();
    }

    private Map<String, Object> toCourseRow(CourseEntity course,
                                            UserEntity teacher,
                                            List<TaskEntity> tasks,
                                            List<KbDocEntity> docs,
                                            Map<Long, SubmissionEntity> submissionsByTaskId,
                                            Map<Long, ReviewLogEntity> latestReviewLogs,
                                            Map<Long, Long> pendingValidationCounts,
                                            Set<Long> declarationSubmissionIds,
                                            Set<Long> reflectionSubmissionIds,
                                            LocalDateTime now) {
        List<Map<String, Object>> taskRows = tasks.stream()
                .map(task -> {
                    SubmissionEntity submission = submissionsByTaskId.get(task.getId());
                    ReviewLogEntity reviewLog = submission == null ? null : latestReviewLogs.get(submission.getId());
                    return toTaskRow(
                            task,
                            submission,
                            reviewLog,
                            submission == null ? 0L : pendingValidationCounts.getOrDefault(submission.getId(), 0L),
                            submission != null && declarationSubmissionIds.contains(submission.getId()),
                            submission != null && reflectionSubmissionIds.contains(submission.getId())
                    );
                })
                .toList();
        List<Map<String, Object>> resourceRows = docs.stream()
                .map(this::toResourceRow)
                .toList();

        int totalWordCount = tasks.stream()
                .map(TaskEntity::getId)
                .map(submissionsByTaskId::get)
                .filter(Objects::nonNull)
                .mapToInt(submission -> submission.getWordCount() == null ? 0 : submission.getWordCount())
                .sum();
        int totalWordTarget = tasks.stream()
                .mapToInt(task -> task.getWordMin() == null ? 0 : task.getWordMin())
                .sum();
        List<SubmissionEntity> scoredSubmissions = tasks.stream()
                .map(TaskEntity::getId)
                .map(submissionsByTaskId::get)
                .filter(Objects::nonNull)
                .filter(submission -> CurrentReviewDto.score(submission) != null)
                .toList();
        double averageScore = scoredSubmissions.isEmpty()
                ? 0D
                : scoredSubmissions.stream()
                        .map(SubmissionEntity::getScore)
                        .mapToDouble(BigDecimal::doubleValue)
                        .average()
                        .orElse(0D);
        LocalDateTime nextDeadline = tasks.stream()
                .map(TaskEntity::getDeadlineAt)
                .filter(Objects::nonNull)
                .filter(deadline -> deadline.isAfter(now))
                .min(LocalDateTime::compareTo)
                .orElse(null);
        LocalDateTime lastActivityAt = tasks.stream()
                .map(TaskEntity::getId)
                .map(submissionsByTaskId::get)
                .filter(Objects::nonNull)
                .map(submission -> submission.getUpdatedAt() != null ? submission.getUpdatedAt() : submission.getCreatedAt())
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElse(null);

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", String.valueOf(course.getId()));
        row.put("name", course.getName());
        row.put("term", course.getTerm());
        row.put("teacherId", course.getTeacherId() == null ? null : String.valueOf(course.getTeacherId()));
        row.put("teacherName", teacher == null ? "" : teacher.getName());
        row.put("taskCount", taskRows.size());
        row.put("docCount", resourceRows.size());
        row.put("totalWordCount", totalWordCount);
        row.put("totalWordTarget", totalWordTarget);
        row.put("averageScore", scoredSubmissions.isEmpty() ? null : Math.round(averageScore * 10D) / 10D);
        row.put("scoredTaskCount", scoredSubmissions.size());
        row.put("nextDeadline", nextDeadline == null ? null : nextDeadline.toString());
        row.put("lastActivityAt", lastActivityAt == null ? null : lastActivityAt.toString());
        row.put("tasks", taskRows);
        row.put("resources", resourceRows);
        return row;
    }

    private Map<String, Object> toTaskRow(TaskEntity task,
                                          SubmissionEntity submission,
                                          ReviewLogEntity reviewLog,
                                          long pendingValidationCount,
                                          boolean hasDeclaration,
                                          boolean hasReflection) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("taskId", String.valueOf(task.getId()));
        row.put("title", task.getTitle());
        row.put("description", task.getDescription());
        row.put("deadline", task.getDeadlineAt() == null ? null : task.getDeadlineAt().toString());
        row.put("state", submission == null ? "INIT" : submission.getState());
        row.put("category", taskCategoryResolver.resolve(task, submission, reviewLog, hasDeclaration, hasReflection));
        row.put("submissionId", submission == null ? null : String.valueOf(submission.getId()));
        row.put("wordCount", submission == null || submission.getWordCount() == null ? 0 : submission.getWordCount());
        row.put("wordTarget", task.getWordMin());
        row.put("lastEditAt", submission == null || submission.getUpdatedAt() == null ? null : submission.getUpdatedAt().toString());
        row.put("score", CurrentReviewDto.score(submission));
        row.put("reviewDecision", submission == null ? null : submission.getReviewDecision());
        row.put("reviewFeedback", CurrentReviewDto.feedback(submission, reviewLog));
        row.put("pendingValidationCount", pendingValidationCount);
        return row;
    }

    private Map<String, Object> toResourceRow(KbDocEntity doc) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", String.valueOf(doc.getId()));
        row.put("title", doc.getTitle() == null ? "" : doc.getTitle());
        row.put("charCount", doc.getCharCount() == null ? 0 : doc.getCharCount());
        row.put("uploadedAt", doc.getCreatedAt() == null ? null : doc.getCreatedAt().toString());
        row.put(
                "tags",
                Optional.ofNullable(Json.from(
                        doc.getTagsJson() == null ? "[]" : doc.getTagsJson(),
                        new TypeReference<List<String>>() {
                        }
                )).orElse(List.of())
        );
        return row;
    }
}
