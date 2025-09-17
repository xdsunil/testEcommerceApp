package com.serverless.app.auth;

import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.SignedJWT;
import com.nimbusds.jwt.JWTClaimsSet;
import com.amazonaws.services.lambda.runtime.Context;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.InputStream;
import java.net.URL;
import java.net.HttpURLConnection;
import java.security.interfaces.RSAPublicKey;
import java.util.*;

public class GoogleJwtVerifier {

    private static Map<String, JWK> cachedKeys = new HashMap<>();
    private static long lastFetched = 0;
    private static final long CACHE_TTL_MS = 60L * 60L * 1000L; // 1 hour
    private static final String JWKS_URL = "https://www.googleapis.com/oauth2/v3/certs";
    private static final String ISSUER_1 = "https://accounts.google.com";
    private static final String ISSUER_2 = "accounts.google.com";

    private static synchronized void ensureKeysFetched(Context context) throws Exception {
        long now = System.currentTimeMillis();
        if (cachedKeys.isEmpty() || (now - lastFetched) > CACHE_TTL_MS) {
            if (context != null) context.getLogger().log("Fetching Google JWKS from: " + JWKS_URL);
            URL url = new URL(JWKS_URL);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);

            try (InputStream in = conn.getInputStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(in))) {

                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);

                JWKSet jwkSet = JWKSet.parse(sb.toString());
                cachedKeys.clear();
                for (JWK jwk : jwkSet.getKeys()) {
                    cachedKeys.put(jwk.getKeyID(), jwk);
                }
                lastFetched = System.currentTimeMillis();
            }
        }
    }

    /**
     * Verify id_token and return claims map (sub, email, name, etc.)
     */
    public static Map<String, Object> verify(String idToken, Context context) throws Exception {
        ensureKeysFetched(context);

        SignedJWT jwt = SignedJWT.parse(idToken);
        JWSHeader header = jwt.getHeader();
        String kid = header.getKeyID();
        JWK jwk = cachedKeys.get(kid);
        if (jwk == null) throw new SecurityException("No matching JWK for kid: " + kid);

        RSAKey rsaKey = (RSAKey) jwk;
        RSAPublicKey publicKey = rsaKey.toRSAPublicKey();
        JWSVerifier verifier = new RSASSAVerifier(publicKey);

        boolean signatureValid = jwt.verify(verifier);
        if (!signatureValid) throw new SecurityException("Invalid JWT signature");

        JWTClaimsSet claims = jwt.getJWTClaimsSet();

        String issuer = claims.getIssuer();
        if (!(ISSUER_1.equals(issuer) || ISSUER_2.equals(issuer))) {
            throw new SecurityException("Invalid issuer: " + issuer);
        }

        Date exp = claims.getExpirationTime();
        if (exp == null || new Date().after(exp)) throw new SecurityException("Token expired");

        String clientId = System.getenv("GOOGLE_CLIENT_ID");
        List<String> aud = claims.getAudience();
        if (clientId != null && !aud.contains(clientId)) {
            throw new SecurityException("Invalid audience: " + aud);
        }

        Map<String, Object> map = new HashMap<>();
        Map<String, Object> raw = claims.getClaims();
        for (String k : raw.keySet()) map.put(k, raw.get(k));
        return map;
    }
}
