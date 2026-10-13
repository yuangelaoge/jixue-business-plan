package com.jixue.backend.ai;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jixue.backend.common.BizException;
import com.jixue.backend.common.ErrorCode;
import com.jixue.backend.domain.AiCallLogEntity;
import com.jixue.backend.repo.Repos.AiCallLogRepo;
import com.jixue.backend.security.CurrentUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * SiliconFlow OpenAI-compatible proxy used by both student-facing features and
 * internal review/analysis scenes.
 */
@Service
public class AiService {

    private static final Logger log = LoggerFactory.getLogger(AiService.class);

    public static final Set<String> STUDENT_SCENES = Set.of("OUTLINE", "STRUCT", "POLISH", "REWRITE", "SUMMARY");
    public static final Set<String> TEACHER_SCENES = Set.of("REVIEW_RISK", "VALIDATION_GEN", "STYLE_JUDGE", "SOURCE_NORMALIZE");
    private static final Set<String> STUDENT_UPSTREAM_TEACHER_SCENES = Set.of("STYLE_JUDGE");
    private static final Set<String> SELECTION_REQUIRED_SCENES = Set.of("POLISH", "REWRITE", "SUMMARY");
    private static final Set<String> STRICT_JSON_SCENES = Set.of("VALIDATION_GEN", "STYLE_JUDGE");

    private final WebClient webClient;
    private final WebClient studentFallbackWebClient;
    private final WebClient styleJudgeWebClient;
    private final XfTeacherAiClient xfTeacherAiClient;
    private final ObjectMapper om;
    private final AiCallLogRepo aiLogRepo;
    private final AiQuotaService aiQuotaService;
    private final AiCallLifecycleService callLifecycle;
    private final StudentUpstream studentPrimaryUpstream;
    private final StudentUpstream styleJudgeUpstream;
    private final StudentUpstream studentFallbackUpstream;
    private final boolean localFallbackEnabled;
    private final int maxWords;

    public AiService(
            @Qualifier("aiWebClient") WebClient webClient,
            XfTeacherAiClient xfTeacherAiClient,
            ObjectMapper om,
            AiCallLogRepo aiLogRepo,
            AiQuotaService aiQuotaService,
            AiCallLifecycleService callLifecycle
    ) {
        this.webClient = webClient;
        this.studentFallbackWebClient = WebClient.builder()
                .baseUrl(AiDefaults.STUDENT_FALLBACK_BASE_URL)
                .codecs(c -> c.defaultCodecs().maxInMemorySize(8 * 1024 * 1024))
                .build();
        this.styleJudgeWebClient = AiDefaults.STYLE_JUDGE_BASE_URL.equals(AiDefaults.STUDENT_PRIMARY_BASE_URL)
                ? this.webClient
                : WebClient.builder()
                .baseUrl(AiDefaults.STYLE_JUDGE_BASE_URL)
                .codecs(c -> c.defaultCodecs().maxInMemorySize(8 * 1024 * 1024))
                .build();
        this.xfTeacherAiClient = xfTeacherAiClient;
        this.om = om;
        this.aiLogRepo = aiLogRepo;
        this.aiQuotaService = aiQuotaService;
        this.callLifecycle = callLifecycle;
        this.studentPrimaryUpstream = new StudentUpstream(
                this.webClient,
                AiDefaults.STUDENT_PRIMARY_MODEL,
                AiDefaults.STUDENT_PRIMARY_KEY,
                "deepseek",
                false
        );
        this.styleJudgeUpstream = new StudentUpstream(
                this.styleJudgeWebClient,
                AiDefaults.STYLE_JUDGE_MODEL,
                AiDefaults.STYLE_JUDGE_KEY,
                "deepseek",
                false
        );
        this.studentFallbackUpstream = new StudentUpstream(
                this.studentFallbackWebClient,
                AiDefaults.STUDENT_FALLBACK_MODEL,
                AiDefaults.STUDENT_FALLBACK_KEY,
                "siliconflow",
                true
        );
        this.localFallbackEnabled = AiDefaults.LOCAL_FALLBACK_ENABLED;
        this.maxWords = AiDefaults.MAX_WORDS;
    }

    public record GenerateReq(String submissionId, String scene, String prompt, String selection, String contextExcerpt) {}

    public Flux<ServerSentEvent<String>> streamGenerate(GenerateReq req, boolean internal) {
        Validation validation = validate(req, internal);
        if (validation.errorMessage() != null) {
            return errorFlux(validation.errorCode(), validation.errorMessage());
        }
        if (usesTeacherUpstream(req.scene())) {
            if (!xfTeacherAiClient.isConfigured()) {
                if (localFallbackEnabled) {
                    log.warn("Teacher AI WebSocket client missing for scene {}, using local fallback", req.scene());
                    return localFallbackStream(req, validation, internal);
                }
                return errorFlux(ErrorCode.AI_UPSTREAM_FAIL, "Teacher AI service is not configured");
            }
            return streamTeacherGenerate(req, validation, internal);
        }

        if (!hasUsableSceneStudentUpstream(req.scene())) {
            if (localFallbackEnabled) {
                log.warn("AI key missing for scene {}, using local fallback in current environment", req.scene());
                return localFallbackStream(req, validation, internal);
            }
            return errorFlux(ErrorCode.AI_UPSTREAM_FAIL, "AI service is not configured");
        }

        return streamStudentGenerate(req, validation, internal);
    }

    private Flux<ServerSentEvent<String>> streamStudentGenerate(GenerateReq req,
                                                                Validation validation,
                                                                boolean internal) {
        Long studentId = validation.studentId();
        StudentUpstream defaultUpstream = preferredStudentUpstream(req.scene());
        AiCallLogEntity call = createCallRecord(
                req,
                validation.isTeacherScene(),
                validation.isStudentScene(),
                internal,
                defaultUpstream.model(),
                defaultUpstream.provider()
        );

        String systemPrompt = systemPrompt(req.scene());
        String userPrompt = buildUserPrompt(req);
        int promptTokens = Math.max(1, systemPrompt.length() + userPrompt.length());
        call.setPromptTokens(promptTokens);

        Sinks.Many<ServerSentEvent<String>> sink = Sinks.many().multicast().onBackpressureBuffer();

        StringBuilder acc = new StringBuilder();
        streamStudentGenerateWithUpstream(
                req,
                call,
                studentId,
                systemPrompt,
                userPrompt,
                promptTokens,
                sink,
                acc,
                defaultUpstream
        );

        return sink.asFlux();
    }

    public String generateText(GenerateReq req, boolean internal) {
        return generateText(req, internal, false);
    }

