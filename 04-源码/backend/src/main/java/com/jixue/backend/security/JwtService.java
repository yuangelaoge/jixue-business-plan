package com.jixue.backend.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Map;

@Service
public class JwtService {
    private static final Logger log = LoggerFactory.getLogger(JwtService.class);

    private final SecretKey key;
    private final Duration accessTtl;
    private final Duration refreshTtl;

    public JwtService(@Value("${jixue.jwt.secret}") String secretB64,
                      @Value("${jixue.jwt.access-ttl-min}") long accessMin,
                      @Value("${jixue.jwt.refresh-ttl-days}") long refreshDays) {
        this.key = resolveKey(secretB64);
        this.accessTtl = Duration.ofMinutes(accessMin);
        this.refreshTtl = Duration.ofDays(refreshDays);
    }

    public String issueAccess(Long userId, String role, int authVersion) {
        return build(userId, role, authVersion, "access", accessTtl);
    }

    public String issueRefresh(Long userId, String role, int authVersion) {
        return build(userId, role, authVersion, "refresh", refreshTtl);
    }

    private String build(Long uid, String role, int authVersion, String typ, Duration ttl) {
        Instant now = Instant.now();
        return Jwts.builder()
                .claims(Map.of("uid", uid, "role", role, "typ", typ, "ver", authVersion))
                .subject(String.valueOf(uid))
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ttl)))
                .signWith(key)
                .compact();
    }

    public Claims parse(String token) {
        return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
    }

    private SecretKey resolveKey(String secretB64) {
        if (secretB64 != null && !secretB64.isBlank()) {
            byte[] bytes = Decoders.BASE64.decode(secretB64);
            return Keys.hmacShaKeyFor(bytes);
        }
        byte[] bytes = new byte[64];
        new SecureRandom().nextBytes(bytes);
        log.warn("JIXUE_JWT_SECRET is not configured. Generated an in-memory signing key; all tokens will be invalid after restart.");
        return Keys.hmacShaKeyFor(bytes);
    }
}
