package com.jixue.backend.teacher;

import com.jixue.backend.common.SubmissionStatePolicy;
import java.util.Locale;
import java.util.Set;

final class TeacherSubmissionStates {

    private static final Set<String> REVIEW_INBOX_DEFAULT = Set.of("SUBMITTED", "UNDER_REVIEW", "VALIDATION_REQUIRED");
    private static final Set<String> COUNTS_AS_DONE = Set.of(
            "SUBMITTED",
            "UNDER_REVIEW",
            "VALIDATION_REQUIRED",
            "PASSED",
            "REJECTED",
            "NEED_REVISION"
    );

    private TeacherSubmissionStates() {
    }

    static boolean isReviewable(String state) {
        return SubmissionStatePolicy.isReviewable(state);
    }

    static boolean isDefaultReviewInboxState(String state) {
        return REVIEW_INBOX_DEFAULT.contains(normalize(state));
    }

    static boolean countsAsDone(String state) {
        return COUNTS_AS_DONE.contains(normalize(state));
    }

    private static String normalize(String state) {
        return state == null ? "" : state.trim().toUpperCase(Locale.ROOT);
    }
}
