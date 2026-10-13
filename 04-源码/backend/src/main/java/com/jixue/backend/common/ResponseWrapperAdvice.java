package com.jixue.backend.common;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * 把所有 @RestController 返回值自动包裹为 {code,data,msg}。
 * 已是 ApiResponse 的直接透传；SSE（text/event-stream）与 /v3/api-docs 不包裹。
 */
@RestControllerAdvice(basePackages = "com.jixue.backend")
public class ResponseWrapperAdvice implements ResponseBodyAdvice<Object> {

    private final ObjectMapper om;
    public ResponseWrapperAdvice(ObjectMapper om) { this.om = om; }

    @Override
    public boolean supports(MethodParameter returnType, Class<? extends HttpMessageConverter<?>> ct) {
        // 跳过 reactive / SSE 流式返回类型
        Class<?> rt = returnType.getParameterType();
        if (rt.getName().startsWith("reactor.core.publisher.")) return false;
        if (rt.getName().equals("org.springframework.web.servlet.mvc.method.annotation.SseEmitter")) return false;
        return true;
    }

    @Override
    public Object beforeBodyWrite(Object body, MethodParameter rt, MediaType selected,
                                  Class<? extends HttpMessageConverter<?>> ct,
                                  ServerHttpRequest req, ServerHttpResponse resp) {
        String path = req.getURI().getPath();
        if (path.startsWith("/v3/api-docs") || path.startsWith("/swagger-ui")) return body;
        if (MediaType.TEXT_EVENT_STREAM.equals(selected) || MediaType.APPLICATION_OCTET_STREAM.equals(selected)) return body;
        if (body instanceof ApiResponse<?>) return body;
        if (body instanceof String s) {
            try { return om.writeValueAsString(ApiResponse.ok(s)); }
            catch (JsonProcessingException e) { return s; }
        }
        return ApiResponse.ok(body);
    }
}
