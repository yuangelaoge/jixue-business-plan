package com.jixue.backend.common;

import com.jixue.backend.domain.DocumentContentEntity;
import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.repo.Repos.DocumentContentRepo;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

@Service
public class ContentCanonicalizationService {

    public record CanonicalContent(String plainText, int wordCount, List<TiptapDocumentProjection.SourceSpan> sourceSpans) {}

    private final DocumentContentRepo contentRepo;
    private final SubmissionRepo submissionRepo;

    public ContentCanonicalizationService(DocumentContentRepo contentRepo, SubmissionRepo submissionRepo) {
        this.contentRepo = contentRepo;
        this.submissionRepo = submissionRepo;
    }

    public CanonicalContent project(String contentJson) {
        TiptapDocumentProjection.Projection projection = TiptapDocumentProjection.require(contentJson);
        String plainText = projection.plainText();
        return new CanonicalContent(plainText, WordCount.compute(plainText), projection.sourceSpans());
    }

    @Transactional
    public CanonicalContent syncStoredContent(Long submissionId) {
        DocumentContentEntity content = contentRepo.findById(submissionId)
                .orElseThrow(() -> BizException.notFound("Submission content is missing"));
        SubmissionEntity submission = submissionRepo.findById(submissionId).orElse(null);
        return syncStoredContent(content, submission);
    }

    @Transactional
    public CanonicalContent syncStoredContent(DocumentContentEntity content, SubmissionEntity submission) {
        CanonicalContent canonical = project(content == null ? null : content.getContentJson());
        if (content != null && (!Objects.equals(content.getContentText(), canonical.plainText())
                || !Objects.equals(content.getWordCount(), canonical.wordCount()))) {
            content.setContentText(canonical.plainText());
            content.setWordCount(canonical.wordCount());
            contentRepo.save(content);
        }
        if (submission != null && !Objects.equals(submission.getWordCount(), canonical.wordCount())) {
            submission.setWordCount(canonical.wordCount());
            submissionRepo.save(submission);
        }
        return canonical;
    }
}
