package com.jixue.backend.common;

public record ApiResponse<T>(int code, T data, String msg, String traceId) {
    public static <T> ApiResponse<T> ok(T data) { return new ApiResponse<>(0, data, "ok", null); }
    public static <T> ApiResponse<T> err(int code, String msg) { return new ApiResponse<>(code, null, msg, null); }
}
