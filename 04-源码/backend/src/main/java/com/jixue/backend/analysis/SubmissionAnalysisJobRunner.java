package com.jixue.backend.analysis;

import com.jixue.backend.common.ContentCanonicalizationService;
import com.jixue.backend.common.SourceLinkSyncService;
import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import com.jixue.backend.repo.Repos.TaskRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/** The preparation snapshot and the complete result publication each have a transaction boundary. */
@Service
public class SubmissionAnalysisJobRunner {
    private final SubmissionRepo submissionRepo;
    private final TaskRepo taskRepo;
    private final SourceLinkSyncService sourceLinkSyncService;
    private final ContentCanonicalizationService contentCanonicalizationService;
    private final BundleAssembler bundleAssembler;
    private final RiskMergeService riskMergeService;
    private final ValidationWorkflowService validationWorkflowService;
    private final TaskSimilarityService taskSimilarityService;

    public SubmissionAnalysisJobRunner(SubmissionRepo submissionRepo, TaskRepo taskRepo,
                                       SourceLinkSyncService sourceLinkSyncService,
                                       ContentCanonicalizationService contentCanonicalizationService,
                                       BundleAssembler bundleAssembler, RiskMergeService riskMergeService,
                                       ValidationWorkflowService validationWorkflowService,
                                       TaskSimilarityService taskSimilarityService) {
        this.submissionRepo = submissionRepo;
        this.taskRepo = taskRepo;
        this.sourceLinkSyncService = sourceLinkSyncService;
        this.contentCanonicalizationService = contentCanonicalizationService;
        this.bundleAssembler = bundleAssembler;
        this.riskMergeService = riskMergeService;
        this.validationWorkflowService = validationWorkflowService;
        this.taskSimilarityService = taskSimilarityService;
    }

    @Transactional(timeout = 60)
    public BundleAssembler.SubmissionBundle prepare(AnalysisRunCoordinator.Run run) {
        SubmissionEntity submission = submissionRepo.findByIdForUpdate(run.submissionId()).orElse(null);
        if (!run.owns(submission)) {
            return null;
        }
        contentCanonicalizationService.syncStoredContent(run.submissionId());
        sourceLinkSyncService.rebuildFromCurrentContent(run.submissionId());
        return bundleAssembler.assemble(run.submissionId());
    }

    @Transactional(timeout = 120)
    public boolean publish(AnalysisRunCoordinator.Run run,
                           List<RiskMergeService.MergedRiskSegment> merged,
                           List<ValidationWorkflowService.PreparedAutoTask> questions) {
        // Similarity pairs belong to two submissions: serialize publication within the same task.
        taskRepo.findByIdForUpdate(run.taskId()).orElseThrow();
        SubmissionEntity submission = submissionRepo.findByIdForUpdate(run.submissionId()).orElse(null);
        if (!run.owns(submission)) {
            return false;
        }
        validationWorkflowService.retireAutoTasks(run.submissionId());
        List<RiskMergeService.MergedRiskSegment> persisted = riskMergeService.replaceSubmissionRisks(run.submissionId(), merged);
        validationWorkflowService.persistAutoTasks(run.submissionId(), questions, persisted);
        submission.setState(validationWorkflowService.hasPendingValidationTask(run.submissionId())
                ? "VALIDATION_REQUIRED" : "UNDER_REVIEW");
        submissionRepo.saveAndFlush(submission);
        taskSimilarityService.refreshForSubmission(run.submissionId());
        submission.setAnalyzeStatus("DONE");
        submission.setAnalyzeStage("COMPLETE");
        submission.setAnalyzeRunId(null);
        submission.setAnalyzeLastError(null);
        submission.setAnalyzeHeartbeatAt(LocalDateTime.now());
        submission.setUpdatedAt(LocalDateTime.now());
        submissionRepo.save(submission);
        return true;
    }
}
