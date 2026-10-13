package com.jixue.backend.student;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.stream.Stream;

@Component
public class SnapshotStorage {
    private final Path root;

    public SnapshotStorage(@Value("${jixue.storage.snapshot-dir}") String rootPath) {
        this.root = Paths.get(rootPath);
        try { Files.createDirectories(root); } catch (IOException e) { throw new RuntimeException(e); }
    }

    public String save(Long submissionId, int versionNo, String contentJson) {
        try {
            Path dir = root.resolve(String.valueOf(submissionId));
            Files.createDirectories(dir);
            Path file = dir.resolve(versionNo + ".json");
            Files.writeString(file, contentJson == null ? "{}" : contentJson, StandardCharsets.UTF_8);
            return "snapshots/" + submissionId + "/" + versionNo + ".json";
        } catch (IOException e) { throw new RuntimeException(e); }
    }

    public String load(String contentRef) {
        try {
            Path p = root.resolveSibling(contentRef);
            if (!Files.exists(p)) p = root.resolve(contentRef.replace("snapshots/", ""));
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new RuntimeException("Failed to load snapshot: " + contentRef, e);
        }
    }

    public void deleteSubmission(Long submissionId) {
        Path submissionDir = root.resolve(String.valueOf(submissionId)).normalize();
        if (!submissionDir.startsWith(root.normalize()) || !Files.exists(submissionDir)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(submissionDir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }
}
