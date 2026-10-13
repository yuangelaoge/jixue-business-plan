package com.jixue.backend.ai;

import com.jixue.backend.common.BizException;
import com.jixue.backend.common.SubmissionStatePolicy;
import com.jixue.backend.course.CourseService;
import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.domain.TaskEntity;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import com.jixue.backend.repo.Repos.TaskRepo;
import com.jixue.backend.security.CurrentUser;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Objects;

/** Public AI routes must not inherit the trust granted to internal analysis calls. */
@Service
public class AiRequestAccessService {
    private final SubmissionRepo submissions;
    private final TaskRepo tasks;
    private final CourseService courses;

    public AiRequestAccessService(SubmissionRepo submissions, TaskRepo tasks, CourseService courses) {
        this.submissions = submissions;
        this.tasks = tasks;
        this.courses = courses;
    }

    public void requireStudent(AiService.GenerateReq request) {
        if (request == null || request.scene() == null || !AiService.STUDENT_SCENES.contains(request.scene())) {
            throw BizException.invalidParam("请选择允许的学生 AI 使用场景");
        }
        requireStudent(request, submission(request));
    }

    void requireStudent(AiService.GenerateReq request, SubmissionEntity submission) {
        if (request == null || request.scene() == null || !AiService.STUDENT_SCENES.contains(request.scene())) {
            throw BizException.invalidParam("请选择允许的学生 AI 使用场景");
        }
        if (!CurrentUser.isStudent() || !Objects.equals(submission.getStudentId(), CurrentUser.id())) {
            throw BizException.forbidden("无权操作其他学生的作业");
        }
        TaskEntity task = task(submission);
        if (task.getCourseId() != null) courses.requireStudentMember(task.getCourseId(), CurrentUser.id());
        SubmissionStatePolicy.requireEditable(submission);
        if (!"PUBLISHED".equals(task.getStatus())
                || (task.getStartAt() != null && LocalDateTime.now().isBefore(task.getStartAt()))
                || (!SubmissionStatePolicy.isRevision(submission.getState()) && task.getDeadlineAt() != null
                    && !LocalDateTime.now().isBefore(task.getDeadlineAt()))) {
            throw BizException.stateInvalid("任务当前不允许使用 AI 写作辅助");
        }
        boolean allowed = task.getAllowedAiScenes() != null && Arrays.stream(task.getAllowedAiScenes().split(","))
                .map(String::trim).anyMatch(request.scene()::equals);
        if (!allowed) throw BizException.forbidden("教师未允许此 AI 使用场景");
    }

    public void requireTeacher(AiService.GenerateReq request) {
        if (request == null || (request.scene() != null && !"REVIEW_RISK".equals(request.scene()))) {
            throw BizException.invalidParam("教师审阅接口仅支持风险辅助说明");
        }
        SubmissionEntity submission = submission(request);
        TaskEntity task = task(submission);
        if (task.getCourseId() != null) {
            courses.requireTeacherCourse(task.getCourseId(), CurrentUser.id());
        } else if (!Objects.equals(task.getOwnerId(), CurrentUser.id())) {
            throw BizException.forbidden("无权审阅此作业");
        }
        SubmissionStatePolicy.requireAnalysisReady(submission);
    }

    private SubmissionEntity submission(AiService.GenerateReq request) {
        for (String field : new String[]{request.prompt(), request.selection(), request.contextExcerpt()}) {
            if (field != null && field.length() > 32_000) throw BizException.invalidParam("AI 请求内容过长");
        }
        Long id;
        try {
            id = Long.valueOf(request.submissionId());
        } catch (RuntimeException e) {
            throw BizException.invalidParam("请指定有效的作业编号");
        }
        return submissions.findById(id).orElseThrow(() -> BizException.notFound("作业不存在"));
    }

    private TaskEntity task(SubmissionEntity submission) {
        return tasks.findById(submission.getTaskId()).orElseThrow(() -> BizException.notFound("任务不存在"));
    }
}
