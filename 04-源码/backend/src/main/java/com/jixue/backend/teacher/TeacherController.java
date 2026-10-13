package com.jixue.backend.teacher;

import com.fasterxml.jackson.core.type.TypeReference;
import com.jixue.backend.analysis.TaskSimilarityService;
import com.jixue.backend.analysis.SubmissionAnalysisService;
import com.jixue.backend.analysis.ValidationWorkflowService;
import com.jixue.backend.analysis.WritingMetricsService;
import com.jixue.backend.common.AnalysisStatusDto;
import com.jixue.backend.common.BizException;
import com.jixue.backend.common.Json;
import com.jixue.backend.common.SubmissionStatePolicy;
import com.jixue.backend.course.CourseService;
import com.jixue.backend.domain.*;
import com.jixue.backend.repo.Repos.*;
import com.jixue.backend.security.CurrentUser;
import com.jixue.backend.student.SnapshotStorage;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.*;

@RestController
@RequestMapping("/api/v1/teacher")
public class TeacherController {

    private final TaskRepo taskRepo;
    private final SubmissionRepo submissionRepo;
    private final DocumentContentRepo contentRepo;
    private final DeclarationRepo declRepo;
    private final ReflectionRepo reflRepo;
    private final ValidationTaskRepo validationTaskRepo;
    private final ValidationAnswerRepo validationAnswerRepo;
    private final RiskSegmentRepo riskSegmentRepo;
    private final RiskTagRepo riskTagRepo;
    private final EditEventRepo eventRepo;
    private final AiCallLogRepo aiLogRepo;
    private final CopyPasteLogRepo cpLogRepo;
    private final SearchLogRepo searchLogRepo;
    private final DocumentVersionRepo versionRepo;
    private final SourceLinkRepo sourceLinkRepo;
    private final ReviewLogRepo reviewLogRepo;
    private final UserRepo userRepo;
    private final SnapshotStorage storage;
    private final KbService kbService;
    private final CourseService courseService;
    private final TeacherSubmissionSummaryService submissionSummaryService;
    private final WritingMetricsService writingMetricsService;
    private final TaskSimilarityService taskSimilarityService;
    private final SubmissionAnalysisService submissionAnalysisService;
    private final ValidationWorkflowService validationWorkflowService;

    public TeacherController(TaskRepo taskRepo,
                             SubmissionRepo submissionRepo,
                             DocumentContentRepo contentRepo,
                             DeclarationRepo declRepo,
                             ReflectionRepo reflRepo,
                             ValidationTaskRepo validationTaskRepo,
                             ValidationAnswerRepo validationAnswerRepo,
                             RiskSegmentRepo riskSegmentRepo,
                             RiskTagRepo riskTagRepo,
                             EditEventRepo eventRepo,
                             AiCallLogRepo aiLogRepo,
                             CopyPasteLogRepo cpLogRepo,
                             SearchLogRepo searchLogRepo,
                             DocumentVersionRepo versionRepo,
                             SourceLinkRepo sourceLinkRepo,
                             ReviewLogRepo reviewLogRepo,
                             UserRepo userRepo,
                             SnapshotStorage storage,
                             KbService kbService,
                             CourseService courseService,
                             TeacherSubmissionSummaryService submissionSummaryService,
                             WritingMetricsService writingMetricsService,
                             TaskSimilarityService taskSimilarityService,
                             SubmissionAnalysisService submissionAnalysisService,
                             ValidationWorkflowService validationWorkflowService) {
        this.taskRepo = taskRepo;
        this.submissionRepo = submissionRepo;
        this.contentRepo = contentRepo;
        this.declRepo = declRepo;
        this.reflRepo = reflRepo;
        this.validationTaskRepo = validationTaskRepo;
        this.validationAnswerRepo = validationAnswerRepo;
        this.riskSegmentRepo = riskSegmentRepo;
        this.riskTagRepo = riskTagRepo;
        this.eventRepo = eventRepo;
        this.aiLogRepo = aiLogRepo;
        this.cpLogRepo = cpLogRepo;
        this.searchLogRepo = searchLogRepo;
        this.versionRepo = versionRepo;
        this.sourceLinkRepo = sourceLinkRepo;
        this.reviewLogRepo = reviewLogRepo;
        this.userRepo = userRepo;
        this.storage = storage;
        this.kbService = kbService;
        this.courseService = courseService;
        this.submissionSummaryService = submissionSummaryService;
        this.writingMetricsService = writingMetricsService;
        this.taskSimilarityService = taskSimilarityService;
        this.submissionAnalysisService = submissionAnalysisService;
        this.validationWorkflowService = validationWorkflowService;
    }

    private TaskEntity requireOwnTask(Long taskId) {
        TaskEntity task = taskRepo.findById(taskId).orElseThrow(() -> BizException.notFound("Task not found"));
        if (task.getCourseId() != null) {
            courseService.requireTeacherCourse(task.getCourseId(), CurrentUser.id());
            return task;
        }
        if (!Objects.equals(task.getOwnerId(), CurrentUser.id())) {
            throw BizException.forbidden("You do not have access to this task");
        }
        return task;
    }

    private SubmissionEntity requireOwnSubmission(Long id) {
        SubmissionEntity submission = submissionRepo.findById(id)
                .orElseThrow(() -> BizException.notFound("Submission not found"));
        requireOwnTask(submission.getTaskId());
        return submission;
    }

