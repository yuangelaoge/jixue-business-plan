package com.jixue.backend.analysis;

import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.common.BizException;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Short database transactions own the durable job; slow model calls never hold its row lock. */
@Service
public class AnalysisRunCoordinator {
    public static final int MAX_ATTEMPTS = 3;
    public static final int LEASE_MINUTES = 10;
    private static final Set<String> ELIGIBLE_STATES = Set.of("SUBMITTED", "UNDER_REVIEW", "VALIDATION_REQUIRED");
    private final SubmissionRepo submissionRepo;

    public record Run(Long submissionId, Long taskId, String token, Integer contentVersion,
                      Integer revisionRound, LocalDateTime submittedAt) {
        public boolean owns(SubmissionEntity submission) {
            return submission != null
                    && token.equals(submission.getAnalyzeRunId())
                    && "RUNNING".equals(submission.getAnalyzeStatus())
                    && ELIGIBLE_STATES.contains(submission.getState())
                    && Objects.equals(contentVersion, submission.getCurrentVersion())
                    && Objects.equals(revisionRound, submission.getRevisionRound())
                    && Objects.equals(submittedAt, submission.getSubmittedAt());
        }
    }

    public AnalysisRunCoordinator(SubmissionRepo submissionRepo) {
        this.submissionRepo = submissionRepo;
    }

    @Transactional
    public void requestRetry(Long submissionId) {
        SubmissionEntity submission = submissionRepo.findByIdForUpdate(submissionId)
                .orElseThrow(() -> BizException.notFound("Submission not found"));
        if (!ELIGIBLE_STATES.contains(submission.getState()) || !"FAILED".equals(submission.getAnalyzeStatus())) {
            throw BizException.stateInvalid("仅分析失败的已提交作业可以重新分析");
        }
        submission.setAnalyzeStatus("PENDING");
        submission.setAnalyzeStage("QUEUED");
        submission.setAnalyzeAttempt(0);
        submission.setAnalyzeLastError(null);
        submission.setAnalyzeRunId(null);
        submission.setAnalyzeStartedAt(null);
        submission.setAnalyzeHeartbeatAt(null);
        submission.setUpdatedAt(LocalDateTime.now());
        submissionRepo.save(submission);
    }

    @Transactional
    public Optional<Run> claim(Long submissionId, boolean forceRerun) {
        SubmissionEntity submission = submissionRepo.findByIdForUpdate(submissionId).orElse(null);
        if (submission == null || !ELIGIBLE_STATES.contains(submission.getState())) {
            return Optional.empty();
        }
        LocalDateTime now = LocalDateTime.now();
        boolean running = "RUNNING".equals(submission.getAnalyzeStatus());
        LocalDateTime lastSeen = submission.getAnalyzeHeartbeatAt() != null ? submission.getAnalyzeHeartbeatAt()
                : submission.getUpdatedAt() != null ? submission.getUpdatedAt() : submission.getSubmittedAt();
        if (running && lastSeen != null && lastSeen.isAfter(now.minusMinutes(LEASE_MINUTES))) {
            return Optional.empty();
        }
        int attempts = submission.getAnalyzeAttempt() == null ? 0 : submission.getAnalyzeAttempt();
        if (!forceRerun && attempts >= MAX_ATTEMPTS) {
            if (running || "PENDING".equals(submission.getAnalyzeStatus())) {
                submission.setAnalyzeStatus("FAILED");
                submission.setAnalyzeRunId(null);
                submission.setAnalyzeLastError("分析任务中断且已达到自动重试次数，请教师重新发起分析");
                submission.setAnalyzeHeartbeatAt(now);
                submissionRepo.save(submission);
            }
            return Optional.empty();
        }
        if (!forceRerun && "DONE".equals(submission.getAnalyzeStatus())) {
            return Optional.empty();
        }
        String token = UUID.randomUUID().toString();
        submission.setAnalyzeRunId(token);
        submission.setAnalyzeStatus("RUNNING");
        submission.setAnalyzeAttempt(forceRerun ? 1 : attempts + 1);
        submission.setAnalyzeStartedAt(now);
        submission.setAnalyzeHeartbeatAt(now);
        submission.setAnalyzeStage("ASSEMBLING");
        submission.setAnalyzeLastError(null);
        submission.setUpdatedAt(now);
        submissionRepo.save(submission);
        return Optional.of(new Run(submissionId, submission.getTaskId(), token,
                submission.getCurrentVersion(), submission.getRevisionRound(), submission.getSubmittedAt()));
    }

    @Transactional
    public boolean touch(Run run, String stage) {
        SubmissionEntity submission = submissionRepo.findByIdForUpdate(run.submissionId()).orElse(null);
        if (!run.owns(submission)) {
            return false;
        }
        submission.setAnalyzeHeartbeatAt(LocalDateTime.now());
        if (stage != null) {
            submission.setAnalyzeStage(stage);
        }
        submissionRepo.save(submission);
        return true;
    }

    @Transactional
    public void fail(Run run, Exception error) {
        SubmissionEntity submission = submissionRepo.findByIdForUpdate(run.submissionId()).orElse(null);
        if (!run.owns(submission)) {
            return; // Never let an obsolete worker overwrite a new submission or a teacher decision.
        }
        submission.setAnalyzeStatus("FAILED");
        submission.setAnalyzeRunId(null);
        submission.setAnalyzeHeartbeatAt(LocalDateTime.now());
        submission.setUpdatedAt(LocalDateTime.now());
        // Exception messages may include provider URLs, response bodies or credentials. Never expose them in the API.
        String code = error instanceof BizException business ? "BIZ_" + business.code : "ANALYSIS_EXECUTION_FAILED";
        submission.setAnalyzeLastError("[" + submission.getAnalyzeStage() + "] " + code
                + "：分析未完成；请检查服务配置或稍后重试。运行编号 " + run.token());
        submissionRepo.save(submission);
    }
}
