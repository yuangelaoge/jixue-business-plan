package com.jixue.backend.common;

import com.jixue.backend.domain.DocumentContentEntity;
import com.jixue.backend.domain.SourceLinkEntity;
import com.jixue.backend.repo.Repos.DocumentContentRepo;
import com.jixue.backend.repo.Repos.SourceLinkRepo;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
public class SourceLinkSyncService {

    private final DocumentContentRepo contentRepo;
    private final SourceLinkRepo sourceLinkRepo;
    private final ContentCanonicalizationService contentCanonicalizationService;
    private final SubmissionRepo submissionRepo;
    private final SourceReferenceAccessService sourceAccess;

    public SourceLinkSyncService(DocumentContentRepo contentRepo,
                                 SourceLinkRepo sourceLinkRepo,
                                 ContentCanonicalizationService contentCanonicalizationService,
                                 SubmissionRepo submissionRepo, SourceReferenceAccessService sourceAccess) {
        this.contentRepo = contentRepo;
        this.sourceLinkRepo = sourceLinkRepo;
        this.contentCanonicalizationService = contentCanonicalizationService;
        this.submissionRepo = submissionRepo;
        this.sourceAccess = sourceAccess;
    }

    @Transactional
    public List<SourceLinkEntity> rebuildFromCurrentContent(Long submissionId) {
        DocumentContentEntity content = contentRepo.findById(submissionId).orElse(null);
        if (content == null) {
            return List.of();
        }
        return rebuildFromContent(submissionId, content.getContentJson());
    }

    @Transactional
    public List<SourceLinkEntity> rebuildFromContent(Long submissionId, String contentJson) {
        ContentCanonicalizationService.CanonicalContent canonical = contentCanonicalizationService.project(contentJson);
        List<SourceLinkEntity> active = sourceLinkRepo.findBySubmissionId(submissionId).stream()
                .filter(link -> !"DELETED".equalsIgnoreCase(link.getState()))
                .toList();
        List<TiptapDocumentProjection.SourceSpan> spans = canonical.sourceSpans();
        // JSON source marks must follow the same access rules as the explicit source-link API.
        var referenced = spans.stream().filter(span -> "AI".equals(span.sourceType()) || "SEARCH".equals(span.sourceType())).toList();
        if (!referenced.isEmpty()) {
            var submission = submissionRepo.findById(submissionId).orElseThrow(() -> BizException.notFound("作业不存在"));
            referenced.stream().map(span -> java.util.Map.entry(span.sourceType(), span.sourceRefId() == null ? "" : span.sourceRefId()))
                    .distinct().forEach(ref -> sourceAccess.requireSource(submission, ref.getKey(), ref.getValue()));
        }
        if (spans.isEmpty()) {
            if (!active.isEmpty()) {
                sourceLinkRepo.deleteAllInBatch(active);
            }
            return List.of();
        }
        if (!active.isEmpty()) {
            sourceLinkRepo.deleteAllInBatch(active);
        }

        List<SourceLinkEntity> rebuilt = new ArrayList<>();
        for (TiptapDocumentProjection.SourceSpan span : spans) {
            SourceLinkEntity sourceLink = new SourceLinkEntity();
            sourceLink.setSubmissionId(submissionId);
            sourceLink.setStartPos(span.start());
            sourceLink.setEndPos(span.end());
            sourceLink.setLength(Math.max(0, span.end() - span.start()));
            sourceLink.setSourceType(span.sourceType());
            sourceLink.setSourceRefId(span.sourceRefId());
            sourceLink.setUnsourced(span.unsourced());
            rebuilt.add(sourceLink);
        }
        return sourceLinkRepo.saveAll(rebuilt);
    }
}
