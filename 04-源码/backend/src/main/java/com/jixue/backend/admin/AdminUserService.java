package com.jixue.backend.admin;

import com.jixue.backend.common.BizException;
import com.jixue.backend.domain.*;
import com.jixue.backend.repo.Repos.*;
import com.jixue.backend.student.SnapshotStorage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Service
public class AdminUserService {

    private final UserRepo userRepo;
    private final CourseRepo courseRepo;
    private final CourseMemberRepo courseMemberRepo;
    private final SubmissionRepo submissionRepo;
    private final DocumentContentRepo contentRepo;
    private final DocumentVersionRepo versionRepo;
    private final EditEventRepo eventRepo;
    private final AiCallLogRepo aiLogRepo;
    private final CopyPasteLogRepo copyPasteLogRepo;
    private final SearchLogRepo searchLogRepo;
    private final SourceLinkRepo sourceLinkRepo;
    private final DeclarationRepo declarationRepo;
    private final ReflectionRepo reflectionRepo;
    private final RiskSegmentRepo riskSegmentRepo;
    private final RiskTagRepo riskTagRepo;
    private final ValidationTaskRepo validationTaskRepo;
    private final ValidationAnswerRepo validationAnswerRepo;
    private final ReviewLogRepo reviewLogRepo;
    private final KbDocRepo kbDocRepo;
    private final KbChunkRepo kbChunkRepo;
    private final TaskSimilarityPairRepo similarityPairRepo;
    private final TaskSimilaritySpanRepo similaritySpanRepo;
    private final TaskSimilarityReviewLogRepo similarityReviewLogRepo;
    private final TaskRepo taskRepo;
    private final SnapshotStorage snapshotStorage;
    private final Path kbRoot;

    public AdminUserService(UserRepo userRepo,
                            CourseRepo courseRepo,
                            CourseMemberRepo courseMemberRepo,
                            SubmissionRepo submissionRepo,
                            DocumentContentRepo contentRepo,
                            DocumentVersionRepo versionRepo,
                            EditEventRepo eventRepo,
                            AiCallLogRepo aiLogRepo,
                            CopyPasteLogRepo copyPasteLogRepo,
                            SearchLogRepo searchLogRepo,
                            SourceLinkRepo sourceLinkRepo,
                            DeclarationRepo declarationRepo,
                            ReflectionRepo reflectionRepo,
                            RiskSegmentRepo riskSegmentRepo,
                            RiskTagRepo riskTagRepo,
                            ValidationTaskRepo validationTaskRepo,
                            ValidationAnswerRepo validationAnswerRepo,
                            ReviewLogRepo reviewLogRepo,
                            KbDocRepo kbDocRepo,
                            KbChunkRepo kbChunkRepo,
                            TaskSimilarityPairRepo similarityPairRepo,
                            TaskSimilaritySpanRepo similaritySpanRepo,
                            TaskSimilarityReviewLogRepo similarityReviewLogRepo,
                            TaskRepo taskRepo,
                            SnapshotStorage snapshotStorage,
                            @Value("${jixue.storage.kb-dir}") String kbDir) {
        this.userRepo = userRepo;
        this.courseRepo = courseRepo;
        this.courseMemberRepo = courseMemberRepo;
        this.submissionRepo = submissionRepo;
        this.contentRepo = contentRepo;
        this.versionRepo = versionRepo;
        this.eventRepo = eventRepo;
        this.aiLogRepo = aiLogRepo;
        this.copyPasteLogRepo = copyPasteLogRepo;
        this.searchLogRepo = searchLogRepo;
        this.sourceLinkRepo = sourceLinkRepo;
        this.declarationRepo = declarationRepo;
        this.reflectionRepo = reflectionRepo;
        this.riskSegmentRepo = riskSegmentRepo;
        this.riskTagRepo = riskTagRepo;
        this.validationTaskRepo = validationTaskRepo;
        this.validationAnswerRepo = validationAnswerRepo;
        this.reviewLogRepo = reviewLogRepo;
        this.kbDocRepo = kbDocRepo;
        this.kbChunkRepo = kbChunkRepo;
        this.similarityPairRepo = similarityPairRepo;
        this.similaritySpanRepo = similaritySpanRepo;
        this.similarityReviewLogRepo = similarityReviewLogRepo;
        this.taskRepo = taskRepo;
        this.snapshotStorage = snapshotStorage;
        this.kbRoot = Paths.get(kbDir).normalize();
    }

