package com.jixue.backend.student;

import com.jixue.backend.common.BizException;
import com.jixue.backend.common.Json;
import com.jixue.backend.course.CourseService;
import com.jixue.backend.domain.KbChunkEntity;
import com.jixue.backend.domain.KbDocEntity;
import com.jixue.backend.domain.SearchLogEntity;
import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.domain.TaskEntity;
import com.jixue.backend.repo.Repos.KbChunkRepo;
import com.jixue.backend.repo.Repos.KbDocRepo;
import com.jixue.backend.repo.Repos.SearchLogRepo;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import com.jixue.backend.repo.Repos.TaskRepo;
import com.jixue.backend.security.CurrentUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class SearchService {

    public record SearchReq(String submissionId, String keyword, Integer page, Integer size) {}
    public record Hit(String docId, String title, String snippet, double score) {}
    public record SearchResp(List<Hit> records, long total) {}

    private final KbChunkRepo chunkRepo;
    private final KbDocRepo docRepo;
    private final SearchLogRepo logRepo;
    private final SubmissionRepo submissionRepo;
    private final TaskRepo taskRepo;
    private final CourseService courseService;
    private final SubmissionService submissionService;

    public SearchService(KbChunkRepo chunkRepo,
                         KbDocRepo docRepo,
                         SearchLogRepo logRepo,
                         SubmissionRepo submissionRepo,
                         TaskRepo taskRepo,
                         CourseService courseService, SubmissionService submissionService) {
        this.chunkRepo = chunkRepo;
        this.docRepo = docRepo;
        this.logRepo = logRepo;
        this.submissionRepo = submissionRepo;
        this.taskRepo = taskRepo;
        this.courseService = courseService;
        this.submissionService = submissionService;
    }

    @Transactional
    public SearchResp search(SearchReq req) {
        requireWritable(req.submissionId());
        String keyword = req.keyword() == null ? "" : req.keyword().trim();
        Long courseId = resolveCourseId(req.submissionId());
        if (keyword.isEmpty() || courseId == null) {
            logSearch(req.submissionId(), keyword, List.of());
            return new SearchResp(List.of(), 0);
        }

        List<KbDocEntity> docs = docRepo.findByCourseId(courseId);
        if (docs.isEmpty()) {
            logSearch(req.submissionId(), keyword, List.of());
            return new SearchResp(List.of(), 0);
        }

        Map<Long, KbDocEntity> docCache = docs.stream()
                .collect(Collectors.toMap(KbDocEntity::getId, doc -> doc));
        List<Long> docIds = docs.stream().map(KbDocEntity::getId).toList();
        String lowerKeyword = keyword.toLowerCase(Locale.ROOT);

        List<KbChunkEntity> chunks = chunkRepo.findByDocIdIn(docIds).stream()
                .filter(chunk -> {
                    String text = chunk.getText() == null ? "" : chunk.getText();
                    return text.toLowerCase(Locale.ROOT).contains(lowerKeyword);
                })
                .sorted(Comparator.comparing(KbChunkEntity::getChunkNo, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        List<Hit> hits = new ArrayList<>();
        for (KbChunkEntity chunk : chunks) {
            KbDocEntity doc = docCache.get(chunk.getDocId());
            if (doc == null) {
                continue;
            }
            String text = chunk.getText() == null ? "" : chunk.getText();
            String lowerText = text.toLowerCase(Locale.ROOT);
            int index = lowerText.indexOf(lowerKeyword);
            String snippet = index < 0
                    ? (text.length() > 120 ? text.substring(0, 120) : text)
                    : text.substring(Math.max(0, index - 50), Math.min(text.length(), index + keyword.length() + 50));
            int chunkNo = chunk.getChunkNo() == null ? 0 : chunk.getChunkNo();
            double score = 1.0 / (1 + chunkNo);
            hits.add(new Hit(String.valueOf(doc.getId()), doc.getTitle(), snippet, score));
        }
        hits.sort(Comparator.comparingDouble(Hit::score).reversed());

        logSearch(req.submissionId(), keyword, hits);
        return new SearchResp(hits, hits.size());
    }

    public Map<String, Object> getDoc(Long docId, String submissionId) {
        Long courseId = resolveCourseId(submissionId);
        if (courseId == null) {
            throw BizException.forbidden("The current task is not bound to a course");
        }
        KbDocEntity doc = docRepo.findByIdAndCourseId(docId, courseId)
                .orElseThrow(() -> BizException.notFound("Document not found in this course"));
        List<KbChunkEntity> chunks = chunkRepo.findByDocId(docId).stream()
                .sorted(Comparator.comparing(KbChunkEntity::getChunkNo, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        String body = chunks.stream()
                .map(chunk -> chunk.getText() == null ? "" : chunk.getText())
                .collect(Collectors.joining("\n\n"));
        return Map.of(
                "docId", String.valueOf(docId),
                "title", doc.getTitle() == null ? "" : doc.getTitle(),
                "body", body
        );
    }

    @Transactional
    public void logClick(String submissionId, String keyword, String docId) {
        SubmissionEntity submission = requireWritable(submissionId);
        Long courseId = resolveCourseId(submissionId);
        Long did;
        try { did = Long.valueOf(docId); }
        catch (RuntimeException e) { throw BizException.invalidParam("docId is required"); }
        if (courseId == null || docRepo.findByIdAndCourseId(did, courseId).isEmpty()) {
            throw BizException.forbidden("无权访问此课程资料");
        }
        SearchLogEntity log = new SearchLogEntity();
        log.setSubmissionId(submission.getId());
        log.setClickedDocId(did);
        log.setKeyword(keyword);
        log.setTs(LocalDateTime.now());
        logRepo.save(log);
    }

    private void logSearch(String submissionId, String keyword, List<Hit> hits) {
        SearchLogEntity log = new SearchLogEntity();
        try {
            log.setSubmissionId(Long.parseLong(submissionId));
        } catch (Exception ignored) {
        }
        log.setKeyword(keyword);
        log.setResultDocIdsJson(Json.toStr(hits.stream().map(Hit::docId).distinct().collect(Collectors.toList())));
        log.setTs(LocalDateTime.now());
        logRepo.save(log);
    }

    private SubmissionEntity requireWritable(String id) {
        Long sid;
        try { sid = Long.valueOf(id); }
        catch (RuntimeException e) { throw BizException.invalidParam("submissionId is required"); }
        return submissionService.requireWritableOwnForUpdate(sid);
    }

    private Long resolveCourseId(String submissionId) {
        Long sid;
        try {
            sid = Long.parseLong(submissionId);
        } catch (Exception e) {
            throw BizException.invalidParam("submissionId is required");
        }

        SubmissionEntity submission = submissionRepo.findById(sid)
                .orElseThrow(() -> BizException.notFound("Submission not found"));
        if (CurrentUser.isStudent() && !Objects.equals(submission.getStudentId(), CurrentUser.id())) {
            throw BizException.forbidden("You do not have access to this submission");
        }

        TaskEntity task = taskRepo.findById(submission.getTaskId())
                .orElseThrow(() -> BizException.notFound("Task not found"));
        Long courseId = task.getCourseId();
        if (courseId != null && CurrentUser.isStudent()) {
            courseService.requireStudentMember(courseId, CurrentUser.id());
        }
        return courseId;
    }
}
