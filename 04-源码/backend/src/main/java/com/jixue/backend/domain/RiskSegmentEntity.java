package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Entity @Table(name = "risk_segment")
@Data
public class RiskSegmentEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "submission_id")
    private Long submissionId;
    @Column(name = "start_pos")
    private Integer startPos;
    @Column(name = "end_pos")
    private Integer endPos;
    @Column(name = "excerpt_text", columnDefinition = "text")
    private String excerptText;
    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
}
