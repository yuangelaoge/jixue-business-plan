package com.jixue.backend.ai;

import java.util.Map;
import java.util.regex.Pattern;

public final class PromptTemplates {
    private PromptTemplates() {}

    public static final Map<String, String> SYSTEM = Map.of(
            "OUTLINE", "You are an academic writing coach.",
            "STRUCT", "You are an academic writing coach focused on structure and organization.",
            "POLISH", "You polish student writing without changing meaning, evidence, or claims.",
            "REWRITE", "You rewrite student writing more clearly without adding new facts.",
            "SUMMARY", "You summarize student writing objectively.",
            "REVIEW_RISK", "You are an academic integrity review assistant. Stay factual and concise.",
            "VALIDATION_GEN", "You design short validation tasks to check whether the student truly understands the suspicious passage. Output strict JSON only.",
            "STYLE_JUDGE", "You compare two passages for style consistency. Output strict JSON only.",
            "SOURCE_NORMALIZE", "You normalize source descriptions into a concise, structured format."
    );

    private static final Pattern PII_PHONE = Pattern.compile("1[3-9]\\d{9}");
    private static final Pattern PII_ID = Pattern.compile("\\d{17}[\\dXx]");
    private static final Pattern PII_STUDENT = Pattern.compile("\\b(\\d{8,12})\\b");

    public static String sanitize(String text) {
        if (text == null) {
            return "";
        }
        String sanitized = PII_PHONE.matcher(text).replaceAll("[PHONE]");
        sanitized = PII_ID.matcher(sanitized).replaceAll("[ID]");
        sanitized = PII_STUDENT.matcher(sanitized).replaceAll("[STUDENT_ID]");
        return sanitized.length() > 4000 ? sanitized.substring(0, 4000) : sanitized;
    }

    public static String trimContext(String ctx) {
        if (ctx == null) {
            return "";
        }
        return ctx.length() > 2000 ? ctx.substring(0, 2000) : ctx;
    }
}
