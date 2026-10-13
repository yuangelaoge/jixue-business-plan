package com.jixue.backend.analysis;

import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
public class AnalyzeRetryScheduler {
    private static final Logger log = LoggerFactory.getLogger(AnalyzeRetryScheduler.class);
    private final SubmissionRepo submissionRepo;
    private final SubmissionAnalysisService submissionAnalysisService;

    public AnalyzeRetryScheduler(SubmissionRepo submissionRepo, SubmissionAnalysisService submissionAnalysisService) {
        this.submissionRepo = submissionRepo;
        this.submissionAnalysisService = submissionAnalysisService;
    }

    @Scheduled(fixedDelay = 30_000L, initialDelay = 15_000L)
    public void retryStaleRuns() {
        LocalDateTime now = LocalDateTime.now();
        for (SubmissionEntity candidate : submissionRepo.findAnalysisRecoveryCandidates(
                now.minusMinutes(2), now.minusMinutes(AnalysisRunCoordinator.LEASE_MINUTES), PageRequest.of(0, 100))) {
            try {
                submissionAnalysisService.enqueue(candidate.getId(), false);
            } catch (Exception e) {
                // A full executor must not lose the durable queue entry or prevent later candidates recovering.
                log.warn("submission {} analysis enqueue deferred", candidate.getId());
            }
        }
    }
}
