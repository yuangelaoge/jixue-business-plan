package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Entity @Table(name = "validation_task")
@Data
public class ValidationTaskEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "submission_id")
    private Long submissionId;
    @Column(name = "segment_id")
    private Long segmentId;
    private String type;
    private String origin = "AUTO";
    @Column(name = "prompt_text", columnDefinition = "text")
    private String promptText;
    @Column(name = "expected_keywords_json", columnDefinition = "text")
    private String expectedKeywordsJson;
    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
    @Column(name = "deadline_at")
    private LocalDateTime deadlineAt;
    private String status = "PENDING";
}
