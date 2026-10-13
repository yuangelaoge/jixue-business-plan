package com.jixue.backend.analysis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.huaban.analysis.jieba.JiebaSegmenter;
import com.huaban.analysis.jieba.SegToken;
import com.jixue.backend.common.BizException;
import com.jixue.backend.common.Json;
import com.jixue.backend.common.SourceLinkCoverage;
import com.jixue.backend.common.TiptapText;
import com.jixue.backend.course.CourseService;
import com.jixue.backend.domain.CourseEntity;
import com.jixue.backend.domain.DeclarationEntity;
import com.jixue.backend.domain.DocumentContentEntity;
import com.jixue.backend.domain.DocumentVersionEntity;
import com.jixue.backend.domain.SourceLinkEntity;
import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.domain.TaskEntity;
import com.jixue.backend.domain.TaskSimilarityPairEntity;
import com.jixue.backend.domain.TaskSimilaritySpanEntity;
import com.jixue.backend.domain.TaskSimilarityReviewLogEntity;
import com.jixue.backend.domain.UserEntity;
import com.jixue.backend.repo.Repos.DeclarationRepo;
import com.jixue.backend.repo.Repos.DocumentContentRepo;
import com.jixue.backend.repo.Repos.DocumentVersionRepo;
import com.jixue.backend.repo.Repos.SourceLinkRepo;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import com.jixue.backend.repo.Repos.TaskRepo;
import com.jixue.backend.repo.Repos.TaskSimilarityPairRepo;
import com.jixue.backend.repo.Repos.TaskSimilaritySpanRepo;
import com.jixue.backend.repo.Repos.TaskSimilarityReviewLogRepo;
import com.jixue.backend.repo.Repos.UserRepo;
import com.jixue.backend.student.SnapshotStorage;
import com.jixue.backend.teacher.TeacherSubmissionSummaryService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class TaskSimilarityService {

    public record SubmissionSimilarityStats(int maxPeerSimilarityScore, int similarPeerCount) {}

    public record SimilarityBoardItem(
            Long pairId,
            Long taskId,
            String taskTitle,
            Long courseId,
            String courseName,
            Long leftSubmissionId,
            Long rightSubmissionId,
            Long leftStudentId,
            String leftStudentName,
            Long rightStudentId,
            String rightStudentName,
            int pairScore,
            String severity,
            String status,
            int sharedChars,
            double sharedRatioLeft,
            double sharedRatioRight,
            String topLeftExcerpt,
            String topRightExcerpt,
            String sourceBias,
            LocalDateTime updatedAt
    ) {}

    public record SimilaritySpanView(
            Long id,
            int rankNo,
            int leftStart,
            int leftEnd,
            int rightStart,
            int rightEnd,
            String leftExcerpt,
            String rightExcerpt,
            double spanScore,
            String sourceBias
    ) {}

    public record SimilarityPairDetail(
            Long pairId,
            Long taskId,
            String taskTitle,
            Long courseId,
            String courseName,
            Long leftSubmissionId,
            Long rightSubmissionId,
            Long leftStudentId,
            String leftStudentName,
            Long rightStudentId,
            String rightStudentName,
            int pairScore,
            String severity,
            String status,
            int sharedChars,
            double sharedRatioLeft,
            double sharedRatioRight,
            double fingerprintScore,
            double coverageScore,
            double lexicalScore,
            String teacherNote,
            Map<String, Object> evidence,
            List<SimilaritySpanView> spans
    ) {}

    public record SubmissionSimilarityPeer(
            Long pairId,
            Long peerSubmissionId,
            Long peerStudentId,
            String peerStudentName,
            int pairScore,
            String severity,
            String status,
            int sharedChars,
            String topExcerpt,
            String sourceBias
    ) {}

    public record SubmissionSimilaritySummary(
            int maxPeerSimilarityScore,
            int similarPeerCount,
            List<SubmissionSimilarityPeer> peers
    ) {}

    public record SimilarityClusterSummary(
            String clusterId,
            Long taskId,
            String taskTitle,
            Long courseId,
            String courseName,
            int memberCount,
            int pairCount,
            int maxPairScore,
            List<Map<String, Object>> members
    ) {}

    private record Shingle(int start, long hash) {}
    private record Fingerprint(long hash, int pos) {}
    private record FingerprintHit(int leftPos, int rightPos) {}

    private record PairComputation(
            double pairScore,
            String severity,
            int sharedChars,
            double sharedRatioLeft,
            double sharedRatioRight,
            double fingerprintScore,
            double coverageScore,
            double lexicalScore,
            double compensation,
            List<SpanCandidate> spans,
            Map<String, Object> evidence
    ) {}

    private record SpanCandidate(
            int leftNormStart,
            int leftNormEnd,
            int rightNormStart,
            int rightNormEnd,
            int leftStart,
            int leftEnd,
            int rightStart,
            int rightEnd,
            String leftExcerpt,
            String rightExcerpt,
            int sharedChars,
            int hitCount,
            double spanScore,
            double spanCoverageLeft,
            double spanCoverageRight,
            String sourceBias,
            double sourcedOverlapRatio,
            double aiDeclaredOverlapRatio
    ) {}

    private record VersionSnapshot(LocalDateTime createdAt, String normalizedText) {}

    private record NormalizedDocument(
            SubmissionEntity submission,
            DocumentContentEntity content,
            String originalText,
            String normalizedText,
            int[] originalIndexMap,
            List<String> tokens,
            Map<String, Integer> tokenFreq,
            List<Shingle> shingles,
            Set<Long> shingleSet,
            DeclarationEntity declaration,
            List<SourceLinkEntity> sourceLinks
    ) {}

    private record NormalizedText(String text, int[] originalIndexMap) {}

    private record OriginalSpan(int start, int end) {
        int length() {
            return Math.max(0, end - start);
        }
    }

    private static final TypeReference<Map<String, Object>> MAP_REF = new TypeReference<>() {};
    private static final Set<String> ELIGIBLE_STATES = Set.of(
            "SUBMITTED", "VALIDATION_REQUIRED", "UNDER_REVIEW", "PASSED"
    );
    private static final int MIN_NORMALIZED_LENGTH = 300;
    private static final int SHINGLE_SIZE = 8;
    private static final int WINNOW_WINDOW = 5;
    private static final double BOARD_CLUSTER_EDGE_THRESHOLD = 0.72D;

    private final SubmissionRepo submissionRepo;
    private final DocumentContentRepo contentRepo;
    private final SourceLinkRepo sourceLinkRepo;
    private final DeclarationRepo declarationRepo;
    private final TaskRepo taskRepo;
    private final UserRepo userRepo;
    private final CourseService courseService;
    private final TaskSimilarityPairRepo pairRepo;
    private final TaskSimilaritySpanRepo spanRepo;
    private final TaskSimilarityReviewLogRepo reviewLogRepo;
    private final DocumentVersionRepo versionRepo;
    private final SnapshotStorage snapshotStorage;

    public TaskSimilarityService(SubmissionRepo submissionRepo,
                                 DocumentContentRepo contentRepo,
                                 SourceLinkRepo sourceLinkRepo,
                                 DeclarationRepo declarationRepo,
                                 TaskRepo taskRepo,
                                 UserRepo userRepo,
                                 CourseService courseService,
                                 TaskSimilarityPairRepo pairRepo,
                                 TaskSimilaritySpanRepo spanRepo,
                                 DocumentVersionRepo versionRepo,
                                 SnapshotStorage snapshotStorage,
                                 TaskSimilarityReviewLogRepo reviewLogRepo) {
        this.submissionRepo = submissionRepo;
        this.contentRepo = contentRepo;
        this.sourceLinkRepo = sourceLinkRepo;
        this.declarationRepo = declarationRepo;
        this.taskRepo = taskRepo;
        this.userRepo = userRepo;
        this.courseService = courseService;
        this.pairRepo = pairRepo;
        this.spanRepo = spanRepo;
        this.versionRepo = versionRepo;
        this.snapshotStorage = snapshotStorage;
        this.reviewLogRepo = reviewLogRepo;
    }

    @Transactional
    public void refreshForSubmission(Long submissionId) {
        SubmissionEntity current = submissionRepo.findById(submissionId).orElse(null);
        if (current == null) {
            return;
        }

        TaskEntity task = taskRepo.findByIdForUpdate(current.getTaskId()).orElse(null);
        if (task == null) {
            return;
        }

        if (!ELIGIBLE_STATES.contains(current.getState())) {
            clearPairsForSubmission(submissionId);
            return;
        }
        List<TaskSimilarityPairEntity> previousPairs = pairRepo.findBySubmissionId(submissionId);
        // Select IDs first: loading peer entities before waiting for their locks can leave stale state in
        // Hibernate's persistence context. The task lock serializes multi-submission lock acquisition.
        List<SubmissionEntity> scopedSubmissions = submissionRepo.findIdsByTaskId(task.getId()).stream()
                .sorted()
                .map(id -> submissionRepo.findByIdForUpdate(id).orElse(null))
                .filter(Objects::nonNull)
                .filter(submission -> ELIGIBLE_STATES.contains(submission.getState()))
                .toList();
        if (scopedSubmissions.size() < 2) {
            clearPairsForSubmission(submissionId);
            return;
        }

        List<Long> scopedIds = scopedSubmissions.stream().map(SubmissionEntity::getId).toList();
        Map<Long, DocumentContentEntity> contentsById = contentRepo.findAllById(scopedIds).stream()
                .collect(Collectors.toMap(DocumentContentEntity::getSubmissionId, content -> content));
        Map<Long, DeclarationEntity> declarationsBySubmissionId = declarationRepo.findBySubmissionIdIn(scopedIds).stream()
                .collect(Collectors.toMap(DeclarationEntity::getSubmissionId, declaration -> declaration));
        Map<Long, List<SourceLinkEntity>> sourceLinksBySubmissionId = sourceLinkRepo.findBySubmissionIdIn(scopedIds).stream()
                .filter(link -> !"DELETED".equalsIgnoreCase(link.getState()))
                .collect(Collectors.groupingBy(SourceLinkEntity::getSubmissionId));

        List<NormalizedDocument> docs = scopedSubmissions.stream()
                .map(submission -> buildDocument(
                        submission,
                        contentsById.get(submission.getId()),
                        declarationsBySubmissionId.get(submission.getId()),
                        sourceLinksBySubmissionId.getOrDefault(submission.getId(), List.of())
                ))
                .filter(Objects::nonNull)
                .toList();
        if (docs.size() < 2) {
            clearPairsForSubmission(submissionId);
            return;
        }

        int suppressionDocFrequencyThreshold = suppressionDocFrequencyThreshold(docs.size());
        Set<String> suppressedTokens = buildSuppressedTokens(docs, suppressionDocFrequencyThreshold);
        Set<Long> suppressedShingles = buildSuppressedShingles(docs, suppressionDocFrequencyThreshold);
        Map<Long, List<VersionSnapshot>> versionCache = new HashMap<>();

        NormalizedDocument currentDoc = docs.stream()
                .filter(doc -> Objects.equals(doc.submission().getId(), submissionId))
                .findFirst()
                .orElse(null);
        if (currentDoc == null || currentDoc.normalizedText().length() < MIN_NORMALIZED_LENGTH) {
            clearPairsForSubmission(submissionId);
            return;
        }

        Set<Long> retainedPairIds = new HashSet<>();
        for (NormalizedDocument other : docs) {
            if (Objects.equals(other.submission().getId(), submissionId)) {
                continue;
            }
            if (other.normalizedText().length() < MIN_NORMALIZED_LENGTH) {
                continue;
            }

            PairComputation computation = computePair(currentDoc, other, suppressedTokens, suppressedShingles, versionCache);
            if (computation == null || computation.pairScore() < 0.55D || computation.sharedChars() < 120) {
                continue;
            }

            retainedPairIds.add(persistPair(task, currentDoc, other, computation));
        }
        removePairs(previousPairs.stream().filter(pair -> !retainedPairIds.contains(pair.getId())).toList());
    }

    public TeacherSubmissionSummaryService.PageResult<SimilarityBoardItem> listBoard(Long teacherId,
                                                                                     Long courseId,
                                                                                     Long taskId,
                                                                                     String severity,
                                                                                     String status,
                                                                                     Long submissionId,
                                                                                     int page,
                                                                                     int size) {
        Map<Long, TaskEntity> tasksById = accessibleTasks(teacherId, courseId, taskId);
        if (tasksById.isEmpty()) {
            return new TeacherSubmissionSummaryService.PageResult<>(List.of(), 0, Math.max(page, 1), size > 0 ? size : 20);
        }

        List<TaskSimilarityPairEntity> pairs = pairRepo.findByTaskIdIn(new ArrayList<>(tasksById.keySet())).stream()
                .filter(pair -> severity == null || severity.isBlank() || severity.equalsIgnoreCase(pair.getSeverity()))
                .filter(pair -> status == null || status.isBlank() || status.equalsIgnoreCase(pair.getStatus()))
                .filter(pair -> submissionId == null
                        || Objects.equals(pair.getLeftSubmissionId(), submissionId)
                        || Objects.equals(pair.getRightSubmissionId(), submissionId))
                .sorted(Comparator
                        .comparing(TaskSimilarityPairEntity::getPairScore, Comparator.nullsLast(BigDecimal::compareTo))
                        .reversed()
                        .thenComparing(TaskSimilarityPairEntity::getUpdatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();

        Map<Long, List<TaskSimilaritySpanEntity>> spansByPairId = loadSpansByPair(pairs.stream().map(TaskSimilarityPairEntity::getId).toList());
        Map<Long, String> courseNames = courseService.courseNameMap(
                tasksById.values().stream()
                        .map(TaskEntity::getCourseId)
                        .filter(Objects::nonNull)
                        .toList()
        );
        Map<Long, String> studentNames = userNamesForPairs(pairs);

        List<SimilarityBoardItem> rows = pairs.stream().map(pair -> {
            TaskEntity taskEntity = tasksById.get(pair.getTaskId());
            TaskSimilaritySpanEntity topSpan = spansByPairId.getOrDefault(pair.getId(), List.of()).stream().findFirst().orElse(null);
            return new SimilarityBoardItem(
                    pair.getId(),
                    pair.getTaskId(),
                    taskEntity == null ? "" : taskEntity.getTitle(),
                    taskEntity == null ? null : taskEntity.getCourseId(),
                    taskEntity == null || taskEntity.getCourseId() == null ? "" : courseNames.getOrDefault(taskEntity.getCourseId(), ""),
                    pair.getLeftSubmissionId(),
                    pair.getRightSubmissionId(),
                    pair.getLeftStudentId(),
                    studentNames.getOrDefault(pair.getLeftStudentId(), ""),
                    pair.getRightStudentId(),
                    studentNames.getOrDefault(pair.getRightStudentId(), ""),
                    percent(pair.getPairScore()),
                    safe(pair.getSeverity()),
                    safe(pair.getStatus()),
                    safe(pair.getSharedChars()),
                    decimal(pair.getSharedRatioLeft()),
                    decimal(pair.getSharedRatioRight()),
                    topSpan == null ? "" : safe(topSpan.getLeftExcerpt()),
                    topSpan == null ? "" : safe(topSpan.getRightExcerpt()),
                    topSpan == null ? "NONE" : safe(topSpan.getSourceBias()),
                    pair.getUpdatedAt()
            );
        }).toList();

        return paginate(rows, page, size);
    }

    public List<SimilarityClusterSummary> listTaskClusters(Long teacherId, Long taskId) {
        Map<Long, TaskEntity> tasksById = accessibleTasks(teacherId, null, taskId);
        TaskEntity task = tasksById.get(taskId);
        if (task == null) {
            return List.of();
        }

        List<TaskSimilarityPairEntity> pairs = pairRepo.findByTaskId(taskId).stream()
                .filter(pair -> !"DISMISSED".equalsIgnoreCase(pair.getStatus()))
                .filter(pair -> decimal(pair.getPairScore()) >= BOARD_CLUSTER_EDGE_THRESHOLD)
                .toList();
        if (pairs.isEmpty()) {
            return List.of();
        }

        Map<Long, String> studentNames = userNamesForPairs(pairs);
        Map<Long, Set<Long>> adjacency = new LinkedHashMap<>();
        Map<Long, Long> studentIdBySubmissionId = new LinkedHashMap<>();
        for (TaskSimilarityPairEntity pair : pairs) {
            adjacency.computeIfAbsent(pair.getLeftSubmissionId(), key -> new LinkedHashSet<>()).add(pair.getRightSubmissionId());
            adjacency.computeIfAbsent(pair.getRightSubmissionId(), key -> new LinkedHashSet<>()).add(pair.getLeftSubmissionId());
            studentIdBySubmissionId.put(pair.getLeftSubmissionId(), pair.getLeftStudentId());
            studentIdBySubmissionId.put(pair.getRightSubmissionId(), pair.getRightStudentId());
        }

        List<SimilarityClusterSummary> result = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        String courseName = task.getCourseId() == null ? "" : courseService.courseNameMap(List.of(task.getCourseId()))
                .getOrDefault(task.getCourseId(), "");
        for (Long start : adjacency.keySet()) {
            if (!visited.add(start)) {
                continue;
            }
            Deque<Long> queue = new ArrayDeque<>();
            queue.add(start);
            List<Long> members = new ArrayList<>();
            while (!queue.isEmpty()) {
                Long current = queue.removeFirst();
                members.add(current);
                for (Long next : adjacency.getOrDefault(current, Set.of())) {
                    if (visited.add(next)) {
                        queue.addLast(next);
                    }
                }
            }
            if (members.size() < 2) {
                continue;
            }

            Set<Long> memberSet = new LinkedHashSet<>(members);
            List<TaskSimilarityPairEntity> clusterPairs = pairs.stream()
                    .filter(pair -> memberSet.contains(pair.getLeftSubmissionId()) && memberSet.contains(pair.getRightSubmissionId()))
                    .toList();
            int maxPairScore = clusterPairs.stream()
                    .map(TaskSimilarityPairEntity::getPairScore)
                    .filter(Objects::nonNull)
                    .mapToInt(this::percent)
                    .max()
                    .orElse(0);
            List<Map<String, Object>> memberRows = members.stream()
                    .sorted()
                    .map(submissionId -> Map.<String, Object>of(
                            "submissionId", String.valueOf(submissionId),
                            "studentId", String.valueOf(studentIdBySubmissionId.getOrDefault(submissionId, 0L)),
                            "studentName", studentNames.getOrDefault(studentIdBySubmissionId.getOrDefault(submissionId, 0L), "")
                    ))
                    .toList();

            result.add(new SimilarityClusterSummary(
                    members.stream().sorted().map(String::valueOf).collect(Collectors.joining("-")),
                    task.getId(),
                    safe(task.getTitle()),
                    task.getCourseId(),
                    courseName,
                    members.size(),
                    clusterPairs.size(),
                    maxPairScore,
                    memberRows
            ));
        }

        return result.stream()
                .sorted(Comparator.comparingInt(SimilarityClusterSummary::maxPairScore).reversed()
                        .thenComparingInt(SimilarityClusterSummary::memberCount).reversed())
                .toList();
    }

    public SimilarityPairDetail getPairDetail(Long teacherId, Long pairId) {
        TaskSimilarityPairEntity pair = pairRepo.findById(pairId)
                .orElseThrow(() -> BizException.notFound("Similarity pair not found"));
        TaskEntity task = accessibleTasks(teacherId, null, pair.getTaskId()).get(pair.getTaskId());
        if (task == null) {
            throw BizException.forbidden("You do not have access to this similarity pair");
        }

        Map<Long, String> studentNames = userNamesForPairs(List.of(pair));
        List<SimilaritySpanView> spans = spanRepo.findByPairIdOrderByRankNoAsc(pairId).stream()
                .map(span -> new SimilaritySpanView(
                        span.getId(),
                        safe(span.getRankNo()),
                        safe(span.getLeftStart()),
                        safe(span.getLeftEnd()),
                        safe(span.getRightStart()),
                        safe(span.getRightEnd()),
                        safe(span.getLeftExcerpt()),
                        safe(span.getRightExcerpt()),
                        decimal(span.getSpanScore()),
                        safe(span.getSourceBias())
                ))
                .toList();

        String courseName = task.getCourseId() == null ? "" : courseService.courseNameMap(List.of(task.getCourseId()))
                .getOrDefault(task.getCourseId(), "");
        return new SimilarityPairDetail(
                pair.getId(),
                pair.getTaskId(),
                safe(task.getTitle()),
                task.getCourseId(),
                courseName,
                pair.getLeftSubmissionId(),
                pair.getRightSubmissionId(),
                pair.getLeftStudentId(),
                studentNames.getOrDefault(pair.getLeftStudentId(), ""),
                pair.getRightStudentId(),
                studentNames.getOrDefault(pair.getRightStudentId(), ""),
                percent(pair.getPairScore()),
                safe(pair.getSeverity()),
                safe(pair.getStatus()),
                safe(pair.getSharedChars()),
                decimal(pair.getSharedRatioLeft()),
                decimal(pair.getSharedRatioRight()),
                decimal(pair.getFingerprintScore()),
                decimal(pair.getCoverageScore()),
                decimal(pair.getLexicalScore()),
                pair.getTeacherNote(),
                evidenceWithReviewHistory(pair),
                spans
        );
    }

    public List<TaskSimilarityReviewLogEntity> listReviewHistory(Long teacherId, Long submissionId) {
        SubmissionEntity submission = submissionRepo.findById(submissionId)
                .orElseThrow(() -> BizException.notFound("Submission not found"));
        if (!accessibleTasks(teacherId, null, submission.getTaskId()).containsKey(submission.getTaskId())) {
            throw BizException.forbidden("You do not have access to this submission");
        }
        return reviewLogRepo.findBySubmissionId(submissionId);
    }

    @Transactional
    public Map<String, String> actionPair(Long teacherId, Long pairId, String action, String note) {
        Long taskId = pairRepo.findTaskIdById(pairId)
                .orElseThrow(() -> BizException.notFound("Similarity pair not found"));
        taskRepo.findByIdForUpdate(taskId).orElseThrow(() -> BizException.notFound("Task not found"));
        TaskSimilarityPairEntity pair = pairRepo.findById(pairId)
                .orElseThrow(() -> BizException.notFound("Similarity pair not found"));
        if (!accessibleTasks(teacherId, null, pair.getTaskId()).containsKey(pair.getTaskId())) {
            throw BizException.forbidden("You do not have access to this similarity pair");
        }
        Map<Long, SubmissionEntity> locked = new LinkedHashMap<>();
        for (Long id : List.of(pair.getLeftSubmissionId(), pair.getRightSubmissionId()).stream().sorted().toList()) {
            locked.put(id, submissionRepo.findByIdForUpdate(id)
                    .orElseThrow(() -> BizException.notFound("Submission not found")));
        }
        SubmissionEntity left = locked.get(pair.getLeftSubmissionId());
        SubmissionEntity right = locked.get(pair.getRightSubmissionId());
        if (!ELIGIBLE_STATES.contains(left.getState()) || !ELIGIBLE_STATES.contains(right.getState())
                || !Objects.equals(pair.getLeftContentVersion(), left.getCurrentVersion())
                || !Objects.equals(pair.getRightContentVersion(), right.getCurrentVersion())
                || !Objects.equals(pair.getLeftSubmittedAt(), left.getSubmittedAt())
                || !Objects.equals(pair.getRightSubmittedAt(), right.getSubmittedAt())) {
            throw BizException.stateInvalid("作业版本已变化，请等待重新分析后再审核相似度");
        }

        String normalizedAction = action == null ? "" : action.trim().toUpperCase(Locale.ROOT);
        switch (normalizedAction) {
            case "CONFIRM" -> pair.setStatus("CONFIRMED");
            case "DISMISS" -> pair.setStatus("DISMISSED");
            case "RESET" -> pair.setStatus("PENDING");
            default -> throw BizException.invalidParam("Invalid similarity pair action");
        }
        if (note != null && note.length() > 500) {
            throw BizException.invalidParam("Similarity note must not exceed 500 characters");
        }
        if (note != null) {
            pair.setTeacherNote(note.trim().isEmpty() ? null : note.trim());
        }
        pair.setUpdatedAt(LocalDateTime.now());
        pairRepo.save(pair);
        recordReview(pair, teacherId);
        return Map.of("id", String.valueOf(pair.getId()), "status", pair.getStatus());
    }

    public SubmissionSimilaritySummary getSubmissionSimilarity(Long teacherId, Long submissionId) {
        SubmissionEntity submission = submissionRepo.findById(submissionId)
                .orElseThrow(() -> BizException.notFound("Submission not found"));
        TaskEntity task = accessibleTasks(teacherId, null, submission.getTaskId()).get(submission.getTaskId());
        if (task == null) {
            throw BizException.forbidden("You do not have access to this submission");
        }

        List<TaskSimilarityPairEntity> pairs = pairRepo.findBySubmissionId(submissionId).stream()
                .sorted(Comparator.comparing(TaskSimilarityPairEntity::getPairScore, Comparator.nullsLast(BigDecimal::compareTo)).reversed())
                .toList();
        Map<Long, String> studentNames = userNamesForPairs(pairs);
        Map<Long, List<TaskSimilaritySpanEntity>> spansByPairId = loadSpansByPair(pairs.stream().map(TaskSimilarityPairEntity::getId).toList());

        List<SubmissionSimilarityPeer> peers = pairs.stream().map(pair -> {
            boolean left = Objects.equals(pair.getLeftSubmissionId(), submissionId);
            Long peerSubmissionId = left ? pair.getRightSubmissionId() : pair.getLeftSubmissionId();
            Long peerStudentId = left ? pair.getRightStudentId() : pair.getLeftStudentId();
            TaskSimilaritySpanEntity topSpan = spansByPairId.getOrDefault(pair.getId(), List.of()).stream().findFirst().orElse(null);
            String excerpt = topSpan == null
                    ? ""
                    : left ? safe(topSpan.getRightExcerpt()) : safe(topSpan.getLeftExcerpt());
            return new SubmissionSimilarityPeer(
                    pair.getId(),
                    peerSubmissionId,
                    peerStudentId,
                    studentNames.getOrDefault(peerStudentId, ""),
                    percent(pair.getPairScore()),
                    safe(pair.getSeverity()),
                    safe(pair.getStatus()),
                    safe(pair.getSharedChars()),
                    excerpt,
                    topSpan == null ? "NONE" : safe(topSpan.getSourceBias())
            );
        }).toList();

        int max = peers.stream().mapToInt(SubmissionSimilarityPeer::pairScore).max().orElse(0);
        long count = peers.stream().filter(peer -> !"DISMISSED".equalsIgnoreCase(peer.status())).count();
        return new SubmissionSimilaritySummary(max, (int) count, peers);
    }

    public Map<Long, SubmissionSimilarityStats> statsBySubmissionIds(List<Long> taskIds, Collection<Long> submissionIds) {
        if (taskIds == null || taskIds.isEmpty() || submissionIds == null || submissionIds.isEmpty()) {
            return Map.of();
        }
        Set<Long> scopedIds = new LinkedHashSet<>(submissionIds);
        Map<Long, Integer> maxBySubmission = new HashMap<>();
        Map<Long, Integer> countBySubmission = new HashMap<>();
        for (TaskSimilarityPairEntity pair : pairRepo.findByTaskIdIn(taskIds)) {
            if ("DISMISSED".equalsIgnoreCase(pair.getStatus())) {
                continue;
            }
            int score = percent(pair.getPairScore());
            if (scopedIds.contains(pair.getLeftSubmissionId())) {
                maxBySubmission.merge(pair.getLeftSubmissionId(), score, Math::max);
                countBySubmission.merge(pair.getLeftSubmissionId(), 1, Integer::sum);
            }
            if (scopedIds.contains(pair.getRightSubmissionId())) {
                maxBySubmission.merge(pair.getRightSubmissionId(), score, Math::max);
                countBySubmission.merge(pair.getRightSubmissionId(), 1, Integer::sum);
            }
        }

        Map<Long, SubmissionSimilarityStats> stats = new HashMap<>();
        for (Long submissionId : scopedIds) {
            stats.put(submissionId, new SubmissionSimilarityStats(
                    maxBySubmission.getOrDefault(submissionId, 0),
                    countBySubmission.getOrDefault(submissionId, 0)
            ));
        }
        return stats;
    }

    private void clearPairsForSubmission(Long submissionId) {
        removePairs(pairRepo.findBySubmissionId(submissionId));
    }

    private void removePairs(List<TaskSimilarityPairEntity> existing) {
        if (existing.isEmpty()) {
            return;
        }
        List<Long> pairIds = existing.stream().map(TaskSimilarityPairEntity::getId).toList();
        spanRepo.deleteByPairIdIn(pairIds);
        pairRepo.deleteAllInBatch(existing);
    }

    private NormalizedDocument buildDocument(SubmissionEntity submission,
                                             DocumentContentEntity content,
                                             DeclarationEntity declaration,
                                             List<SourceLinkEntity> sourceLinks) {
        if (content == null) {
            return null;
        }
        String originalText = safe(content.getContentText());
        NormalizedText normalized = normalize(originalText);
        List<String> tokens = tokenize(normalized.text());
        Map<String, Integer> tokenFreq = frequency(tokens);
        List<Shingle> shingles = buildShingles(normalized.text());
        Set<Long> shingleSet = shingles.stream().map(Shingle::hash).collect(Collectors.toCollection(LinkedHashSet::new));
        return new NormalizedDocument(
                submission,
                content,
                originalText,
                normalized.text(),
                normalized.originalIndexMap(),
                tokens,
                tokenFreq,
                shingles,
                shingleSet,
                declaration,
                sourceLinks
        );
    }

    private int suppressionDocFrequencyThreshold(int docCount) {
        if (docCount < 6) {
            return Integer.MAX_VALUE;
        }
        // Only suppress near-ubiquitous task boilerplate. Lower thresholds hide
        // the exact copy clusters this service is meant to surface.
        return Math.max(6, (int) Math.ceil(docCount * 0.8D));
    }

    private Set<String> buildSuppressedTokens(List<NormalizedDocument> docs, int threshold) {
        Map<String, Integer> df = new HashMap<>();
        for (NormalizedDocument doc : docs) {
            for (String token : new LinkedHashSet<>(doc.tokens())) {
                df.merge(token, 1, Integer::sum);
            }
        }
        return df.entrySet().stream()
                .filter(entry -> entry.getValue() > threshold)
                .map(Map.Entry::getKey)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private Set<Long> buildSuppressedShingles(List<NormalizedDocument> docs, int threshold) {
        Map<Long, Integer> df = new HashMap<>();
        for (NormalizedDocument doc : docs) {
            for (Long hash : doc.shingleSet()) {
                df.merge(hash, 1, Integer::sum);
            }
        }
        return df.entrySet().stream()
                .filter(entry -> entry.getValue() > threshold)
                .map(Map.Entry::getKey)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private PairComputation computePair(NormalizedDocument left,
                                        NormalizedDocument right,
                                        Set<String> suppressedTokens,
                                        Set<Long> suppressedShingles,
                                        Map<Long, List<VersionSnapshot>> versionCache) {
        List<Fingerprint> leftFingerprints = buildFingerprints(left.shingles(), suppressedShingles);
        List<Fingerprint> rightFingerprints = buildFingerprints(right.shingles(), suppressedShingles);
        if (leftFingerprints.isEmpty() || rightFingerprints.isEmpty()) {
            return null;
        }

        double fingerprintScore = fingerprintScore(leftFingerprints, rightFingerprints);
        double lexicalScore = lexicalScore(left.tokenFreq(), right.tokenFreq(), suppressedTokens);
        List<SpanCandidate> spans = buildSpans(left, right, leftFingerprints, rightFingerprints);
        if (spans.isEmpty()) {
            return null;
        }

        int sharedChars = spans.stream().mapToInt(SpanCandidate::sharedChars).sum();
        double sharedRatioLeft = sharedChars * 1D / Math.max(1, left.originalText().length());
        double sharedRatioRight = sharedChars * 1D / Math.max(1, right.originalText().length());
        double coverageScore = Math.min(sharedRatioLeft, sharedRatioRight);
        double pairScoreRaw = 0.5D * fingerprintScore + 0.3D * coverageScore + 0.2D * lexicalScore;
        double sourcedOverlapRatio = weightedRatio(spans, SpanCandidate::sourcedOverlapRatio);
        double aiDeclaredOverlapRatio = weightedRatio(spans, SpanCandidate::aiDeclaredOverlapRatio);
        double compensation = 0D;
        if (sourcedOverlapRatio > 0.7D) {
            compensation += 0.10D;
        }
        if (aiDeclaredOverlapRatio > 0.7D) {
            compensation += 0.05D;
        }
        double pairScore = clamp01(pairScoreRaw - compensation);
        if (aiDeclaredOverlapRatio > 0.7D) {
            pairScore = Math.max(0.55D, pairScore);
        }

        SpanCandidate bestSpan = spans.get(0);
        LocalDateTime leftFirstSeenAt = firstSeenAt(left, bestSpan.leftExcerpt(), versionCache);
        LocalDateTime rightFirstSeenAt = firstSeenAt(right, bestSpan.rightExcerpt(), versionCache);
        Long lagMinutes = null;
        if (leftFirstSeenAt != null && rightFirstSeenAt != null) {
            lagMinutes = Math.abs(ChronoUnit.MINUTES.between(leftFirstSeenAt, rightFirstSeenAt));
        }

        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("fingerprintScore", round4(fingerprintScore));
        evidence.put("coverageScore", round4(coverageScore));
        evidence.put("lexicalScore", round4(lexicalScore));
        evidence.put("compensation", round4(compensation));
        evidence.put("commonTokenSuppressedCount", suppressedTokens.size());
        evidence.put("leftFirstSeenAt", leftFirstSeenAt == null ? null : leftFirstSeenAt.toString());
        evidence.put("rightFirstSeenAt", rightFirstSeenAt == null ? null : rightFirstSeenAt.toString());
        evidence.put("lagMinutes", lagMinutes);
        evidence.put("topKeywords", topKeywords(left, right, suppressedTokens));

        return new PairComputation(
                round4(pairScore),
                resolveSeverity(pairScore),
                sharedChars,
                round4(sharedRatioLeft),
                round4(sharedRatioRight),
                round4(fingerprintScore),
                round4(coverageScore),
                round4(lexicalScore),
                round4(compensation),
                spans,
                evidence
        );
    }

    private Long persistPair(TaskEntity task,
                             NormalizedDocument leftDoc,
                             NormalizedDocument rightDoc,
                             PairComputation computation) {
        long leftSubmissionId = Math.min(leftDoc.submission().getId(), rightDoc.submission().getId());
        long rightSubmissionId = Math.max(leftDoc.submission().getId(), rightDoc.submission().getId());
        NormalizedDocument canonicalLeft = Objects.equals(leftDoc.submission().getId(), leftSubmissionId) ? leftDoc : rightDoc;
        NormalizedDocument canonicalRight = Objects.equals(rightDoc.submission().getId(), rightSubmissionId) ? rightDoc : leftDoc;

        TaskSimilarityPairEntity entity = pairRepo.findByLeftSubmissionIdAndRightSubmissionId(leftSubmissionId, rightSubmissionId)
                .orElseGet(TaskSimilarityPairEntity::new);
        fillPairEntity(entity, task, canonicalLeft, canonicalRight, computation, leftSubmissionId, rightSubmissionId);
        entity = pairRepo.save(entity);
        spanRepo.deleteByPairIdIn(List.of(entity.getId()));

        List<TaskSimilaritySpanEntity> spans = new ArrayList<>();
        for (int index = 0; index < computation.spans().size(); index++) {
            SpanCandidate span = computation.spans().get(index);
            TaskSimilaritySpanEntity spanEntity = new TaskSimilaritySpanEntity();
            spanEntity.setPairId(entity.getId());
            spanEntity.setRankNo(index + 1);
            spanEntity.setLeftStart(span.leftStart());
            spanEntity.setLeftEnd(span.leftEnd());
            spanEntity.setRightStart(span.rightStart());
            spanEntity.setRightEnd(span.rightEnd());
            spanEntity.setLeftExcerpt(span.leftExcerpt());
            spanEntity.setRightExcerpt(span.rightExcerpt());
            spanEntity.setSpanScore(decimalOf(span.spanScore()));
            spanEntity.setSourceBias(span.sourceBias());
            spans.add(spanEntity);
        }
        spanRepo.saveAll(spans);
        return entity.getId();
    }

    private void fillPairEntity(TaskSimilarityPairEntity entity,
                                TaskEntity task,
                                NormalizedDocument canonicalLeft,
                                NormalizedDocument canonicalRight,
                                PairComputation computation,
                                long leftSubmissionId,
                                long rightSubmissionId) {
        boolean sameInput = entity.getId() != null
                && Objects.equals(entity.getLeftContentVersion(), canonicalLeft.content().getVersion())
                && Objects.equals(entity.getRightContentVersion(), canonicalRight.content().getVersion())
                && Objects.equals(entity.getLeftSubmittedAt(), canonicalLeft.submission().getSubmittedAt())
                && Objects.equals(entity.getRightSubmittedAt(), canonicalRight.submission().getSubmittedAt());
        entity.setTaskId(task.getId());
        entity.setLeftSubmissionId(leftSubmissionId);
        entity.setRightSubmissionId(rightSubmissionId);
        entity.setLeftStudentId(canonicalLeft.submission().getStudentId());
        entity.setRightStudentId(canonicalRight.submission().getStudentId());
        entity.setLeftContentVersion(canonicalLeft.content().getVersion());
        entity.setRightContentVersion(canonicalRight.content().getVersion());
        entity.setLeftSubmittedAt(canonicalLeft.submission().getSubmittedAt());
        entity.setRightSubmittedAt(canonicalRight.submission().getSubmittedAt());
        entity.setPairScore(decimalOf(computation.pairScore()));
        entity.setSeverity(computation.severity());
        if (!sameInput) {
            entity.setStatus("PENDING");
            entity.setTeacherNote(null);
        }
        entity.setSharedChars(computation.sharedChars());
        entity.setSharedRatioLeft(decimalOf(computation.sharedRatioLeft()));
        entity.setSharedRatioRight(decimalOf(computation.sharedRatioRight()));
        entity.setFingerprintScore(decimalOf(computation.fingerprintScore()));
        entity.setCoverageScore(decimalOf(computation.coverageScore()));
        entity.setLexicalScore(decimalOf(computation.lexicalScore()));
        entity.setEvidenceJson(Json.toStr(computation.evidence()));
        entity.setUpdatedAt(LocalDateTime.now());
    }

    private void recordReview(TaskSimilarityPairEntity pair, Long teacherId) {
        TaskSimilarityReviewLogEntity review = new TaskSimilarityReviewLogEntity();
        review.setTaskId(pair.getTaskId());
        review.setLeftSubmissionId(pair.getLeftSubmissionId());
        review.setRightSubmissionId(pair.getRightSubmissionId());
        review.setLeftContentVersion(pair.getLeftContentVersion());
        review.setRightContentVersion(pair.getRightContentVersion());
        review.setLeftSubmittedAt(pair.getLeftSubmittedAt());
        review.setRightSubmittedAt(pair.getRightSubmittedAt());
        review.setTeacherId(teacherId);
        review.setDecision(pair.getStatus());
        review.setTeacherNote(pair.getTeacherNote());
        review.setCreatedAt(LocalDateTime.now());
        reviewLogRepo.save(review);
    }

    private Map<String, Object> evidenceWithReviewHistory(TaskSimilarityPairEntity pair) {
        Map<String, Object> evidence = new LinkedHashMap<>(parseEvidence(pair.getEvidenceJson()));
        evidence.put("reviewHistory", reviewLogRepo.findByLeftSubmissionIdAndRightSubmissionIdOrderByCreatedAtAsc(
                pair.getLeftSubmissionId(), pair.getRightSubmissionId()));
        return evidence;
    }

    private List<SpanCandidate> buildSpans(NormalizedDocument left,
                                           NormalizedDocument right,
                                           List<Fingerprint> leftFingerprints,
                                           List<Fingerprint> rightFingerprints) {
        Map<Long, List<Integer>> leftByHash = positionsByHash(leftFingerprints);
        Map<Long, List<Integer>> rightByHash = positionsByHash(rightFingerprints);

        List<FingerprintHit> hits = new ArrayList<>();
        for (Map.Entry<Long, List<Integer>> entry : leftByHash.entrySet()) {
            List<Integer> otherPositions = rightByHash.get(entry.getKey());
            if (otherPositions == null || otherPositions.isEmpty()) {
                continue;
            }
            List<Integer> leftPositions = entry.getValue();
            int pairs = Math.min(leftPositions.size(), otherPositions.size());
            for (int index = 0; index < pairs; index++) {
                hits.add(new FingerprintHit(leftPositions.get(index), otherPositions.get(index)));
            }
        }
        if (hits.isEmpty()) {
            return List.of();
        }

        hits.sort(Comparator.comparingInt(FingerprintHit::leftPos).thenComparingInt(FingerprintHit::rightPos));
        List<List<FingerprintHit>> clusters = new ArrayList<>();
        List<FingerprintHit> current = new ArrayList<>();
        for (FingerprintHit hit : hits) {
            if (current.isEmpty()) {
                current.add(hit);
                continue;
            }
            FingerprintHit previous = current.get(current.size() - 1);
            int leftGap = hit.leftPos() - previous.leftPos();
            int rightGap = hit.rightPos() - previous.rightPos();
            if (leftGap >= 0 && rightGap >= 0 && leftGap <= 30 && rightGap <= 30) {
                current.add(hit);
            } else {
                clusters.add(current);
                current = new ArrayList<>();
                current.add(hit);
            }
        }
        if (!current.isEmpty()) {
            clusters.add(current);
        }

        List<SpanCandidate> spans = new ArrayList<>();
        for (List<FingerprintHit> cluster : clusters) {
            int leftNormStart = cluster.stream().mapToInt(FingerprintHit::leftPos).min().orElse(0);
            int leftNormEnd = cluster.stream().mapToInt(hit -> hit.leftPos() + SHINGLE_SIZE).max().orElse(leftNormStart);
            int rightNormStart = cluster.stream().mapToInt(FingerprintHit::rightPos).min().orElse(0);
            int rightNormEnd = cluster.stream().mapToInt(hit -> hit.rightPos() + SHINGLE_SIZE).max().orElse(rightNormStart);

            int[] expanded = expandEqualRegion(left.normalizedText(), right.normalizedText(),
                    leftNormStart, leftNormEnd, rightNormStart, rightNormEnd);
            leftNormStart = expanded[0];
            leftNormEnd = expanded[1];
            rightNormStart = expanded[2];
            rightNormEnd = expanded[3];

            OriginalSpan leftOriginal = originalSpan(left, leftNormStart, leftNormEnd);
            OriginalSpan rightOriginal = originalSpan(right, rightNormStart, rightNormEnd);
            if (leftOriginal.length() <= 0 || rightOriginal.length() <= 0) {
                continue;
            }

            String leftExcerpt = excerpt(left.originalText(), leftOriginal.start(), leftOriginal.end());
            String rightExcerpt = excerpt(right.originalText(), rightOriginal.start(), rightOriginal.end());
            if (Math.min(leftOriginal.length(), rightOriginal.length()) < 60
                    && Math.min(tokenize(leftExcerpt).size(), tokenize(rightExcerpt).size()) < 20) {
                continue;
            }

            int sharedChars = Math.min(leftOriginal.length(), rightOriginal.length());
            double spanCoverageLeft = sharedChars * 1D / Math.max(1, leftOriginal.length());
            double spanCoverageRight = sharedChars * 1D / Math.max(1, rightOriginal.length());
            double fingerprintDensity = Math.min(1D, cluster.size() * SHINGLE_SIZE * 1D / Math.max(1, sharedChars));
            double sourcedOverlapRatio = Math.min(
                    overlapRatio(left.sourceLinks(), leftOriginal.start(), leftOriginal.end(), null),
                    overlapRatio(right.sourceLinks(), rightOriginal.start(), rightOriginal.end(), null)
            );
            boolean bothDeclaredAi = declaredAi(left.declaration()) && declaredAi(right.declaration());
            double aiDeclaredOverlapRatio = bothDeclaredAi
                    ? Math.min(
                    overlapRatio(left.sourceLinks(), leftOriginal.start(), leftOriginal.end(), "AI"),
                    overlapRatio(right.sourceLinks(), rightOriginal.start(), rightOriginal.end(), "AI")
            )
                    : 0D;
            String sourceBias = aiDeclaredOverlapRatio > 0.7D
                    ? "BOTH_AI_DECLARED"
                    : sourcedOverlapRatio > 0.7D
                    ? "BOTH_SOURCED"
                    : (sourcedOverlapRatio > 0.3D ? "PARTIAL_SOURCE" : "NONE");
            double spanScore = round4(0.6D * fingerprintDensity + 0.4D * Math.min(spanCoverageLeft, spanCoverageRight));

            spans.add(new SpanCandidate(
                    leftNormStart,
                    leftNormEnd,
                    rightNormStart,
                    rightNormEnd,
                    leftOriginal.start(),
                    leftOriginal.end(),
                    rightOriginal.start(),
                    rightOriginal.end(),
                    leftExcerpt,
                    rightExcerpt,
                    sharedChars,
                    cluster.size(),
                    spanScore,
                    round4(spanCoverageLeft),
                    round4(spanCoverageRight),
                    sourceBias,
                    round4(sourcedOverlapRatio),
                    round4(aiDeclaredOverlapRatio)
            ));
        }

        if (spans.isEmpty()) {
            return List.of();
        }

        List<SpanCandidate> merged = mergeAdjacentSpans(spans, left, right);
        return merged.stream()
                .sorted(Comparator.comparingDouble(SpanCandidate::spanScore).reversed()
                        .thenComparingInt(SpanCandidate::sharedChars).reversed())
                .limit(5)
                .toList();
    }

    private List<SpanCandidate> mergeAdjacentSpans(List<SpanCandidate> spans, NormalizedDocument left, NormalizedDocument right) {
        List<SpanCandidate> ordered = spans.stream()
                .sorted(Comparator.comparingInt(SpanCandidate::leftStart).thenComparingInt(SpanCandidate::rightStart))
                .toList();
        List<SpanCandidate> result = new ArrayList<>();
        SpanCandidate current = ordered.get(0);
        for (int index = 1; index < ordered.size(); index++) {
            SpanCandidate next = ordered.get(index);
            if (next.leftStart() - current.leftEnd() <= 20 && next.rightStart() - current.rightEnd() <= 20) {
                current = rebuildSpan(
                        left,
                        right,
                        Math.min(current.leftNormStart(), next.leftNormStart()),
                        Math.max(current.leftNormEnd(), next.leftNormEnd()),
                        Math.min(current.rightNormStart(), next.rightNormStart()),
                        Math.max(current.rightNormEnd(), next.rightNormEnd()),
                        current.hitCount() + next.hitCount()
                );
            } else {
                result.add(current);
                current = next;
            }
        }
        result.add(current);
        return result;
    }

    private SpanCandidate rebuildSpan(NormalizedDocument left,
                                      NormalizedDocument right,
                                      int leftNormStart,
                                      int leftNormEnd,
                                      int rightNormStart,
                                      int rightNormEnd,
                                      int hitCount) {
        OriginalSpan leftOriginal = originalSpan(left, leftNormStart, leftNormEnd);
        OriginalSpan rightOriginal = originalSpan(right, rightNormStart, rightNormEnd);
        String leftExcerpt = excerpt(left.originalText(), leftOriginal.start(), leftOriginal.end());
        String rightExcerpt = excerpt(right.originalText(), rightOriginal.start(), rightOriginal.end());
        int sharedChars = Math.min(leftOriginal.length(), rightOriginal.length());
        double spanCoverageLeft = sharedChars * 1D / Math.max(1, leftOriginal.length());
        double spanCoverageRight = sharedChars * 1D / Math.max(1, rightOriginal.length());
        double fingerprintDensity = Math.min(1D, hitCount * SHINGLE_SIZE * 1D / Math.max(1, sharedChars));
        double sourcedOverlapRatio = Math.min(
                overlapRatio(left.sourceLinks(), leftOriginal.start(), leftOriginal.end(), null),
                overlapRatio(right.sourceLinks(), rightOriginal.start(), rightOriginal.end(), null)
        );
        boolean bothDeclaredAi = declaredAi(left.declaration()) && declaredAi(right.declaration());
        double aiDeclaredOverlapRatio = bothDeclaredAi
                ? Math.min(
                overlapRatio(left.sourceLinks(), leftOriginal.start(), leftOriginal.end(), "AI"),
                overlapRatio(right.sourceLinks(), rightOriginal.start(), rightOriginal.end(), "AI")
        )
                : 0D;
        String sourceBias = aiDeclaredOverlapRatio > 0.7D
                ? "BOTH_AI_DECLARED"
                : sourcedOverlapRatio > 0.7D
                ? "BOTH_SOURCED"
                : (sourcedOverlapRatio > 0.3D ? "PARTIAL_SOURCE" : "NONE");
        double spanScore = round4(0.6D * fingerprintDensity + 0.4D * Math.min(spanCoverageLeft, spanCoverageRight));

        return new SpanCandidate(
                leftNormStart,
                leftNormEnd,
                rightNormStart,
                rightNormEnd,
                leftOriginal.start(),
                leftOriginal.end(),
                rightOriginal.start(),
                rightOriginal.end(),
                leftExcerpt,
                rightExcerpt,
                sharedChars,
                hitCount,
                spanScore,
                round4(spanCoverageLeft),
                round4(spanCoverageRight),
                sourceBias,
                round4(sourcedOverlapRatio),
                round4(aiDeclaredOverlapRatio)
        );
    }

    private Map<Long, List<Integer>> positionsByHash(List<Fingerprint> fingerprints) {
        Map<Long, List<Integer>> grouped = new LinkedHashMap<>();
        for (Fingerprint fingerprint : fingerprints) {
            grouped.computeIfAbsent(fingerprint.hash(), key -> new ArrayList<>()).add(fingerprint.pos());
        }
        return grouped;
    }

    private List<Fingerprint> buildFingerprints(List<Shingle> shingles, Set<Long> suppressedShingles) {
        List<Shingle> filtered = shingles.stream()
                .filter(shingle -> !suppressedShingles.contains(shingle.hash()))
                .toList();
        if (filtered.isEmpty()) {
            return List.of();
        }
        if (filtered.size() <= WINNOW_WINDOW) {
            Shingle min = filtered.stream()
                    .min(Comparator.comparingLong(Shingle::hash).thenComparing(Comparator.comparingInt(Shingle::start).reversed()))
                    .orElse(filtered.get(0));
            return List.of(new Fingerprint(min.hash(), min.start()));
        }

        List<Fingerprint> selected = new ArrayList<>();
        Fingerprint last = null;
        for (int index = 0; index <= filtered.size() - WINNOW_WINDOW; index++) {
            Shingle best = null;
            for (int offset = 0; offset < WINNOW_WINDOW; offset++) {
                Shingle candidate = filtered.get(index + offset);
                if (best == null
                        || candidate.hash() < best.hash()
                        || (candidate.hash() == best.hash() && candidate.start() > best.start())) {
                    best = candidate;
                }
            }
            Fingerprint fingerprint = new Fingerprint(best.hash(), best.start());
            if (last == null || last.hash() != fingerprint.hash() || last.pos() != fingerprint.pos()) {
                selected.add(fingerprint);
                last = fingerprint;
            }
        }
        return selected;
    }

    private double fingerprintScore(List<Fingerprint> left, List<Fingerprint> right) {
        Set<Long> leftSet = left.stream().map(Fingerprint::hash).collect(Collectors.toCollection(LinkedHashSet::new));
        Set<Long> rightSet = right.stream().map(Fingerprint::hash).collect(Collectors.toCollection(LinkedHashSet::new));
        if (leftSet.isEmpty() || rightSet.isEmpty()) {
            return 0D;
        }
        Set<Long> union = new LinkedHashSet<>(leftSet);
        union.addAll(rightSet);
        Set<Long> intersection = new LinkedHashSet<>(leftSet);
        intersection.retainAll(rightSet);
        return round4(intersection.size() * 1D / Math.max(1, union.size()));
    }

    private double lexicalScore(Map<String, Integer> leftFreq,
                                Map<String, Integer> rightFreq,
                                Set<String> suppressedTokens) {
        Map<String, Integer> leftFiltered = filterTokenFreq(leftFreq, suppressedTokens);
        Map<String, Integer> rightFiltered = filterTokenFreq(rightFreq, suppressedTokens);
        if (leftFiltered.isEmpty() || rightFiltered.isEmpty()) {
            return 0D;
        }

        Set<String> vocab = new LinkedHashSet<>();
        vocab.addAll(leftFiltered.keySet());
        vocab.addAll(rightFiltered.keySet());

        int leftTotal = leftFiltered.values().stream().mapToInt(Integer::intValue).sum();
        int rightTotal = rightFiltered.values().stream().mapToInt(Integer::intValue).sum();
        double dot = 0D;
        double leftNorm = 0D;
        double rightNorm = 0D;
        for (String term : vocab) {
            int df = 0;
            if (leftFiltered.containsKey(term)) {
                df++;
            }
            if (rightFiltered.containsKey(term)) {
                df++;
            }
            double idf = Math.log(3D / (df + 1D)) + 1D;
            double leftWeight = (leftFiltered.getOrDefault(term, 0) * 1D / Math.max(1, leftTotal)) * idf;
            double rightWeight = (rightFiltered.getOrDefault(term, 0) * 1D / Math.max(1, rightTotal)) * idf;
            dot += leftWeight * rightWeight;
            leftNorm += leftWeight * leftWeight;
            rightNorm += rightWeight * rightWeight;
        }
        if (leftNorm == 0D || rightNorm == 0D) {
            return 0D;
        }
        return round4(dot / (Math.sqrt(leftNorm) * Math.sqrt(rightNorm)));
    }

    private Map<String, Integer> filterTokenFreq(Map<String, Integer> freq, Set<String> suppressedTokens) {
        Map<String, Integer> filtered = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : freq.entrySet()) {
            if (!suppressedTokens.contains(entry.getKey())) {
                filtered.put(entry.getKey(), entry.getValue());
            }
        }
        return filtered;
    }

    private List<String> topKeywords(NormalizedDocument left, NormalizedDocument right, Set<String> suppressedTokens) {
        Map<String, Integer> leftFiltered = filterTokenFreq(left.tokenFreq(), suppressedTokens);
        Map<String, Integer> rightFiltered = filterTokenFreq(right.tokenFreq(), suppressedTokens);
        return leftFiltered.keySet().stream()
                .filter(rightFiltered::containsKey)
                .sorted(Comparator.comparingInt((String token) -> Math.min(
                        leftFiltered.getOrDefault(token, 0),
                        rightFiltered.getOrDefault(token, 0)
                )).reversed())
                .limit(5)
                .toList();
    }

    private LocalDateTime firstSeenAt(NormalizedDocument doc,
                                      String excerpt,
                                      Map<Long, List<VersionSnapshot>> versionCache) {
        String anchor = normalizeAnchor(excerpt);
        if (anchor.isBlank()) {
            return null;
        }
        List<VersionSnapshot> snapshots = versionCache.computeIfAbsent(doc.submission().getId(), key -> loadVersionSnapshots(doc));
        return snapshots.stream()
                .filter(snapshot -> snapshot.normalizedText().replace(" ", "").contains(anchor))
                .map(VersionSnapshot::createdAt)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private List<VersionSnapshot> loadVersionSnapshots(NormalizedDocument doc) {
        List<VersionSnapshot> snapshots = versionRepo.findBySubmissionIdOrderByVersionNoDesc(doc.submission().getId()).stream()
                .sorted(Comparator.comparing(DocumentVersionEntity::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(version -> new VersionSnapshot(
                        version.getCreatedAt(),
                        normalize(TiptapText.fromJson(snapshotStorage.load(version.getContentRef()))).text()
                ))
                .collect(Collectors.toCollection(ArrayList::new));
        if (snapshots.isEmpty() || !Objects.equals(snapshots.get(snapshots.size() - 1).normalizedText(), doc.normalizedText())) {
            snapshots.add(new VersionSnapshot(doc.content().getUpdatedAt(), doc.normalizedText()));
        }
        return snapshots;
    }

    private double weightedRatio(List<SpanCandidate> spans, java.util.function.ToDoubleFunction<SpanCandidate> getter) {
        int totalShared = spans.stream().mapToInt(SpanCandidate::sharedChars).sum();
        if (totalShared <= 0) {
            return 0D;
        }
        double weighted = 0D;
        for (SpanCandidate span : spans) {
            weighted += getter.applyAsDouble(span) * span.sharedChars();
        }
        return round4(weighted / totalShared);
    }

    private String resolveSeverity(double pairScore) {
        if (pairScore >= 0.85D) {
            return "HIGH";
        }
        if (pairScore >= 0.70D) {
            return "MID";
        }
        return "LOW";
    }

    private List<Shingle> buildShingles(String normalizedText) {
        if (normalizedText == null || normalizedText.length() < SHINGLE_SIZE) {
            return List.of();
        }
        List<Shingle> shingles = new ArrayList<>();
        for (int start = 0; start <= normalizedText.length() - SHINGLE_SIZE; start++) {
            shingles.add(new Shingle(start, fnv1a64(normalizedText.substring(start, start + SHINGLE_SIZE))));
        }
        return shingles;
    }

    private Map<String, Integer> frequency(List<String> tokens) {
        Map<String, Integer> freq = new LinkedHashMap<>();
        for (String token : tokens) {
            freq.merge(token, 1, Integer::sum);
        }
        return freq;
    }

    private List<String> tokenize(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        try {
            JiebaSegmenter segmenter = new JiebaSegmenter();
            List<SegToken> tokens = segmenter.process(text, JiebaSegmenter.SegMode.SEARCH);
            List<String> values = new ArrayList<>();
            for (SegToken token : tokens) {
                String word = token.word == null ? "" : token.word.trim();
                if (word.isBlank()) {
                    continue;
                }
                if (word.length() == 1 && !Character.isLetterOrDigit(word.charAt(0))
                        && Character.UnicodeScript.of(word.charAt(0)) != Character.UnicodeScript.HAN) {
                    continue;
                }
                values.add(word);
            }
            if (!values.isEmpty()) {
                return values;
            }
        } catch (Exception ignored) {
        }

        List<String> fallback = new ArrayList<>();
        StringBuilder latin = new StringBuilder();
        for (char ch : text.toCharArray()) {
            if (Character.isLetterOrDigit(ch)) {
                latin.append(Character.toLowerCase(ch));
                continue;
            }
            if (latin.length() > 0) {
                fallback.add(latin.toString());
                latin.setLength(0);
            }
            if (Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN) {
                fallback.add(String.valueOf(ch));
            }
        }
        if (latin.length() > 0) {
            fallback.add(latin.toString());
        }
        return fallback;
    }

    private NormalizedText normalize(String originalText) {
        if (originalText == null || originalText.isBlank()) {
            return new NormalizedText("", new int[0]);
        }
        StringBuilder builder = new StringBuilder();
        List<Integer> indexMap = new ArrayList<>();
        boolean lastSpace = true;
        for (int index = 0; index < originalText.length(); index++) {
            String normalizedChar = Normalizer.normalize(String.valueOf(originalText.charAt(index)), Normalizer.Form.NFKC)
                    .toLowerCase(Locale.ROOT);
            for (int offset = 0; offset < normalizedChar.length(); offset++) {
                char ch = normalizedChar.charAt(offset);
                if (Character.isWhitespace(ch)) {
                    if (!lastSpace && builder.length() > 0) {
                        builder.append(' ');
                        indexMap.add(index);
                        lastSpace = true;
                    }
                    continue;
                }
                if (!isMeaningfulChar(ch)) {
                    continue;
                }
                builder.append(ch);
                indexMap.add(index);
                lastSpace = false;
            }
        }
        while (builder.length() > 0 && builder.charAt(builder.length() - 1) == ' ') {
            builder.deleteCharAt(builder.length() - 1);
            indexMap.remove(indexMap.size() - 1);
        }
        return new NormalizedText(builder.toString(), indexMap.stream().mapToInt(Integer::intValue).toArray());
    }

    private boolean isMeaningfulChar(char ch) {
        if (Character.isLetterOrDigit(ch)) {
            return true;
        }
        return Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN;
    }

    private int[] expandEqualRegion(String leftText,
                                    String rightText,
                                    int leftStart,
                                    int leftEnd,
                                    int rightStart,
                                    int rightEnd) {
        int nextLeftStart = leftStart;
        int nextRightStart = rightStart;
        int nextLeftEnd = leftEnd;
        int nextRightEnd = rightEnd;
        while (nextLeftStart > 0 && nextRightStart > 0
                && leftText.charAt(nextLeftStart - 1) == rightText.charAt(nextRightStart - 1)) {
            nextLeftStart--;
            nextRightStart--;
        }
        while (nextLeftEnd < leftText.length() && nextRightEnd < rightText.length()
                && leftText.charAt(nextLeftEnd) == rightText.charAt(nextRightEnd)) {
            nextLeftEnd++;
            nextRightEnd++;
        }
        return new int[]{nextLeftStart, nextLeftEnd, nextRightStart, nextRightEnd};
    }

    private OriginalSpan originalSpan(NormalizedDocument doc, int normStart, int normEnd) {
        if (doc.originalIndexMap().length == 0 || normEnd <= normStart) {
            return new OriginalSpan(0, 0);
        }
        int safeStart = Math.max(0, Math.min(normStart, doc.originalIndexMap().length - 1));
        int safeEndIndex = Math.max(safeStart, Math.min(normEnd - 1, doc.originalIndexMap().length - 1));
        int start = doc.originalIndexMap()[safeStart];
        int end = Math.min(doc.originalText().length(), doc.originalIndexMap()[safeEndIndex] + 1);
        return new OriginalSpan(start, Math.max(start, end));
    }

    private double overlapRatio(List<SourceLinkEntity> links, int start, int end, String sourceType) {
        return SourceLinkCoverage.coverageRatio(
                links,
                start,
                end,
                link -> sourceType == null || sourceType.equalsIgnoreCase(safe(link.getSourceType()))
        );
    }

    private boolean declaredAi(DeclarationEntity declaration) {
        return declaration != null && declaration.getUsedAi() != null && declaration.getUsedAi() == 1;
    }

    private String excerpt(String text, int start, int end) {
        int safeStart = Math.max(0, Math.min(start, text.length()));
        int safeEnd = Math.max(safeStart, Math.min(end, text.length()));
        String value = text.substring(safeStart, safeEnd).trim();
        return value.length() <= 220 ? value : value.substring(0, 220);
    }

    private String normalizeAnchor(String text) {
        String normalized = normalize(text).text().replace(" ", "");
        if (normalized.length() <= 24) {
            return normalized;
        }
        return normalized.substring(0, 24);
    }

    private Map<Long, TaskEntity> accessibleTasks(Long teacherId, Long courseIdFilter, Long taskIdFilter) {
        List<CourseEntity> teacherCourses = courseService.listTeacherCourses(teacherId);
        Set<Long> teacherCourseIds = teacherCourses.stream()
                .map(CourseEntity::getId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (courseIdFilter != null && !teacherCourseIds.contains(courseIdFilter)) {
            return Map.of();
        }

        Map<Long, TaskEntity> tasks = new LinkedHashMap<>();
        if (!teacherCourseIds.isEmpty()) {
            for (TaskEntity task : taskRepo.findByCourseIdIn(new ArrayList<>(teacherCourseIds))) {
                tasks.put(task.getId(), task);
            }
        }
        for (TaskEntity task : taskRepo.findByOwnerId(teacherId)) {
            tasks.put(task.getId(), task);
        }
        return tasks.entrySet().stream()
                .filter(entry -> courseIdFilter == null || Objects.equals(entry.getValue().getCourseId(), courseIdFilter))
                .filter(entry -> taskIdFilter == null || Objects.equals(entry.getKey(), taskIdFilter))
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        Map.Entry::getValue,
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    private Map<Long, List<TaskSimilaritySpanEntity>> loadSpansByPair(List<Long> pairIds) {
        if (pairIds == null || pairIds.isEmpty()) {
            return Map.of();
        }
        return spanRepo.findByPairIdIn(pairIds).stream()
                .sorted(Comparator.comparing(TaskSimilaritySpanEntity::getPairId).thenComparing(TaskSimilaritySpanEntity::getRankNo))
                .collect(Collectors.groupingBy(TaskSimilaritySpanEntity::getPairId, LinkedHashMap::new, Collectors.toList()));
    }

    private Map<Long, String> userNamesForPairs(List<TaskSimilarityPairEntity> pairs) {
        Set<Long> userIds = new LinkedHashSet<>();
        for (TaskSimilarityPairEntity pair : pairs) {
            if (pair.getLeftStudentId() != null) {
                userIds.add(pair.getLeftStudentId());
            }
            if (pair.getRightStudentId() != null) {
                userIds.add(pair.getRightStudentId());
            }
        }
        return userRepo.findAllById(userIds).stream()
                .collect(Collectors.toMap(UserEntity::getId, UserEntity::getName, (left, right) -> left, LinkedHashMap::new));
    }

    private Map<String, Object> parseEvidence(String evidenceJson) {
        if (evidenceJson == null || evidenceJson.isBlank()) {
            return Map.of();
        }
        try {
            return Json.from(evidenceJson, MAP_REF);
        } catch (Exception e) {
            return Map.of();
        }
    }

    private <T> TeacherSubmissionSummaryService.PageResult<T> paginate(List<T> rows, int page, int size) {
        int safePage = Math.max(page, 1);
        int safeSize = size > 0 ? size : 20;
        int from = Math.min((safePage - 1) * safeSize, rows.size());
        int to = Math.min(from + safeSize, rows.size());
        return new TeacherSubmissionSummaryService.PageResult<>(rows.subList(from, to), rows.size(), safePage, safeSize);
    }

    private BigDecimal decimalOf(double value) {
        return BigDecimal.valueOf(round4(value));
    }

    private int percent(BigDecimal value) {
        return value == null ? 0 : (int) Math.round(value.doubleValue() * 100D);
    }

    private int safe(Integer value) {
        return value == null ? 0 : value;
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private double decimal(BigDecimal value) {
        return value == null ? 0D : value.doubleValue();
    }

    private double round4(double value) {
        return Math.round(value * 10000D) / 10000D;
    }

    private double clamp01(double value) {
        return Math.max(0D, Math.min(1D, value));
    }

    private long fnv1a64(String value) {
        long hash = 0xcbf29ce484222325L;
        for (int index = 0; index < value.length(); index++) {
            hash ^= value.charAt(index);
            hash *= 0x100000001b3L;
        }
        return hash;
    }
}
