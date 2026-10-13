package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(
        name = "task_similarity_pair",
        uniqueConstraints = @UniqueConstraint(name = "uq_task_similarity_pair", columnNames = {
                "left_submission_id",
                "right_submission_id"
        })
)
@Data
public class TaskSimilarityPairEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "task_id")
    private Long taskId;

    @Column(name = "left_submission_id")
    private Long leftSubmissionId;

    @Column(name = "right_submission_id")
    private Long rightSubmissionId;

    @Column(name = "left_student_id")
    private Long leftStudentId;

    @Column(name = "right_student_id")
    private Long rightStudentId;

    @Column(name = "left_content_version")
    private Integer leftContentVersion;

    @Column(name = "right_content_version")
    private Integer rightContentVersion;
    @Column(name = "left_submitted_at")
    private LocalDateTime leftSubmittedAt;
    @Column(name = "right_submitted_at")
    private LocalDateTime rightSubmittedAt;

    @Column(name = "pair_score")
    private BigDecimal pairScore;

    private String severity;

    private String status = "PENDING";

    @Column(name = "shared_chars")
    private Integer sharedChars;

    @Column(name = "shared_ratio_left")
    private BigDecimal sharedRatioLeft;

    @Column(name = "shared_ratio_right")
    private BigDecimal sharedRatioRight;

    @Column(name = "fingerprint_score")
    private BigDecimal fingerprintScore;

    @Column(name = "coverage_score")
    private BigDecimal coverageScore;

    @Column(name = "lexical_score")
    private BigDecimal lexicalScore;

    @Column(name = "evidence_json", columnDefinition = "text")
    private String evidenceJson;

    @Column(name = "teacher_note")
    private String teacherNote;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", insertable = false)
    private LocalDateTime updatedAt;
}
