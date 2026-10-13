package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Entity @Table(name = "search_log")
@Data
public class SearchLogEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "submission_id")
    private Long submissionId;
    private String keyword;
    @Column(name = "result_doc_ids_json", columnDefinition = "text")
    private String resultDocIdsJson;
    @Column(name = "clicked_doc_id")
    private Long clickedDocId;
    private LocalDateTime ts;
}
