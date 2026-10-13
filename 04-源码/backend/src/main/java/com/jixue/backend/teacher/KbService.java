package com.jixue.backend.teacher;

import com.fasterxml.jackson.core.type.TypeReference;
import com.jixue.backend.common.BizException;
import com.jixue.backend.common.Json;
import com.jixue.backend.domain.KbChunkEntity;
import com.jixue.backend.domain.KbDocEntity;
import com.jixue.backend.repo.Repos.KbChunkRepo;
import com.jixue.backend.repo.Repos.KbDocRepo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

@Service
public class KbService {

    private final KbDocRepo docRepo;
    private final KbChunkRepo chunkRepo;
    private final Path root;

    public KbService(KbDocRepo docRepo, KbChunkRepo chunkRepo,
                     @Value("${jixue.storage.kb-dir}") String kbDir) {
        this.docRepo = docRepo;
        this.chunkRepo = chunkRepo;
        this.root = Paths.get(kbDir);
        try {
            Files.createDirectories(this.root);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public List<Map<String, Object>> list(Long ownerId) {
        return docRepo.findByOwnerId(ownerId).stream()
                .sorted(Comparator.comparing(KbDocEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(this::toDocRow)
                .toList();
    }

    public List<Map<String, Object>> listByCourse(Long courseId) {
        return docRepo.findByCourseId(courseId).stream()
                .sorted(Comparator.comparing(KbDocEntity::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(this::toDocRow)
                .toList();
    }

    @Transactional
    public Map<String, Object> upload(MultipartFile file, String title, Long ownerId) {
        return saveDoc(file, title, ownerId, null);
    }

    @Transactional
    public Map<String, Object> uploadToCourse(MultipartFile file, String title, Long ownerId, Long courseId) {
        return saveDoc(file, title, ownerId, courseId);
    }

    @Transactional
    public void delete(Long id, Long ownerId) {
        KbDocEntity doc = docRepo.findById(id).orElseThrow(() -> BizException.notFound("Document not found"));
        if (!Objects.equals(doc.getOwnerId(), ownerId)) {
            throw BizException.forbidden("You can only delete your own uploads");
        }
        deleteDoc(doc);
    }

    @Transactional
    public void deleteFromCourse(Long docId, Long courseId, Long actorId) {
        KbDocEntity doc = docRepo.findByIdAndCourseId(docId, courseId)
                .orElseThrow(() -> BizException.notFound("Course document not found"));
        deleteDoc(doc);
    }

    @Transactional
    public void tag(Long id, Long ownerId, List<String> tags) {
        KbDocEntity doc = docRepo.findById(id).orElseThrow(() -> BizException.notFound("Document not found"));
        if (!Objects.equals(doc.getOwnerId(), ownerId)) {
            throw BizException.forbidden("You can only update your own uploads");
        }
        doc.setTagsJson(Json.toStr(tags == null ? List.of() : tags));
        docRepo.save(doc);
    }

    private Map<String, Object> saveDoc(MultipartFile file, String title, Long ownerId, Long courseId) {
        validateUpload(file);
        try {
            String text = new String(file.getBytes(), StandardCharsets.UTF_8);
            String originalFilename = file.getOriginalFilename();
            String resolvedTitle = title != null && !title.isBlank()
                    ? title.trim()
                    : (originalFilename != null && !originalFilename.isBlank() ? originalFilename : "Untitled TXT");
            KbDocEntity doc = new KbDocEntity();
            doc.setOwnerId(ownerId);
            doc.setCourseId(courseId);
            doc.setTitle(resolvedTitle);
            doc.setCharCount(text.length());
            doc.setTagsJson("[]");
            doc = docRepo.save(doc);

            Path filePath = root.resolve(doc.getId() + ".txt");
            Files.writeString(filePath, text, StandardCharsets.UTF_8);
            doc.setFilePath("kb/" + doc.getId() + ".txt");
            doc = docRepo.save(doc);

            saveChunks(doc.getId(), text);
            return toDocRow(doc);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private void validateUpload(MultipartFile file) {
        if (file == null) {
            throw BizException.invalidParam("File is missing");
        }
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || originalFilename.isBlank()) {
            throw BizException.invalidParam("Please choose a TXT file");
        }
        if (file.getSize() > 5L * 1024 * 1024) {
            throw BizException.invalidParam("File size cannot exceed 5MB");
        }
        String contentType = file.getContentType();
        String name = originalFilename.toLowerCase(Locale.ROOT);
        boolean allowedContentType = contentType == null
                || contentType.startsWith("text/plain")
                || contentType.equals("application/octet-stream");
        if (!allowedContentType || !name.endsWith(".txt")) {
            throw BizException.invalidParam("Only TXT files are supported");
        }
    }

    private void saveChunks(Long docId, String text) {
        String[] paragraphs = text.split("\\R\\s*\\R");
        int chunkNo = 0;
        for (String paragraph : paragraphs) {
            String content = paragraph == null ? "" : paragraph.strip();
            if (content.isEmpty()) {
                continue;
            }
            for (int i = 0; i < content.length(); i += 1000) {
                KbChunkEntity chunk = new KbChunkEntity();
                chunk.setDocId(docId);
                chunk.setChunkNo(chunkNo++);
                chunk.setText(content.substring(i, Math.min(content.length(), i + 1000)));
                chunkRepo.save(chunk);
            }
        }
        if (chunkNo == 0) {
            KbChunkEntity chunk = new KbChunkEntity();
            chunk.setDocId(docId);
            chunk.setChunkNo(0);
            chunk.setText("");
            chunkRepo.save(chunk);
        }
    }

    private void deleteDoc(KbDocEntity doc) {
        chunkRepo.findByDocId(doc.getId()).forEach(chunkRepo::delete);
        try {
            Files.deleteIfExists(root.resolve(doc.getId() + ".txt"));
        } catch (IOException ignored) {
        }
        docRepo.delete(doc);
    }

    private Map<String, Object> toDocRow(KbDocEntity doc) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", String.valueOf(doc.getId()));
        row.put("title", doc.getTitle() == null ? "" : doc.getTitle());
        row.put("charCount", doc.getCharCount());
        row.put("uploadedAt", doc.getCreatedAt() == null ? null : doc.getCreatedAt().toString());
        row.put("tags", Optional.ofNullable(Json.from(doc.getTagsJson(), new TypeReference<List<String>>(){})).orElse(List.of()));
        row.put("ownerId", doc.getOwnerId() == null ? null : String.valueOf(doc.getOwnerId()));
        row.put("courseId", doc.getCourseId() == null ? null : String.valueOf(doc.getCourseId()));
        return row;
    }
}
