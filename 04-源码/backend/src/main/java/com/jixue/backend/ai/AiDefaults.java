package com.jixue.backend.ai;

/** Public upstream defaults and runtime configuration; credentials have no built-in values. */
public final class AiDefaults {

    public static final String BASE_URL = setting("JIXUE_AI_BASE_URL", "https://api.siliconflow.cn/v1");
    public static final String MODEL = setting("JIXUE_AI_MODEL", "deepseek-ai/DeepSeek-V3.2");
    public static final String SHARED_KEY = setting("JIXUE_AI_KEY", "");
    public static final String STUDENT_PRIMARY_BASE_URL = setting("JIXUE_AI_STUDENT_BASE_URL", "https://api.deepseek.com");
    public static final String STUDENT_PRIMARY_MODEL = setting("JIXUE_AI_STUDENT_MODEL", "deepseek-v4-flash");
    public static final String STUDENT_PRIMARY_KEY = setting("JIXUE_AI_STUDENT_KEY", "");
    public static final String STYLE_JUDGE_BASE_URL = setting("JIXUE_AI_STYLE_JUDGE_BASE_URL", STUDENT_PRIMARY_BASE_URL);
    public static final String STYLE_JUDGE_MODEL = setting("JIXUE_AI_STYLE_JUDGE_MODEL", "deepseek-v4-flash");
    public static final String STYLE_JUDGE_KEY = setting("JIXUE_AI_STYLE_JUDGE_KEY", STUDENT_PRIMARY_KEY);
    public static final String STUDENT_FALLBACK_BASE_URL = setting("JIXUE_AI_STUDENT_FALLBACK_BASE_URL", BASE_URL);
    public static final String STUDENT_FALLBACK_MODEL = setting("JIXUE_AI_STUDENT_FALLBACK_MODEL", MODEL);
    public static final String STUDENT_FALLBACK_KEY = setting("JIXUE_AI_STUDENT_FALLBACK_KEY", SHARED_KEY);
    public static final String TEACHER_WS_URL = setting("JIXUE_AI_TEACHER_WS_URL", "wss://maas-api.cn-huabei-1.xf-yun.com/v1.1/chat");
    public static final String TEACHER_APP_ID = setting("JIXUE_AI_TEACHER_APP_ID", "");
    public static final String TEACHER_API_KEY = setting("JIXUE_AI_TEACHER_API_KEY", "");
    public static final String TEACHER_API_SECRET = setting("JIXUE_AI_TEACHER_API_SECRET", "");
    public static final String TEACHER_DOMAIN = setting("JIXUE_AI_TEACHER_DOMAIN", "xop3qwen32b");
    public static final String TEACHER_PATCH_ID = setting("JIXUE_AI_TEACHER_PATCH_ID", "2046496199365115904");
    public static final boolean LOCAL_FALLBACK_ENABLED = false;
    public static final int MAX_WORDS = 800;
    public static final int STUDENT_DAILY_TOKEN_LIMIT = 10000;

    private AiDefaults() {
    }

    private static String setting(String key, String fallback) {
        String value = System.getProperty(key);
        if (value == null) {
            value = System.getenv(key);
        }
        return value == null ? fallback : value.trim();
    }
}
