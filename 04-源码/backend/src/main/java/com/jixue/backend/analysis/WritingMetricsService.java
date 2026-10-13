package com.jixue.backend.analysis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.jixue.backend.common.Json;
import com.jixue.backend.domain.EditEventEntity;
import com.jixue.backend.repo.Repos.EditEventRepo;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class WritingMetricsService {

    public record DensityBucket(String bucketStart, int charDelta) {}
    public record KeystrokeBatch(LocalDateTime ts, long durationMs, int charDelta) {}

    private static final TypeReference<Map<String, Object>> MAP_REF = new TypeReference<>() {};

    private final EditEventRepo editEventRepo;

    public WritingMetricsService(EditEventRepo editEventRepo) {
        this.editEventRepo = editEventRepo;
    }

    public List<EditEventEntity> loadEvents(Long submissionId) {
        return editEventRepo.findBySubmissionIdOrderByServerTsAsc(submissionId);
    }

    public long effectiveWritingMs(Long submissionId) {
        return effectiveWritingMs(loadEvents(submissionId));
    }

    public long effectiveWritingMs(List<EditEventEntity> events) {
        return events.stream()
                .map(this::toBatch)
                .filter(Objects::nonNull)
                .mapToLong(KeystrokeBatch::durationMs)
                .sum();
    }

    public long keystrokeDurationMs(List<EditEventEntity> events, LocalDateTime from, LocalDateTime to) {
        return events.stream()
                .map(this::toBatch)
                .filter(Objects::nonNull)
                .filter(batch -> within(batch.ts(), from, to))
                .mapToLong(KeystrokeBatch::durationMs)
                .sum();
    }

    public int keystrokeChars(List<EditEventEntity> events, LocalDateTime from, LocalDateTime to) {
        return events.stream()
                .map(this::toBatch)
                .filter(Objects::nonNull)
                .filter(batch -> within(batch.ts(), from, to))
                .mapToInt(KeystrokeBatch::charDelta)
                .sum();
    }

    public List<DensityBucket> density(Long submissionId) {
        return density(loadEvents(submissionId));
    }

    public List<DensityBucket> density(List<EditEventEntity> events) {
        Map<LocalDateTime, Integer> buckets = new LinkedHashMap<>();
        events.stream()
                .map(this::toBatch)
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(KeystrokeBatch::ts))
                .forEach(batch -> {
                    LocalDateTime bucket = floorToFiveMinutes(batch.ts());
                    buckets.merge(bucket, batch.charDelta(), Integer::sum);
                });

        List<DensityBucket> rows = new ArrayList<>();
        buckets.forEach((bucket, charDelta) -> rows.add(new DensityBucket(bucket.toString(), charDelta)));
        return rows;
    }

    public KeystrokeBatch toBatch(EditEventEntity event) {
        if (event == null || !"KEYSTROKE_BATCH".equals(event.getType())) {
            return null;
        }
        try {
            Map<String, Object> payload = Json.from(event.getPayloadJson() == null ? "{}" : event.getPayloadJson(), MAP_REF);
            long durationMs = longValue(payload.get("durationMs"));
            int charDelta = intValue(payload.get("charDelta"));
            LocalDateTime ts = event.getServerTs() != null ? event.getServerTs() : event.getClientTs();
            if (ts == null) {
                ts = LocalDateTime.now();
            }
            return new KeystrokeBatch(ts, Math.max(durationMs, 0), Math.max(charDelta, 0));
        } catch (Exception ignored) {
            return null;
        }
    }

    private boolean within(LocalDateTime value, LocalDateTime from, LocalDateTime to) {
        if (value == null) {
            return false;
        }
        if (from != null && value.isBefore(from)) {
            return false;
        }
        if (to != null && value.isAfter(to)) {
            return false;
        }
        return true;
    }

    private LocalDateTime floorToFiveMinutes(LocalDateTime value) {
        LocalDateTime minute = value.truncatedTo(ChronoUnit.MINUTES);
        int flooredMinute = (minute.getMinute() / 5) * 5;
        return minute.withMinute(flooredMinute).withSecond(0).withNano(0);
    }

    private int intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return 0;
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (Exception e) {
            return 0;
        }
    }

    private long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (Exception e) {
            return 0L;
        }
    }
}
