package com.feng.documentstore.utils;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

@Component
public class JwtUtil {

    private static final int MIN_KEY_BYTES = 32;

    @Value("${jwt.secret-key}")
    private String secretKey;

    @Value("${jwt.expiration-time}")
    private long expirationTime;

    public String generateToken(Long userId, int tokenVersion) {
        Date now = new Date();
        Date expirationDate = new Date(now.getTime() + expirationTime);

        return Jwts.builder()
                .setSubject(String.valueOf(userId))
                .claim("tv", tokenVersion)
                .setIssuedAt(now)
                .setExpiration(expirationDate)
                .signWith(signingKey(), SignatureAlgorithm.HS256)
                .compact();
    }

    public Long getUserId(String token) {
        return Long.valueOf(parseClaims(token).getSubject());
    }

    public int getTokenVersion(String token) {
        Object tv = parseClaims(token).get("tv");
        if (tv instanceof Number) {
            return ((Number) tv).intValue();
        }
        if (tv == null) {
            throw new IllegalArgumentException("missing tokenVersion claim");
        }
        return Integer.parseInt(String.valueOf(tv));
    }

    public boolean validateToken(String token) {
        try {
            parseClaims(token);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private Claims parseClaims(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(signingKey())
                .build()
                .parseClaimsJws(token)
                .getBody();
    }

    @PostConstruct
    void checkKey() {
        signingKey();
    }

    private SecretKey signingKey() {
        if (secretKey == null) {
            throw new IllegalStateException("jwt.secret-key is not configured");
        }
        byte[] keyBytes = secretKey.getBytes(StandardCharsets.UTF_8);
        // HS256 requires >= 256-bit key. Fail instead of zero-padding a weak key.
        if (keyBytes.length < MIN_KEY_BYTES) {
            throw new IllegalStateException("jwt.secret-key must be at least " + MIN_KEY_BYTES + " bytes");
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }
}
