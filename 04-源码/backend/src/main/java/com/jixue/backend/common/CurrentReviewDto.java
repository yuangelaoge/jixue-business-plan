package com.jixue.backend.common;

import com.jixue.backend.domain.ReviewLogEntity;
import com.jixue.backend.domain.SubmissionEntity;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Current grade/feedback are distinct from the immutable history of earlier reviews. */
public final class CurrentReviewDto {
    private CurrentReviewDto() {}

    public static BigDecimal score(SubmissionEntity submission) {
        return submission != null && "PASSED".equals(SubmissionStatePolicy.normalize(submission.getState()))
                ? submission.getScore() : null;
    }

    public static Map<String, Object> feedback(SubmissionEntity submission, ReviewLogEntity log) {
        if (submission == null || log == null || !SubmissionStatePolicy.isFinal(submission.getState())) return null;
        String decision = SubmissionStatePolicy.normalize(log.getDecision());
        boolean passed = "PASSED".equals(SubmissionStatePolicy.normalize(submission.getState()));
        if (passed ? !"PASS".equals(decision) : !Set.of("NEED_REVISION", "REJECT").contains(decision)) return null;
        if (log.getCreatedAt() != null && submission.getSubmittedAt() != null
                && log.getCreatedAt().isBefore(submission.getSubmittedAt())) return null;
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("decision", log.getDecision());
        row.put("score", score(submission));
        row.put("comments", log.getComments());
        row.put("createdAt", log.getCreatedAt() == null ? null : log.getCreatedAt().toString());
        return row;
    }
}
