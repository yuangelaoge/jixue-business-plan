package com.jixue.backend.student;

import com.fasterxml.jackson.core.type.TypeReference;
import com.jixue.backend.analysis.ValidationWorkflowService;
import com.jixue.backend.analysis.WritingMetricsService;
import com.jixue.backend.ai.AiQuotaService;
import com.jixue.backend.common.BizException;
import com.jixue.backend.common.AnalysisStatusDto;
import com.jixue.backend.common.Json;
import com.jixue.backend.common.CurrentReviewDto;
import com.jixue.backend.common.SourceReferenceAccessService;
import com.jixue.backend.course.CourseService;
import com.jixue.backend.domain.*;
import com.jixue.backend.repo.Repos.*;
import com.jixue.backend.security.CurrentUser;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/v1/student")
public class StudentController {

    private final TaskRepo taskRepo;
    private final SubmissionRepo submissionRepo;
    private final DocumentContentRepo contentRepo;
    private final DocumentVersionRepo versionRepo;
    private final DeclarationRepo declRepo;
    private final ReflectionRepo reflRepo;
    private final SourceLinkRepo sourceLinkRepo;
    private final ValidationTaskRepo validationTaskRepo;
    private final ValidationAnswerRepo validationAnswerRepo;
    private final RiskSegmentRepo riskSegmentRepo;
    private final ReviewLogRepo reviewLogRepo;
    private final AiQuotaService aiQuotaService;
    private final CourseService courseService;
    private final WritingMetricsService writingMetricsService;
    private final StudentTaskCategoryResolver taskCategoryResolver;

    private final SourceReferenceAccessService sourceReferenceAccessService;
    private final SubmissionService submissionService;
    private final EventService eventService;
    private final SearchService searchService;
    private final ClipboardService clipboardService;
    private final SnapshotStorage storage;
    private final ValidationWorkflowService validationWorkflowService;

    public StudentController(TaskRepo taskRepo,
                             SubmissionRepo submissionRepo,
                             DocumentContentRepo contentRepo,
                             DocumentVersionRepo versionRepo,
                             DeclarationRepo declRepo,
                             ReflectionRepo reflRepo,
                             SourceLinkRepo sourceLinkRepo,
                             ValidationTaskRepo validationTaskRepo,
                             ValidationAnswerRepo validationAnswerRepo,
                             RiskSegmentRepo riskSegmentRepo,
                             ReviewLogRepo reviewLogRepo,
                             AiQuotaService aiQuotaService,
                             CourseService courseService,
                             WritingMetricsService writingMetricsService,
                             StudentTaskCategoryResolver taskCategoryResolver,
                             SubmissionService submissionService,
                             EventService eventService,
                             SearchService searchService,
                             ClipboardService clipboardService,
                             SnapshotStorage storage,
                             ValidationWorkflowService validationWorkflowService,
                             SourceReferenceAccessService sourceReferenceAccessService) {
        this.taskRepo = taskRepo;
        this.submissionRepo = submissionRepo;
        this.contentRepo = contentRepo;
        this.versionRepo = versionRepo;
        this.declRepo = declRepo;
        this.reflRepo = reflRepo;
        this.sourceLinkRepo = sourceLinkRepo;
        this.validationTaskRepo = validationTaskRepo;
        this.validationAnswerRepo = validationAnswerRepo;
        this.riskSegmentRepo = riskSegmentRepo;
        this.reviewLogRepo = reviewLogRepo;
        this.aiQuotaService = aiQuotaService;
        this.courseService = courseService;
        this.writingMetricsService = writingMetricsService;
        this.taskCategoryResolver = taskCategoryResolver;
        this.submissionService = submissionService;
        this.eventService = eventService;
        this.searchService = searchService;
        this.clipboardService = clipboardService;
        this.storage = storage;
        this.validationWorkflowService = validationWorkflowService;
        this.sourceReferenceAccessService = sourceReferenceAccessService;
    }

