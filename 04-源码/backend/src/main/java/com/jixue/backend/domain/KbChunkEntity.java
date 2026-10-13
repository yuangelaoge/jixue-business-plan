package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;

@Entity @Table(name = "kb_chunk")
@Data
public class KbChunkEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "doc_id")
    private Long docId;
    @Column(name = "chunk_no")
    private Integer chunkNo;
    @Column(columnDefinition = "text")
    private String text;
}
