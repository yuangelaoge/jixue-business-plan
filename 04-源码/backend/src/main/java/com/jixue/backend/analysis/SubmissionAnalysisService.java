package com.jixue.backend.analysis;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class SubmissionAnalysisService {
    private static final Logger log = LoggerFactory.getLogger(SubmissionAnalysisService.class);
    private final AnalysisRunCoordinator coordinator;
    private final SubmissionAnalysisJobRunner jobRunner;
    private final RuleEngine ruleEngine;
    private final RiskSentenceLocalizer riskSentenceLocalizer;
    private final RiskMergeService riskMergeService;
    private final ValidationWorkflowService validationWorkflowService;
    private final Map<String, AnalysisRunCoordinator.Run> activeRuns = new ConcurrentHashMap<>();

    public SubmissionAnalysisService(AnalysisRunCoordinator coordinator, SubmissionAnalysisJobRunner jobRunner,
                                     RuleEngine ruleEngine, RiskSentenceLocalizer riskSentenceLocalizer,
                                     RiskMergeService riskMergeService,
                                     ValidationWorkflowService validationWorkflowService) {
        this.coordinator = coordinator;
        this.jobRunner = jobRunner;
        this.ruleEngine = ruleEngine;
        this.riskSentenceLocalizer = riskSentenceLocalizer;
        this.riskMergeService = riskMergeService;
        this.validationWorkflowService = validationWorkflowService;
    }

    @Async("riskAnalyzeExecutor")
    public void enqueue(Long submissionId, boolean forceRerun) {
        analyze(submissionId, forceRerun);
    }

    public void requestRetry(Long submissionId) {
        // PENDING is durable even when an executor is full or the process exits immediately after the request.
        coordinator.requestRetry(submissionId);
    }

    public void analyze(Long submissionId, boolean forceRerun) {
        AnalysisRunCoordinator.Run run = coordinator.claim(submissionId, forceRerun).orElse(null);
        if (run == null) {
            return;
        }
        activeRuns.put(run.token(), run);
        try {
            BundleAssembler.SubmissionBundle bundle = jobRunner.prepare(run);
            if (bundle == null || !coordinator.touch(run, "RULES")) {
                return;
            }
            List<RuleEngine.RiskCandidate> raw = ruleEngine.evaluate(bundle);
            if (!coordinator.touch(run, "LOCALIZING")) {
                return;
            }
            List<RuleEngine.RiskCandidate> localized = riskSentenceLocalizer.localize(bundle, raw);
            List<RiskMergeService.MergedRiskSegment> merged = riskMergeService.merge(bundle, localized);
            if (!coordinator.touch(run, "VALIDATION")) {
                return;
            }
            List<ValidationWorkflowService.PreparedAutoTask> questions = validationWorkflowService.prepareAutoTasks(bundle, merged);
            if (!coordinator.touch(run, "PUBLISHING")) {
                return;
            }
            if (jobRunner.publish(run, merged, questions)) {
                log.info("submission {} analysis complete, run={}, risks={}, questions={}",
                        submissionId, run.token(), merged.size(), questions.size());
            }
        } catch (Exception e) {
            // Publication rollback finishes before this separate transaction records a retryable failure.
            coordinator.fail(run, e);
            log.error("submission {} analysis failed, run={}, failureType={}",
                    submissionId, run.token(), e.getClass().getSimpleName());
        } finally {
            activeRuns.remove(run.token());
        }
    }

    @Scheduled(fixedDelay = 30_000L)
    public void heartbeatActiveRuns() {
        for (AnalysisRunCoordinator.Run run : activeRuns.values()) {
            try {
                if (!coordinator.touch(run, null)) {
                    activeRuns.remove(run.token());
                }
            } catch (Exception e) {
                log.warn("submission {} analysis heartbeat unavailable", run.submissionId());
            }
        }
    }
}
