package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity @Table(name = "document_version")
@Data
public class DocumentVersionEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "submission_id")
    private Long submissionId;
    @Column(name = "version_no")
    private Integer versionNo;
    @Column(name = "trigger")
    private String trigger;
    @Column(name = "content_ref")
    private String contentRef;
    @Column(name = "word_count")
    private Integer wordCount;
    @Column(name = "diff_chars")
    private Integer diffChars;
    @Column(name = "levenshtein_ratio")
    private BigDecimal levenshteinRatio;
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;
}
