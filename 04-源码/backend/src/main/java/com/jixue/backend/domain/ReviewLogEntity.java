package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity @Table(name = "review_log")
@Data
public class ReviewLogEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "submission_id")
    private Long submissionId;
    @Column(name = "teacher_id")
    private Long teacherId;
    private String decision;
    private BigDecimal score;
    @Column(columnDefinition = "text")
    private String comments;
    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
}
