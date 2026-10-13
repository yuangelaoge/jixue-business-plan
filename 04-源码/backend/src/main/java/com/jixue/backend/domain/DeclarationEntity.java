package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Entity @Table(name = "declaration")
@Data
public class DeclarationEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "submission_id", unique = true)
    private Long submissionId;
    @Column(name = "used_ai")
    private Short usedAi;
    @Column(name = "scenes_json", columnDefinition = "text")
    private String scenesJson;
    @Column(name = "estimate_ratio_percent")
    private Integer estimateRatioPercent;
    @Column(columnDefinition = "text")
    private String notes;
    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
    @Column(name = "updated_at", insertable = false)
    private LocalDateTime updatedAt;
}
