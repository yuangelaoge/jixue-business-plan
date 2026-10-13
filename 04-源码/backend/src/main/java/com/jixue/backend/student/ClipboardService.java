package com.jixue.backend.student;

import com.fasterxml.jackson.core.type.TypeReference;
import com.jixue.backend.common.BizException;
import com.jixue.backend.common.Json;
import com.jixue.backend.domain.CopyPasteLogEntity;
import com.jixue.backend.domain.SubmissionEntity;
import com.jixue.backend.domain.TaskEntity;
import com.jixue.backend.repo.Repos.CopyPasteLogRepo;
import com.jixue.backend.repo.Repos.SubmissionRepo;
import com.jixue.backend.repo.Repos.TaskRepo;
import com.jixue.backend.security.CurrentUser;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.jixue.backend.common.ErrorCode;
import com.jixue.backend.common.SourceReferenceAccessService;

import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

@Service
public class ClipboardService {

    public record RegisterReq(String submissionId, String token, String sourceType, String sourceRefId, String sourceDisplay, String text) {}
    public record RegisterResp(String expiresAt) {}
    public record VerifyReq(String submissionId, String token, String pastedText, Integer pos) {}
    public record VerifyResp(boolean allow, String fallback, String sourceType, String sourceRefId, String sourceDisplay, String reason, boolean tokenOk) {}

    private final StringRedisTemplate redis;
    private final CopyPasteLogRepo cplogRepo;
    private final SubmissionRepo submissionRepo;
    private final TaskRepo taskRepo;
    private final SubmissionService submissionService;
    private final SourceReferenceAccessService sourceAccess;

    public ClipboardService(StringRedisTemplate redis, CopyPasteLogRepo cplogRepo,
                            SubmissionRepo submissionRepo, TaskRepo taskRepo, SubmissionService submissionService, SourceReferenceAccessService sourceAccess) {
        this.redis = redis;
        this.cplogRepo = cplogRepo;
        this.submissionRepo = submissionRepo;
        this.taskRepo = taskRepo;
        this.submissionService = submissionService;
        this.sourceAccess = sourceAccess;
    }

    private static String sha1(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] h = md.digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Transactional
    public RegisterResp register(RegisterReq req) {
        Long sid = requireOwnSubmission(req.submissionId()).getId();
        if (req.token() == null || req.token().isBlank() || req.token().length() > 128
                || req.sourceType() == null || !java.util.Set.of("AI", "SEARCH", "SELF", "EXTERNAL").contains(req.sourceType())) {
            throw BizException.invalidParam("复制来源或凭据格式不正确");
        }
        if ("AI".equals(req.sourceType()) || "SEARCH".equals(req.sourceType())) {
            sourceAccess.requireSource(submissionRepo.findById(sid).orElseThrow(), req.sourceType(), req.sourceRefId());
        }
        Map<String, Object> val = new HashMap<>();
        val.put("sourceType", req.sourceType());
        val.put("sourceRefId", req.sourceRefId());
        val.put("sourceDisplay", req.sourceDisplay());
        val.put("textSha1", sha1(req.text() == null ? "" : req.text()));
        val.put("length", req.text() == null ? 0 : req.text().length());
        val.put("ts", Instant.now().toEpochMilli());
        String key = "clipboard:" + req.submissionId() + ":" + req.token();
        try {
            redis.opsForValue().set(key, Json.toStr(val), Duration.ofMinutes(10));
        } catch (Exception e) {
            throw new BizException(ErrorCode.UPSTREAM_UNREACHABLE, "复制来源登记服务暂不可用，请稍后重试");
        }
        {
            String text = req.text() == null ? "" : req.text();
            CopyPasteLogEntity log = new CopyPasteLogEntity();
            log.setSubmissionId(sid);
            log.setAction("COPY");
            log.setToken(req.token());
            log.setSourceType(req.sourceType());
            log.setSourceRefId(req.sourceRefId());
            log.setSize(text.length());
            log.setTextSample(text.length() > 500 ? text.substring(0, 500) : text);
            log.setTs(LocalDateTime.now());
            cplogRepo.save(log);
        }
        return new RegisterResp(Instant.now().plusSeconds(600).toString());
    }