    @Transactional
    public void deleteUser(Long userId) {
        UserEntity user = userRepo.findByIdForUpdate(userId)
                .orElseThrow(() -> BizException.notFound("User not found"));
        String role = user.getRole() == null ? "" : user.getRole().trim().toUpperCase(Locale.ROOT);
        if (!List.of("TEACHER", "STUDENT").contains(role)) {
            throw BizException.invalidParam("Only teacher and student accounts can be deleted here");
        }

        if ("TEACHER".equals(role)) {
            deleteTeacher(user);
            return;
        }
        deleteStudent(user);
    }

    private void deleteTeacher(UserEntity teacher) {
        List<CourseEntity> assignedCourses = courseRepo.findByTeacherId(teacher.getId());
        if (!assignedCourses.isEmpty()) {
            throw BizException.invalidParam("Teacher is still assigned to courses. Please reassign courses before deleting.");
        }

        cleanupCourseMembership(teacher.getId());
        deleteOwnedKbDocs(teacher.getId(), false);
        similarityReviewLogRepo.anonymizeTeacher(teacher.getId());
        userRepo.delete(teacher);
    }

    private void deleteStudent(UserEntity student) {
        // The user lock also serializes startTask; no new submission can appear after this enumeration.
        submissionRepo.findTaskIdsByStudentId(student.getId()).stream().sorted()
                .forEach(taskRepo::findByIdForUpdate);
        List<SubmissionEntity> lockedSubmissions = submissionRepo.findIdsByStudentId(student.getId()).stream().sorted()
                .map(id -> submissionRepo.findByIdForUpdate(id).orElse(null))
                .filter(Objects::nonNull).toList();
        cleanupCourseMembership(student.getId());
        deleteOwnedKbDocs(student.getId(), true);
        for (SubmissionEntity submission : lockedSubmissions) {
            deleteSubmission(submission);
        }
        userRepo.delete(student);
    }

    private void cleanupCourseMembership(Long userId) {
        List<CourseMemberEntity> memberships = courseMemberRepo.findByUserId(userId);
        if (!memberships.isEmpty()) {
            courseMemberRepo.deleteAll(memberships);
        }
    }

    private void deleteOwnedKbDocs(Long ownerId, boolean deleteCourseBoundDocs) {
        for (KbDocEntity doc : kbDocRepo.findByOwnerId(ownerId)) {
            if (!deleteCourseBoundDocs && doc.getCourseId() != null) {
                continue;
            }
            deleteKbDoc(doc);
        }
    }

