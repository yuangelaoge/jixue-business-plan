package com.jixue.backend.common;

/** 附录 A · 与前端 src/types/enums.ts ErrorCode 对齐 */
public final class ErrorCode {
    public static final int OK = 0;
    public static final int INVALID_PARAM = 1001;
    public static final int NOT_FOUND = 1002;
    public static final int BIZ_STATE_INVALID = 1003;
    public static final int VERSION_CONFLICT = 1101;
    public static final int CLIPBOARD_TOKEN_INVALID = 1201;
    public static final int PASTE_BLOCKED = 1202;
    public static final int AI_QUOTA_EXCEEDED = 1301;
    public static final int AI_UPSTREAM_FAIL = 1302;
    public static final int DECLARATION_MISSING = 1401;
    public static final int REFLECTION_MISSING = 1402;
    public static final int WORD_COUNT_FAIL = 1403;
    public static final int UNAUTHORIZED = 2001;
    public static final int FORBIDDEN = 2002;
    public static final int SYSTEM_ERROR = 9001;
    public static final int UPSTREAM_UNREACHABLE = 9002;
    private ErrorCode() {}
}