    @Transactional
    public VerifyResp verify(VerifyReq req) {
        Long sid = requireOwnSubmission(req.submissionId()).getId();
        int smallMax = 20;
        int quoteMax = 100;
        try {
            TaskEntity task = submissionRepo.findById(sid).flatMap(s -> taskRepo.findById(s.getTaskId())).orElse(null);
            if (task != null && task.getClipboardRuleJson() != null) {
                @SuppressWarnings("unchecked")
                Map<String, Object> rule = Json.from(task.getClipboardRuleJson(), new TypeReference<Map<String, Object>>() {});
                if (rule != null) {
                    if (rule.get("smallMax") instanceof Number n) {
                        smallMax = n.intValue();
                    }
                    if (rule.get("quoteMax") instanceof Number n) {
                        quoteMax = n.intValue();
                    }
                }
            }
        } catch (Exception ignored) {
        }

        String text = req.pastedText() == null ? "" : req.pastedText();
        int len = text.length();
        String key = "clipboard:" + req.submissionId() + ":" + req.token();
        String raw = null;
        try {
            raw = redis.opsForValue().get(key);
        } catch (Exception e) {
            throw new BizException(ErrorCode.UPSTREAM_UNREACHABLE, "粘贴来源校验服务暂不可用，请稍后重试");
        }
        boolean tokenOk = false;
        String srcType = null;
        String srcRefId = null;
        String sourceDisplay = null;
        if (raw != null) {
            @SuppressWarnings("unchecked")
            Map<String, Object> m = Json.from(raw, new TypeReference<Map<String, Object>>() {});
            String sha = (String) m.get("textSha1");
            int origLen = ((Number) m.getOrDefault("length", 0)).intValue();
            if (origLen > 0 && Math.abs(len - origLen) * 1.0 / origLen <= 0.1 && sha1(text).equals(sha)) {
                tokenOk = true;
                srcType = (String) m.get("sourceType");
                srcRefId = (String) m.get("sourceRefId");
                sourceDisplay = (String) m.get("sourceDisplay");
            }
        }

        String fallback;
        boolean allow;
        String reason;
        if (tokenOk) {
            fallback = "ALLOW";
            allow = true;
            reason = "token matched";
        } else if (len <= smallMax) {
            srcType = "EXTERNAL";
            sourceDisplay = "paste-compliant";
            fallback = "ALLOW";
            allow = true;
            reason = "external source";
        } else if (len <= quoteMax) {
            fallback = "QUOTE";
            allow = true;
            srcType = "EXTERNAL";
            sourceDisplay = "paste-quote";
            reason = "external source";
        } else {
            fallback = "BLOCKED";
            allow = false;
            srcType = "EXTERNAL";
            reason = "external paste too large";
        }

        CopyPasteLogEntity log = new CopyPasteLogEntity();
        log.setSubmissionId(sid);
        log.setAction("PASTE");
        log.setToken(req.token());
        log.setSourceType(srcType);
        log.setSourceRefId(srcRefId);
        log.setSize(len);
        log.setTextSample(text.length() > 500 ? text.substring(0, 500) : text);
        log.setFallback(fallback);
        log.setTs(LocalDateTime.now());
        cplogRepo.save(log);

        return new VerifyResp(
                allow,
                fallback,
                srcType,
                srcRefId,
                sourceDisplay,
                reason,
                tokenOk
        );
    }

    private SubmissionEntity requireOwnSubmission(String submissionId) {
        Long sid;
        try {
            sid = Long.parseLong(submissionId);
        } catch (Exception e) {
            throw BizException.invalidParam("submissionId is required");
        }
        return submissionService.requireWritableOwnForUpdate(sid);
    }
}
