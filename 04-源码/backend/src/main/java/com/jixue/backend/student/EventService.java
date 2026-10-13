package com.jixue.backend.student;

import com.jixue.backend.common.Json;
import com.jixue.backend.domain.EditEventEntity;
import com.jixue.backend.repo.Repos.EditEventRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.*;

@Service
public class EventService {

    public record EventItem(String clientEventId, String type, String ts, Map<String, Object> payload) {}
    public record BatchReq(List<EventItem> events) {}
    public record BatchResp(List<String> acceptedIds, List<String> rejectedIds) {}

    private final EditEventRepo repo;
    public EventService(EditEventRepo repo) { this.repo = repo; }

    @Transactional
    public BatchResp ingest(Long submissionId, BatchReq req) {
        List<String> accepted = new ArrayList<>();
        List<String> rejected = new ArrayList<>();
        if (req == null || req.events() == null) return new BatchResp(accepted, rejected);
        for (EventItem it : req.events()) {
            if (it == null || it.clientEventId() == null || it.type() == null) {
                rejected.add(it == null ? null : it.clientEventId()); continue;
            }
            Optional<EditEventEntity> existing = repo.findByClientEventId(it.clientEventId());
            if (existing.isPresent()) {
                if (Objects.equals(existing.get().getSubmissionId(), submissionId)) accepted.add(it.clientEventId());
                else rejected.add(it.clientEventId());
                continue;
            }
            EditEventEntity e = new EditEventEntity();
            e.setSubmissionId(submissionId);
            e.setClientEventId(it.clientEventId());
            e.setType(it.type());
            e.setClientTs(parseTs(it.ts()));
            e.setServerTs(LocalDateTime.now());
            e.setPayloadJson(Json.toStr(it.payload()));
            try { repo.save(e); accepted.add(it.clientEventId()); }
            catch (Exception ex) { rejected.add(it.clientEventId()); }
        }
        return new BatchResp(accepted, rejected);
    }

    private LocalDateTime parseTs(String ts) {
        if (ts == null) return LocalDateTime.now();
        try { return ZonedDateTime.parse(ts).toLocalDateTime(); }
        catch (Exception e) {
            try { return LocalDateTime.parse(ts); } catch (Exception ex) { return LocalDateTime.now(); }
        }
    }
}
