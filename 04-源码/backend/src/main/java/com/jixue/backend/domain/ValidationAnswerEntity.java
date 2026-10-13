package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity @Table(name = "validation_answer")
@Data
public class ValidationAnswerEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "task_id", unique = true)
    private Long taskId;
    @Column(columnDefinition = "text")
    private String content;
    @Column(name = "similarity_score")
    private BigDecimal similarityScore;
    @Column(name = "keyword_hit")
    private BigDecimal keywordHit;
    private Short passed;
    private Short flagged;
    private String reason;
    @Column(name = "evaluated_at")
    private LocalDateTime evaluatedAt;
    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
}
