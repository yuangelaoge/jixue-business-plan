package com.jixue.backend.ai;

import com.jixue.backend.common.BizException;
import com.jixue.backend.common.SubmissionStatePolicy;
import com.jixue.backend.domain.AiCallLogEntity;
import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.repo.Repos.AiCallLogRepo;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import com.jixue.backend.repo.Repos.TaskRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Objects;

/** Student AI output and submission share a commit boundary; model calls run outside these locks. */
@Service
public class AiCallLifecycleService {
    public static final int MAX_RUNNING_MINUTES = 5;
    public static final String EXPIRED_MESSAGE = "AI 生成已超时或结束，本次输出未保存，请重新生成";
    private final AiCallLogRepo calls;
    private final SubmissionRepo submissions;
    private final TaskRepo tasks;
    private final AiRequestAccessService access;

    public AiCallLifecycleService(AiCallLogRepo calls, SubmissionRepo submissions, TaskRepo tasks,
                                  AiRequestAccessService access) {
        this.calls = calls;
        this.submissions = submissions;
        this.tasks = tasks;
        this.access = access;
    }

    @Transactional
    public AiCallLogEntity createStudentCall(AiService.GenerateReq request, AiCallLogEntity call) {
        SubmissionEntity submission = lockSubmission(call.getSubmissionId());
        if (submission == null) throw BizException.notFound("作业不存在");
        access.requireStudent(request, submission);
        call.setStartedAt(LocalDateTime.now());
        return calls.save(call);
    }

    /** The caller already holds task → submission locks for the actual submit transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireNoRunningStudentCalls(Long submissionId) {
        LocalDateTime now = LocalDateTime.now();
        boolean running = false;
        for (AiCallLogEntity call : calls.findRunningStudentCalls(submissionId)) {
            if (expired(call, now)) fail(call, now);
            else running = true;
        }
        if (running) throw BizException.stateInvalid("AI 仍在生成，请等待完成后再提交；超时调用会在 5 分钟后自动失效");
    }

    @Transactional
    public boolean updateStudentRoute(AiCallLogEntity detached) {
        AiCallLogEntity current = runningCall(detached);
        if (current == null) return false;
        current.setProvider(detached.getProvider());
        current.setModel(detached.getModel());
        current.setPromptTokens(detached.getPromptTokens());
        calls.save(current);
        return true;
    }

    @Transactional
    public boolean finishStudentCall(AiCallLogEntity detached, String response, int promptTokens, boolean success) {
        AiCallLogEntity current = runningCall(detached);
        if (current == null) return false;
        current.setStatus(success ? "DONE" : "FAILED");
        current.setResponse(response);
        current.setFinishedAt(LocalDateTime.now());
        current.setPromptTokens(promptTokens);
        if (success) {
            current.setCompletionTokens(response.length());
            current.setTotalTokens(promptTokens + response.length());
        }
        calls.save(current);
        return true;
    }

    private AiCallLogEntity runningCall(AiCallLogEntity detached) {
        SubmissionEntity submission = lockSubmission(detached.getSubmissionId());
        if (submission == null) return null; // Deletion cannot resurrect an orphan log.
        AiCallLogEntity current = calls.findById(detached.getId()).orElse(null);
        if (current == null || !Objects.equals(current.getSubmissionId(), submission.getId())
                || !"RUNNING".equals(current.getStatus())) return null;
        LocalDateTime now = LocalDateTime.now();
        if (expired(current, now) || !SubmissionStatePolicy.isEditable(submission.getState())) {
            fail(current, now);
            return null;
        }
        return current;
    }

    private SubmissionEntity lockSubmission(Long submissionId) {
        if (submissionId == null) return null;
        Long taskId = submissions.findTaskIdById(submissionId).orElse(null);
        if (taskId == null || tasks.findByIdForUpdate(taskId).isEmpty()) return null;
        return submissions.findByIdForUpdate(submissionId).orElse(null);
    }

    private boolean expired(AiCallLogEntity call, LocalDateTime now) {
        return call.getStartedAt() == null || !call.getStartedAt().isAfter(now.minusMinutes(MAX_RUNNING_MINUTES));
    }

    private void fail(AiCallLogEntity call, LocalDateTime now) {
        call.setStatus("FAILED");
        call.setFinishedAt(now);
        call.setResponse(null);
        calls.save(call);
    }
}