    /**
     * Backward-compatible overload used by internal algorithm flows. Teacher
     * scenes usually route to the teacher-side upstream. STYLE_JUDGE is the
     * exception: it prefers the student-side routes and may use the real teacher
     * model only when invoked internally and those routes are unavailable.
     */
    public String generateText(GenerateReq req, boolean internal, boolean preferStudentKey) {
        Validation validation = validate(req, internal);
        if (validation.errorMessage() != null) {
            throw new BizException(validation.errorCode(), validation.errorMessage());
        }
        if (internal && "STYLE_JUDGE".equals(req.scene())) {
            return generateInternalStyleJudgeText(req, validation);
        }
        if (usesTeacherUpstream(req.scene())) {
            if (!xfTeacherAiClient.isConfigured()) {
                if (localFallbackEnabled) {
                    log.warn("Teacher AI WebSocket client missing for scene {}, using local fallback", req.scene());
                    return localFallbackText(req, validation, internal);
                }
                throw new BizException(ErrorCode.AI_UPSTREAM_FAIL, "Teacher AI service is not configured");
            }
            return generateTeacherText(req, validation, internal);
        }

        if (!hasUsableSceneStudentUpstream(req.scene())) {
            if (localFallbackEnabled) {
                log.warn("AI key missing for scene {}, using local fallback in current environment", req.scene());
                return localFallbackText(req, validation, internal);
            }
            throw new BizException(ErrorCode.AI_UPSTREAM_FAIL, "AI service is not configured");
        }

        return generateStudentText(req, validation, internal);
    }

    private Flux<ServerSentEvent<String>> streamTeacherGenerate(GenerateReq req,
                                                                Validation validation,
                                                                boolean internal) {
        AiCallLogEntity call = createCallRecord(
                req,
                validation.isTeacherScene(),
                validation.isStudentScene(),
                internal,
                modelForScene(req.scene()),
                providerForScene(req.scene())
        );
        final Long callId = call.getId();

        String systemPrompt = systemPrompt(req.scene());
        String userPrompt = buildUserPrompt(req);
        int promptTokens = Math.max(1, systemPrompt.length() + userPrompt.length());
        call.setPromptTokens(promptTokens);

        Sinks.Many<ServerSentEvent<String>> sink = Sinks.many().multicast().onBackpressureBuffer();
        try {
            sink.tryEmitNext(ServerSentEvent.<String>builder()
                    .event("meta")
                    .data(om.writeValueAsString(Map.of("aiCallId", String.valueOf(callId))))
                    .build());
        } catch (Exception ignored) {
        }

        StringBuilder acc = new StringBuilder();
        AiCallLogEntity finalCall = call;
        xfTeacherAiClient.streamText(systemPrompt, userPrompt, requiresStrictJson(req.scene()))
                .subscribe(text -> {
                    if (text == null || text.isEmpty()) {
                        return;
                    }
                    acc.append(text);
                    try {
                        sink.tryEmitNext(ServerSentEvent.<String>builder()
                                .event("token")
                                .data(om.writeValueAsString(Map.of("text", text)))
                                .build());
                    } catch (Exception e) {
                        log.warn("teacher ai token emit failed: {}", e.getClass().getSimpleName());
                    }
                }, err -> {
                    log.warn("Teacher AI upstream failed: {}", err.getClass().getSimpleName());
                    try {
                        sink.tryEmitNext(ServerSentEvent.<String>builder()
                                .event("error")
                                .data(om.writeValueAsString(Map.of(
                                        "code", ErrorCode.AI_UPSTREAM_FAIL,
                                        "msg", "教师 AI 服务暂不可用，请稍后重试"
                                )))
                                .build());
                    } catch (Exception ignored) {
                    }
                    markFailed(finalCall, acc.toString());
                    sink.tryEmitComplete();
                }, () -> {
                    if (rejectEmptyStream(finalCall, acc, sink)) return;
                    markSuccess(finalCall, acc.toString(), promptTokens);
                    try {
                        Map<String, Object> usage = new LinkedHashMap<>();
                        usage.put("outputChars", acc.length());
                        usage.put("completionTokens", acc.length());
                        usage.put("totalTokens", promptTokens + acc.length());
                        sink.tryEmitNext(ServerSentEvent.<String>builder()
                                .event("done")
                                .data(om.writeValueAsString(Map.of("usage", usage)))
                                .build());
                    } catch (Exception ignored) {
                    }
                    sink.tryEmitComplete();
                });

        return sink.asFlux();
    }

    private String generateInternalStyleJudgeText(GenerateReq req, Validation validation) {
        String systemPrompt = systemPrompt(req.scene());
        String userPrompt = buildUserPrompt(req);
        int promptTokens = Math.max(1, systemPrompt.length() + userPrompt.length());
        StudentUpstream preferred = preferredStudentUpstream(req.scene());
        List<StudentUpstream> upstreams = new ArrayList<>();
        if (hasUsableStudentUpstream(preferred)) {
            upstreams.add(preferred);
        }
        if (shouldFallbackStudentUpstream(preferred, "")) {
            upstreams.add(studentFallbackUpstream);
        }

        // Each real attempt owns a record; a later fallback must not overwrite
        // the failed provider/model or its aiCallId.
        for (StudentUpstream upstream : upstreams) {
            AiCallLogEntity call = createCallRecord(req, validation.isTeacherScene(),
                    validation.isStudentScene(), true, upstream.model(), upstream.provider());
            call.setPromptTokens(promptTokens);
            try {
                String text = generateStudentTextWithUpstream(call, systemPrompt, userPrompt, upstream);
                markSuccess(call, text, promptTokens);
                return text;
            } catch (Exception e) {
                markFailed(call, "");
                logStyleJudgeFailure(call, e);
            }
        }

        if (xfTeacherAiClient.isConfigured()) {
            AiCallLogEntity call = createCallRecord(req, validation.isTeacherScene(),
                    validation.isStudentScene(), true, xfTeacherAiClient.model(), xfTeacherAiClient.provider());
            call.setPromptTokens(promptTokens);
            try {
                String text = xfTeacherAiClient.generateText(systemPrompt, userPrompt, true);
                if (text == null || text.isBlank() || !om.readTree(text).isObject()) {
                    throw new IllegalStateException("Invalid structured style response");
                }
                markSuccess(call, text, promptTokens);
                log.info("Internal STYLE_JUDGE fallback succeeded: aiCallId={}, provider={}, model={}",
                        call.getId(), call.getProvider(), call.getModel());
                return text;
            } catch (Exception e) {
                markFailed(call, "");
                logStyleJudgeFailure(call, e);
            }
        }
        throw new BizException(ErrorCode.AI_UPSTREAM_FAIL, "风格判断服务暂不可用，请稍后重试分析");
    }

    private void logStyleJudgeFailure(AiCallLogEntity call, Exception error) {
        // Provider exceptions may contain credentials in signed URLs or bodies.
        log.warn("Internal STYLE_JUDGE attempt failed: aiCallId={}, provider={}, model={}, errorType={}",
                call.getId(), call.getProvider(), call.getModel(), error.getClass().getSimpleName());
    }

