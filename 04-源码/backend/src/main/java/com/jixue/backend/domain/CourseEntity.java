package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;

import java.time.LocalDateTime;

@Entity
@Table(name = "course")
@Data
public class CourseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    @Column(name = "teacher_id")
    private Long teacherId;
    private String term;
    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
}
