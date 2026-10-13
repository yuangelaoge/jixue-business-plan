package com.jixue.backend.ai;

import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

@RestController
public class AiController {
    private final AiService aiService;
    private final AiRequestAccessService access;
    public AiController(AiService aiService, AiRequestAccessService access) {
        this.aiService = aiService;
        this.access = access;
    }

    /** 学生 AI（SSE）· §7.3.4 —— 使用学生 key */
    @PostMapping(value = "/api/v1/student/ai/generate", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> studentGenerate(@RequestBody AiService.GenerateReq req) {
        access.requireStudent(req);
        return aiService.streamGenerate(req, false);
    }

    /** 教师 AI 辅助审查（SSE）· 前端教师审查页使用。设计文档未直出该路由：见 memory 登记 */
    @PostMapping(value = "/api/v1/teacher/ai/review", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> teacherReview(@RequestBody AiService.GenerateReq req) {
        access.requireTeacher(req);
        AiService.GenerateReq fixed = new AiService.GenerateReq(
                req.submissionId(),
                req.scene() == null ? "REVIEW_RISK" : req.scene(),
                req.prompt(), req.selection(), req.contextExcerpt());
        return aiService.streamGenerate(fixed, true);
    }
}