    private Map<String, Object> toTaskDto(TaskEntity task, String courseName) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", String.valueOf(task.getId()));
        row.put("title", task.getTitle());
        row.put("courseName", courseName);
        row.put("courseId", task.getCourseId() == null ? null : String.valueOf(task.getCourseId()));
        row.put("description", task.getDescription());
        row.put("wordMin", task.getWordMin());
        row.put("wordMax", task.getWordMax());
        row.put("deadline", task.getDeadlineAt() == null ? null : task.getDeadlineAt().toString());
        row.put("allowedAiScenes", task.getAllowedAiScenes() == null ? List.of()
                : Arrays.stream(task.getAllowedAiScenes().split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList());
        row.put("allowNoDeclaration", task.getAllowNoDeclaration() != null && task.getAllowNoDeclaration() == 1);
        row.put("clipboardRuleJson", Json.from(task.getClipboardRuleJson() == null ? "{}" : task.getClipboardRuleJson(),
                new TypeReference<Map<String, Object>>(){}));
        row.put("ownerId", task.getOwnerId() == null ? null : String.valueOf(task.getOwnerId()));
        row.put("createdAt", task.getCreatedAt() == null ? null : task.getCreatedAt().toString());
        return row;
    }

    private Map<String, Object> toSubmissionDto(SubmissionEntity submission) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", String.valueOf(submission.getId()));
        row.put("taskId", String.valueOf(submission.getTaskId()));
        row.put("studentId", String.valueOf(submission.getStudentId()));
        row.put("state", submission.getState());
        row.put("wordCount", submission.getWordCount());
        row.put("revisionRound", submission.getRevisionRound());
        AnalysisStatusDto.appendTo(row, submission);
        row.put("createdAt", submission.getCreatedAt() == null ? null : submission.getCreatedAt().toString());
        row.put("submittedAt", submission.getSubmittedAt() == null ? null : submission.getSubmittedAt().toString());
        row.put("clientVersion", submission.getCurrentVersion());
        row.put("score", CurrentReviewDto.score(submission));
        row.put("reviewDecision", submission.getReviewDecision());
        row.put("effectiveWritingMs", writingMetricsService.effectiveWritingMs(submission.getId()));
        return row;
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


