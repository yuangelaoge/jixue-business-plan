package com.jixue.backend.ai;

import com.jixue.backend.common.BizException;
import com.jixue.backend.common.ErrorCode;
import com.jixue.backend.repo.Repos.AiCallLogRepo;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Service
public class AiQuotaService {

    private final AiCallLogRepo aiLogRepo;
    private final int studentDailyTokenLimit;

    public record QuotaSnapshot(int used, int limit, int remaining, int remainingPercent, long callCount) {}

    public AiQuotaService(AiCallLogRepo aiLogRepo) {
        this.aiLogRepo = aiLogRepo;
        this.studentDailyTokenLimit = AiDefaults.STUDENT_DAILY_TOKEN_LIMIT;
    }

    public QuotaSnapshot getStudentQuota(Long studentId) {
        if (studentId == null) {
            return new QuotaSnapshot(0, studentDailyTokenLimit, studentDailyTokenLimit, 100, 0);
        }
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        LocalDateTime start = today.atStartOfDay();
        LocalDateTime end = today.plusDays(1).atStartOfDay();
        long usedLong = aiLogRepo.sumStudentTokensToday(studentId, start, end);
        long callCount = aiLogRepo.countStudentCallsToday(studentId, start, end);
        int used = (int) Math.max(0, Math.min(Integer.MAX_VALUE, usedLong));
        int remaining = Math.max(0, studentDailyTokenLimit - used);
        int remainingPercent = studentDailyTokenLimit <= 0
                ? 0
                : (int) Math.round(remaining * 100.0 / studentDailyTokenLimit);
        return new QuotaSnapshot(used, studentDailyTokenLimit, remaining, remainingPercent, callCount);
    }

    public void ensureStudentQuota(Long studentId) {
        QuotaSnapshot snapshot = getStudentQuota(studentId);
        if (snapshot.remaining() <= 0) {
            throw new BizException(ErrorCode.AI_QUOTA_EXCEEDED, "今日 AI 词元额度已用尽，请明天再试");
        }
    }
}
