package com.jixue.backend.domain;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Entity @Table(name = "edit_event")
@Data
public class EditEventEntity {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "submission_id")
    private Long submissionId;
    @Column(name = "client_event_id", unique = true)
    private String clientEventId;
    private String type;
    @Column(name = "client_ts")
    private LocalDateTime clientTs;
    @Column(name = "server_ts")
    private LocalDateTime serverTs;
    @Column(name = "payload_json", columnDefinition = "text")
    private String payloadJson;
}
