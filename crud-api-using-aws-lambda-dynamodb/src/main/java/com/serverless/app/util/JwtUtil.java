package com.serverless.app.util;

import io.jsonwebtoken.*;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;

import java.security.Key;
import java.util.Date;

public class JwtUtil {

    private static final String SECRET_ENV = System.getenv("JWT_SECRET");
    private static final long EXPIRATION_MS;
    private static final Key SIGNING_KEY;

    static {
        long defaultExp = 24L * 60L * 60L * 1000L; // 24h
        String expStr = System.getenv("JWT_EXPIRATION_MS");
        if (expStr != null) {
            try { defaultExp = Long.parseLong(expStr); } catch (Exception ignored) {}
        }
        EXPIRATION_MS = defaultExp;

        if (SECRET_ENV != null && !SECRET_ENV.trim().isEmpty()) {
            byte[] keyBytes = Decoders.BASE64.decode(SECRET_ENV);
            SIGNING_KEY = Keys.hmacShaKeyFor(keyBytes);
        } else {
            SIGNING_KEY = Keys.secretKeyFor(SignatureAlgorithm.HS256);
            System.out.println("WARNING: JWT_SECRET not set. Using ephemeral key (tokens will not be persistent across restarts).");
        }
    }

    public static String generateToken(String userId, String email, String role) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .setSubject(userId)
                .claim("email", email)
                .claim("role", role)
                .setIssuedAt(new Date(now))
                .setExpiration(new Date(now + EXPIRATION_MS))
                .signWith(SIGNING_KEY, SignatureAlgorithm.HS256)
                .compact();
    }

    public static boolean validateToken(String token) {
        try {
            Jwts.parserBuilder().setSigningKey(SIGNING_KEY).build().parseClaimsJws(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    public static String getUserIdFromToken(String token) {
        Claims c = Jwts.parserBuilder().setSigningKey(SIGNING_KEY).build().parseClaimsJws(token).getBody();
        return c.getSubject();
    }

    public static String getEmailFromToken(String token) {
        Claims c = Jwts.parserBuilder().setSigningKey(SIGNING_KEY).build().parseClaimsJws(token).getBody();
        return c.get("email", String.class);
    }

    public static String getRoleFromToken(String token) {
        Claims c = Jwts.parserBuilder().setSigningKey(SIGNING_KEY).build().parseClaimsJws(token).getBody();
        return c.get("role", String.class);
    }
}
