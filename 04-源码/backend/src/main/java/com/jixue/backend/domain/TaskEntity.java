package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Entity @Table(name = "task")
@Data
public class TaskEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "course_id")
    private Long courseId;
    private String title;
    @Column(columnDefinition = "text")
    private String description;
    @Column(name = "word_min")
    private Integer wordMin = 500;
    @Column(name = "word_max")
    private Integer wordMax = 2000;
    @Column(name = "start_at")
    private LocalDateTime startAt;
    @Column(name = "deadline_at")
    private LocalDateTime deadlineAt;
    @Column(name = "allowed_ai_scenes")
    private String allowedAiScenes = "OUTLINE,STRUCT,POLISH,REWRITE,SUMMARY";
    @Column(name = "ai_daily_token_limit")
    private Integer aiDailyTokenLimit = 10000;
    @Column(name = "clipboard_rule_json", columnDefinition = "text")
    private String clipboardRuleJson;
    @Column(name = "risk_config_json", columnDefinition = "text")
    private String riskConfigJson;
    @Column(name = "allow_no_declaration")
    private Short allowNoDeclaration = 0;
    @Column(name = "kb_binding_json", columnDefinition = "text")
    private String kbBindingJson;
    @Column(name = "reflection_template_id")
    private Long reflectionTemplateId;
    private String status = "PUBLISHED";
    @Column(name = "owner_id")
    private Long ownerId;
    @Column(name = "created_at", insertable = false, updatable = false)
    private LocalDateTime createdAt;
    @Column(name = "updated_at", insertable = false)
    private LocalDateTime updatedAt;
}
