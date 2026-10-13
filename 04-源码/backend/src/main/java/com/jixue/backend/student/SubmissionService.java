package com.jixue.backend.student;

import com.jixue.backend.analysis.SubmissionAnalysisService;
import com.jixue.backend.ai.AiCallLifecycleService;
import com.jixue.backend.analysis.ValidationWorkflowService;
import com.jixue.backend.analysis.TextDiffSupport;
import com.jixue.backend.common.BizException;
import com.jixue.backend.common.ContentCanonicalizationService;
import com.jixue.backend.common.ErrorCode;
import com.jixue.backend.common.Json;
import com.jixue.backend.common.SourceLinkSyncService;
import com.jixue.backend.common.TiptapText;
import com.jixue.backend.common.SubmissionStatePolicy;
import com.fasterxml.jackson.core.type.TypeReference;
import com.jixue.backend.course.CourseService;
import com.jixue.backend.domain.DeclarationEntity;
import com.jixue.backend.domain.DocumentContentEntity;
import com.jixue.backend.domain.DocumentVersionEntity;
import com.jixue.backend.domain.RiskSegmentEntity;
import com.jixue.backend.domain.ReflectionEntity;
import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.domain.TaskEntity;
import com.jixue.backend.repo.Repos.DeclarationRepo;
import com.jixue.backend.repo.Repos.DocumentContentRepo;
import com.jixue.backend.repo.Repos.DocumentVersionRepo;
import com.jixue.backend.repo.Repos.ReflectionRepo;
import com.jixue.backend.repo.Repos.RiskSegmentRepo;
import com.jixue.backend.repo.Repos.RiskTagRepo;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import com.jixue.backend.repo.Repos.TaskRepo;
import com.jixue.backend.repo.Repos.UserRepo;
import com.jixue.backend.security.CurrentUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Service
public class SubmissionService {
    private static final Logger log = LoggerFactory.getLogger(SubmissionService.class);

    private final UserRepo userRepo;
    private final AiCallLifecycleService aiCalls;
    private final SubmissionRepo submissionRepo;
    private final DocumentContentRepo contentRepo;
    private final DocumentVersionRepo versionRepo;
    private final TaskRepo taskRepo;
    private final DeclarationRepo declarationRepo;
    private final ReflectionRepo reflectionRepo;
    private final SnapshotStorage storage;
    private final SourceLinkSyncService sourceLinkSyncService;
    private final ContentCanonicalizationService contentCanonicalizationService;
    private final CourseService courseService;
    private final SubmissionAnalysisService submissionAnalysisService;
    private final RiskSegmentRepo riskSegmentRepo;
    private final RiskTagRepo riskTagRepo;
    private final ValidationWorkflowService validationWorkflowService;

    public SubmissionService(SubmissionRepo submissionRepo,
                             DocumentContentRepo contentRepo,
                             DocumentVersionRepo versionRepo,
                             TaskRepo taskRepo,
                             DeclarationRepo declarationRepo,
                             ReflectionRepo reflectionRepo,
                             SnapshotStorage storage,
                             SourceLinkSyncService sourceLinkSyncService,
                             ContentCanonicalizationService contentCanonicalizationService,
                             CourseService courseService,
                             SubmissionAnalysisService submissionAnalysisService,
                             RiskSegmentRepo riskSegmentRepo,
                             RiskTagRepo riskTagRepo,
                             ValidationWorkflowService validationWorkflowService,
                             UserRepo userRepo, AiCallLifecycleService aiCalls) {
        this.userRepo = userRepo;
        this.aiCalls = aiCalls;
        this.submissionRepo = submissionRepo;
        this.contentRepo = contentRepo;
        this.versionRepo = versionRepo;
        this.taskRepo = taskRepo;
        this.declarationRepo = declarationRepo;
        this.reflectionRepo = reflectionRepo;
        this.storage = storage;
        this.sourceLinkSyncService = sourceLinkSyncService;
        this.contentCanonicalizationService = contentCanonicalizationService;
        this.courseService = courseService;
        this.submissionAnalysisService = submissionAnalysisService;
        this.riskSegmentRepo = riskSegmentRepo;
        this.riskTagRepo = riskTagRepo;
        this.validationWorkflowService = validationWorkflowService;
    }

