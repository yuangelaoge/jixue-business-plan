package com.jixue.backend.student;

import com.jixue.backend.domain.ReviewLogEntity;
import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.domain.TaskEntity;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class StudentTaskCategoryResolver {

    public static final String UNSTARTED = "UNSTARTED";
    public static final String IN_PROGRESS = "IN_PROGRESS";
    public static final String READY_TO_SUBMIT = "READY_TO_SUBMIT";
    public static final String PENDING_VALIDATION = "PENDING_VALIDATION";
    public static final String PASSED = "PASSED";

    public String resolve(TaskEntity task,
                          SubmissionEntity submission,
                          ReviewLogEntity latestReview,
                          boolean hasDeclaration,
                          boolean hasReflection) {
        if (submission == null || submission.getState() == null || "INIT".equalsIgnoreCase(submission.getState())) {
            return UNSTARTED;
        }

        String state = submission.getState();
        if ("PASSED".equalsIgnoreCase(state)) {
            return PASSED;
        }
        if (List.of("SUBMITTED", "VALIDATION_REQUIRED", "UNDER_REVIEW").contains(state)) {
            return PENDING_VALIDATION;
        }

        boolean readyToSubmit = isReadyToSubmit(task, submission, hasDeclaration, hasReflection);
        if (List.of("NEED_REVISION", "REJECTED").contains(state) && !editedAfterLatestReview(submission, latestReview)) {
            return IN_PROGRESS;
        }
        return readyToSubmit ? READY_TO_SUBMIT : IN_PROGRESS;
    }

    private boolean isReadyToSubmit(TaskEntity task,
                                    SubmissionEntity submission,
                                    boolean hasDeclaration,
                                    boolean hasReflection) {
        if (task == null || submission == null) {
            return false;
        }
        int wordCount = submission.getWordCount() == null ? 0 : submission.getWordCount();
        boolean wordMinOk = task.getWordMin() == null || wordCount >= task.getWordMin();
        boolean wordMaxOk = task.getWordMax() == null || wordCount <= task.getWordMax();
        boolean allowNoDeclaration = task.getAllowNoDeclaration() != null && task.getAllowNoDeclaration() == 1;
        return wordMinOk && wordMaxOk && hasReflection && (allowNoDeclaration || hasDeclaration);
    }

    private boolean editedAfterLatestReview(SubmissionEntity submission, ReviewLogEntity latestReview) {
        if (latestReview == null || latestReview.getCreatedAt() == null) {
            return true;
        }
        LocalDateTime lastActivityAt = submission.getUpdatedAt() != null
                ? submission.getUpdatedAt()
                : submission.getCreatedAt();
        return lastActivityAt != null && lastActivityAt.isAfter(latestReview.getCreatedAt());
    }
}
