package com.jixue.backend.common;

import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.repo.Repos.AiCallLogRepo;
import com.jixue.backend.repo.Repos.KbDocRepo;
import com.jixue.backend.repo.Repos.TaskRepo;
import org.springframework.stereotype.Service;
import java.util.Objects;

/** Validates references before user-supplied source metadata can become evidence. */
@Service
public class SourceReferenceAccessService {
    private final AiCallLogRepo aiCalls;
    private final KbDocRepo documents;
    private final TaskRepo tasks;

    public SourceReferenceAccessService(AiCallLogRepo aiCalls, KbDocRepo documents, TaskRepo tasks) {
        this.aiCalls = aiCalls;
        this.documents = documents;
        this.tasks = tasks;
    }

    public void requireSource(SubmissionEntity submission, String sourceType, String sourceRefId) {
        Long reference;
        try { reference = Long.valueOf(sourceRefId); }
        catch (RuntimeException e) { throw BizException.invalidParam("来源编号无效"); }
        if ("AI".equals(sourceType)) {
            var call = aiCalls.findById(reference).orElseThrow(() -> BizException.notFound("AI 来源不存在"));
            if (!Objects.equals(call.getSubmissionId(), submission.getId())
                    || (call.getInternal() != null && call.getInternal() != 0)
                    || !"DONE".equals(call.getStatus())) {
                throw BizException.forbidden("只能引用本次作业已完成的学生 AI 输出");
            }
        } else if ("SEARCH".equals(sourceType)) {
            var task = tasks.findById(submission.getTaskId()).orElseThrow(() -> BizException.notFound("任务不存在"));
            if (task.getCourseId() == null || documents.findByIdAndCourseId(reference, task.getCourseId()).isEmpty()) {
                throw BizException.forbidden("只能引用当前课程的资料");
            }
        } else {
            throw BizException.invalidParam("不支持的引用来源类型");
        }
    }
}