    private SubmissionEntity requireInspectableSubmission(Long id) {
        SubmissionEntity submission = requireOwnSubmission(id);
        requireAnalysisReady(submission);
        return submission;
    }

    private SubmissionEntity requireOwnSubmissionForUpdate(Long id) {
        SubmissionEntity submission = submissionRepo.findByIdForUpdate(id)
                .orElseThrow(() -> BizException.notFound("Submission not found"));
        requireOwnTask(submission.getTaskId());
        return submission;
    }

    private void requireAnalysisReady(SubmissionEntity submission) {
        SubmissionStatePolicy.requireAnalysisReady(submission);
    }

    private Map<String, Object> toTaskDto(TaskEntity task, String courseName) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", String.valueOf(task.getId()));
        row.put("title", task.getTitle());
        row.put("courseName", courseName);
        row.put("courseId", task.getCourseId() == null ? null : String.valueOf(task.getCourseId()));
        row.put("description", task.getDescription());
        row.put("rulesLocked", task.getId() != null && submissionRepo.existsByTaskIdAndSubmittedAtIsNotNull(task.getId()));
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

    private String courseName(Long courseId) {
        if (courseId == null) {
            return "";
        }
        return courseService.courseNameMap(List.of(courseId)).getOrDefault(courseId, "");
    }

    private String courseName(Map<Long, String> courseNames, Long courseId) {
        if (courseId == null) {
            return "";
        }
        return courseNames.getOrDefault(courseId, "");
    }

    private Long longVal(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (Exception e) {
            return null;
        }
    }

