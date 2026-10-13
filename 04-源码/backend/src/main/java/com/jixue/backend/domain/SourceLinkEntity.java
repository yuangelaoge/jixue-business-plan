package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Entity @Table(name = "source_link")
@Data
public class SourceLinkEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "submission_id")
    private Long submissionId;
    @Column(name = "start_pos")
    private Integer startPos;
    @Column(name = "end_pos")
    private Integer endPos;
    private Integer length;
    @Column(name = "source_type")
    private String sourceType;
    @Column(name = "source_ref_id")
    private String sourceRefId;
    private String state = "ACTIVE";
    private Short unsourced = 0;
    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
    @Column(name = "updated_at", insertable = false)
    private LocalDateTime updatedAt;
}
