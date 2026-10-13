package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity @Table(name = "risk_tag")
@Data
public class RiskTagEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "segment_id")
    private Long segmentId;
    @Column(name = "rule_code")
    private String ruleCode;
    private BigDecimal score;
    @Column(name = "evidence_json", columnDefinition = "text")
    private String evidenceJson;
    private String severity;
    private String status = "PENDING";
    @Column(name = "teacher_note")
    private String teacherNote;
    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
    @Column(name = "updated_at", insertable = false)
    private LocalDateTime updatedAt;
}
