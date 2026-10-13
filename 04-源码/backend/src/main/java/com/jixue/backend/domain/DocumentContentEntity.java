package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Entity @Table(name = "document_content")
@Data
public class DocumentContentEntity {
    @Id
    @Column(name = "submission_id")
    private Long submissionId;
    @Column(name = "content_json", columnDefinition = "text")
    private String contentJson;
    @Column(name = "content_text", columnDefinition = "text")
    private String contentText;
    @Column(name = "word_count")
    private Integer wordCount = 0;
    private Integer version = 0;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
