package com.serverless.app.util;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.Date;
import java.text.SimpleDateFormat;
import java.util.Base64;

import com.amazonaws.services.lambda.runtime.Context;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serverless.app.auth.AuthInfo;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;

public class Utility {

    private static final ObjectMapper objectMapper = new ObjectMapper();
    private static final SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

    public static Map<String, String> createHeaders() {
        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("X-amazon-author", "Sunil");
        headers.put("X-amazon-apiVersion", "v2");
        headers.put("Access-Control-Allow-Origin", "*");
        headers.put("Access-Control-Allow-Methods", "GET,POST,PUT,DELETE,OPTIONS");
        headers.put("Access-Control-Allow-Headers", "Content-Type,Authorization");
        return headers;
    }

    public static String generateId() {
        return UUID.randomUUID().toString();
    }

    public static String getCurrentTimestamp() {
        return dateFormat.format(new Date());
    }

    public static String convertObjToString(Object obj, Context context) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (JsonProcessingException e) {
            if (context != null) context.getLogger().log("Error while converting obj to string:::" + e.getMessage());
            return null;
        }
    }

    public static <T> T convertStringToObj(String jsonString, Class<T> clazz, Context context) {
        try {
            return objectMapper.readValue(jsonString, clazz);
        } catch (JsonProcessingException e) {
            if (context != null) context.getLogger().log("Error while converting string to obj:::" + e.getMessage());
            return null;
        }
    }

    public static Map<String, String> parseQueryString(String queryString) {
        Map<String, String> queryParams = new HashMap<>();
        if (queryString != null) {
            String[] pairs = queryString.split("&");
            for (String pair : pairs) {
                String[] keyValue = pair.split("=");
                if (keyValue.length == 2) {
                    queryParams.put(keyValue[0], keyValue[1]);
                }
            }
        }
        return queryParams;
    }

    public static AuthInfo getAuthInfo(APIGatewayProxyRequestEvent request, Context context) {
        try {
            try {
                Map<String, Object> authorizer = request.getRequestContext() != null ? request.getRequestContext().getAuthorizer() : null;
                if (authorizer != null) {
                    Object claimsObj = authorizer.get("claims");
                    if (claimsObj instanceof Map) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> claims = (Map<String, Object>) claimsObj;
                        String userId = (String) claims.get("sub");
                        String role = null;
                        if (claims.get("custom:role") != null) role = (String) claims.get("custom:role");
                        else if (claims.get("cognito:groups") != null) {
                            Object groups = claims.get("cognito:groups");
                            role = extractRoleFromGroups(groups);
                        }
                        return new AuthInfo(userId, role, claims);
                    }
                }
            } catch (Exception e) {
                if (context != null) context.getLogger().log("Authorizer parse error: " + e.getMessage());
            }

            Map<String, String> headers = request.getHeaders();
            if (headers != null) {
                String authHeader = null;
                for (String k : headers.keySet()) {
                    if ("authorization".equalsIgnoreCase(k)) {
                        authHeader = headers.get(k);
                        break;
                    }
                }
                if (authHeader != null) {
                    if (authHeader.startsWith("Bearer ")) {
                        String token = authHeader.substring(7).trim();
                        if (JwtUtil.validateToken(token)) {
                            String userId = JwtUtil.getUserIdFromToken(token);
                            String role = JwtUtil.getRoleFromToken(token);
                            Map<String, Object> claims = new HashMap<>();
                            claims.put("email", JwtUtil.getEmailFromToken(token));
                            return new AuthInfo(userId, role, claims);
                        }
                    } else if (authHeader.startsWith("Basic ")) {
                        try {
                            String decoded = new String(Base64.getDecoder().decode(authHeader.substring(6)));
                            String[] parts = decoded.split(":");
                            if (parts.length >= 2) {
                                String userId = parts[0];
                                String role = parts[1];
                                return new AuthInfo(userId, role, null);
                            }
                        } catch (Exception e) {
                            if (context != null) context.getLogger().log("Basic auth parse error: " + e.getMessage());
                        }
                    }
                }
            }
        } catch (Exception e) {
            if (context != null) context.getLogger().log("getAuthInfo error: " + e.getMessage());
        }
        return null;
    }

    private static String extractRoleFromGroups(Object groupsObj) {
        if (groupsObj == null) return null;
        try {
            if (groupsObj instanceof String) {
                String s = (String) groupsObj;
                if (s.startsWith("[") && s.endsWith("]")) {
                    s = s.replaceAll("[\\[\\]\"]", "");
                }
                String[] parts = s.split(",");
                return parts.length > 0 ? parts[0].trim() : null;
            } else if (groupsObj instanceof java.util.List) {
                @SuppressWarnings("unchecked")
                java.util.List<Object> list = (java.util.List<Object>) groupsObj;
                if (!list.isEmpty()) return String.valueOf(list.get(0));
            }
        } catch (Exception ignored) {}
        return null;
    }
}
