package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "task_similarity_span")
@Data
public class TaskSimilaritySpanEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "pair_id")
    private Long pairId;

    @Column(name = "rank_no")
    private Integer rankNo;

    @Column(name = "left_start")
    private Integer leftStart;

    @Column(name = "left_end")
    private Integer leftEnd;

    @Column(name = "right_start")
    private Integer rightStart;

    @Column(name = "right_end")
    private Integer rightEnd;

    @Column(name = "left_excerpt", columnDefinition = "text")
    private String leftExcerpt;

    @Column(name = "right_excerpt", columnDefinition = "text")
    private String rightExcerpt;

    @Column(name = "span_score")
    private BigDecimal spanScore;

    @Column(name = "source_bias")
    private String sourceBias;

    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
}
