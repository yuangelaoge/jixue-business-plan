package com.jixue.backend.common;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public ApiResponse<Void> onBiz(BizException e) {
        log.warn("biz error code={} msg={}", e.code, e.getMessage());
        return ApiResponse.err(e.code, e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ApiResponse<Void> onValidation(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .findFirst().map(f -> f.getField() + " " + f.getDefaultMessage()).orElse("参数非法");
        return ApiResponse.err(ErrorCode.INVALID_PARAM, msg);
    }

    @ExceptionHandler({OptimisticLockingFailureException.class, PessimisticLockingFailureException.class})
    public ApiResponse<Void> onConcurrentWrite(Exception e) {
        return ApiResponse.err(ErrorCode.VERSION_CONFLICT, "内容或状态已更新，请刷新后重试");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ApiResponse<Void> onMalformedBody(HttpMessageNotReadableException e) {
        return ApiResponse.err(ErrorCode.INVALID_PARAM, "请求内容格式不正确");
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiResponse<Void>> onAuth(AuthenticationException e) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.err(ErrorCode.UNAUTHORIZED, e.getMessage()));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiResponse<Void>> onForbidden(AccessDeniedException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiResponse.err(ErrorCode.FORBIDDEN, e.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ApiResponse<Void> onAny(Exception e, HttpServletRequest req) {
        log.error("unhandled error path={}", req.getRequestURI(), e);
        return ApiResponse.err(ErrorCode.SYSTEM_ERROR, "操作未完成，请稍后重试；若持续失败请联系管理员");
    }
}