    private String generateStudentText(GenerateReq req,
                                       Validation validation,
                                       boolean internal) {
        StudentUpstream defaultUpstream = preferredStudentUpstream(req.scene());
        AiCallLogEntity call = createCallRecord(
                req,
                validation.isTeacherScene(),
                validation.isStudentScene(),
                internal,
                defaultUpstream.model(),
                defaultUpstream.provider()
        );
        String systemPrompt = systemPrompt(req.scene());
        String userPrompt = buildUserPrompt(req);
        int promptTokens = Math.max(1, systemPrompt.length() + userPrompt.length());
        call.setPromptTokens(promptTokens);

        try {
            String text = generateStudentTextWithUpstream(call, systemPrompt, userPrompt, defaultUpstream);
            markSuccess(call, text, promptTokens);
            return text;
        } catch (Exception e) {
            if (shouldFallbackStudentUpstream(defaultUpstream, "")) {
                log.warn("Student AI upstream {} failed, retrying with {}; errorType={}",
                        defaultUpstream.model(), studentFallbackUpstream.model(), e.getClass().getSimpleName());
                try {
                    String text = generateStudentTextWithUpstream(call, systemPrompt, userPrompt, studentFallbackUpstream);
                    markSuccess(call, text, promptTokens);
                    return text;
                } catch (Exception fallbackError) {
                    log.warn("Student AI fallback failed: {}", fallbackError.getClass().getSimpleName());
                }
            }
            markFailed(call, "");
            throw new BizException(ErrorCode.AI_UPSTREAM_FAIL, "AI 服务暂不可用，请稍后重试");
        }
    }

    private String generateTeacherText(GenerateReq req,
                                       Validation validation,
                                       boolean internal) {
        AiCallLogEntity call = createCallRecord(
                req,
                validation.isTeacherScene(),
                validation.isStudentScene(),
                internal,
                modelForScene(req.scene()),
                providerForScene(req.scene())
        );
        String systemPrompt = systemPrompt(req.scene());
        String userPrompt = buildUserPrompt(req);
        int promptTokens = Math.max(1, systemPrompt.length() + userPrompt.length());
        call.setPromptTokens(promptTokens);

        try {
            String text = xfTeacherAiClient.generateText(systemPrompt, userPrompt, requiresStrictJson(req.scene()));
            markSuccess(call, text, promptTokens);
            return text;
        } catch (Exception e) {
            markFailed(call, "");
            log.warn("Teacher AI generate failed: {}", e.getClass().getSimpleName());
            throw new BizException(ErrorCode.AI_UPSTREAM_FAIL, "教师 AI 服务暂不可用，请稍后重试");
        }
    }

    private Validation validate(GenerateReq req, boolean internal) {
        if (req.scene() == null) {
            return new Validation(false, false, null, ErrorCode.INVALID_PARAM, "scene is required");
        }

        boolean isStudent = STUDENT_SCENES.contains(req.scene());
        boolean isTeacher = TEACHER_SCENES.contains(req.scene());
        if (!isStudent && !isTeacher) {
            return new Validation(false, false, null, ErrorCode.INVALID_PARAM, "Unknown scene");
        }

        if (isStudent) {
            String validationError = validateStudentRequest(req);
            if (validationError != null) {
                return new Validation(isStudent, isTeacher, null, ErrorCode.INVALID_PARAM, validationError);
            }
        }

        Long studentId = isStudent && !internal ? CurrentUser.id() : null;
        if (studentId != null) {
            try {
                aiQuotaService.ensureStudentQuota(studentId);
            } catch (BizException e) {
                return new Validation(isStudent, isTeacher, studentId, e.code, e.getMessage());
            }
        }

        return new Validation(isStudent, isTeacher, studentId, 0, null);
    }

    private AiCallLogEntity createCallRecord(GenerateReq req,
                                             boolean isTeacherScene,
                                             boolean isStudentScene,
                                             boolean internal,
                                             String model,
                                             String provider) {
        AiCallLogEntity call = new AiCallLogEntity();
        call.setScene(req.scene());
        call.setInternal(internal || isTeacherScene ? (short) 1 : (short) 0);
        call.setPrompt(isStudentScene ? null : req.prompt());
        call.setSelection(req.selection());
        call.setStatus("RUNNING");
        call.setStartedAt(LocalDateTime.now());
        call.setModel(model);
        call.setProvider(provider);
        if (req.submissionId() != null) {
            try {
                call.setSubmissionId(Long.parseLong(req.submissionId()));
            } catch (Exception ignored) {
            }
        }
        return isPublicStudentCall(call) ? callLifecycle.createStudentCall(req, call) : aiLogRepo.save(call);
    }

    private boolean isPublicStudentCall(AiCallLogEntity call) {
        return call.getInternal() == null || call.getInternal() == 0;
    }

    private void markSuccess(AiCallLogEntity call, String responseText, int promptTokens) {
        if (responseText == null || responseText.isBlank()) {
            throw new BizException(ErrorCode.AI_UPSTREAM_FAIL, "AI 服务未返回有效内容");
        }
        if (isPublicStudentCall(call)) {
            if (!callLifecycle.finishStudentCall(call, responseText, promptTokens, true)) {
                throw new BizException(ErrorCode.AI_UPSTREAM_FAIL, AiCallLifecycleService.EXPIRED_MESSAGE);
            }
            return;
        }
        int completionTokens = responseText.length();
        call.setStatus("DONE");
        call.setFinishedAt(LocalDateTime.now());
        call.setResponse(responseText);
        call.setCompletionTokens(completionTokens);
        call.setTotalTokens(promptTokens + completionTokens);
        aiLogRepo.save(call);
    }

    private void markFailed(AiCallLogEntity call, String responseText) {
        if (isPublicStudentCall(call)) {
            callLifecycle.finishStudentCall(call, responseText, call.getPromptTokens() == null ? 0 : call.getPromptTokens(), false);
            return;
        }
        call.setStatus("FAILED");
        call.setFinishedAt(LocalDateTime.now());
        call.setResponse(responseText);
        aiLogRepo.save(call);
    }

    private String systemPrompt(String scene) {
        String system = PromptTemplates.SYSTEM.getOrDefault(scene, "You are a writing assistant.");
        return system + " Please answer in Chinese and keep it within " + maxWords + " characters.";
    }

    private String modelForScene(String scene) {
        return usesTeacherUpstream(scene)
                ? xfTeacherAiClient.model()
                : preferredStudentUpstream(scene).model();
    }

    private String providerForScene(String scene) {
        return usesTeacherUpstream(scene)
                ? xfTeacherAiClient.provider()
                : preferredStudentUpstream(scene).provider();
    }

    private boolean requiresStrictJson(String scene) {
        return STRICT_JSON_SCENES.contains(scene);
    }

