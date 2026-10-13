package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;

@Entity
@Table(
        name = "course_member",
        uniqueConstraints = @UniqueConstraint(columnNames = {"course_id", "user_id"})
)
@Data
public class CourseMemberEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "course_id")
    private Long courseId;
    @Column(name = "user_id")
    private Long userId;
    private String role;
}
