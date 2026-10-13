package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Entity @Table(name = "copy_paste_log")
@Data
public class CopyPasteLogEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "submission_id")
    private Long submissionId;
    private String action;
    private String token;
    @Column(name = "source_type")
    private String sourceType;
    @Column(name = "source_ref_id")
    private String sourceRefId;
    private Integer size;
    @Column(name = "text_sample")
    private String textSample;
    private String fallback;
    private LocalDateTime ts;
}