    private void streamStudentGenerateWithUpstream(GenerateReq req,
                                                   AiCallLogEntity call,
                                                   Long studentId,
                                                   String systemPrompt,
                                                   String userPrompt,
                                                   int promptTokens,
                                                   Sinks.Many<ServerSentEvent<String>> sink,
                                                   StringBuilder acc,
                                                   StudentUpstream upstream) {
        try {
            updateCallRoute(call, upstream);
        } catch (BizException stopped) {
            emitStoppedCall(sink);
            return;
        }
        emitStudentMeta(sink, call, upstream);

        upstream.client().post()
                .uri("/chat/completions")
                .header("Authorization", "Bearer " + upstream.key())
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .bodyValue(buildStudentRequestBody(upstream.model(), true, systemPrompt, userPrompt))
                .retrieve()
                .bodyToFlux(String.class)
                .timeout(Duration.ofSeconds(60))
                .subscribe(line -> {
                    String payloadLine = normalizeStreamDataLine(line);
                    if (payloadLine == null) {
                        return;
                    }
                    try {
                        Map<String, Object> obj = om.readValue(payloadLine, new TypeReference<Map<String, Object>>() {});
                        List<?> choices = (List<?>) obj.get("choices");
                        if (choices == null || choices.isEmpty()) {
                            return;
                        }
                        Map<?, ?> choice = (Map<?, ?>) choices.get(0);
                        Object delta = choice.get("delta");
                        if (delta instanceof Map<?, ?> deltaMap) {
                            Object content = deltaMap.get("content");
                            if (content instanceof String text && !text.isEmpty()) {
                                acc.append(text);
                                sink.tryEmitNext(ServerSentEvent.<String>builder()
                                        .event("token")
                                        .data(om.writeValueAsString(Map.of("text", text)))
                                        .build());
                            }
                        }
                    } catch (Exception e) {
                        log.warn("parse upstream line failed: {}", e.getClass().getSimpleName());
                    }
                }, err -> {
                    if (shouldFallbackStudentUpstream(upstream, acc.toString())) {
                        log.warn("Student AI upstream {} failed before output, retrying with {}; errorType={}",
                                upstream.model(), studentFallbackUpstream.model(), err.getClass().getSimpleName());
                        streamStudentGenerateWithUpstream(
                                req,
                                call,
                                studentId,
                                systemPrompt,
                                userPrompt,
                                promptTokens,
                                sink,
                                acc,
                                studentFallbackUpstream
                        );
                        return;
                    }
                    log.warn("AI upstream error: {}", err.getClass().getSimpleName());
                    try {
                        sink.tryEmitNext(ServerSentEvent.<String>builder()
                                .event("error")
                                .data(om.writeValueAsString(Map.of(
                                        "code", ErrorCode.AI_UPSTREAM_FAIL,
                                        "msg", "AI 服务暂不可用，请稍后重试"
                                )))
                                .build());
                    } catch (Exception ignored) {
                    }
                    markFailed(call, acc.toString());
                    sink.tryEmitComplete();
                }, () -> {
                    if (shouldFallbackStudentUpstream(upstream, acc.toString())) {
                        log.warn("Student AI upstream {} completed without content, retrying with {}", upstream.model(), studentFallbackUpstream.model());
                        streamStudentGenerateWithUpstream(
                                req,
                                call,
                                studentId,
                                systemPrompt,
                                userPrompt,
                                promptTokens,
                                sink,
                                acc,
                                studentFallbackUpstream
                        );
                        return;
                    }
                    if (rejectEmptyStream(call, acc, sink)) return;
                    if (!finishStreamCall(call, acc.toString(), promptTokens, sink)) return;
                    try {
                        sink.tryEmitNext(ServerSentEvent.<String>builder()
                                .event("done")
                                .data(om.writeValueAsString(Map.of("usage", buildUsage(studentId, promptTokens, acc.length()))))
                                .build());
                    } catch (Exception ignored) {
                    }
                    sink.tryEmitComplete();
                });
    }

    private String generateStudentTextWithUpstream(AiCallLogEntity call,
                                                   String systemPrompt,
                                                   String userPrompt,
                                                   StudentUpstream upstream) {
        updateCallRoute(call, upstream);
        Map<String, Object> response = upstream.client().post()
                .uri("/chat/completions")
                .header("Authorization", "Bearer " + upstream.key())
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .bodyValue(buildStudentRequestBody(upstream.model(), false, systemPrompt, userPrompt))
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .timeout(Duration.ofSeconds(60))
                .block();
        String content = extractContent(response);
        if (content == null || content.isBlank()) {
            throw new IllegalStateException("Student upstream returned empty content");
        }
        return content;
    }

    private Map<String, Object> buildStudentRequestBody(String model,
                                                        boolean stream,
                                                        String systemPrompt,
                                                        String userPrompt) {
        return Map.of(
                "model", model,
                "stream", stream,
                "temperature", 0.4,
                "messages", List.of(
                        Map.of("role", "system", "content", systemPrompt),
                        Map.of("role", "user", "content", userPrompt)
                )
        );
    }

    private void emitStudentMeta(Sinks.Many<ServerSentEvent<String>> sink,
                                 AiCallLogEntity call,
                                 StudentUpstream upstream) {
        try {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("aiCallId", String.valueOf(call.getId()));
            meta.put("model", upstream.model());
            meta.put("provider", upstream.provider());
            meta.put("fallbackUsed", upstream.fallback());
            sink.tryEmitNext(ServerSentEvent.<String>builder()
                    .event("meta")
                    .data(om.writeValueAsString(meta))
                    .build());
        } catch (Exception ignored) {
        }
    }

    private void updateCallRoute(AiCallLogEntity call, StudentUpstream upstream) {
        call.setModel(upstream.model());
        call.setProvider(upstream.provider());
        persistCallRoute(call);
    }

    private void persistCallRoute(AiCallLogEntity call) {
        if (isPublicStudentCall(call)) {
            if (!callLifecycle.updateStudentRoute(call)) {
                throw new BizException(ErrorCode.AI_UPSTREAM_FAIL, AiCallLifecycleService.EXPIRED_MESSAGE);
            }
        } else aiLogRepo.save(call);
    }

    private boolean finishStreamCall(AiCallLogEntity call, String response, int promptTokens,
                                     Sinks.Many<ServerSentEvent<String>> sink) {
        try {
            markSuccess(call, response, promptTokens);
            return true;
        } catch (BizException stopped) {
            emitStoppedCall(sink);
            return false;
        }
    }

    private void emitStoppedCall(Sinks.Many<ServerSentEvent<String>> sink) {
        try {
            sink.tryEmitNext(ServerSentEvent.<String>builder().event("error")
                    .data(om.writeValueAsString(Map.of("code", ErrorCode.AI_UPSTREAM_FAIL,
                            "msg", AiCallLifecycleService.EXPIRED_MESSAGE))).build());
        } catch (Exception ignored) {
        }
        sink.tryEmitComplete();
    }

    private StudentUpstream defaultStudentUpstream() {
        return hasUsableStudentUpstream(studentPrimaryUpstream)
                ? studentPrimaryUpstream
                : studentFallbackUpstream;
    }

    private StudentUpstream preferredStudentUpstream(String scene) {
        if (STUDENT_UPSTREAM_TEACHER_SCENES.contains(scene) && hasUsableStudentUpstream(styleJudgeUpstream)) {
            return styleJudgeUpstream;
        }
        return defaultStudentUpstream();
    }

    private boolean usesTeacherUpstream(String scene) {
        return TEACHER_SCENES.contains(scene) && !STUDENT_UPSTREAM_TEACHER_SCENES.contains(scene);
    }

    private boolean hasUsableSceneStudentUpstream(String scene) {
        return hasUsableStudentUpstream(preferredStudentUpstream(scene))
                || hasUsableStudentUpstream(studentFallbackUpstream);
    }

    private boolean hasUsableStudentUpstream(StudentUpstream upstream) {
        return upstream != null && upstream.key() != null && !upstream.key().isBlank();
    }

    private boolean shouldFallbackStudentUpstream(StudentUpstream current, String responseText) {
        return current != null
                && !current.fallback()
                && (responseText == null || responseText.isBlank())
                && hasUsableStudentUpstream(studentFallbackUpstream)
                && !sameStudentUpstream(current, studentFallbackUpstream);
    }

    private boolean sameStudentUpstream(StudentUpstream left, StudentUpstream right) {
        return left != null
                && right != null
                && left.model().equals(right.model())
                && left.provider().equals(right.provider());
    }