    private Map<String, Object> toSubmissionSummaryRow(TeacherSubmissionSummaryService.SubmissionSummary summary) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("submissionId", String.valueOf(summary.submissionId()));
        row.put("taskId", String.valueOf(summary.taskId()));
        row.put("taskTitle", summary.taskTitle());
        row.put("courseId", summary.courseId() == null ? null : String.valueOf(summary.courseId()));
        row.put("courseName", summary.courseName());
        row.put("studentId", String.valueOf(summary.studentId()));
        row.put("studentName", summary.studentName());
        row.put("state", summary.state());
        row.put("analyzeStatus", summary.analyzeStatus());
        row.put("wordCount", summary.wordCount());
        row.put("submittedAt", summary.submittedAt() == null ? null : summary.submittedAt().toString());
        row.put("riskScore", summary.riskScore());
        row.put("riskSeverity", summary.riskSeverity());
        row.put("pendingRiskCount", summary.pendingRiskCount());
        row.put("riskCount", summary.riskCount());
        row.put("topRules", summary.topRules());
        row.put("maxPeerSimilarityScore", summary.maxPeerSimilarityScore());
        row.put("similarPeerCount", summary.similarPeerCount());
        return row;
    }

    private Map<String, Object> toSummaryPage(TeacherSubmissionSummaryService.PageResult<TeacherSubmissionSummaryService.SubmissionSummary> page) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("records", page.records().stream().map(this::toSubmissionSummaryRow).toList());
        resp.put("total", page.total());
        resp.put("page", page.page());
        resp.put("size", page.size());
        return resp;
    }

    @GetMapping("/tasks")
    public Map<String, Object> listTasks(@RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        Long uid = CurrentUser.id();
        Set<Long> courseIds = new LinkedHashSet<>(courseService.listTeacherCourses(uid).stream()
                .map(CourseEntity::getId)
                .toList());

        List<TaskEntity> tasks = taskRepo.findAll().stream()
                .filter(task -> task.getCourseId() != null ? courseIds.contains(task.getCourseId()) : Objects.equals(task.getOwnerId(), uid))
                .sorted(Comparator.comparing(TaskEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        Map<Long, String> courseNames = courseService.courseNameMap(
                tasks.stream().map(TaskEntity::getCourseId).filter(Objects::nonNull).toList()
        );
        List<SubmissionEntity> submissions = submissionRepo.findAll();

        List<Map<String, Object>> records = tasks.stream().map(task -> {
            Map<String, Object> dto = toTaskDto(task, courseName(courseNames, task.getCourseId()));
            long total = submissions.stream().filter(submission -> Objects.equals(submission.getTaskId(), task.getId())).count();
            long done = submissions.stream()
                    .filter(submission -> Objects.equals(submission.getTaskId(), task.getId()))
                    .filter(submission -> TeacherSubmissionStates.countsAsDone(submission.getState()))
                    .count();
            dto.put("submissionsTotal", total);
            dto.put("submissionsDone", done);
            return dto;
        }).toList();

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("records", records);
        resp.put("total", records.size());
        resp.put("page", page);
        resp.put("size", size);
        return resp;
    }

    @GetMapping("/tasks/{id}")
    public Map<String, Object> getTask(@PathVariable Long id) {
        TaskEntity task = requireOwnTask(id);
        return toTaskDto(task, courseName(task.getCourseId()));
    }

    @Transactional
    @PostMapping("/tasks")
    public Map<String, Object> createTask(@RequestBody Map<String, Object> body) {
        TaskEntity task = new TaskEntity();
        task.setOwnerId(CurrentUser.id());
        applyTaskPatch(task, body);
        task = taskRepo.save(task);
        return toTaskDto(task, courseName(task.getCourseId()));
    }

    @Transactional
    @PutMapping("/tasks/{id}")
    public Map<String, Object> updateTask(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        TaskEntity task = taskRepo.findByIdForUpdate(id).orElseThrow(() -> BizException.notFound("Task not found"));
        requireOwnTask(id);
        Map<String, Object> rulesBefore = taskDecisionRules(task);
        boolean rulesLocked = submissionRepo.existsByTaskIdAndSubmittedAtIsNotNull(id);
        applyTaskPatch(task, body);
        if (rulesLocked && !rulesBefore.equals(taskDecisionRules(task))) {
            throw BizException.stateInvalid("已有学生提交，字数、截止时间、AI 场景、声明与粘贴规则已锁定；可修改标题和说明");
        }
        task = taskRepo.save(task);
        return toTaskDto(task, courseName(task.getCourseId()));
    }

    private void applyTaskPatch(TaskEntity task, Map<String, Object> body) {
        if (body.containsKey("courseId")) {
            Long courseId = longVal(body.get("courseId"));
            if (courseId == null || courseId <= 0) throw BizException.invalidParam("courseId is required");
            courseService.requireTeacherCourse(courseId, CurrentUser.id());
            if (task.getId() != null && !Objects.equals(task.getCourseId(), courseId)
                    && !submissionRepo.findByTaskId(task.getId(), org.springframework.data.domain.PageRequest.of(0, 1)).isEmpty()) {
                throw BizException.stateInvalid("已有学生稿件的任务不能转移到其他课程");
            }
            task.setCourseId(courseId);
        } else if (task.getCourseId() == null) {
            throw BizException.invalidParam("courseId is required");
        }
        if (body.containsKey("title")) {
            if (!(body.get("title") instanceof String title) || title.isBlank() || title.trim().length() > 200) {
                throw BizException.invalidParam("任务标题须为 1 到 200 个字符");
            }
            task.setTitle(title.trim());
        }
        if (task.getTitle() == null || task.getTitle().isBlank()) throw BizException.invalidParam("Task title is required");
        if (body.containsKey("description")) {
            if (body.get("description") != null && !(body.get("description") instanceof String)) {
                throw BizException.invalidParam("Task description must be text");
            }
            task.setDescription((String) body.get("description"));
        }
        if (body.containsKey("wordMin")) task.setWordMin(requireNonNegativeInteger(body.get("wordMin"), "wordMin"));
        if (body.containsKey("wordMax")) task.setWordMax(requireNonNegativeInteger(body.get("wordMax"), "wordMax"));
        if (task.getWordMin() == null || task.getWordMax() == null || task.getWordMin() < 0
                || task.getWordMax() < 1 || task.getWordMin() > task.getWordMax()) {
            throw BizException.invalidParam("字数范围无效：最低字数不得超过最高字数，最高字数须大于 0");
        }
        if (body.containsKey("deadline")) task.setDeadlineAt(parseDeadline(body.get("deadline")));
        if (body.containsKey("allowedAiScenes")) {
            if (!(body.get("allowedAiScenes") instanceof List<?> scenes) || scenes.stream().anyMatch(scene ->
                    !(scene instanceof String) || !Set.of("OUTLINE", "STRUCT", "POLISH", "REWRITE", "SUMMARY").contains(scene))) {
                throw BizException.invalidParam("允许的 AI 场景包含未知值");
            }
            task.setAllowedAiScenes(scenes.stream().map(String.class::cast).distinct().collect(java.util.stream.Collectors.joining(",")));
        }
        if (body.containsKey("allowNoDeclaration")) {
            if (!(body.get("allowNoDeclaration") instanceof Boolean optional)) throw BizException.invalidParam("allowNoDeclaration must be boolean");
            task.setAllowNoDeclaration((short) (optional ? 1 : 0));
        }
        if (body.containsKey("clipboardRuleJson")) {
            if (!(body.get("clipboardRuleJson") instanceof Map<?, ?> rule)) throw BizException.invalidParam("clipboardRuleJson must be an object");
            if (rule.containsKey("smallMax") || rule.containsKey("quoteMax")) {
                int small = requireNonNegativeInteger(rule.getOrDefault("smallMax", null), "smallMax");
                int quote = requireNonNegativeInteger(rule.getOrDefault("quoteMax", null), "quoteMax");
                if (small > quote) throw BizException.invalidParam("smallMax must not exceed quoteMax");
            }
            task.setClipboardRuleJson(Json.toStr(rule));
        }
        if (body.containsKey("status")) {
            if (!(body.get("status") instanceof String status) || !Set.of("DRAFT", "PUBLISHED", "CLOSED").contains(status)) {
                throw BizException.invalidParam("Invalid task status");
            }
            task.setStatus(status);
        }
    }

    private Map<String, Object> taskDecisionRules(TaskEntity task) {
        Map<String, Object> rules = new LinkedHashMap<>();
        rules.put("courseId", task.getCourseId()); rules.put("wordMin", task.getWordMin()); rules.put("wordMax", task.getWordMax());
        rules.put("deadline", task.getDeadlineAt());
        rules.put("allowedAiScenes", new HashSet<>(Arrays.stream(task.getAllowedAiScenes() == null ? new String[0] : task.getAllowedAiScenes().split(","))
                .map(String::trim).filter(scene -> !scene.isEmpty()).toList()));
        rules.put("allowNoDeclaration", Short.valueOf((short) 1).equals(task.getAllowNoDeclaration()));
        Map<String, Object> clipboard = task.getClipboardRuleJson() == null || task.getClipboardRuleJson().isBlank()
                ? Map.of() : Json.from(task.getClipboardRuleJson(), new TypeReference<Map<String, Object>>() {});
        rules.put("smallMax", clipboard.get("smallMax") instanceof Number small ? small.intValue() : 20);
        rules.put("quoteMax", clipboard.get("quoteMax") instanceof Number quote ? quote.intValue() : 100);
        return rules;
    }

    private int requireNonNegativeInteger(Object value, String name) {
        if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())
                || number.doubleValue() < 0 || number.doubleValue() > Integer.MAX_VALUE
                || number.doubleValue() != number.intValue()) {
            throw BizException.invalidParam(name + " must be a non-negative integer");
        }
        return number.intValue();
    }

    private LocalDateTime parseDeadline(Object value) {
        if (value == null) return null;
        if (!(value instanceof String text) || text.isBlank()) throw BizException.invalidParam("截止时间格式无效");
        try {
            return OffsetDateTime.parse(text).atZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDateTime();
        } catch (DateTimeParseException noOffset) {
            try { return LocalDateTime.parse(text); }
            catch (DateTimeParseException invalid) { throw BizException.invalidParam("截止时间须为有效的 ISO 日期时间"); }
        }
    }

    @GetMapping("/tasks/{taskId}/submissions")
    public Map<String, Object> listSubmissions(@PathVariable Long taskId,
                                               @RequestParam(required = false) String state,
                                               @RequestParam(required = false) String riskLevel,
                                               @RequestParam(defaultValue = "1") int page,
                                               @RequestParam(defaultValue = "20") int size) {
        requireOwnTask(taskId);
        return toSummaryPage(submissionSummaryService.listTaskSubmissions(
                CurrentUser.id(), taskId, state, riskLevel, page, size
        ));
    }

    @GetMapping("/review-inbox")
    public Map<String, Object> reviewInbox(@RequestParam(required = false) Long courseId,
                                           @RequestParam(required = false) Long taskId,
                                           @RequestParam(required = false) String state,
                                           @RequestParam(defaultValue = "1") int page,
                                           @RequestParam(defaultValue = "20") int size) {
        return toSummaryPage(submissionSummaryService.listReviewInbox(
                CurrentUser.id(), courseId, taskId, state, page, size
        ));
    }

    @GetMapping("/risks")
    public Map<String, Object> riskBoard(@RequestParam(required = false) Long courseId,
                                         @RequestParam(required = false) Long taskId,
                                         @RequestParam(required = false) String severity,
                                         @RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        return toSummaryPage(submissionSummaryService.listRiskBoard(
                CurrentUser.id(), courseId, taskId, severity, page, size
        ));
    }

    @GetMapping("/similarity-board")
    public Map<String, Object> similarityBoard(@RequestParam(required = false) Long courseId,
                                               @RequestParam(required = false) Long taskId,
                                               @RequestParam(required = false) String severity,
                                               @RequestParam(required = false) String status,
                                               @RequestParam(required = false) Long submissionId,
                                               @RequestParam(defaultValue = "1") int page,
                                               @RequestParam(defaultValue = "20") int size) {
        return toSimilarityBoardPage(taskSimilarityService.listBoard(
                CurrentUser.id(), courseId, taskId, severity, status, submissionId, page, size
        ));
    }

    @GetMapping("/tasks/{taskId}/similarity/clusters")
    public List<Map<String, Object>> similarityClusters(@PathVariable Long taskId) {
        requireOwnTask(taskId);
        return taskSimilarityService.listTaskClusters(CurrentUser.id(), taskId).stream()
                .map(cluster -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("clusterId", cluster.clusterId());
                    row.put("taskId", String.valueOf(cluster.taskId()));
                    row.put("taskTitle", cluster.taskTitle());
                    row.put("courseId", cluster.courseId() == null ? null : String.valueOf(cluster.courseId()));
                    row.put("courseName", cluster.courseName());
                    row.put("memberCount", cluster.memberCount());
                    row.put("pairCount", cluster.pairCount());
                    row.put("maxPairScore", cluster.maxPairScore());
                    row.put("members", cluster.members());
                    return row;
                })
                .toList();
    }

    @GetMapping("/similarity-pairs/{pairId}")
    public Map<String, Object> similarityPairDetail(@PathVariable Long pairId) {
        return toSimilarityPairDetail(taskSimilarityService.getPairDetail(CurrentUser.id(), pairId));
    }

    @PostMapping("/similarity-pairs/{pairId}/action")
    public Map<String, String> similarityPairAction(@PathVariable Long pairId,
                                                    @RequestBody Map<String, Object> body) {
        return taskSimilarityService.actionPair(
                CurrentUser.id(),
                pairId,
                String.valueOf(body.get("action")),
                body.get("note") instanceof String note ? note : null
        );
    }

    @GetMapping("/submissions/{id}/similarity")
    public Map<String, Object> submissionSimilarity(@PathVariable Long id) {
        requireInspectableSubmission(id);
        return toSubmissionSimilarity(taskSimilarityService.getSubmissionSimilarity(CurrentUser.id(), id));
    }

    @GetMapping("/submissions/{id}")
    public Map<String, Object> getSubmission(@PathVariable Long id) {
        SubmissionEntity submission = requireInspectableSubmission(id);
        TaskEntity task = taskRepo.findById(submission.getTaskId()).orElseThrow(() -> BizException.notFound("Task not found"));
        DocumentContentEntity content = contentRepo.findById(id).orElseThrow(() -> BizException.notFound("Submission content is missing"));

        Map<String, Object> resp = new LinkedHashMap<>();
        Map<String, Object> submissionRow = new LinkedHashMap<>();
        submissionRow.put("id", String.valueOf(submission.getId()));
        submissionRow.put("taskId", String.valueOf(submission.getTaskId()));
        submissionRow.put("studentId", String.valueOf(submission.getStudentId()));
        submissionRow.put("studentName", userRepo.findById(submission.getStudentId()).map(UserEntity::getName).orElse(""));
        submissionRow.put("state", submission.getState());
        submissionRow.put("wordCount", submission.getWordCount());
        submissionRow.put("revisionRound", submission.getRevisionRound());
        AnalysisStatusDto.appendTo(submissionRow, submission);
        submissionRow.put("createdAt", submission.getCreatedAt() == null ? null : submission.getCreatedAt().toString());
        submissionRow.put("submittedAt", submission.getSubmittedAt() == null ? null : submission.getSubmittedAt().toString());
        submissionRow.put("clientVersion", submission.getCurrentVersion());
        submissionRow.put("score", submission.getScore());
        submissionRow.put("reviewDecision", submission.getReviewDecision());
        submissionRow.put("effectiveWritingMs", writingMetricsService.effectiveWritingMs(id));
        resp.put("submission", submissionRow);

        Map<String, Object> contentRow = new LinkedHashMap<>();
        contentRow.put("submissionId", String.valueOf(id));
        contentRow.put("contentJson", Json.from(content.getContentJson() == null ? "{}" : content.getContentJson(),
                new TypeReference<Map<String, Object>>(){}));
        contentRow.put("contentText", content.getContentText());
        contentRow.put("wordCount", content.getWordCount());
        contentRow.put("version", content.getVersion());
        contentRow.put("savedAt", content.getUpdatedAt() == null ? null : content.getUpdatedAt().toString());
        resp.put("content", contentRow);

        declRepo.findBySubmissionId(id).ifPresent(declaration -> {
            Map<String, Object> declarationRow = new LinkedHashMap<>();
            declarationRow.put("usedAi", declaration.getUsedAi() != null && declaration.getUsedAi() == 1);
            declarationRow.put("scenes", Json.from(declaration.getScenesJson() == null ? "[]" : declaration.getScenesJson(),
                    new TypeReference<List<String>>(){}));
            declarationRow.put("estimateRatioPercent", declaration.getEstimateRatioPercent());
            declarationRow.put("notes", declaration.getNotes());
            resp.put("declaration", declarationRow);
        });

        reflRepo.findBySubmissionId(id).ifPresent(reflection -> {
            Map<String, Object> reflectionRow = new LinkedHashMap<>();
            reflectionRow.put("answers", Json.from(reflection.getAnswersJson() == null ? "[]" : reflection.getAnswersJson(),
                    new TypeReference<List<Map<String, String>>>(){}));
            resp.put("reflection", reflectionRow);
        });

        List<Map<String, Object>> validationResults = validationTaskRepo.findBySubmissionIdOrderByCreatedAtAsc(id).stream()
                .filter(validationTask -> !List.of("EXPIRED", "SUPERSEDED").contains(validationTask.getStatus()))
                .map(validationTask -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", String.valueOf(validationTask.getId()));
            row.put("segmentId", validationTask.getSegmentId() == null ? null : String.valueOf(validationTask.getSegmentId()));
            row.put("type", validationTask.getType());
            row.put("origin", validationTask.getOrigin());
            row.put("description", validationTask.getPromptText());
            row.put("status", validationTask.getStatus());
            validationAnswerRepo.findByTaskId(validationTask.getId()).ifPresent(answer -> {
                row.put("answerContent", answer.getContent());
                row.put("similarity", answer.getSimilarityScore());
                row.put("keywordHit", answer.getKeywordHit());
                row.put("passed", answer.getPassed() == null ? null : answer.getPassed() == 1);
                row.put("flagged", answer.getFlagged() == null ? null : answer.getFlagged() == 1);
                row.put("reason", answer.getReason());
                row.put("evaluatedAt", answer.getEvaluatedAt() == null ? null : answer.getEvaluatedAt().toString());
            });
            return row;
        }).toList();
        resp.put("validationResults", validationResults);
        resp.put("task", toTaskDto(task, courseName(task.getCourseId())));
        return resp;
    }

    @GetMapping("/submissions/{id}/timeline")
    public Map<String, Object> timeline(@PathVariable Long id) {
        requireInspectableSubmission(id);

        Map<String, Object> tracks = new LinkedHashMap<>();
        tracks.put("search", searchLogRepo.findBySubmissionIdOrderByTsAsc(id).stream().map(log -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("ts", log.getTs() == null ? "" : log.getTs().toString());
            row.put("keyword", log.getKeyword() == null ? "" : log.getKeyword());
            row.put("docId", log.getClickedDocId() == null ? null : String.valueOf(log.getClickedDocId()));
            return row;
        }).toList());
        tracks.put("ai", aiLogRepo.findBySubmissionIdOrderByStartedAtAsc(id).stream()
                .filter(ai -> ai.getInternal() == null || ai.getInternal() == 0)
                .map(ai -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("ts", ai.getStartedAt() == null ? "" : ai.getStartedAt().toString());
            row.put("aiCallId", String.valueOf(ai.getId()));
            row.put("scene", ai.getScene() == null ? "" : ai.getScene());
            row.put("charCount", ai.getResponse() == null ? 0 : ai.getResponse().length());
            return row;
        }).toList());
        tracks.put("copy", cpLogRepo.findBySubmissionIdOrderByTsAsc(id).stream()
                .filter(log -> "COPY".equals(log.getAction()))
                .map(log -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("ts", log.getTs() == null ? "" : log.getTs().toString());
                    row.put("chars", log.getSize());
                    return row;
                }).toList());
        tracks.put("paste", cpLogRepo.findBySubmissionIdOrderByTsAsc(id).stream()
                .filter(log -> "PASTE".equals(log.getAction()))
                .map(log -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("ts", log.getTs() == null ? "" : log.getTs().toString());
                    row.put("chars", log.getSize());
                    row.put("fallback", log.getFallback());
                    return row;
                }).toList());
        tracks.put("version", versionRepo.findBySubmissionIdOrderByVersionNoDesc(id).stream()
                .sorted(Comparator.comparing(DocumentVersionEntity::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(version -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("ts", version.getCreatedAt() == null ? "" : version.getCreatedAt().toString());
            row.put("versionId", String.valueOf(version.getId()));
            row.put("wordCount", version.getWordCount());
            row.put("diffChars", version.getDiffChars());
            return row;
        }).toList());

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("tracks", tracks);
        resp.put("density", writingMetricsService.density(id).stream().map(bucket -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("bucketStart", bucket.bucketStart());
            row.put("charDelta", bucket.charDelta());
            return row;
        }).toList());
        return resp;
    }

    @GetMapping("/submissions/{id}/events")
    public Map<String, Object> events(@PathVariable Long id,
                                      @RequestParam(defaultValue = "1") int page,
                                      @RequestParam(defaultValue = "100") int size) {
        requireInspectableSubmission(id);
        var p = eventRepo.findBySubmissionIdOrderByServerTsAsc(id,
                org.springframework.data.domain.PageRequest.of(Math.max(page - 1, 0), size));
        List<Map<String, Object>> rows = p.getContent().stream().map(event -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("ts", event.getServerTs() == null ? "" : event.getServerTs().toString());
            row.put("type", event.getType());
            row.put("payload", Json.from(event.getPayloadJson() == null ? "{}" : event.getPayloadJson(),
                    new TypeReference<Map<String, Object>>(){}));
            return row;
        }).toList();
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("records", rows);
        resp.put("total", p.getTotalElements());
        resp.put("page", page);
        resp.put("size", size);
        return resp;
    }

    @GetMapping("/submissions/{id}/risks")
    public Map<String, Object> risks(@PathVariable Long id) {
        requireInspectableSubmission(id);
        List<RiskSegmentEntity> segments = riskSegmentRepo.findBySubmissionId(id);
        List<Long> segmentIds = segments.stream().map(RiskSegmentEntity::getId).toList();
        List<RiskTagEntity> tags = segmentIds.isEmpty() ? List.of() : riskTagRepo.findBySegmentIdIn(segmentIds);
        DocumentContentEntity content = contentRepo.findById(id).orElse(null);
        int totalTextLength = content == null || content.getContentText() == null ? 0 : content.getContentText().length();
        return TeacherRiskOverviewMapper.build(totalTextLength, segments, tags);
    }

    @GetMapping("/submissions/{id}/sources")
    public Map<String, Object> sources(@PathVariable Long id) {
        requireInspectableSubmission(id);
        DocumentContentEntity content = contentRepo.findById(id).orElseThrow(() -> BizException.notFound("Submission content is missing"));
        int total = content.getContentText() == null ? 0 : content.getContentText().length();
        List<SourceLinkEntity> links = sourceLinkRepo.findBySubmissionId(id).stream()
                .filter(link -> !"DELETED".equals(link.getState()))
                .toList();
        int covered = links.stream()
                .mapToInt(link -> (link.getEndPos() == null ? 0 : link.getEndPos()) - (link.getStartPos() == null ? 0 : link.getStartPos()))
                .sum();
        double coverage = total == 0 ? 0 : Math.min(1.0, covered * 1.0 / total);

        List<Map<String, Object>> sourceRows = links.stream().map(link -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", String.valueOf(link.getId()));
            row.put("type", link.getSourceType());
            row.put("start", link.getStartPos());
            row.put("end", link.getEndPos());
            int start = link.getStartPos() == null ? 0 : link.getStartPos();
            int end = link.getEndPos() == null ? 0 : link.getEndPos();
            String text = content.getContentText() == null ? ""
                    : content.getContentText().substring(Math.min(start, content.getContentText().length()),
                    Math.min(end, content.getContentText().length()));
            row.put("text", text);
            row.put("unsourced", link.getUnsourced() == null ? 0 : link.getUnsourced().intValue());
            return row;
        }).toList();

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("coverage", coverage);
        resp.put("sources", sourceRows);
        return resp;
    }

    @Transactional
    @PostMapping("/submissions/{id}/risks/{riskId}/action")
    public Map<String, Object> actionRisk(@PathVariable Long id, @PathVariable Long riskId,
                                          @RequestBody Map<String, Object> body) {
        SubmissionStatePolicy.requireReviewable(requireOwnSubmissionForUpdate(id));
        RiskTagEntity risk = riskTagRepo.findById(riskId).orElseThrow(() -> BizException.notFound("Risk not found"));
        if (risk.getSegmentId() == null) {
            throw BizException.notFound("Risk segment not found");
        }
        RiskSegmentEntity segment = riskSegmentRepo.findById(risk.getSegmentId())
                .orElseThrow(() -> BizException.notFound("Risk segment not found"));
        if (!Objects.equals(segment.getSubmissionId(), id)) {
            throw BizException.forbidden("You do not have access to this risk");
        }
        String action = String.valueOf(body.get("action"));
        if (!Set.of("CONFIRM", "DISMISS").contains(action)) throw BizException.invalidParam("Invalid risk action");
        risk.setStatus("CONFIRM".equals(action) ? "CONFIRMED" : "DISMISSED");
        if (body.get("note") instanceof String note) {
            risk.setTeacherNote(note);
        }
        risk = riskTagRepo.save(risk);
        return Map.of("id", String.valueOf(risk.getId()), "status", risk.getStatus());
    }

    @Transactional
    @PostMapping("/submissions/{id}/review")
    public Map<String, Object> review(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        SubmissionEntity submission = requireOwnSubmissionForUpdate(id);
        SubmissionStatePolicy.requireReviewable(submission);
        String decision = String.valueOf(body.get("decision"));
        if (!List.of("PASS", "NEED_REVISION").contains(decision)) {
            throw BizException.invalidParam("Invalid review decision");
        }
        BigDecimal score = null;
        if (body.get("score") != null) {
            if (!(body.get("score") instanceof Number number) || !Double.isFinite(number.doubleValue())
                    || number.doubleValue() < 0 || number.doubleValue() > 100) {
                throw BizException.invalidParam("Score must be between 0 and 100");
            }
            score = new BigDecimal(number.toString());
        }
        String comments = body.get("comments") instanceof String text && !text.trim().isBlank() ? text.trim() : null;

        if ("PASS".equals(decision)) {
            submission.setState("PASSED");
            submission.setScore(score);
        } else {
            if (score != null) {
                throw BizException.invalidParam("Score is not allowed when decision is NEED_REVISION");
            }
            if (comments == null) {
                throw BizException.invalidParam("Comments are required when decision is NEED_REVISION");
            }
            submission.setState("NEED_REVISION");
            submission.setScore(null);
        }
        SubmissionStatePolicy.invalidateAnalysisRun(submission);
        for (ValidationTaskEntity question : validationTaskRepo.findBySubmissionId(id)) {
            if ("PENDING".equalsIgnoreCase(question.getStatus())) {
                question.setStatus("EXPIRED");
                validationTaskRepo.save(question);
            }
        }
        submission.setReviewDecision(decision);
        submission.setUpdatedAt(LocalDateTime.now());
        submissionRepo.save(submission);

        ReviewLogEntity log = new ReviewLogEntity();
        log.setSubmissionId(id);
        log.setTeacherId(CurrentUser.id());
        log.setDecision(decision);
        log.setScore("PASS".equals(decision) ? score : null);
        log.setComments(comments);
        reviewLogRepo.save(log);
        return Map.of("id", String.valueOf(submission.getId()), "decision", decision);
    }

    @PostMapping("/submissions/{id}/analyze")
    public Map<String, Object> retryAnalysis(@PathVariable Long id) {
        requireOwnSubmission(id);
        submissionAnalysisService.requestRetry(id);
        return Map.of("submissionId", String.valueOf(id), "analyzeStatus", "PENDING");
    }

    @GetMapping("/submissions/{id}/similarity-reviews")
    public Object similarityReviewHistory(@PathVariable Long id) {
        return taskSimilarityService.listReviewHistory(CurrentUser.id(), id);
    }

    @GetMapping("/submissions/{id}/analysis-status")
    public Map<String, Object> analysisStatus(@PathVariable Long id) {
        SubmissionEntity submission = requireOwnSubmission(id);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("submissionId", String.valueOf(id));
        row.put("state", submission.getState());
        AnalysisStatusDto.appendTo(row, submission);
        return row;
    }

    @Transactional
    @PostMapping("/submissions/{id}/reopen")
    public void reopen(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        SubmissionEntity submission = requireOwnSubmissionForUpdate(id);
        String toState = String.valueOf(body.get("toState"));
        if (!List.of("UNDER_REVIEW", "DRAFT").contains(toState)) throw BizException.invalidParam("Invalid reopen target state");
        if (!SubmissionStatePolicy.isFinal(submission.getState())) throw BizException.stateInvalid("只有已审核的作业可以重新打开");
        requireAnalysisReady(submission);
        if ("UNDER_REVIEW".equals(toState) && !"PASSED".equals(submission.getState())) {
            throw BizException.stateInvalid("退回修改后的稿件须由学生重新提交并完成分析，不能直接重新审核");
        }
        SubmissionStatePolicy.invalidateAnalysisRun(submission);
        submission.setState(toState);
        submission.setScore(null);
        submission.setReviewDecision(null);
        submission.setUpdatedAt(LocalDateTime.now());
        if ("DRAFT".equals(toState)) {
            submission.setAnalyzeStatus(null);
            submission.setAnalyzeStage(null);
            submission.setAnalyzeAttempt(0);
            submission.setAnalyzeLastError(null);
            validationWorkflowService.retireTasksForRevision(id);
        }
        submissionRepo.save(submission);
        ReviewLogEntity log = new ReviewLogEntity();
        log.setSubmissionId(id);
        log.setTeacherId(CurrentUser.id());
        log.setDecision("REOPEN_" + toState);
        log.setComments(body.get("note") instanceof String note ? note.trim() : null);
        reviewLogRepo.save(log);
    }

    private Map<String, Object> toSimilarityBoardPage(TeacherSubmissionSummaryService.PageResult<TaskSimilarityService.SimilarityBoardItem> page) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("records", page.records().stream().map(item -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("pairId", String.valueOf(item.pairId()));
            row.put("taskId", String.valueOf(item.taskId()));
            row.put("taskTitle", item.taskTitle());
            row.put("courseId", item.courseId() == null ? null : String.valueOf(item.courseId()));
            row.put("courseName", item.courseName());
            row.put("leftSubmissionId", String.valueOf(item.leftSubmissionId()));
            row.put("rightSubmissionId", String.valueOf(item.rightSubmissionId()));
            row.put("leftStudentId", String.valueOf(item.leftStudentId()));
            row.put("leftStudentName", item.leftStudentName());
            row.put("rightStudentId", String.valueOf(item.rightStudentId()));
            row.put("rightStudentName", item.rightStudentName());
            row.put("pairScore", item.pairScore());
            row.put("severity", item.severity());
            row.put("status", item.status());
            row.put("sharedChars", item.sharedChars());
            row.put("sharedRatioLeft", item.sharedRatioLeft());
            row.put("sharedRatioRight", item.sharedRatioRight());
            row.put("topLeftExcerpt", item.topLeftExcerpt());
            row.put("topRightExcerpt", item.topRightExcerpt());
            row.put("sourceBias", item.sourceBias());
            row.put("updatedAt", item.updatedAt() == null ? null : item.updatedAt().toString());
            return row;
        }).toList());
        resp.put("total", page.total());
        resp.put("page", page.page());
        resp.put("size", page.size());
        return resp;
    }

    private Map<String, Object> toSimilarityPairDetail(TaskSimilarityService.SimilarityPairDetail detail) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("pairId", String.valueOf(detail.pairId()));
        row.put("taskId", String.valueOf(detail.taskId()));
        row.put("taskTitle", detail.taskTitle());
        row.put("courseId", detail.courseId() == null ? null : String.valueOf(detail.courseId()));
        row.put("courseName", detail.courseName());
        row.put("leftSubmissionId", String.valueOf(detail.leftSubmissionId()));
        row.put("rightSubmissionId", String.valueOf(detail.rightSubmissionId()));
        row.put("leftStudentId", String.valueOf(detail.leftStudentId()));
        row.put("leftStudentName", detail.leftStudentName());
        row.put("rightStudentId", String.valueOf(detail.rightStudentId()));
        row.put("rightStudentName", detail.rightStudentName());
        row.put("pairScore", detail.pairScore());
        row.put("severity", detail.severity());
        row.put("status", detail.status());
        row.put("sharedChars", detail.sharedChars());
        row.put("sharedRatioLeft", detail.sharedRatioLeft());
        row.put("sharedRatioRight", detail.sharedRatioRight());
        row.put("fingerprintScore", detail.fingerprintScore());
        row.put("coverageScore", detail.coverageScore());
        row.put("lexicalScore", detail.lexicalScore());
        row.put("teacherNote", detail.teacherNote());
        row.put("evidence", detail.evidence());
        row.put("spans", detail.spans().stream().map(span -> {
            Map<String, Object> spanRow = new LinkedHashMap<>();
            spanRow.put("id", String.valueOf(span.id()));
            spanRow.put("rankNo", span.rankNo());
            spanRow.put("leftStart", span.leftStart());
            spanRow.put("leftEnd", span.leftEnd());
            spanRow.put("rightStart", span.rightStart());
            spanRow.put("rightEnd", span.rightEnd());
            spanRow.put("leftExcerpt", span.leftExcerpt());
            spanRow.put("rightExcerpt", span.rightExcerpt());
            spanRow.put("spanScore", span.spanScore());
            spanRow.put("sourceBias", span.sourceBias());
            return spanRow;
        }).toList());
        return row;
    }

    private Map<String, Object> toSubmissionSimilarity(TaskSimilarityService.SubmissionSimilaritySummary summary) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("maxPeerSimilarityScore", summary.maxPeerSimilarityScore());
        resp.put("similarPeerCount", summary.similarPeerCount());
        resp.put("peers", summary.peers().stream().map(peer -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("pairId", String.valueOf(peer.pairId()));
            row.put("peerSubmissionId", String.valueOf(peer.peerSubmissionId()));
            row.put("peerStudentId", String.valueOf(peer.peerStudentId()));
            row.put("peerStudentName", peer.peerStudentName());
            row.put("pairScore", peer.pairScore());
            row.put("severity", peer.severity());
            row.put("status", peer.status());
            row.put("sharedChars", peer.sharedChars());
            row.put("topExcerpt", peer.topExcerpt());
            row.put("sourceBias", peer.sourceBias());
            return row;
        }).toList());
        return resp;
    }

    @GetMapping("/kb/docs")
    public List<Map<String, Object>> listKb() {
        return kbService.list(CurrentUser.id());
    }

    @DeleteMapping("/kb/docs/{id}")
    public void deleteKb(@PathVariable Long id) {
        kbService.delete(id, CurrentUser.id());
    }

    @PostMapping("/kb/docs/{id}/tags")
    public void tagKb(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        kbService.tag(id, CurrentUser.id(), (List<String>) body.get("tags"));
    }

    @PostMapping(value = "/kb/docs", consumes = {"multipart/form-data"})
    public Map<String, Object> uploadKb(@RequestParam("file") org.springframework.web.multipart.MultipartFile file,
                                        @RequestParam(value = "title", required = false) String title) {
        return kbService.upload(file, title, CurrentUser.id());
    }
}