    private Map<String, Object> toContentDto(DocumentContentEntity content) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("submissionId", String.valueOf(content.getSubmissionId()));
        row.put("contentJson", Json.from(content.getContentJson() == null ? "{}" : content.getContentJson(),
                new TypeReference<Map<String, Object>>(){}));
        row.put("contentText", content.getContentText());
        row.put("wordCount", content.getWordCount());
        row.put("version", content.getVersion());
        row.put("savedAt", content.getUpdatedAt() == null ? null : content.getUpdatedAt().toString());
        return row;
    }

    private Map<String, Object> toVersionDto(DocumentVersionEntity version) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("versionId", String.valueOf(version.getId()));
        row.put("ts", version.getCreatedAt() == null ? null : version.getCreatedAt().toString());
        row.put("wordCount", version.getWordCount());
        row.put("diffChars", version.getDiffChars() == null ? 0 : version.getDiffChars());
        row.put("label", switch (version.getTrigger()) {
            case "MANUAL" -> "MANUAL";
            case "SUBMIT" -> "SUBMIT";
            default -> "AUTO";
        });
        return row;
    }

    private TaskEntity requireStudentTask(Long taskId, boolean publishedOnly) {
        TaskEntity task = taskRepo.findById(taskId).orElseThrow(() -> BizException.notFound("Task not found"));
        if (publishedOnly && !"PUBLISHED".equals(task.getStatus())) {
            throw BizException.notFound("Task not found");
        }
        if (task.getCourseId() == null) {
            throw BizException.forbidden("Task is not bound to a course");
        }
        courseService.requireStudentMember(task.getCourseId(), CurrentUser.id());
        return task;
    }

    private String courseName(Map<Long, String> courseNames, Long courseId) {
        if (courseId == null) {
            return "";
        }
        return courseNames.getOrDefault(courseId, "");
    }

    private String courseName(Long courseId) {
        if (courseId == null) {
            return "";
        }
        return courseService.courseNameMap(List.of(courseId)).getOrDefault(courseId, "");
    }

    @GetMapping("/tasks")
    public Map<String, Object> listTasks(@RequestParam(required = false) String status,
                                         @RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        Long uid = CurrentUser.id();
        Set<Long> courseIds = new LinkedHashSet<>(courseService.listStudentCourseIds(uid));

        Map<String, Object> resp = new LinkedHashMap<>();
        if (courseIds.isEmpty()) {
            resp.put("records", List.of());
            resp.put("total", 0);
            resp.put("page", page);
            resp.put("size", size);
            return resp;
        }

        List<TaskEntity> tasks = taskRepo.findAll().stream()
                .filter(task -> "PUBLISHED".equals(task.getStatus()))
                .filter(task -> task.getCourseId() != null && courseIds.contains(task.getCourseId()))
                .sorted(Comparator.comparing(TaskEntity::getDeadlineAt, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(TaskEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        Map<Long, String> courseNames = courseService.courseNameMap(courseIds);

        Map<Long, SubmissionEntity> submissionsByTaskId = submissionRepo.findByStudentId(uid).stream()
                .collect(LinkedHashMap::new, (map, submission) -> {
                    SubmissionEntity existing = map.get(submission.getTaskId());
                    if (existing == null) {
                        map.put(submission.getTaskId(), submission);
                        return;
                    }
                    LocalDateTime existingTs = existing.getUpdatedAt() != null ? existing.getUpdatedAt() : existing.getCreatedAt();
                    LocalDateTime currentTs = submission.getUpdatedAt() != null ? submission.getUpdatedAt() : submission.getCreatedAt();
                    if (existingTs == null || (currentTs != null && currentTs.isAfter(existingTs))) {
                        map.put(submission.getTaskId(), submission);
                    }
                }, Map::putAll);
        Map<Long, ReviewLogEntity> latestReviewLogs = latestReviewLogs(
                submissionsByTaskId.values().stream().map(SubmissionEntity::getId).toList()
        );
        List<Long> submissionIds = submissionsByTaskId.values().stream()
                .map(SubmissionEntity::getId)
                .toList();
        Map<Long, Long> pendingValidationCounts = validationTaskRepo.findBySubmissionIdIn(submissionIds).stream()
                .filter(task -> "PENDING".equalsIgnoreCase(task.getStatus()))
                .collect(
                        LinkedHashMap::new,
                        (map, task) -> map.merge(task.getSubmissionId(), 1L, Long::sum),
                        Map::putAll
                );
        Set<Long> declarationSubmissionIds = new LinkedHashSet<>(declRepo.findBySubmissionIdIn(submissionIds).stream()
                .map(DeclarationEntity::getSubmissionId)
                .toList());
        Set<Long> reflectionSubmissionIds = new LinkedHashSet<>(reflRepo.findBySubmissionIdIn(submissionIds).stream()
                .map(ReflectionEntity::getSubmissionId)
                .toList());

        List<Map<String, Object>> records = tasks.stream().map(task -> {
            SubmissionEntity submission = submissionsByTaskId.get(task.getId());
            ReviewLogEntity latestReviewLog = submission == null ? null : latestReviewLogs.get(submission.getId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("taskId", String.valueOf(task.getId()));
            row.put("title", task.getTitle());
            row.put("courseName", courseName(courseNames, task.getCourseId()));
            row.put("deadline", task.getDeadlineAt() == null ? null : task.getDeadlineAt().toString());
            row.put("state", submission == null ? "INIT" : submission.getState());
            row.put(
                    "category",
                    taskCategoryResolver.resolve(
                            task,
                            submission,
                            latestReviewLog,
                            submission != null && declarationSubmissionIds.contains(submission.getId()),
                            submission != null && reflectionSubmissionIds.contains(submission.getId())
                    )
            );
            row.put("submissionId", submission == null ? null : String.valueOf(submission.getId()));
            row.put("wordCount", submission == null || submission.getWordCount() == null ? 0 : submission.getWordCount());
            row.put("wordTarget", task.getWordMin());
            row.put("lastEditAt", submission == null || submission.getUpdatedAt() == null ? null : submission.getUpdatedAt().toString());
            row.put("score", CurrentReviewDto.score(submission));
            row.put("reviewDecision", submission == null ? null : submission.getReviewDecision());
            row.put("reviewFeedback", CurrentReviewDto.feedback(submission, latestReviewLog));
            row.put("pendingValidationCount", submission == null ? 0 : pendingValidationCounts.getOrDefault(submission.getId(), 0L));
            return row;
        }).filter(row -> status == null || status.equalsIgnoreCase(String.valueOf(row.get("state")))).toList();

        resp.put("records", records);
        resp.put("total", records.size());
        resp.put("page", page);
        resp.put("size", size);
        return resp;
    }

    @GetMapping("/dashboard")
    public Map<String, Object> getDashboard() {
        Long uid = CurrentUser.id();
        Set<Long> courseIds = new LinkedHashSet<>(courseService.listStudentCourseIds(uid));
        if (courseIds.isEmpty()) {
            return Map.of(
                    "totalWordCount", 0,
                    "submittedCount", 0,
                    "onTimeSubmissionCount", 0,
                    "onTimeSubmissionRate", 0
            );
        }

        Map<Long, TaskEntity> tasksById = new LinkedHashMap<>();
        for (TaskEntity task : taskRepo.findByCourseIdIn(new ArrayList<>(courseIds))) {
            if (!"PUBLISHED".equals(task.getStatus())) {
                continue;
            }
            tasksById.put(task.getId(), task);
        }

        int totalWordCount = 0;
        int submittedCount = 0;
        int onTimeSubmissionCount = 0;
        double scoredTotal = 0D;
        int scoredSubmissionCount = 0;

        for (SubmissionEntity submission : submissionRepo.findByStudentId(uid)) {
            TaskEntity task = tasksById.get(submission.getTaskId());
            if (task == null) {
                continue;
            }

            totalWordCount += submission.getWordCount() == null ? 0 : submission.getWordCount();
            if (CurrentReviewDto.score(submission) != null) {
                scoredTotal += submission.getScore().doubleValue();
                scoredSubmissionCount++;
            }

            if (submission.getSubmittedAt() == null || task.getDeadlineAt() == null) {
                continue;
            }

            submittedCount++;
            if (!submission.getSubmittedAt().isAfter(task.getDeadlineAt())) {
                onTimeSubmissionCount++;
            }
        }

        int onTimeSubmissionRate = submittedCount == 0
                ? 0
                : (int) Math.round(onTimeSubmissionCount * 100D / submittedCount);

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("totalWordCount", totalWordCount);
        row.put("submittedCount", submittedCount);
        row.put("onTimeSubmissionCount", onTimeSubmissionCount);
        row.put("onTimeSubmissionRate", onTimeSubmissionRate);
        row.put("overallAverageScore", scoredSubmissionCount == 0 ? null : Math.round(scoredTotal * 10D / scoredSubmissionCount) / 10D);
        row.put("scoredSubmissionCount", scoredSubmissionCount);
        return row;
    }

    @GetMapping("/tasks/{taskId}")
    public Map<String, Object> getTask(@PathVariable Long taskId) {
        TaskEntity task = requireStudentTask(taskId, true);
        return toTaskDto(task, courseName(task.getCourseId()));
    }

    @PostMapping("/tasks/{taskId}/start")
    public Map<String, Object> start(@PathVariable Long taskId) {
        requireStudentTask(taskId, true);
        return toSubmissionDto(submissionService.startTask(taskId));
    }

    @GetMapping("/submissions/{id}")
    public Map<String, Object> getSubmission(@PathVariable Long id) {
        SubmissionEntity submission = submissionService.requireOwn(id);
        DocumentContentEntity content = contentRepo.findById(id).orElseThrow(() -> BizException.notFound("Submission content is missing"));
        TaskEntity task = requireStudentTask(submission.getTaskId(), false);
        ReviewLogEntity latestReview = latestReviewLogs(List.of(id)).get(id);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("submission", toSubmissionDto(submission));
        row.put("content", toContentDto(content));
        row.put("task", toTaskDto(task, courseName(task.getCourseId())));
        row.put("reviewFeedback", CurrentReviewDto.feedback(submission, latestReview));
        row.put("declaration", declRepo.findBySubmissionId(id).map(declaration -> {
            Map<String, Object> saved = new LinkedHashMap<>();
            saved.put("usedAi", declaration.getUsedAi() == null ? null : declaration.getUsedAi() == 1);
            saved.put("scenes", Json.from(declaration.getScenesJson() == null ? "[]" : declaration.getScenesJson(), new TypeReference<List<String>>() {}));
            saved.put("estimateRatioPercent", declaration.getEstimateRatioPercent());
            saved.put("notes", declaration.getNotes());
            return saved;
        }).orElse(null));
        row.put("reflection", reflRepo.findBySubmissionId(id).map(reflection -> {
            Map<String, Object> saved = new LinkedHashMap<>();
            saved.put("answers", Json.from(reflection.getAnswersJson() == null ? "[]" : reflection.getAnswersJson(), new TypeReference<List<Map<String, Object>>>() {}));
            return saved;
        }).orElse(null));
        return row;
    }

    @GetMapping("/ai/quota")
    public Map<String, Object> getAiQuota() {
        AiQuotaService.QuotaSnapshot snapshot = aiQuotaService.getStudentQuota(CurrentUser.id());
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("used", snapshot.used());
        row.put("limit", snapshot.limit());
        row.put("remaining", snapshot.remaining());
        row.put("remainingPercent", snapshot.remainingPercent());
        row.put("callCount", snapshot.callCount());
        return row;
    }

    @PutMapping("/submissions/{id}/autosave")
    public SubmissionService.AutosaveResp autosave(@PathVariable Long id,
                                                   @RequestBody Map<String, Object> body) {
        SubmissionService.AutosaveReq req = new SubmissionService.AutosaveReq(
                body.get("contentJson") == null ? null : Json.toStr(body.get("contentJson")),
                (String) body.get("contentText"),
                body.get("clientVersion") instanceof Number clientVersion ? clientVersion.intValue() : 0,
                body.get("wordCount") instanceof Number wordCount ? wordCount.intValue() : null,
                (String) body.get("clientTs"),
                body.get("additional") instanceof Map<?, ?> additional ? (Map<String, Object>) additional : null
        );
        return submissionService.autosave(id, req);
    }

    @PostMapping("/submissions/{id}/versions/snapshot")
    public Map<String, Object> snapshot(@PathVariable Long id) {
        DocumentVersionEntity version = submissionService.snapshot(id, "MANUAL");
        return toVersionDto(version);
    }

    @GetMapping("/submissions/{id}/versions")
    public List<Map<String, Object>> listVersions(@PathVariable Long id) {
        submissionService.requireOwn(id);
        return versionRepo.findBySubmissionIdOrderByVersionNoDesc(id).stream()
                .map(this::toVersionDto)
                .toList();
    }

    @GetMapping("/submissions/{id}/versions/{versionId}")
    public Map<String, Object> getVersion(@PathVariable Long id, @PathVariable Long versionId) {
        submissionService.requireOwn(id);
        DocumentVersionEntity version = versionRepo.findById(versionId)
                .orElseThrow(() -> BizException.notFound("Version not found"));
        if (!Objects.equals(version.getSubmissionId(), id)) {
            throw BizException.forbidden("You do not have access to this version");
        }
        String json = storage.load(version.getContentRef());
        return Map.of("contentJson", Json.from(json == null || json.isBlank() ? "{}" : json,
                new TypeReference<Map<String, Object>>(){}));
    }

    @Transactional
    @PostMapping("/submissions/{id}/events")
    public EventService.BatchResp events(@PathVariable Long id, @RequestBody EventService.BatchReq req) {
        submissionService.requireWritableOwnForUpdate(id);
        return eventService.ingest(id, req);
    }

    @PostMapping("/search")
    public SearchService.SearchResp search(@RequestBody SearchService.SearchReq req) {
        return searchService.search(req);
    }

    @GetMapping("/search/doc/{docId}")
    public Map<String, Object> searchDoc(@PathVariable Long docId, @RequestParam String submissionId) {
        return searchService.getDoc(docId, submissionId);
    }

    @PostMapping("/search/click")
    public void searchClick(@RequestBody Map<String, String> body) {
        searchService.logClick(body.get("submissionId"), body.get("keyword"), body.get("docId"));
    }

    @PostMapping("/clipboard/register")
    public ClipboardService.RegisterResp clipboardRegister(@RequestBody ClipboardService.RegisterReq req) {
        return clipboardService.register(req);
    }

    @PostMapping("/clipboard/verify")
    public ClipboardService.VerifyResp clipboardVerify(@RequestBody ClipboardService.VerifyReq req) {
        return clipboardService.verify(req);
    }

    public record CreateSourceLinkReq(String submissionId, String sourceType, String sourceRefId, Integer start, Integer end) {}

    @Transactional
    @PostMapping("/source-links")
    public Map<String, Object> createSourceLink(@RequestBody CreateSourceLinkReq req) {
        Long submissionId;
        try { submissionId = Long.valueOf(req.submissionId()); }
        catch (RuntimeException invalidId) { throw BizException.invalidParam("Invalid submissionId"); }
        SubmissionEntity submission = submissionService.requireWritableOwnForUpdate(submissionId);
        sourceReferenceAccessService.requireSource(submission, req.sourceType(), req.sourceRefId());
        if (req.start() == null || req.end() == null || req.start() < 0 || req.end() <= req.start()) {
            throw BizException.invalidParam("Invalid source range");
        }
        SourceLinkEntity sourceLink = new SourceLinkEntity();
        sourceLink.setSubmissionId(submissionId);
        sourceLink.setStartPos(req.start());
        sourceLink.setEndPos(req.end());
        sourceLink.setLength(req.end() == null || req.start() == null ? 0 : req.end() - req.start());
        sourceLink.setSourceType(req.sourceType());
        sourceLink.setSourceRefId(req.sourceRefId());
        sourceLink.setUnsourced((short) 0);
        sourceLink = sourceLinkRepo.save(sourceLink);

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", String.valueOf(sourceLink.getId()));
        row.put("submissionId", String.valueOf(sourceLink.getSubmissionId()));
        row.put("sourceType", sourceLink.getSourceType());
        row.put("sourceRefId", sourceLink.getSourceRefId());
        row.put("start", sourceLink.getStartPos());
        row.put("end", sourceLink.getEndPos());
        return row;
    }

    @Transactional
    @PatchMapping("/source-links/{id}")
    public void patchSourceLink(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        Long submissionId = sourceLinkRepo.findSubmissionIdById(id)
                .orElseThrow(() -> BizException.notFound("Source link not found"));
        SubmissionEntity submission = submissionService.requireWritableOwnForUpdate(submissionId);
        SourceLinkEntity sourceLink = sourceLinkRepo.findById(id)
                .orElseThrow(() -> BizException.notFound("Source link not found"));
        if (!(body.get("unsourced") instanceof Number unsourced)
                || (unsourced.doubleValue() != 0D && unsourced.doubleValue() != 1D)) {
            throw BizException.invalidParam("unsourced must be 0 or 1");
        }
        if (unsourced.intValue() == 0) {
            sourceReferenceAccessService.requireSource(submission, sourceLink.getSourceType(), sourceLink.getSourceRefId());
        }
        sourceLink.setUnsourced(unsourced.shortValue());
        sourceLinkRepo.save(sourceLink);
    }

    @PutMapping("/submissions/{id}/declaration")
    public void putDeclaration(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        submissionService.putDeclaration(id, body);
    }

    @PutMapping("/submissions/{id}/reflection")
    public void putReflection(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        submissionService.putReflection(id, body);
    }

    @PostMapping("/submissions/{id}/submit")
    public Map<String, Object> submit(@PathVariable Long id) {
        return submissionService.submit(id);
    }

    @GetMapping("/submissions/{id}/validation-tasks")
    public List<Map<String, Object>> listValidation(@PathVariable Long id) {
        submissionService.requireOwn(id);
        return validationTaskRepo.findBySubmissionIdOrderByCreatedAtAsc(id).stream()
                .filter(task -> !List.of("EXPIRED", "SUPERSEDED").contains(task.getStatus()))
                .map(task -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", String.valueOf(task.getId()));
            row.put("submissionId", String.valueOf(task.getSubmissionId()));
            row.put("segmentId", task.getSegmentId() == null ? null : String.valueOf(task.getSegmentId()));
            row.put("origin", task.getOrigin());
            row.put("type", task.getType());
            row.put("description", task.getPromptText());
            String original = "";
            if (task.getSegmentId() != null) {
                original = riskSegmentRepo.findById(task.getSegmentId())
                        .map(RiskSegmentEntity::getExcerptText)
                        .orElse("");
            }
            row.put("originalText", original);
            row.put("status", task.getStatus());
            row.put("deadline", task.getDeadlineAt() == null ? null : task.getDeadlineAt().toString());
            validationAnswerRepo.findByTaskId(task.getId()).ifPresent(answer -> {
                row.put("answerContent", answer.getContent());
                row.put("answeredAt", answer.getCreatedAt() == null ? null : answer.getCreatedAt().toString());
                row.put("similarity", answer.getSimilarityScore());
                row.put("keywordHit", answer.getKeywordHit());
                row.put("passed", answer.getPassed() == null ? null : answer.getPassed() == 1);
                row.put("flagged", answer.getFlagged() == null ? null : answer.getFlagged() == 1);
                row.put("reason", answer.getReason());
                row.put("evaluatedAt", answer.getEvaluatedAt() == null ? null : answer.getEvaluatedAt().toString());
            });
            return row;
        }).toList();
    }

    @PostMapping("/validation-tasks/{id}/answer")
    public void answerValidation(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        ValidationTaskEntity task = validationTaskRepo.findById(id)
                .orElseThrow(() -> BizException.notFound("Validation task not found"));
        submissionService.requireOwn(task.getSubmissionId());
        validationWorkflowService.evaluateAnswer(id, (String) body.get("content"));
    }
}