    private String normalizeStreamDataLine(String rawLine) {
        if (rawLine == null) {
            return null;
        }
        String normalized = rawLine.replace("\uFEFF", "").trim();
        if (normalized.isBlank()
                || normalized.startsWith(":")
                || normalized.startsWith("event:")) {
            return null;
        }
        if (normalized.startsWith("data:")) {
            normalized = normalized.substring(5).trim();
        }
        return normalized.isBlank() || "[DONE]".equals(normalized) ? null : normalized;
    }

    private String extractContent(Map<String, Object> response) {
        if (response == null) {
            return "";
        }
        Object choicesObj = response.get("choices");
        if (!(choicesObj instanceof List<?> choices) || choices.isEmpty()) {
            return "";
        }
        Object first = choices.get(0);
        if (!(first instanceof Map<?, ?> choice)) {
            return "";
        }
        Object messageObj = choice.get("message");
        if (!(messageObj instanceof Map<?, ?> message)) {
            return "";
        }
        Object contentObj = message.get("content");
        return contentObj == null ? "" : String.valueOf(contentObj);
    }

    private String validateStudentRequest(GenerateReq req) {
        if (req.prompt() != null && !req.prompt().isBlank()) {
            return "Student scenes do not accept custom prompts";
        }
        if (SELECTION_REQUIRED_SCENES.contains(req.scene())
                && (req.selection() == null || req.selection().isBlank())) {
            return "Please select text first";
        }
        return null;
    }

    private String buildUserPrompt(GenerateReq req) {
        String scene = req.scene();
        String prompt = req.prompt() == null ? "" : req.prompt();
        String selection = PromptTemplates.sanitize(req.selection() == null ? "" : req.selection());
        String ctx = PromptTemplates.trimContext(req.contextExcerpt());

        if (STUDENT_SCENES.contains(scene)) {
            return buildStudentPrompt(scene, selection, ctx);
        }
        return buildTeacherPrompt(prompt, selection, ctx);
    }

    private String buildStudentPrompt(String scene, String selection, String ctx) {
        return switch (scene) {
            case "OUTLINE" -> joinSections(
                    "Please generate a concise outline based on the task context below.",
                    ctx
            );
            case "STRUCT" -> joinSections(
                    "Please suggest structure, paragraph ordering, and transitions based on the draft context below.",
                    ctx
            );
            case "POLISH" -> joinSections(
                    "Please polish the selected student text without changing its meaning:\n" + selection,
                    ctx.isBlank() ? "" : "Context:\n" + ctx
            );
            case "REWRITE" -> joinSections(
                    "Please rewrite the selected student text without changing its meaning:\n" + selection,
                    ctx.isBlank() ? "" : "Context:\n" + ctx
            );
            case "SUMMARY" -> joinSections(
                    "Please summarize the selected student text objectively:\n" + selection,
                    ctx.isBlank() ? "" : "Context:\n" + ctx
            );
            default -> ctx;
        };
    }

    private String buildTeacherPrompt(String prompt, String selection, String ctx) {
        StringBuilder sb = new StringBuilder();
        if (!prompt.isBlank()) {
            sb.append(prompt);
        }
        if (!selection.isBlank()) {
            if (!sb.isEmpty()) {
                sb.append("\n\n");
            }
            sb.append("Selected text:\n").append(selection);
        }
        if (!ctx.isBlank()) {
            if (!sb.isEmpty()) {
                sb.append("\n\n");
            }
            sb.append("Context:\n").append(ctx);
        }
        return sb.toString();
    }

