package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

/** Independent of transient pair IDs, so recalculation cannot erase a teacher's audit history. */
@Entity
@Table(name = "task_similarity_review_log")
@Data
public class TaskSimilarityReviewLogEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "task_id") private Long taskId;
    @Column(name = "left_submission_id") private Long leftSubmissionId;
    @Column(name = "right_submission_id") private Long rightSubmissionId;
    @Column(name = "left_content_version") private Integer leftContentVersion;
    @Column(name = "right_content_version") private Integer rightContentVersion;
    @Column(name = "left_submitted_at") private LocalDateTime leftSubmittedAt;
    @Column(name = "right_submitted_at") private LocalDateTime rightSubmittedAt;
    @Column(name = "teacher_id") private Long teacherId;
    private String decision;
    @Column(name = "teacher_note", length = 500) private String teacherNote;
    @Column(name = "created_at") private LocalDateTime createdAt;
}
