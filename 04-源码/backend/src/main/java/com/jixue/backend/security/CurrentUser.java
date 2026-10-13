package com.jixue.backend.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

public final class CurrentUser {
    private CurrentUser() {}

    public static Long id() {
        var p = principal();
        return p == null ? null : p.id();
    }
    public static String role() {
        var p = principal();
        return p == null ? null : p.role();
    }
    public static boolean isAdmin() { return "ADMIN".equals(role()); }
    public static boolean isTeacher() { return "TEACHER".equals(role()); }
    public static boolean isStudent() { return "STUDENT".equals(role()); }

    public static JwtPrincipal principal() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a == null) return null;
        Object p = a.getPrincipal();
        return p instanceof JwtPrincipal jp ? jp : null;
    }

    public record JwtPrincipal(Long id, String role) {}
}
