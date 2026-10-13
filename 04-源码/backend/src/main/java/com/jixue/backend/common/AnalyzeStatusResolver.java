package com.jixue.backend.common;

import com.jixue.backend.domain.SubmissionEntity;

import java.util.Locale;
import java.util.Set;

public final class AnalyzeStatusResolver {

    private static final Set<String> LEGACY_DONE_STATES = Set.of(
            "UNDER_REVIEW",
            "VALIDATION_REQUIRED",
            "PASSED",
            "REJECTED",
            "NEED_REVISION"
    );

    private AnalyzeStatusResolver() {
    }

    public static String normalize(SubmissionEntity submission) {
        if (submission == null) {
            return "";
        }
        String analyzeStatus = upper(submission.getAnalyzeStatus());
        if (!analyzeStatus.isBlank()) {
            return analyzeStatus;
        }
        String state = upper(submission.getState());
        if ("SUBMITTED".equals(state)) {
            return "PENDING";
        }
        if (LEGACY_DONE_STATES.contains(state)) {
            return "DONE";
        }
        return "";
    }

    public static boolean isReady(SubmissionEntity submission) {
        return "DONE".equals(normalize(submission));
    }

    public static boolean isBlocked(SubmissionEntity submission) {
        return Set.of("PENDING", "RUNNING", "FAILED").contains(normalize(submission));
    }

    private static String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