    private String joinSections(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part == null || part.isBlank()) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append("\n\n");
            }
            sb.append(part);
        }
        return sb.toString();
    }

    private Flux<ServerSentEvent<String>> localFallbackStream(GenerateReq req,
                                                              Validation validation,
                                                              boolean internal) {
        AiCallLogEntity call = createCallRecord(
                req,
                validation.isTeacherScene(),
                validation.isStudentScene(),
                internal,
                modelForScene(req.scene()),
                providerForScene(req.scene())
        );
        configureLocalFallbackCall(call);

        String responseText = buildReadableLocalFallbackResponse(req);
        int promptTokens = estimatePromptTokens(req);
        call.setPromptTokens(promptTokens);

        try {
            markSuccess(call, responseText, promptTokens);
            List<ServerSentEvent<String>> events = new ArrayList<>();
            events.add(ServerSentEvent.<String>builder()
                    .event("meta")
                    .data(om.writeValueAsString(Map.of("aiCallId", String.valueOf(call.getId()))))
                    .build());
            for (String chunk : chunkText(responseText, 24)) {
                events.add(ServerSentEvent.<String>builder()
                        .event("token")
                        .data(om.writeValueAsString(Map.of("text", chunk)))
                        .build());
            }
            events.add(ServerSentEvent.<String>builder()
                    .event("done")
                    .data(om.writeValueAsString(Map.of(
                            "usage",
                            buildUsage(validation.studentId(), promptTokens, responseText.length())
                    )))
                    .build());
            return Flux.fromIterable(events);
        } catch (Exception e) {
            log.error("local AI fallback stream failed", e);
            markFailed(call, "");
            return errorFlux(ErrorCode.AI_UPSTREAM_FAIL, "AI fallback failed");
        }
    }

    private String localFallbackText(GenerateReq req, Validation validation, boolean internal) {
        AiCallLogEntity call = createCallRecord(
                req,
                validation.isTeacherScene(),
                validation.isStudentScene(),
                internal,
                modelForScene(req.scene()),
                providerForScene(req.scene())
        );
        configureLocalFallbackCall(call);
        String responseText = buildReadableLocalFallbackResponse(req);
        call.setPromptTokens(estimatePromptTokens(req));
        markSuccess(call, responseText, call.getPromptTokens() == null ? 0 : call.getPromptTokens());
        return responseText;
    }

    private void configureLocalFallbackCall(AiCallLogEntity call) {
        call.setProvider("local-fallback");
        String baseModel = call.getModel() == null || call.getModel().isBlank() ? "fallback" : call.getModel();
        call.setModel(baseModel + "#local");
        persistCallRoute(call);
    }

    private Map<String, Object> buildUsage(Long studentId, int promptTokens, int completionTokens) {
        Map<String, Object> usage = new LinkedHashMap<>();
        usage.put("outputChars", completionTokens);
        usage.put("completionTokens", completionTokens);
        usage.put("totalTokens", promptTokens + completionTokens);
        if (studentId != null) {
            AiQuotaService.QuotaSnapshot quota = aiQuotaService.getStudentQuota(studentId);
            usage.put("usedToday", quota.used());
            usage.put("dailyLimit", quota.limit());
            usage.put("remainingToday", quota.remaining());
            usage.put("remainingPercent", quota.remainingPercent());
        }
        return usage;
    }

    private int estimatePromptTokens(GenerateReq req) {
        String systemPrompt = systemPrompt(req.scene());
        String userPrompt = buildUserPrompt(req);
        return Math.max(1, systemPrompt.length() + userPrompt.length());
    }

    private List<String> chunkText(String text, int chunkSize) {
        if (text == null || text.isEmpty()) {
            return List.of("");
        }
        List<String> chunks = new ArrayList<>();
        for (int i = 0; i < text.length(); i += chunkSize) {
            chunks.add(text.substring(i, Math.min(text.length(), i + chunkSize)));
        }
        return chunks;
    }

    private String buildLocalFallbackResponse(GenerateReq req) {
        return switch (req.scene()) {
            case "OUTLINE" -> fallbackOutline(req.contextExcerpt());
            case "STRUCT" -> fallbackStructure(req.contextExcerpt());
            case "POLISH" -> fallbackPolish(req.selection());
            case "REWRITE" -> fallbackRewrite(req.selection());
            case "SUMMARY" -> fallbackSummary(req.selection(), req.contextExcerpt());
            case "STYLE_JUDGE" -> fallbackStyleJudge(req.prompt());
            case "VALIDATION_GEN" -> fallbackValidationGen(req.prompt());
            case "SOURCE_NORMALIZE" -> fallbackSourceNormalize(req.prompt());
            case "REVIEW_RISK" -> fallbackReviewRisk(req.prompt(), req.contextExcerpt());
            default -> "当前环境未配置外部 AI key，已切换为本地降级响应。";
        };
    }

    private String fallbackOutline(String context) {
        String title = detectTitle(context);
        return """
                可围绕《%s》按以下结构展开：
                一、问题提出
                1. 任务背景与核心问题
                2. 需要回答的关键判断

                二、正文论证
                1. 概念界定或材料说明
                2. 主要观点一与依据
                3. 主要观点二与补充例证
                4. 可能的反例、限制或边界

                三、结论收束
                1. 回答题目
                2. 总结写作发现
                3. 给出延伸思考
                """.formatted(title);
    }

    private String fallbackStructure(String context) {
        String title = detectTitle(context);
        return """
                针对《%s》，建议采用“三段式主结构 + 段内递进”：
                1. 开头先交代任务对象、写作目标和你的核心判断。
                2. 中间按“观点 - 依据 - 解释”展开，每段只处理一个重点。
                3. 结尾回扣题目，补一句反思或延伸，避免只停留在复述。

                如果当前草稿内容较散，可以优先把相近内容合并，再补过渡句。
                """.formatted(title);
    }

    private String fallbackPolish(String selection) {
        String text = normalizeText(selection);
        if (text.isBlank()) {
            return "请先选中需要润色的内容。";
        }
        return text
                .replace("所以", "因此")
                .replace("很", "较为")
                .replace("然后", "随后");
    }

    private String fallbackRewrite(String selection) {
        String text = normalizeText(selection);
        if (text.isBlank()) {
            return "请先选中需要改写的内容。";
        }
        return "换一种更清晰的表达来说，" + trimTrailingPunctuation(text) + "。";
    }

    private String fallbackSummary(String selection, String context) {
        String base = normalizeText(nonBlank(selection, context));
        if (base.isBlank()) {
            return "这部分内容主要围绕任务要求展开，核心是先明确问题，再给出分析与结论。";
        }
        String gist = base.length() > 60 ? base.substring(0, 60) + "..." : base;
        return "这部分主要说明：" + gist;
    }

    private String fallbackStyleJudge(String prompt) {
        String left = extractBetween(prompt, "Passage A:", "Passage B:");
        String right = extractAfter(prompt, "Passage B:");
        String normalizedLeft = normalizeText(left);
        String normalizedRight = normalizeText(right);
        int lenLeft = normalizedLeft.length();
        int lenRight = normalizedRight.length();
        int sentenceLeft = sentenceCount(normalizedLeft);
        int sentenceRight = sentenceCount(normalizedRight);
        boolean listLeft = hasListShape(left);
        boolean listRight = hasListShape(right);
        double lenDelta = Math.min(1D, Math.abs(lenLeft - lenRight) * 1D / Math.max(60, Math.max(lenLeft, lenRight)));
        double sentenceDelta = Math.min(1D, Math.abs(sentenceLeft - sentenceRight) * 1D / Math.max(1, Math.max(sentenceLeft, sentenceRight)));
        double listDelta = listLeft == listRight ? 0D : 1D;
        double score = round3(Math.min(0.9D, lenDelta * 0.35D + sentenceDelta * 0.30D + listDelta * 0.35D));

        List<String> reasons = new ArrayList<>();
        if (listDelta > 0D) {
            reasons.add("两段的结构化程度明显不同，一段更像列表/提纲，另一段更像自然书写");
        }
        if (lenDelta > 0.2D) {
            reasons.add("两段长度差异较大，展开密度不一致");
        }
        if (sentenceDelta > 0.2D) {
            reasons.add("句子切分和节奏差异明显");
        }
        if (reasons.isEmpty()) {
            reasons.add("两段在节奏和结构上存在一定差异");
        }

        String dominantDiff = listDelta > 0D
                ? "格式与结构化程度"
                : sentenceDelta >= lenDelta ? "句式节奏" : "展开密度";
        try {
            return om.writeValueAsString(Map.of(
                    "probDifferent", score,
                    "confidence", round3(Math.max(0.45D, score)),
                    "dominantDiff", dominantDiff,
                    "reasons", reasons
            ));
        } catch (Exception e) {
            return "{\"probDifferent\":0.55,\"confidence\":0.55,\"dominantDiff\":\"结构差异\",\"reasons\":[\"本地 fallback 无法序列化详细原因\"]}";
        }
    }

    private String fallbackValidationGen(String prompt) {
        String rule = extractBetween(prompt, "Rule:", "Passage:").trim();
        String passage = extractAfter(prompt, "Passage:").trim();
        String type = switch (rule) {
            case "VERSION_JUMP" -> "REWRITE";
            case "STYLE_JUMP" -> "EXPLAIN";
            default -> "EXPLAIN";
        };
        String taskPrompt = switch (type) {
            case "REWRITE" -> "请不看原文，重新改写这段内容，保持核心意思一致，但表达方式必须明显不同。";
            case "SUMMARY" -> "请用自己的话概括这段内容的中心意思和关键论点。";
            default -> "请解释这段内容在你的文章里想表达什么，以及它如何支持你的整体论证。";
        };

        List<String> keywords = fallbackKeywords(passage);
        try {
            return om.writeValueAsString(Map.of(
                    "type", type,
                    "prompt", taskPrompt,
                    "expected_keywords", keywords
            ));
        } catch (Exception e) {
            return "{\"type\":\"EXPLAIN\",\"prompt\":\"请解释这段内容在你的文章里想表达什么，以及它如何支持你的整体论证。\",\"expected_keywords\":[\"核心观点\",\"论证\",\"依据\"]}";
        }
    }

    private List<String> fallbackKeywords(String passage) {
        String normalized = normalizeText(passage);
        if (normalized.isBlank()) {
            return List.of("核心观点", "论证", "依据");
        }
        List<String> keywords = new ArrayList<>();
        for (String token : normalized.split("[，。；：、\\s\\-]+")) {
            String trimmed = token.trim();
            if (trimmed.length() < 2) {
                continue;
            }
            if (!keywords.contains(trimmed)) {
                keywords.add(trimmed);
            }
            if (keywords.size() >= 3) {
                break;
            }
        }
        if (keywords.isEmpty()) {
            return List.of("核心观点", "论证", "依据");
        }
        return keywords;
    }

    private String fallbackSourceNormalize(String prompt) {
        String text = normalizeText(prompt);
        return text.isBlank() ? "{\"label\":\"未知来源\",\"type\":\"UNKNOWN\"}" : text;
    }

    private String fallbackReviewRisk(String prompt, String context) {
        String basis = normalizeText(nonBlank(prompt, context));
        if (basis.isBlank()) {
            return "本地 fallback：当前未配置外部 AI key，建议教师结合风险标签、来源链和时间线进行人工复核。";
        }
        String excerpt = basis.length() > 120 ? basis.substring(0, 120) + "..." : basis;
        return "本地 fallback 审阅建议：优先核对声明、来源链与版本跳变，再结合这段内容做人工判断。\n参考片段：" + excerpt;
    }

    private String detectTitle(String context) {
        String text = normalizeText(context);
        if (text.isBlank()) {
            return "当前任务";
        }
        for (String line : text.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("任务标题：")) {
                return trimmed.substring("任务标题：".length()).trim();
            }
            if (trimmed.startsWith("Task title:")) {
                return trimmed.substring("Task title:".length()).trim();
            }
        }
        return text.length() > 24 ? text.substring(0, 24) : text;
    }

    private String normalizeText(String text) {
        if (text == null) {
            return "";
        }
        return text.replace('\u200b', ' ')
                .replace("\r", "")
                .replaceAll("[ \\t]+", " ")
                .replaceAll("\\n{3,}", "\n\n")
                .trim();
    }

    private String trimTrailingPunctuation(String text) {
        return text.replaceAll("[。！？!?；;，,\\s]+$", "");
    }

    private String extractBetween(String text, String startMarker, String endMarker) {
        if (text == null || text.isBlank()) {
            return "";
        }
        int start = text.indexOf(startMarker);
        if (start < 0) {
            return "";
        }
        start += startMarker.length();
        int end = endMarker == null || endMarker.isBlank() ? -1 : text.indexOf(endMarker, start);
        return end > start ? text.substring(start, end) : text.substring(start);
    }

    private String extractAfter(String text, String marker) {
        return extractBetween(text, marker, null);
    }

    private int sentenceCount(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        String[] parts = text.split("[。！？!?]+");
        int count = 0;
        for (String part : parts) {
            if (!part.isBlank()) {
                count++;
            }
        }
        return Math.max(count, 1);
    }

    private boolean hasListShape(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return text.contains("\n- ")
                || text.contains("\n1.")
                || text.contains("\n2.")
                || text.contains("一、")
                || text.contains("二、");
    }

    private String buildReadableLocalFallbackResponse(GenerateReq req) {
        return switch (req.scene()) {
            case "OUTLINE" -> readableFallbackOutline(req.contextExcerpt());
            case "STRUCT" -> readableFallbackStructure(req.contextExcerpt());
            case "POLISH" -> readableFallbackPolish(req.selection());
            case "REWRITE" -> readableFallbackRewrite(req.selection());
            case "SUMMARY" -> readableFallbackSummary(req.selection(), req.contextExcerpt());
            case "STYLE_JUMP", "STYLE_JUDGE" -> readableFallbackStyleJudge(req.prompt());
            case "VALIDATION_GEN" -> readableFallbackValidationGen(req.prompt());
            case "SOURCE_NORMALIZE" -> readableFallbackSourceNormalize(req.prompt());
            case "REVIEW_RISK" -> readableFallbackReviewRisk(req.prompt(), req.contextExcerpt());
            default -> "当前环境未配置外部 AI key，已切换为本地回退响应。";
        };
    }

    private String readableFallbackOutline(String context) {
        String title = detectReadableFallbackTitle(context);
        return """
                可围绕《%s》按以下结构展开：
                一、问题提出
                1. 交代任务背景与核心问题
                2. 明确文章要回答的判断

                二、正文论证
                1. 先定义核心概念或说明材料范围
                2. 展开观点一，并补充依据
                3. 展开观点二，并补充例证
                4. 说明可能的反例、限制或边界

                三、结论收束
                1. 回答题目
                2. 总结写作发现
                3. 给出延伸思考
                """.formatted(title);
    }

    private String readableFallbackStructure(String context) {
        String title = detectReadableFallbackTitle(context);
        return """
                针对《%s》，建议采用“三段式主结构 + 段内递进”：
                1. 开头先交代任务对象、写作目标和你的核心判断。
                2. 中间按“观点 - 依据 - 解释”展开，每段只处理一个重点。
                3. 结尾回扣题目，再补一句反思或延伸，避免只停留在复述。
                如果当前草稿较散，可以先合并相近内容，再补过渡句。
                """.formatted(title);
    }

    private String readableFallbackPolish(String selection) {
        String text = normalizeText(selection);
        if (text.isBlank()) {
            return "请先选中需要润色的内容。";
        }
        String polished = text
                .replace("所以", "因此")
                .replace("非常", "较为")
                .replace("然后", "随后")
                .replace("觉得", "认为");
        return polished.equals(text) ? "建议润色为：" + text : polished;
    }

    private String readableFallbackRewrite(String selection) {
        String text = normalizeText(selection);
        if (text.isBlank()) {
            return "请先选中需要改写的内容。";
        }
        return "可以换一种更清晰的表达：" + trimReadableTrailingPunctuation(text) + "。";
    }

    private String readableFallbackSummary(String selection, String context) {
        String base = normalizeText(nonBlank(selection, context));
        if (base.isBlank()) {
            return "这部分内容主要围绕任务要求展开，核心是先明确问题，再给出分析与结论。";
        }
        String gist = base.length() > 60 ? base.substring(0, 60) + "..." : base;
        return "这部分主要说明：" + gist;
    }

    private String readableFallbackStyleJudge(String prompt) {
        String left = extractBetween(prompt, "Passage A:", "Passage B:");
        String right = extractAfter(prompt, "Passage B:");
        String normalizedLeft = normalizeText(left);
        String normalizedRight = normalizeText(right);
        int lenLeft = normalizedLeft.length();
        int lenRight = normalizedRight.length();
        int sentenceLeft = readableSentenceCount(normalizedLeft);
        int sentenceRight = readableSentenceCount(normalizedRight);
        boolean listLeft = hasReadableListShape(left);
        boolean listRight = hasReadableListShape(right);
        double lenDelta = Math.min(1D, Math.abs(lenLeft - lenRight) * 1D / Math.max(60, Math.max(lenLeft, lenRight)));
        double sentenceDelta = Math.min(1D, Math.abs(sentenceLeft - sentenceRight) * 1D / Math.max(1, Math.max(sentenceLeft, sentenceRight)));
        double listDelta = listLeft == listRight ? 0D : 1D;
        double score = round3(Math.min(0.9D, lenDelta * 0.35D + sentenceDelta * 0.30D + listDelta * 0.35D));

        List<String> reasons = new ArrayList<>();
        if (listDelta > 0D) {
            reasons.add("两段的结构化程度明显不同，一段更像提纲或列表，另一段更像自然段。");
        }
        if (lenDelta > 0.2D) {
            reasons.add("两段长度差异较大，展开密度不一致。");
        }
        if (sentenceDelta > 0.2D) {
            reasons.add("两段句式切分和节奏差异明显。");
        }
        if (reasons.isEmpty()) {
            reasons.add("两段在节奏和结构上存在一定差异。");
        }

        String dominantDiff = listDelta > 0D
                ? "格式与结构化程度"
                : sentenceDelta >= lenDelta ? "句式节奏" : "展开密度";
        try {
            return om.writeValueAsString(Map.of(
                    "probDifferent", score,
                    "confidence", round3(Math.max(0.45D, score)),
                    "dominantDiff", dominantDiff,
                    "reasons", reasons
            ));
        } catch (Exception e) {
            return "{\"probDifferent\":0.55,\"confidence\":0.55,\"dominantDiff\":\"结构差异\",\"reasons\":[\"本地 fallback 无法序列化详细原因\"]}";
        }
    }

    private String readableFallbackValidationGen(String prompt) {
        String rule = extractBetween(prompt, "Rule:", "Passage:").trim();
        String passage = extractAfter(prompt, "Passage:").trim();
        String type = switch (rule) {
            case "VERSION_JUMP" -> "REWRITE";
            case "STYLE_JUMP" -> "EXPLAIN";
            default -> "EXPLAIN";
        };
        String taskPrompt = switch (type) {
            case "REWRITE" -> "请不看原文，重新改写这段内容，保持核心意思一致，但表达方式必须明显不同。";
            case "SUMMARY" -> "请用自己的话概括这段内容的中心意思和关键论点。";
            default -> "请解释这段内容在你的文章里想表达什么，以及它如何支撑你的整体论证。";
        };

        List<String> keywords = readableFallbackKeywords(passage);
        try {
            return om.writeValueAsString(Map.of(
                    "type", type,
                    "prompt", taskPrompt,
                    "expected_keywords", keywords
            ));
        } catch (Exception e) {
            return "{\"type\":\"EXPLAIN\",\"prompt\":\"请解释这段内容在你的文章里想表达什么，以及它如何支撑你的整体论证。\",\"expected_keywords\":[\"核心观点\",\"论证\",\"依据\"]}";
        }
    }

    private List<String> readableFallbackKeywords(String passage) {
        String normalized = normalizeText(passage);
        if (normalized.isBlank()) {
            return List.of("核心观点", "论证", "依据");
        }
        List<String> keywords = new ArrayList<>();
        for (String token : normalized.split("[，。；：、\\s\\-]+")) {
            String trimmed = token.trim();
            if (trimmed.length() < 2) {
                continue;
            }
            if (!keywords.contains(trimmed)) {
                keywords.add(trimmed);
            }
            if (keywords.size() >= 3) {
                break;
            }
        }
        if (keywords.isEmpty()) {
            return List.of("核心观点", "论证", "依据");
        }
        return keywords;
    }

    private String readableFallbackSourceNormalize(String prompt) {
        String text = normalizeText(prompt);
        return text.isBlank() ? "{\"label\":\"未知来源\",\"type\":\"UNKNOWN\"}" : text;
    }

    private String readableFallbackReviewRisk(String prompt, String context) {
        String basis = normalizeText(nonBlank(prompt, context));
        if (basis.isBlank()) {
            return "本地 fallback：当前未配置外部 AI key，建议教师结合风险标签、来源链和时间线进行人工复核。";
        }
        String excerpt = basis.length() > 120 ? basis.substring(0, 120) + "..." : basis;
        return "本地 fallback 审阅建议：优先核对声明、来源链与版本跳变，再结合这段内容做人工作判断。\n参考片段：" + excerpt;
    }

    private String detectReadableFallbackTitle(String context) {
        String text = normalizeText(context);
        if (text.isBlank()) {
            return "当前任务";
        }
        for (String line : text.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isBlank()) {
                continue;
            }
            if (trimmed.startsWith("任务标题：")) {
                String candidate = trimmed.substring("任务标题：".length()).trim();
                return looksCorruptedFallbackText(candidate) ? "当前任务" : candidate;
            }
            if (trimmed.startsWith("Task title:")) {
                String candidate = trimmed.substring("Task title:".length()).trim();
                return looksCorruptedFallbackText(candidate) ? "当前任务" : candidate;
            }
            if (trimmed.startsWith("任务标题:")) {
                String candidate = trimmed.substring("任务标题:".length()).trim();
                return looksCorruptedFallbackText(candidate) ? "当前任务" : candidate;
            }

            int colon = Math.max(trimmed.lastIndexOf('：'), trimmed.lastIndexOf(':'));
            String candidate = colon >= 0 && colon < trimmed.length() - 1
                    ? trimmed.substring(colon + 1).trim()
                    : trimmed;
            while (!candidate.isEmpty() && !Character.isLetterOrDigit(candidate.charAt(0))) {
                candidate = candidate.substring(1).trim();
            }
            if (candidate.isBlank() || looksCorruptedFallbackText(candidate)) {
                return "当前任务";
            }
            return candidate.length() > 24 ? candidate.substring(0, 24) : candidate;
        }
        return text.length() > 24 ? text.substring(0, 24) : text;
    }

    private boolean looksCorruptedFallbackText(String text) {
        if (text == null || text.isBlank()) {
            return true;
        }
        int badChars = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '?' || ch == '\uFFFD') {
                badChars++;
            }
        }
        return badChars > 0 && badChars * 2 >= text.length();
    }

    private String trimReadableTrailingPunctuation(String text) {
        return text.replaceAll("[。！？!?，,；;：:\\s]+$", "");
    }

    private int readableSentenceCount(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        String[] parts = text.split("[。！？!?]+");
        int count = 0;
        for (String part : parts) {
            if (!part.isBlank()) {
                count++;
            }
        }
        return Math.max(count, 1);
    }

    private boolean hasReadableListShape(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return text.contains("\n- ")
                || text.contains("\n1.")
                || text.contains("\n2.")
                || text.contains("\n一、")
                || text.contains("\n二、")
                || text.startsWith("一、")
                || text.startsWith("二、");
    }

    private String nonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary;
        }
        return fallback == null ? "" : fallback;
    }

    private double round3(double value) {
        return Math.round(value * 1000D) / 1000D;
    }

    private boolean rejectEmptyStream(AiCallLogEntity call, StringBuilder content,
                                      Sinks.Many<ServerSentEvent<String>> sink) {
        if (!content.toString().isBlank()) return false;
        markFailed(call, "");
        sink.tryEmitNext(ServerSentEvent.<String>builder().event("error")
                .data("{\"code\":1302,\"msg\":\"AI 服务未返回有效内容，请重试\"}").build());
        sink.tryEmitComplete();
        return true;
    }

    private Flux<ServerSentEvent<String>> errorFlux(int code, String msg) {
        try {
            return Flux.just(ServerSentEvent.<String>builder()
                    .event("error")
                    .data(om.writeValueAsString(Map.of("code", code, "msg", msg)))
                    .build());
        } catch (Exception e) {
            return Flux.empty();
        }
    }

    private record StudentUpstream(WebClient client,
                                   String model,
                                   String key,
                                   String provider,
                                   boolean fallback) {}

    private record Validation(boolean isStudentScene,
                              boolean isTeacherScene,
                              Long studentId,
                              int errorCode,
                              String errorMessage) {}
}
