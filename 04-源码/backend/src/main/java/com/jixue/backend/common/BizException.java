package com.jixue.backend.common;

public class BizException extends RuntimeException {
    public final int code;
    public BizException(int code, String msg) { super(msg); this.code = code; }
    public static BizException invalidParam(String msg) { return new BizException(ErrorCode.INVALID_PARAM, msg); }
    public static BizException notFound(String msg) { return new BizException(ErrorCode.NOT_FOUND, msg); }
    public static BizException stateInvalid(String msg) { return new BizException(ErrorCode.BIZ_STATE_INVALID, msg); }
    public static BizException forbidden(String msg) { return new BizException(ErrorCode.FORBIDDEN, msg); }
}
