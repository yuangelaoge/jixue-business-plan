package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Entity @Table(name = "kb_doc")
@Data
public class KbDocEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "owner_id")
    private Long ownerId;
    @Column(name = "course_id")
    private Long courseId;
    private String title;
    @Column(name = "file_path")
    private String filePath;
    private String mime = "text/plain";
    @Column(name = "char_count")
    private Integer charCount;
    @Column(name = "tags_json", columnDefinition = "text")
    private String tagsJson;
    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
}
