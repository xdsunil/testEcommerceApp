package com.serverless.app.auth;

import com.amazonaws.services.lambda.runtime.Context;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jwt.JWTClaimsSet;

import java.net.URL;
import java.io.InputStream;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.security.interfaces.RSAPublicKey;
import java.util.*;

public class CognitoJwtVerifier {

    private static final ObjectMapper mapper = new ObjectMapper();
    private static JWKSet jwkSet;
    private static long jwkFetchedAt = 0L;
    private static final long JWKS_REFRESH_MS = 60 * 60 * 1000L; // refresh every hour

    private static void ensureJwks(String region, String userPoolId, Context context) {
        long now = System.currentTimeMillis();
        if (jwkSet != null && (now - jwkFetchedAt) < JWKS_REFRESH_MS) return;

        try {
            String jwksUrl = "https://cognito-idp." + region + ".amazonaws.com/" + userPoolId + "/.well-known/jwks.json";
            URL url = new URL(jwksUrl);
            try (InputStream in = url.openStream(); BufferedReader br = new BufferedReader(new InputStreamReader(in))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                jwkSet = JWKSet.parse(sb.toString());
                jwkFetchedAt = System.currentTimeMillis();
            }
        } catch (Exception e) {
            if (context != null) context.getLogger().log("Failed to fetch Cognito JWKS: " + e.getMessage());
        }
    }

    public static Map<String, String> validateAndExtract(String token, Context context) {
        Map<String, String> out = new HashMap<>();
        try {
            String region = System.getenv("COGNITO_REGION");
            String userPoolId = System.getenv("COGNITO_USER_POOL_ID");
            String appClientId = System.getenv("COGNITO_APP_CLIENT_ID");

            if (region == null || userPoolId == null) {
                out.put("error", "Cognito not configured");
                return out;
            }

            ensureJwks(region, userPoolId, context);
            if (jwkSet == null) {
                out.put("error", "Unable to load Cognito public keys");
                return out;
            }

            SignedJWT jwt = SignedJWT.parse(token);
            String kid = jwt.getHeader().getKeyID();
            JWK jwk = jwkSet.getKeyByKeyId(kid);
            if (jwk == null) {
                out.put("error", "Invalid token (kid mismatch).");
                return out;
            }

            RSAKey rsaKey = (RSAKey) jwk;
            RSAPublicKey pubKey = rsaKey.toRSAPublicKey();
            RSASSAVerifier verifier = new RSASSAVerifier(pubKey);
            if (!jwt.verify(verifier)) {
                out.put("error", "Invalid token signature.");
                return out;
            }

            JWTClaimsSet claims = jwt.getJWTClaimsSet();

            String expectedIss = "https://cognito-idp." + region + ".amazonaws.com/" + userPoolId;
            if (!expectedIss.equals(claims.getIssuer())) {
                out.put("error", "Invalid token issuer.");
                return out;
            }

            Date exp = claims.getExpirationTime();
            if (exp == null || exp.before(new Date())) {
                out.put("error", "Token expired. Please login again to get a new token.");
                return out;
            }

            if (appClientId != null && !appClientId.isEmpty()) {
                List<String> aud = claims.getAudience();
                if (aud == null || !aud.contains(appClientId)) {
                    out.put("error", "Invalid token audience.");
                    return out;
                }
            }

            String sub = claims.getSubject();
            String email = claims.getStringClaim("email");
            String role = null;
            Object groups = claims.getClaim("cognito:groups");
            if (groups instanceof List && !((List) groups).isEmpty()) {
                role = String.valueOf(((List) groups).get(0));
            } else if (claims.getStringClaim("custom:role") != null) {
                role = claims.getStringClaim("custom:role");
            }

            out.put("sub", sub);
            out.put("email", email);
            if (role != null) out.put("role", role);

            return out;

        } catch (JOSEException je) {
            if (context != null) context.getLogger().log("JOSEException verifying Cognito JWT: " + je.getMessage());
            out.put("error", "Invalid token. Please login again.");
            return out;
        } catch (Exception e) {
            if (context != null) context.getLogger().log("Cognito verification error: " + e.getMessage());
            out.put("error", "Invalid token. Please login again.");
            return out;
        }
    }
}
