package com.jixue.backend.common;

/** 与前端 Writing.tsx computeWc 一致：中文按字符，英文按连续字母块 */
public final class WordCount {
    private WordCount() {}
    public static int compute(String text) {
        if (text == null || text.isEmpty()) return 0;
        int count = 0;
        boolean inWord = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u4e00' && c <= '\u9fa5') {
                count++;
                inWord = false;
            } else if (Character.isLetter(c) || Character.isDigit(c)) {
                if (!inWord) { count++; inWord = true; }
            } else {
                inWord = false;
            }
        }
        return count;
    }
}
