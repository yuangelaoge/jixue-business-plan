package com.jixue.backend.repo;

import com.jixue.backend.domain.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** All JPA repositories in a single file for compactness. */
public class Repos {

    @Repository
    public interface UserRepo extends JpaRepository<UserEntity, Long> {
        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select u from UserEntity u where u.id = :id")
        Optional<UserEntity> findByIdForUpdate(@Param("id") Long id);
        Optional<UserEntity> findByAccount(String account);
        List<UserEntity> findByRole(String role);
    }

    @Repository
    public interface CourseRepo extends JpaRepository<CourseEntity, Long> {
        List<CourseEntity> findByTeacherId(Long teacherId);
    }

    @Repository
    public interface CourseMemberRepo extends JpaRepository<CourseMemberEntity, Long> {
        List<CourseMemberEntity> findByCourseId(Long courseId);
        List<CourseMemberEntity> findByUserId(Long userId);
        Optional<CourseMemberEntity> findByCourseIdAndUserId(Long courseId, Long userId);
        long countByCourseId(Long courseId);
    }

    @Repository
    public interface TaskRepo extends JpaRepository<TaskEntity, Long> {
        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select t from TaskEntity t where t.id = :id")
        Optional<TaskEntity> findByIdForUpdate(@Param("id") Long id);
        List<TaskEntity> findByOwnerId(Long ownerId);
        Page<TaskEntity> findByOwnerId(Long ownerId, Pageable pageable);
        List<TaskEntity> findByCourseId(Long courseId);
        List<TaskEntity> findByCourseIdIn(List<Long> courseIds);
    }

    @Repository
    public interface SubmissionRepo extends JpaRepository<SubmissionEntity, Long> {
        @Query("select s.taskId from SubmissionEntity s where s.id = :id")
        Optional<Long> findTaskIdById(@Param("id") Long id);
        boolean existsByTaskIdAndSubmittedAtIsNotNull(Long taskId);
        @Query("select distinct s.taskId from SubmissionEntity s where s.studentId = :id order by s.taskId")
        List<Long> findTaskIdsByStudentId(@Param("id") Long id);
        @Query("select s.id from SubmissionEntity s where s.studentId = :id order by s.id")
        List<Long> findIdsByStudentId(@Param("id") Long id);
        @Lock(LockModeType.PESSIMISTIC_WRITE)
        @Query("select s from SubmissionEntity s where s.id = :id")
        Optional<SubmissionEntity> findByIdForUpdate(@Param("id") Long id);

        @Query("select s.id from SubmissionEntity s where s.taskId = :taskId "
                + "and s.state in ('SUBMITTED', 'VALIDATION_REQUIRED', 'UNDER_REVIEW', 'PASSED') order by s.id")
        List<Long> findIdsByTaskId(@Param("taskId") Long taskId);

        @Query("""
                select s from SubmissionEntity s
                where s.state in ('SUBMITTED', 'UNDER_REVIEW', 'VALIDATION_REQUIRED')
                and (
                    s.analyzeStatus = 'PENDING'
                    or (s.analyzeStatus is null and s.state = 'SUBMITTED')
                    or (s.analyzeStatus = 'FAILED' and coalesce(s.analyzeAttempt, 0) < 3
                        and coalesce(s.analyzeHeartbeatAt, s.updatedAt, s.submittedAt) <= :retryBefore)
                    or (s.analyzeStatus = 'RUNNING'
                        and coalesce(s.analyzeHeartbeatAt, s.updatedAt, s.submittedAt) <= :leaseBefore)
                )
                order by s.id
                """)
        List<SubmissionEntity> findAnalysisRecoveryCandidates(@Param("retryBefore") LocalDateTime retryBefore,
                                                              @Param("leaseBefore") LocalDateTime leaseBefore,
                                                              Pageable pageable);
        Optional<SubmissionEntity> findByTaskIdAndStudentId(Long taskId, Long studentId);
        List<SubmissionEntity> findByStudentId(Long studentId);
        Page<SubmissionEntity> findByTaskId(Long taskId, Pageable pageable);
        List<SubmissionEntity> findByTaskIdIn(List<Long> taskIds);
    }

    @Repository
    public interface DocumentContentRepo extends JpaRepository<DocumentContentEntity, Long> {
        @Modifying(clearAutomatically = true, flushAutomatically = true)
        @Query("update DocumentContentEntity d set d.contentJson=:cj, d.contentText=:ct, d.wordCount=:wc, d.version=d.version+1, d.updatedAt=CURRENT_TIMESTAMP " +
               "where d.submissionId=:sid and d.version=:cv")
        int casUpdate(@Param("sid") Long sid, @Param("cv") int currentVersion,
                      @Param("cj") String contentJson, @Param("ct") String contentText, @Param("wc") int wordCount);
    }