    public SubmissionEntity requireOwn(Long id) {
        SubmissionEntity submission = submissionRepo.findById(id)
                .orElseThrow(() -> BizException.notFound("Submission not found"));
        requireStudentOwner(submission);
        return submission;
    }

    private SubmissionEntity requireOwnForUpdate(Long id) {
        SubmissionEntity submission = submissionRepo.findByIdForUpdate(id)
                .orElseThrow(() -> BizException.notFound("Submission not found"));
        requireStudentOwner(submission);
        return submission;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public SubmissionEntity requireWritableOwnForUpdate(Long id) {
        SubmissionEntity submission = requireOwnForUpdate(id);
        requireWritableTask(submission);
        return submission;
    }

    private void requireStudentOwner(SubmissionEntity submission) {
        if (!CurrentUser.isStudent() || CurrentUser.id() == null
                || !Objects.equals(submission.getStudentId(), CurrentUser.id())) {
            throw BizException.forbidden("You do not have access to this submission");
        }
    }

    private TaskEntity requireWritableTask(SubmissionEntity submission) {
        SubmissionStatePolicy.requireEditable(submission);
        TaskEntity task = taskRepo.findById(submission.getTaskId())
                .orElseThrow(() -> BizException.notFound("Task not found"));
        requireTaskOpen(task, SubmissionStatePolicy.isRevision(submission.getState()));
        return task;
    }

    private void requireTaskOpen(TaskEntity task) { requireTaskOpen(task, false); }

    private void requireTaskOpen(TaskEntity task, boolean revision) {
        if (!CurrentUser.isStudent() || CurrentUser.id() == null) {
            throw BizException.forbidden("Student access is required");
        }
        if (!"PUBLISHED".equals(task.getStatus())) throw BizException.forbidden("Task is not available");
        if (!revision && task.getDeadlineAt() != null && !task.getDeadlineAt().isAfter(LocalDateTime.now())) {
            throw BizException.forbidden("任务已截止，当前不可修改或提交；教师退回的修订稿除外");
        }
        if (task.getCourseId() == null) throw BizException.forbidden("Task is not bound to a course");
        courseService.requireStudentMember(task.getCourseId(), CurrentUser.id());
    }

    @Transactional
    public SubmissionEntity startTask(Long taskId) {
        Long uid = CurrentUser.id();
        if (!CurrentUser.isStudent() || uid == null) throw BizException.forbidden("Student access is required");
        var user = userRepo.findByIdForUpdate(uid).orElseThrow(() -> BizException.forbidden("Student account is unavailable"));
        if (!"STUDENT".equals(user.getRole()) || Short.valueOf((short) 1).equals(user.getStatus())) {
            throw BizException.forbidden("Student account is unavailable");
        }
        TaskEntity task = taskRepo.findByIdForUpdate(taskId)
                .orElseThrow(() -> BizException.notFound("Task not found"));
        requireTaskOpen(task);

        return submissionRepo.findByTaskIdAndStudentId(taskId, uid).orElseGet(() -> {
            LocalDateTime now = LocalDateTime.now();
            SubmissionEntity submission = new SubmissionEntity();
            submission.setTaskId(taskId);
            submission.setStudentId(uid);
            submission.setState("DRAFT");
            submission.setCurrentVersion(0);
            submission.setWordCount(0);
            submission.setRevisionRound(0);
            submission.setCreatedAt(now);
            submission.setUpdatedAt(now);
            submission = submissionRepo.save(submission);

            DocumentContentEntity content = new DocumentContentEntity();
            content.setSubmissionId(submission.getId());
            content.setContentJson("{\"type\":\"doc\",\"content\":[{\"type\":\"paragraph\"}]}");
            content.setContentText("");
            content.setWordCount(0);
            content.setVersion(0);
            content.setUpdatedAt(now);
            contentRepo.save(content);
            return submission;
        });
    }

    public record AutosaveReq(String contentJson, String contentText, Integer clientVersion,
                              Integer wordCount, String clientTs, Map<String, Object> additional) {}
    public record AutosaveResp(int serverVersion, String savedAt) {}

    @Transactional
    public AutosaveResp autosave(Long submissionId, AutosaveReq req) {
        SubmissionEntity submission = requireOwnForUpdate(submissionId);
        requireWritableTask(submission);
        if (req == null || req.clientVersion() == null || req.clientVersion() < 0) {
            throw BizException.invalidParam("A valid clientVersion is required");
        }

        DocumentContentEntity before = contentRepo.findById(submissionId)
                .orElseThrow(() -> BizException.notFound("Submission content is missing"));
        String previousText = before.getContentText() == null ? "" : before.getContentText();
        ContentCanonicalizationService.CanonicalContent canonical = contentCanonicalizationService.project(req.contentJson());
        String nextText = canonical.plainText();
        int wordCount = canonical.wordCount();
        int clientVersion = req.clientVersion() == null ? 0 : req.clientVersion();

        int updated = contentRepo.casUpdate(
                submissionId,
                clientVersion,
                req.contentJson(),
                nextText,
                wordCount
        );
        if (updated == 0) {
            throw new BizException(ErrorCode.VERSION_CONFLICT, "Version conflict, please refresh the latest content");
        }

        DocumentContentEntity content = contentRepo.findById(submissionId).orElseThrow();
        submission.setCurrentVersion(content.getVersion());
        submission.setWordCount(wordCount);
        submission.setUpdatedAt(content.getUpdatedAt() == null ? LocalDateTime.now() : content.getUpdatedAt());
        submissionRepo.save(submission);

        sourceLinkSyncService.rebuildFromContent(submissionId, content.getContentJson());
        recordVersionSnapshot(submissionId, content, "AUTO", previousText);

        LocalDateTime savedAt = content.getUpdatedAt() == null ? LocalDateTime.now() : content.getUpdatedAt();
        return new AutosaveResp(content.getVersion(), savedAt.toString());
    }

    @Transactional
    public DocumentVersionEntity snapshot(Long submissionId, String trigger) {
        SubmissionEntity submission = requireOwnForUpdate(submissionId);
        requireWritableTask(submission);
        DocumentContentEntity content = contentRepo.findById(submissionId)
                .orElseThrow(() -> BizException.notFound("Submission content is missing"));
        return recordVersionSnapshot(submissionId, content, trigger == null ? "MANUAL" : trigger, loadLatestVersionText(submissionId));
    }

    @Transactional
    public void putDeclaration(Long submissionId, Map<String, Object> req) {
        SubmissionEntity submission = requireOwnForUpdate(submissionId);
        TaskEntity task = requireWritableTask(submission);
        validateDeclaration(req, task);
        DeclarationEntity declaration = declarationRepo.findBySubmissionId(submissionId).orElseGet(DeclarationEntity::new);
        declaration.setSubmissionId(submissionId);
        if (req.get("usedAi") instanceof Boolean usedAi) {
            declaration.setUsedAi((short) (usedAi ? 1 : 0));
        } else if (req.get("usedAi") instanceof Number usedAi) {
            declaration.setUsedAi(usedAi.shortValue());
        }
        declaration.setScenesJson(Json.toStr(req.get("scenes")));
        if (req.get("estimateRatioPercent") instanceof Number ratio) {
            declaration.setEstimateRatioPercent(ratio.intValue());
        }
        declaration.setNotes((String) req.get("notes"));
        declarationRepo.save(declaration);
        if ("DRAFT".equals(submission.getState())) {
            submission.setState("DECLARED");
        }
        submission.setUpdatedAt(LocalDateTime.now());
        submissionRepo.save(submission);
    }

    @Transactional
    public void putReflection(Long submissionId, Map<String, Object> req) {
        SubmissionEntity submission = requireOwnForUpdate(submissionId);
        requireWritableTask(submission);
        validateReflection(req == null ? null : req.get("answers"));
        ReflectionEntity reflection = reflectionRepo.findBySubmissionId(submissionId).orElseGet(ReflectionEntity::new);
        reflection.setSubmissionId(submissionId);
        reflection.setAnswersJson(Json.toStr(req.get("answers")));
        reflectionRepo.save(reflection);
        if ("DECLARED".equals(submission.getState()) || "DRAFT".equals(submission.getState())) {
            submission.setState("REFLECTED");
        }
        submission.setUpdatedAt(LocalDateTime.now());
        submissionRepo.save(submission);
    }

    @Transactional
    public Map<String, Object> submit(Long submissionId) {
        Long taskId = submissionRepo.findTaskIdById(submissionId)
                .orElseThrow(() -> BizException.notFound("Submission not found"));
        // Same order as task rule updates and analysis publication: task, then submission.
        taskRepo.findByIdForUpdate(taskId).orElseThrow(() -> BizException.notFound("Task not found"));
        SubmissionEntity submission = requireOwnForUpdate(submissionId);
        // A transport retry must not reset the worker, duplicate snapshots or count a new revision.
        if (SubmissionStatePolicy.isSubmitted(submission.getState())
                || SubmissionStatePolicy.isReviewable(submission.getState())
                || "PASSED".equals(SubmissionStatePolicy.normalize(submission.getState()))) {
            return Map.of("submissionId", String.valueOf(submissionId), "state", submission.getState());
        }
        TaskEntity task = requireWritableTask(submission);
        aiCalls.requireNoRunningStudentCalls(submissionId);
        DocumentContentEntity content = contentRepo.findById(submissionId)
                .orElseThrow(() -> BizException.notFound("Submission content is missing"));

        ContentCanonicalizationService.CanonicalContent canonical = contentCanonicalizationService.syncStoredContent(content, submission);
        int wordCount = canonical.wordCount();
        content.setContentText(canonical.plainText());
        content.setWordCount(wordCount);
        contentRepo.save(content);
        submission.setWordCount(wordCount);

        if (task.getWordMin() != null && wordCount < task.getWordMin()) {
            throw new BizException(ErrorCode.WORD_COUNT_FAIL, "Word count is below the minimum requirement");
        }
        if (task.getWordMax() != null && wordCount > task.getWordMax()) {
            throw new BizException(ErrorCode.WORD_COUNT_FAIL, "Word count exceeds the maximum limit");
        }

        boolean allowNoDeclaration = task.getAllowNoDeclaration() != null && task.getAllowNoDeclaration() == 1;
        Optional<DeclarationEntity> declaration = declarationRepo.findBySubmissionId(submissionId);
        if (!allowNoDeclaration && (declaration.isEmpty() || declaration.get().getUsedAi() == null)) {
            throw new BizException(ErrorCode.DECLARATION_MISSING, "Please complete the AI usage declaration first");
        }
        if (declaration.isEmpty() && allowNoDeclaration) {
            DeclarationEntity autoDeclaration = new DeclarationEntity();
            autoDeclaration.setSubmissionId(submissionId);
            autoDeclaration.setUsedAi(null);
            autoDeclaration.setScenesJson("[]");
            declarationRepo.save(autoDeclaration);
        }
        ReflectionEntity reflection = reflectionRepo.findBySubmissionId(submissionId)
                .orElseThrow(() -> new BizException(ErrorCode.REFLECTION_MISSING, "Please complete the writing reflection first"));
        try {
            validateReflection(Json.from(reflection.getAnswersJson(), new TypeReference<Object>() {}));
        } catch (RuntimeException invalidReflection) {
            throw new BizException(ErrorCode.REFLECTION_MISSING, "Please complete the writing reflection first");
        }

        if (SubmissionStatePolicy.isRevision(submission.getState())) {
            submission.setRevisionRound((submission.getRevisionRound() == null ? 0 : submission.getRevisionRound()) + 1);
        }
        clearRiskArtifacts(submissionId);
        validationWorkflowService.retireTasksForRevision(submissionId);
        submission.setState("SUBMITTED");
        submission.setSubmittedAt(LocalDateTime.now());
        SubmissionStatePolicy.invalidateAnalysisRun(submission);
        submission.setAnalyzeStage("QUEUED");
        submission.setAnalyzeStatus("PENDING");
        submission.setAnalyzeAttempt(0);
        submission.setAnalyzeLastError(null);
        submission.setReviewDecision(null);
        submission.setScore(null);
        submission.setUpdatedAt(LocalDateTime.now());
        submissionRepo.save(submission);

        sourceLinkSyncService.rebuildFromContent(submissionId, content.getContentJson());
        recordVersionSnapshot(submissionId, content, "SUBMIT", loadLatestVersionText(submissionId));
        enqueueAnalysisAfterCommit(submissionId);
        log.info("submission {} submitted and queued for async analysis", submissionId);

        return Map.of("submissionId", String.valueOf(submissionId), "state", "SUBMITTED");
    }

    private void validateDeclaration(Map<String, Object> req, TaskEntity task) {
        if (req == null) throw BizException.invalidParam("AI usage declaration is required");
        Object usedAi = req.get("usedAi");
        boolean optional = Short.valueOf((short) 1).equals(task.getAllowNoDeclaration());
        if (!(usedAi instanceof Boolean) && !(usedAi instanceof Number number
                && (number.doubleValue() == 0D || number.doubleValue() == 1D)) && !(optional && usedAi == null)) {
            throw BizException.invalidParam("请选择是否使用过 AI");
        }
        if (req.containsKey("scenes") && (!(req.get("scenes") instanceof List<?> scenes)
                || scenes.stream().anyMatch(scene -> !(scene instanceof String)
                || !List.of("OUTLINE", "STRUCT", "POLISH", "REWRITE", "SUMMARY").contains(scene)))) {
            throw BizException.invalidParam("Invalid AI usage scenes");
        }
        if (req.containsKey("estimateRatioPercent")) {
            if (!(req.get("estimateRatioPercent") instanceof Number ratio)
                    || !Double.isFinite(ratio.doubleValue()) || ratio.doubleValue() < 0 || ratio.doubleValue() > 100
                    || ratio.doubleValue() != ratio.intValue()) {
                throw BizException.invalidParam("AI 使用比例须为 0 到 100 的整数");
            }
        }
        if (req.containsKey("notes") && req.get("notes") != null && !(req.get("notes") instanceof String)) {
            throw BizException.invalidParam("Declaration notes must be text");
        }
    }

    private void validateReflection(Object answers) {
        if (!(answers instanceof List<?> list) || list.isEmpty() || list.stream().anyMatch(answer ->
                !(answer instanceof Map<?, ?> item) || !(item.get("q") instanceof String question) || question.isBlank()
                        || !(item.get("a") instanceof String text) || text.isBlank())) {
            throw BizException.invalidParam("请完整填写写作反思，问题和回答均不能为空");
        }
    }

    private DocumentVersionEntity recordVersionSnapshot(Long submissionId,
                                                        DocumentContentEntity content,
                                                        String trigger,
                                                        String previousText) {
        String currentJson = content.getContentJson() == null ? "{}" : content.getContentJson();
        String currentText = content.getContentText() == null ? "" : content.getContentText();
        String prevText = previousText == null ? "" : previousText;
        int nextNo = versionRepo.findTopBySubmissionIdOrderByVersionNoDesc(submissionId)
                .map(version -> version.getVersionNo() + 1)
                .orElse(1);
        String ref = storage.save(submissionId, nextNo, currentJson);

        DocumentVersionEntity version = new DocumentVersionEntity();
        version.setSubmissionId(submissionId);
        version.setVersionNo(nextNo);
        version.setTrigger(trigger == null ? "MANUAL" : trigger);
        version.setContentRef(ref);
        version.setWordCount(content.getWordCount());
        version.setDiffChars(TextDiffSupport.changedLength(prevText, currentText));
        version.setLevenshteinRatio(BigDecimal.valueOf(round4(TextDiffSupport.normalizedSimilarity(prevText, currentText))));
        version.setCreatedAt(LocalDateTime.now());
        return versionRepo.save(version);
    }

    private String loadLatestVersionText(Long submissionId) {
        return versionRepo.findTopBySubmissionIdOrderByVersionNoDesc(submissionId)
                .map(DocumentVersionEntity::getContentRef)
                .map(storage::load)
                .map(TiptapText::fromJson)
                .orElse("");
    }

    private double round4(double value) {
        return Math.round(value * 10000D) / 10000D;
    }

    private void enqueueAnalysisAfterCommit(Long submissionId) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            submissionAnalysisService.enqueue(submissionId, false);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    submissionAnalysisService.enqueue(submissionId, false);
                } catch (RuntimeException unavailable) {
                    // The committed PENDING record is retried by the durable scheduler.
                    log.warn("submission {} remains queued for scheduled analysis", submissionId);
                }
            }
        });
    }

    private void clearRiskArtifacts(Long submissionId) {
        List<RiskSegmentEntity> existingSegments = riskSegmentRepo.findBySubmissionId(submissionId);
        List<Long> segmentIds = existingSegments.stream().map(RiskSegmentEntity::getId).toList();
        if (!segmentIds.isEmpty()) {
            riskTagRepo.deleteBySegmentIdIn(segmentIds);
        }
        if (!existingSegments.isEmpty()) {
            riskSegmentRepo.deleteBySubmissionId(submissionId);
        }
    }

}
