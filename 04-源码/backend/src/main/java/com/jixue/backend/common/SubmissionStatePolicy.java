package com.jixue.backend.common;

import com.jixue.backend.domain.SubmissionEntity;

import java.util.Locale;
import java.util.Set;

/** Shared state gates; legacy REJECTED submissions follow the revision workflow. */
public final class SubmissionStatePolicy {
    private static final Set<String> EDITABLE = Set.of("DRAFT", "DECLARED", "REFLECTED", "NEED_REVISION", "REJECTED");
    private static final Set<String> REVIEWABLE = Set.of("UNDER_REVIEW", "VALIDATION_REQUIRED");
    private static final Set<String> FINAL = Set.of("PASSED", "NEED_REVISION", "REJECTED");

    private SubmissionStatePolicy() {}

    public static String normalize(String state) {
        return state == null ? "" : state.trim().toUpperCase(Locale.ROOT);
    }

    public static boolean isEditable(String state) { return EDITABLE.contains(normalize(state)); }
    public static boolean isReviewable(String state) { return REVIEWABLE.contains(normalize(state)); }
    public static boolean isFinal(String state) { return FINAL.contains(normalize(state)); }
    public static boolean isRevision(String state) { return Set.of("NEED_REVISION", "REJECTED").contains(normalize(state)); }
    public static boolean isSubmitted(String state) { return "SUBMITTED".equals(normalize(state)); }

    public static void requireEditable(SubmissionEntity submission) {
        if (!isEditable(submission.getState())) {
            throw BizException.stateInvalid("当前阶段不可修改正文、声明或反思，请等待教师审核或退回修改");
        }
    }

    public static void requireAnalysisReady(SubmissionEntity submission) {
        if (!AnalyzeStatusResolver.isReady(submission)) {
            throw BizException.stateInvalid("FAILED".equals(AnalyzeStatusResolver.normalize(submission))
                    ? "作业分析失败，请重试分析后再操作"
                    : "作业分析尚未完成，请稍后再操作");
        }
    }

    public static void requireReviewable(SubmissionEntity submission) {
        if (!isReviewable(submission.getState())) {
            throw BizException.stateInvalid("当前阶段不可审核作业或处理补充说明");
        }
        requireAnalysisReady(submission);
    }

    /** Invalidates a worker lease before changing ownership of the workflow. */
    public static void invalidateAnalysisRun(SubmissionEntity submission) {
        submission.setAnalyzeRunId(null);
        submission.setAnalyzeStartedAt(null);
        submission.setAnalyzeHeartbeatAt(null);
    }
}