    @Repository
    public interface DocumentVersionRepo extends JpaRepository<DocumentVersionEntity, Long> {
        List<DocumentVersionEntity> findBySubmissionIdOrderByVersionNoDesc(Long submissionId);
        Optional<DocumentVersionEntity> findTopBySubmissionIdOrderByVersionNoDesc(Long submissionId);
    }

    @Repository
    public interface EditEventRepo extends JpaRepository<EditEventEntity, Long> {
        Optional<EditEventEntity> findByClientEventId(String clientEventId);
        Page<EditEventEntity> findBySubmissionIdOrderByServerTsAsc(Long submissionId, Pageable pageable);
        List<EditEventEntity> findBySubmissionIdOrderByServerTsAsc(Long submissionId);
        List<EditEventEntity> findBySubmissionIdAndTypeInOrderByServerTsAsc(Long submissionId, List<String> types);
    }

    @Repository
    public interface AiCallLogRepo extends JpaRepository<AiCallLogEntity, Long> {
        List<AiCallLogEntity> findBySubmissionIdOrderByStartedAtAsc(Long submissionId);
        @Query("select a from AiCallLogEntity a where a.submissionId = :id and coalesce(a.internal, 0) = 0 and a.status = 'RUNNING'")
        List<AiCallLogEntity> findRunningStudentCalls(@Param("id") Long submissionId);
        @Query(value = """
                SELECT COALESCE(SUM(COALESCE(a.total_tokens, 0)), 0)
                FROM ai_call_log a
                JOIN submission s ON s.id = a.submission_id
                WHERE s.student_id = :studentId
                  AND COALESCE(a.internal, 0) = 0
                  AND a.status = 'DONE'
                  AND a.started_at >= :start
                  AND a.started_at < :end
                """, nativeQuery = true)
        long sumStudentTokensToday(@Param("studentId") Long studentId,
                                   @Param("start") LocalDateTime start,
                                   @Param("end") LocalDateTime end);

        @Query(value = """
                SELECT COUNT(*)
                FROM ai_call_log a
                JOIN submission s ON s.id = a.submission_id
                WHERE s.student_id = :studentId
                  AND COALESCE(a.internal, 0) = 0
                  AND a.status = 'DONE'
                  AND a.started_at >= :start
                  AND a.started_at < :end
                """, nativeQuery = true)
        long countStudentCallsToday(@Param("studentId") Long studentId,
                                    @Param("start") LocalDateTime start,
                                    @Param("end") LocalDateTime end);
    }

    @Repository
    public interface CopyPasteLogRepo extends JpaRepository<CopyPasteLogEntity, Long> {
        List<CopyPasteLogEntity> findBySubmissionIdOrderByTsAsc(Long submissionId);
    }

    @Repository
    public interface SourceLinkRepo extends JpaRepository<SourceLinkEntity, Long> {
        @Query("select s.submissionId from SourceLinkEntity s where s.id = :id")
        Optional<Long> findSubmissionIdById(@Param("id") Long id);
        List<SourceLinkEntity> findBySubmissionId(Long submissionId);
        List<SourceLinkEntity> findBySubmissionIdIn(List<Long> submissionIds);
        List<SourceLinkEntity> findBySubmissionIdAndSourceTypeIn(Long submissionId, List<String> sourceTypes);
    }

    @Repository
    public interface DeclarationRepo extends JpaRepository<DeclarationEntity, Long> {
        Optional<DeclarationEntity> findBySubmissionId(Long submissionId);
        List<DeclarationEntity> findBySubmissionIdIn(List<Long> submissionIds);
    }

    @Repository
    public interface ReflectionRepo extends JpaRepository<ReflectionEntity, Long> {
        Optional<ReflectionEntity> findBySubmissionId(Long submissionId);
        List<ReflectionEntity> findBySubmissionIdIn(List<Long> submissionIds);
    }

    @Repository
    public interface RiskSegmentRepo extends JpaRepository<RiskSegmentEntity, Long> {
        List<RiskSegmentEntity> findBySubmissionId(Long submissionId);
        List<RiskSegmentEntity> findBySubmissionIdIn(List<Long> submissionIds);
        void deleteBySubmissionId(Long submissionId);
    }

    @Repository
    public interface RiskTagRepo extends JpaRepository<RiskTagEntity, Long> {
        List<RiskTagEntity> findBySegmentIdIn(List<Long> segmentIds);
        List<RiskTagEntity> findBySegmentId(Long segmentId);
        void deleteBySegmentIdIn(List<Long> segmentIds);
    }