    private void deleteSubmission(SubmissionEntity submission) {
        Long submissionId = submission.getId();
        deleteAll(similarityReviewLogRepo.findBySubmissionId(submissionId), similarityReviewLogRepo::deleteAll);
        deleteSimilarityPairs(submissionId);

        List<ReviewLogEntity> reviewLogs = reviewLogRepo.findBySubmissionIdOrderByCreatedAtAsc(submissionId);
        if (!reviewLogs.isEmpty()) {
            reviewLogRepo.deleteAll(reviewLogs);
        }

        List<ValidationTaskEntity> validationTasks = validationTaskRepo.findBySubmissionId(submissionId);
        if (!validationTasks.isEmpty()) {
            List<Long> validationTaskIds = validationTasks.stream()
                    .map(ValidationTaskEntity::getId)
                    .filter(Objects::nonNull)
                    .toList();
            if (!validationTaskIds.isEmpty()) {
                List<ValidationAnswerEntity> answers = validationAnswerRepo.findByTaskIdIn(validationTaskIds);
                if (!answers.isEmpty()) {
                    validationAnswerRepo.deleteAll(answers);
                }
            }
            validationTaskRepo.deleteAll(validationTasks);
        }

        List<RiskSegmentEntity> riskSegments = riskSegmentRepo.findBySubmissionId(submissionId);
        if (!riskSegments.isEmpty()) {
            List<Long> segmentIds = riskSegments.stream()
                    .map(RiskSegmentEntity::getId)
                    .filter(Objects::nonNull)
                    .toList();
            if (!segmentIds.isEmpty()) {
                riskTagRepo.deleteBySegmentIdIn(segmentIds);
            }
            riskSegmentRepo.deleteAll(riskSegments);
        }

        declarationRepo.findBySubmissionId(submissionId).ifPresent(declarationRepo::delete);
        reflectionRepo.findBySubmissionId(submissionId).ifPresent(reflectionRepo::delete);

        deleteAll(sourceLinkRepo.findBySubmissionId(submissionId), items -> sourceLinkRepo.deleteAll(items));
        deleteAll(searchLogRepo.findBySubmissionIdOrderByTsAsc(submissionId), items -> searchLogRepo.deleteAll(items));
        deleteAll(copyPasteLogRepo.findBySubmissionIdOrderByTsAsc(submissionId), items -> copyPasteLogRepo.deleteAll(items));
        deleteAll(aiLogRepo.findBySubmissionIdOrderByStartedAtAsc(submissionId), items -> aiLogRepo.deleteAll(items));
        deleteAll(eventRepo.findBySubmissionIdOrderByServerTsAsc(submissionId), items -> eventRepo.deleteAll(items));
        deleteAll(versionRepo.findBySubmissionIdOrderByVersionNoDesc(submissionId), items -> versionRepo.deleteAll(items));

        contentRepo.findById(submissionId).ifPresent(contentRepo::delete);
        afterCommit(() -> snapshotStorage.deleteSubmission(submissionId));
        submissionRepo.delete(submission);
    }

    private void deleteSimilarityPairs(Long submissionId) {
        List<TaskSimilarityPairEntity> pairs = similarityPairRepo.findBySubmissionId(submissionId);
        if (pairs.isEmpty()) {
            return;
        }
        List<Long> pairIds = pairs.stream()
                .map(TaskSimilarityPairEntity::getId)
                .filter(Objects::nonNull)
                .toList();
        if (!pairIds.isEmpty()) {
            similaritySpanRepo.deleteByPairIdIn(pairIds);
        }
        similarityPairRepo.deleteAll(pairs);
    }

    private void deleteKbDoc(KbDocEntity doc) {
        deleteAll(kbChunkRepo.findByDocId(doc.getId()), items -> kbChunkRepo.deleteAll(items));
        afterCommit(() -> deleteKbFile(doc));
        kbDocRepo.delete(doc);
    }

    private void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    private void deleteKbFile(KbDocEntity doc) {
        Path path = resolveKbPath(doc);
        if (!path.startsWith(kbRoot)) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
        }
    }

    private Path resolveKbPath(KbDocEntity doc) {
        String filePath = doc.getFilePath();
        if (filePath != null && !filePath.isBlank()) {
            String relative = filePath.replace('\\', '/');
            if (relative.startsWith("kb/")) {
                relative = relative.substring(3);
            }
            return kbRoot.resolve(relative).normalize();
        }
        return kbRoot.resolve(doc.getId() + ".txt").normalize();
    }

    private <T> void deleteAll(List<T> items, java.util.function.Consumer<List<T>> deleter) {
        if (items != null && !items.isEmpty()) {
            deleter.accept(items);
        }
    }
}
