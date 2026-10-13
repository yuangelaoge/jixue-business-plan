package com.jixue.backend.common;

import com.jixue.backend.domain.SubmissionEntity;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.regex.Pattern;

/** Exposes progress without leaking legacy provider response bodies or credentials. */
public final class AnalysisStatusDto {
    private static final Pattern SAFE_ERROR = Pattern.compile(
            "\\[[A-Z_]{1,32}] (?:BIZ_[0-9]+|ANALYSIS_EXECUTION_FAILED)：分析未完成；请检查服务配置或稍后重试。运行编号 [a-f0-9-]{36}");

    private AnalysisStatusDto() {}

    public static void appendTo(Map<String, Object> row, SubmissionEntity submission) {
        row.put("analyzeStatus", AnalyzeStatusResolver.normalize(submission));
        row.put("analyzeStage", submission.getAnalyzeStage());
        row.put("analyzeAttempt", submission.getAnalyzeAttempt() == null ? 0 : submission.getAnalyzeAttempt());
        row.put("analyzeLastError", safeError(submission.getAnalyzeLastError()));
        row.put("analyzeRunId", submission.getAnalyzeRunId());
        row.put("analyzeStartedAt", timestamp(submission.getAnalyzeStartedAt()));
        row.put("analyzeHeartbeatAt", timestamp(submission.getAnalyzeHeartbeatAt()));
    }

    static String safeError(String error) {
        if (error == null || error.isBlank()) return null;
        if (SAFE_ERROR.matcher(error).matches()
                || "分析任务中断且已达到自动重试次数，请教师重新发起分析".equals(error)) return error;
        return "分析未完成，请联系教师重新发起分析；详细原因请由管理员查看服务日志。";
    }

    private static String timestamp(LocalDateTime value) { return value == null ? null : value.toString(); }
}
