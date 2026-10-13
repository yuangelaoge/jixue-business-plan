package com.jixue.backend.security;

import com.jixue.backend.domain.UserEntity;
import com.jixue.backend.repo.Repos.UserRepo;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class JwtFilter extends OncePerRequestFilter {
    private final JwtService jwt;
    private final UserRepo userRepo;

    public JwtFilter(JwtService jwt, UserRepo userRepo) {
        this.jwt = jwt;
        this.userRepo = userRepo;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse resp, FilterChain chain)
            throws ServletException, IOException {
        String h = req.getHeader("Authorization");
        if (h != null && h.startsWith("Bearer ")) {
            try {
                Claims c = jwt.parse(h.substring(7));
                if (!"access".equals(c.get("typ", String.class))) {
                    throw new RuntimeException("not access token");
                }
                Long uid = c.get("uid", Number.class).longValue();
                String role = c.get("role", String.class);
                Number tokenVersion = c.get("ver", Number.class);
                UserEntity user = userRepo.findById(uid).orElseThrow();
                if (!isUserEnabled(user)) {
                    throw new RuntimeException("disabled user");
                }
                if (!role.equals(user.getRole())) {
                    throw new RuntimeException("role changed");
                }
                if (tokenVersion == null || tokenVersion.intValue() != currentAuthVersion(user)) {
                    throw new RuntimeException("token revoked");
                }
                var principal = new CurrentUser.JwtPrincipal(uid, role);
                var auth = new UsernamePasswordAuthenticationToken(principal, null,
                        List.of(new SimpleGrantedAuthority("ROLE_" + role)));
                SecurityContextHolder.getContext().setAuthentication(auth);
            } catch (Exception ignored) {
                SecurityContextHolder.clearContext();
            }
        }
        chain.doFilter(req, resp);
    }

    private boolean isUserEnabled(UserEntity user) {
        return user.getStatus() == null || user.getStatus() == 0;
    }

    private int currentAuthVersion(UserEntity user) {
        return user.getAuthVersion() == null ? 0 : user.getAuthVersion();
    }
}
