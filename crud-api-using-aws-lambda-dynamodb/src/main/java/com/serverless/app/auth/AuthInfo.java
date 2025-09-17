package com.serverless.app.auth;

import java.util.Map;

public class AuthInfo {
    private final String userId;
    private final String role;
    private final Map<String, Object> claims;

    public AuthInfo(String userId, String role, Map<String, Object> claims) {
        this.userId = userId;
        this.role = role;
        this.claims = claims;
    }

    public String getUserId() { return userId; }
    public String getRole() { return role; }
    public Map<String, Object> getClaims() { return claims; }
}