    @Repository
    public interface ValidationTaskRepo extends JpaRepository<ValidationTaskEntity, Long> {
        @Query("select v.submissionId from ValidationTaskEntity v where v.id = :id")
        Optional<Long> findSubmissionIdById(@Param("id") Long id);
        List<ValidationTaskEntity> findBySubmissionId(Long submissionId);
        List<ValidationTaskEntity> findBySubmissionIdIn(List<Long> submissionIds);
        List<ValidationTaskEntity> findBySubmissionIdOrderByCreatedAtAsc(Long submissionId);
        List<ValidationTaskEntity> findBySubmissionIdAndOrigin(Long submissionId, String origin);
        List<ValidationTaskEntity> findBySegmentIdIn(List<Long> segmentIds);
    }

    @Repository
    public interface ValidationAnswerRepo extends JpaRepository<ValidationAnswerEntity, Long> {
        Optional<ValidationAnswerEntity> findByTaskId(Long taskId);
        List<ValidationAnswerEntity> findByTaskIdIn(List<Long> taskIds);
    }

    @Repository
    public interface KbDocRepo extends JpaRepository<KbDocEntity, Long> {
        List<KbDocEntity> findByOwnerId(Long ownerId);
        List<KbDocEntity> findByCourseId(Long courseId);
        List<KbDocEntity> findByCourseIdIn(List<Long> courseIds);
        long countByCourseId(Long courseId);
        Optional<KbDocEntity> findByIdAndCourseId(Long id, Long courseId);
    }

    @Repository
    public interface KbChunkRepo extends JpaRepository<KbChunkEntity, Long> {
        List<KbChunkEntity> findByDocId(Long docId);
        List<KbChunkEntity> findByDocIdIn(List<Long> docIds);
        @Query(value = "SELECT * FROM kb_chunk WHERE text ILIKE CONCAT('%', :kw, '%') LIMIT 50", nativeQuery = true)
        List<KbChunkEntity> searchByKeyword(@Param("kw") String kw);
    }

    @Repository
    public interface SearchLogRepo extends JpaRepository<SearchLogEntity, Long> {
        List<SearchLogEntity> findBySubmissionIdOrderByTsAsc(Long submissionId);
    }

    @Repository
    public interface ReviewLogRepo extends JpaRepository<ReviewLogEntity, Long> {
        List<ReviewLogEntity> findBySubmissionIdOrderByCreatedAtAsc(Long submissionId);
        List<ReviewLogEntity> findBySubmissionIdIn(List<Long> submissionIds);
    }

    @Repository
    public interface TaskSimilarityPairRepo extends JpaRepository<TaskSimilarityPairEntity, Long> {
        @Query("select p.taskId from TaskSimilarityPairEntity p where p.id = :id")
        Optional<Long> findTaskIdById(@Param("id") Long id);
        List<TaskSimilarityPairEntity> findByTaskId(Long taskId);
        List<TaskSimilarityPairEntity> findByTaskIdIn(List<Long> taskIds);
        Optional<TaskSimilarityPairEntity> findByLeftSubmissionIdAndRightSubmissionId(Long leftSubmissionId, Long rightSubmissionId);

        @Query("""
                select p from TaskSimilarityPairEntity p
                where p.leftSubmissionId = :submissionId or p.rightSubmissionId = :submissionId
                """)
        List<TaskSimilarityPairEntity> findBySubmissionId(@Param("submissionId") Long submissionId);
    }

    @Repository
    public interface TaskSimilarityReviewLogRepo extends JpaRepository<TaskSimilarityReviewLogEntity, Long> {
        @Modifying
        @Query("update TaskSimilarityReviewLogEntity r set r.teacherId = null where r.teacherId = :id")
        void anonymizeTeacher(@Param("id") Long id);
        List<TaskSimilarityReviewLogEntity> findByLeftSubmissionIdAndRightSubmissionIdOrderByCreatedAtAsc(
                Long leftSubmissionId, Long rightSubmissionId);
        @Query("select r from TaskSimilarityReviewLogEntity r where r.leftSubmissionId = :id or r.rightSubmissionId = :id order by r.createdAt")
        List<TaskSimilarityReviewLogEntity> findBySubmissionId(@Param("id") Long id);
    }

    @Repository
    public interface TaskSimilaritySpanRepo extends JpaRepository<TaskSimilaritySpanEntity, Long> {
        List<TaskSimilaritySpanEntity> findByPairIdOrderByRankNoAsc(Long pairId);
        List<TaskSimilaritySpanEntity> findByPairIdIn(List<Long> pairIds);

        @Modifying
        @Query("""
                delete from TaskSimilaritySpanEntity s
                where s.pairId in :pairIds
                """)
        void deleteByPairIdIn(@Param("pairIds") List<Long> pairIds);
    }
}
