package com.jixue.backend.analysis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.jixue.backend.common.BizException;
import com.jixue.backend.common.Json;
import com.jixue.backend.common.TiptapText;
import com.jixue.backend.domain.AiCallLogEntity;
import com.jixue.backend.domain.CopyPasteLogEntity;
import com.jixue.backend.domain.DeclarationEntity;
import com.jixue.backend.domain.DocumentContentEntity;
import com.jixue.backend.domain.DocumentVersionEntity;
import com.jixue.backend.domain.EditEventEntity;
import com.jixue.backend.domain.SourceLinkEntity;
import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.domain.TaskEntity;
import com.jixue.backend.domain.ValidationAnswerEntity;
import com.jixue.backend.domain.ValidationTaskEntity;
import com.jixue.backend.repo.Repos.AiCallLogRepo;
import com.jixue.backend.repo.Repos.CopyPasteLogRepo;
import com.jixue.backend.repo.Repos.DeclarationRepo;
import com.jixue.backend.repo.Repos.DocumentContentRepo;
import com.jixue.backend.repo.Repos.DocumentVersionRepo;
import com.jixue.backend.repo.Repos.EditEventRepo;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import com.jixue.backend.repo.Repos.TaskRepo;
import com.jixue.backend.repo.Repos.ValidationAnswerRepo;
import com.jixue.backend.repo.Repos.ValidationTaskRepo;
import com.jixue.backend.repo.Repos.SourceLinkRepo;
import com.jixue.backend.student.SnapshotStorage;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class BundleAssembler {

    public record VersionSnapshot(
            int versionNo,
            String trigger,
            LocalDateTime createdAt,
            String text,
            int wordCount
    ) {}

    public record EventRecord(
            String type,
            LocalDateTime ts,
            Map<String, Object> payload
    ) {}

    public record ParagraphSpan(
            int index,
            int start,
            int end,
            String text
    ) {}

    public record ValidationSnapshot(
            Long taskId,
            Long segmentId,
            String status,
            String origin,
            Boolean passed
    ) {}

    public record SubmissionBundle(
            SubmissionEntity submission,
            TaskEntity task,
            DocumentContentEntity content,
            String finalText,
            List<ParagraphSpan> paragraphs,
            List<VersionSnapshot> versions,
            List<EventRecord> events,
            List<AiCallLogEntity> aiCalls,
            List<CopyPasteLogEntity> copyPasteLogs,
            List<SourceLinkEntity> sourceLinks,
            DeclarationEntity declaration,
            List<ValidationSnapshot> validations,
            Map<String, Map<String, Object>> riskConfig
    ) {}

    private static final TypeReference<Map<String, Object>> MAP_REF = new TypeReference<>() {};

    private final SubmissionRepo submissionRepo;
    private final TaskRepo taskRepo;
    private final DocumentContentRepo contentRepo;
    private final DocumentVersionRepo versionRepo;
    private final EditEventRepo editEventRepo;
    private final AiCallLogRepo aiCallLogRepo;
    private final CopyPasteLogRepo copyPasteLogRepo;
    private final SourceLinkRepo sourceLinkRepo;
    private final DeclarationRepo declarationRepo;
    private final ValidationTaskRepo validationTaskRepo;
    private final ValidationAnswerRepo validationAnswerRepo;
    private final SnapshotStorage snapshotStorage;

    public BundleAssembler(SubmissionRepo submissionRepo,
                           TaskRepo taskRepo,
                           DocumentContentRepo contentRepo,
                           DocumentVersionRepo versionRepo,
                           EditEventRepo editEventRepo,
                           AiCallLogRepo aiCallLogRepo,
                           CopyPasteLogRepo copyPasteLogRepo,
                           SourceLinkRepo sourceLinkRepo,
                           DeclarationRepo declarationRepo,
                           ValidationTaskRepo validationTaskRepo,
                           ValidationAnswerRepo validationAnswerRepo,
                           SnapshotStorage snapshotStorage) {
        this.submissionRepo = submissionRepo;
        this.taskRepo = taskRepo;
        this.contentRepo = contentRepo;
        this.versionRepo = versionRepo;
        this.editEventRepo = editEventRepo;
        this.aiCallLogRepo = aiCallLogRepo;
        this.copyPasteLogRepo = copyPasteLogRepo;
        this.sourceLinkRepo = sourceLinkRepo;
        this.declarationRepo = declarationRepo;
        this.validationTaskRepo = validationTaskRepo;
        this.validationAnswerRepo = validationAnswerRepo;
        this.snapshotStorage = snapshotStorage;
    }

    public SubmissionBundle assemble(Long submissionId) {
        SubmissionEntity submission = submissionRepo.findById(submissionId)
                .orElseThrow(() -> BizException.notFound("Submission not found"));
        TaskEntity task = taskRepo.findById(submission.getTaskId())
                .orElseThrow(() -> BizException.notFound("Task not found"));
        DocumentContentEntity content = contentRepo.findById(submissionId)
                .orElseThrow(() -> BizException.notFound("Submission content is missing"));

        String finalText = content.getContentText() == null ? "" : content.getContentText();
        List<VersionSnapshot> versions = buildVersions(submissionId, content, finalText);
        List<EventRecord> events = buildEvents(submissionId);
        List<AiCallLogEntity> aiCalls = aiCallLogRepo.findBySubmissionIdOrderByStartedAtAsc(submissionId);
        List<CopyPasteLogEntity> copyPasteLogs = copyPasteLogRepo.findBySubmissionIdOrderByTsAsc(submissionId);
        List<SourceLinkEntity> sourceLinks = sourceLinkRepo.findBySubmissionId(submissionId).stream()
                .filter(link -> !"DELETED".equalsIgnoreCase(link.getState()))
                .sorted(Comparator.comparing(SourceLinkEntity::getStartPos, Comparator.nullsLast(Integer::compareTo)))
                .toList();
        DeclarationEntity declaration = declarationRepo.findBySubmissionId(submissionId).orElse(null);
        List<ValidationSnapshot> validations = buildValidations(submissionId);

        return new SubmissionBundle(
                submission,
                task,
                content,
                finalText,
                splitParagraphs(finalText),
                versions,
                events,
                aiCalls,
                copyPasteLogs,
                sourceLinks,
                declaration,
                validations,
                parseRiskConfig(task.getRiskConfigJson())
        );
    }

    private List<VersionSnapshot> buildVersions(Long submissionId, DocumentContentEntity content, String finalText) {
        List<VersionSnapshot> rows = versionRepo.findBySubmissionIdOrderByVersionNoDesc(submissionId).stream()
                .map(version -> new VersionSnapshot(
                        version.getVersionNo() == null ? 0 : version.getVersionNo(),
                        version.getTrigger(),
                        version.getCreatedAt(),
                        TiptapText.fromJson(snapshotStorage.load(version.getContentRef())),
                        version.getWordCount() == null ? 0 : version.getWordCount()
                ))
                .sorted(Comparator.comparing(VersionSnapshot::createdAt, Comparator.nullsLast(LocalDateTime::compareTo)))
                .toList();

        if (rows.isEmpty()) {
            List<VersionSnapshot> fallback = new ArrayList<>();
            fallback.add(new VersionSnapshot(
                    content.getVersion() == null ? 0 : content.getVersion(),
                    "CURRENT",
                    content.getUpdatedAt(),
                    finalText,
                    content.getWordCount() == null ? 0 : content.getWordCount()
            ));
            return fallback;
        }

        VersionSnapshot last = rows.get(rows.size() - 1);
        if (!Objects.equals(normalizeVersionText(last.text()), normalizeVersionText(finalText))) {
            List<VersionSnapshot> withCurrent = new ArrayList<>(rows);
            withCurrent.add(new VersionSnapshot(
                    content.getVersion() == null ? last.versionNo() + 1 : content.getVersion(),
                    "CURRENT",
                    content.getUpdatedAt(),
                    finalText,
                    content.getWordCount() == null ? 0 : content.getWordCount()
            ));
            return withCurrent;
        }
        return rows;
    }

    private String normalizeVersionText(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return text
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace("\u200B", "")
                .replace("\u200C", "")
                .replace("\u200D", "")
                .replace("\uFEFF", "");
    }

    private List<EventRecord> buildEvents(Long submissionId) {
        return editEventRepo.findBySubmissionIdOrderByServerTsAsc(submissionId).stream()
                .map(event -> new EventRecord(
                        event.getType(),
                        effectiveEventTs(event),
                        parsePayload(event.getPayloadJson())
                ))
                .sorted(Comparator.comparing(EventRecord::ts, Comparator.nullsLast(LocalDateTime::compareTo)))
                .toList();
    }

    private LocalDateTime effectiveEventTs(EditEventEntity event) {
        if (event == null) {
            return null;
        }
        // Use client-side occurrence time as the primary timeline anchor.
        // Event batches can be flushed after autosave/version creation, and serverTs would
        // otherwise drift the whole typing window to a later point in analysis.
        return event.getClientTs() != null ? event.getClientTs() : event.getServerTs();
    }

    private List<ValidationSnapshot> buildValidations(Long submissionId) {
        List<ValidationSnapshot> rows = new ArrayList<>();
        for (ValidationTaskEntity task : validationTaskRepo.findBySubmissionIdOrderByCreatedAtAsc(submissionId)) {
            ValidationAnswerEntity answer = validationAnswerRepo.findByTaskId(task.getId()).orElse(null);
            rows.add(new ValidationSnapshot(
                    task.getId(),
                    task.getSegmentId(),
                    task.getStatus(),
                    task.getOrigin(),
                    answer == null || answer.getPassed() == null ? null : answer.getPassed() == 1
            ));
        }
        return rows;
    }

    private Map<String, Map<String, Object>> parseRiskConfig(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> raw = Json.from(json, MAP_REF);
            Map<String, Map<String, Object>> config = new LinkedHashMap<>();
            raw.forEach((key, value) -> {
                if (value instanceof Map<?, ?> nested) {
                    Map<String, Object> normalized = new LinkedHashMap<>();
                    nested.forEach((nestedKey, nestedValue) -> normalized.put(String.valueOf(nestedKey), nestedValue));
                    config.put(key, normalized);
                }
            });
            return config;
        } catch (Exception e) {
            return Map.of();
        }
    }

    private Map<String, Object> parsePayload(String payloadJson) {
        if (payloadJson == null || payloadJson.isBlank()) {
            return Map.of();
        }
        try {
            return Json.from(payloadJson, MAP_REF);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private List<ParagraphSpan> splitParagraphs(String text) {
        List<ParagraphSpan> raw = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return raw;
        }

        int cursor = 0;
        while (cursor < text.length()) {
            int nextBlank = findDoubleLineBreak(text, cursor);
            int end = nextBlank >= 0 ? nextBlank : text.length();
            String piece = text.substring(cursor, end);
            int localStart = 0;
            int localEnd = piece.length();
            while (localStart < localEnd && Character.isWhitespace(piece.charAt(localStart))) {
                localStart++;
            }
            while (localEnd > localStart && Character.isWhitespace(piece.charAt(localEnd - 1))) {
                localEnd--;
            }
            if (localEnd > localStart) {
                raw.add(new ParagraphSpan(raw.size(), cursor + localStart, cursor + localEnd, piece.substring(localStart, localEnd)));
            }
            cursor = nextBlank >= 0 ? consumeLineBreaks(text, nextBlank) : text.length();
        }

        if (raw.size() <= 1) {
            raw = splitBySingleLine(text, raw);
        }

        List<ParagraphSpan> merged = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            ParagraphSpan span = raw.get(i);
            if (span.text().length() < 40) {
                if (!merged.isEmpty()) {
                    ParagraphSpan prev = merged.remove(merged.size() - 1);
                    merged.add(new ParagraphSpan(
                            prev.index(),
                            prev.start(),
                            span.end(),
                            prev.text() + "\n" + span.text()
                    ));
                    continue;
                }
                if (i + 1 < raw.size()) {
                    ParagraphSpan next = raw.get(i + 1);
                    raw.set(i + 1, new ParagraphSpan(
                            next.index(),
                            span.start(),
                            next.end(),
                            span.text() + "\n" + next.text()
                    ));
                    continue;
                }
            }
            merged.add(new ParagraphSpan(merged.size(), span.start(), span.end(), span.text()));
        }
        return merged;
    }

    private List<ParagraphSpan> splitBySingleLine(String sourceText, List<ParagraphSpan> existing) {
        if (sourceText == null) {
            return existing;
        }
        List<ParagraphSpan> rows = new ArrayList<>();
        int start = 0;
        for (String line : sourceText.split("\\n")) {
            int end = start + line.length();
            String trimmed = line.trim();
            if (!trimmed.isBlank()) {
                int leading = line.indexOf(trimmed);
                rows.add(new ParagraphSpan(rows.size(), start + leading, start + leading + trimmed.length(), trimmed));
            }
            start = end + 1;
        }
        return rows;
    }

    private int findDoubleLineBreak(String text, int start) {
        for (int i = start; i < text.length() - 1; i++) {
            if (text.charAt(i) == '\n' && text.charAt(i + 1) == '\n') {
                return i;
            }
        }
        return -1;
    }

    private int consumeLineBreaks(String text, int start) {
        int index = start;
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        return index;
    }
}
