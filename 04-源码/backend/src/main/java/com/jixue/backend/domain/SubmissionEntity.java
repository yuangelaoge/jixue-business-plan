package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity @Table(name = "submission")
@Data
public class SubmissionEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version
    @Column(name = "row_version", nullable = false)
    private Long rowVersion = 0L;
    @Column(name = "task_id")
    private Long taskId;
    @Column(name = "student_id")
    private Long studentId;
    private String state = "DRAFT";
    @Column(name = "current_version")
    private Integer currentVersion = 0;
    @Column(name = "word_count")
    private Integer wordCount = 0;
    @Column(name = "submitted_at")
    private LocalDateTime submittedAt;
    @Column(name = "revision_round")
    private Integer revisionRound = 0;
    @Column(name = "analyze_status")
    private String analyzeStatus;
    @Column(name = "analyze_attempt")
    private Integer analyzeAttempt = 0;
    @Column(name = "analyze_last_error")
    private String analyzeLastError;
    @Column(name = "analyze_run_id", length = 36)
    private String analyzeRunId;
    @Column(name = "analyze_started_at")
    private LocalDateTime analyzeStartedAt;
    @Column(name = "analyze_heartbeat_at")
    private LocalDateTime analyzeHeartbeatAt;
    @Column(name = "analyze_stage", length = 32)
    private String analyzeStage;
    private BigDecimal score;
    @Column(name = "review_decision")
    private String reviewDecision;
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
