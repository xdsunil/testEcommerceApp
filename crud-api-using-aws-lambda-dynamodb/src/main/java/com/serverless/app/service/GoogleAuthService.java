/*
package com.serverless.app.service;

import com.amazonaws.services.dynamodbv2.AmazonDynamoDB;
import com.amazonaws.services.dynamodbv2.AmazonDynamoDBClientBuilder;
import com.amazonaws.services.dynamodbv2.datamodeling.*;
import com.amazonaws.services.dynamodbv2.model.AttributeValue;
import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serverless.app.entity.User;
import com.serverless.app.util.Utility;
import com.serverless.app.auth.GoogleJwtVerifier;
import com.serverless.app.util.JwtUtil;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.*;

public class GoogleAuthService {

    private static final ObjectMapper mapper = new ObjectMapper();
    private DynamoDBMapper dynamoDBMapper;

    public GoogleAuthService() {
        AmazonDynamoDB client = AmazonDynamoDBClientBuilder.standard().build();
        dynamoDBMapper = new DynamoDBMapper(client);
    }

    public APIGatewayProxyResponseEvent getGoogleAuthUrl(APIGatewayProxyRequestEvent request, Context context) {
        try {
            String clientId = System.getenv("GOOGLE_CLIENT_ID");
            String redirectUri = System.getenv("GOOGLE_REDIRECT_URI");
            if (clientId == null || redirectUri == null) {
                return createAPIResponse("Google OAuth is not configured", 500, Utility.createHeaders());
            }

            String scope = URLEncoder.encode("openid email profile", "UTF-8");
            String authUrl = "https://accounts.google.com/o/oauth2/v2/auth"
                    + "?client_id=" + URLEncoder.encode(clientId, "UTF-8")
                    + "&response_type=code"
                    + "&scope=" + scope
                    + "&redirect_uri=" + URLEncoder.encode(redirectUri, "UTF-8")
                    + "&access_type=offline"
                    + "&prompt=consent";

            Map<String, String> headers = Utility.createHeaders();
            headers.put("Location", authUrl);
            APIGatewayProxyResponseEvent resp = new APIGatewayProxyResponseEvent();
            resp.setStatusCode(302);
            resp.setHeaders(headers);
            resp.setBody("");
            return resp;

        } catch (Exception e) {
            context.getLogger().log("Error building Google auth URL: " + e.getMessage());
            return createAPIResponse("Error building auth URL", 500, Utility.createHeaders());
        }
    }

    public APIGatewayProxyResponseEvent handleGoogleCallback(APIGatewayProxyRequestEvent request, Context context) {
        try {
            Map<String, String> qparams = request.getQueryStringParameters();
            if (qparams == null || !qparams.containsKey("code")) {
                return createAPIResponse("Missing code in callback", 400, Utility.createHeaders());
            }
            String code = qparams.get("code");

            Map<String, Object> tokenResponse = exchangeCodeForTokens(code, context);
            if (tokenResponse == null || tokenResponse.get("id_token") == null) {
                return createAPIResponse("Failed to obtain tokens from Google", 500, Utility.createHeaders());
            }
            String idToken = (String) tokenResponse.get("id_token");

            Map<String, Object> claims = GoogleJwtVerifier.verify(idToken, context);
            if (claims == null) {
                return createAPIResponse("Failed to verify id_token", 401, Utility.createHeaders());
            }

            String providerUserId = (String) claims.get("sub");
            String email = claims.containsKey("email") ? String.valueOf(claims.get("email")) : null;
            String name = claims.containsKey("name") ? String.valueOf(claims.get("name")) : null;

            User user = findUserByProviderUserId(providerUserId);
            if (user == null) {
                user = new User();
                user.setUserId(Utility.generateId());
                user.setEmail(email);
                user.setName(name);
                user.setRole("USER");
                user.setCreatedAt(Utility.getCurrentTimestamp());
                user.setProvider("google");
                user.setProviderUserId(providerUserId);

                dynamoDBMapper.save(user);
            }

            String token = JwtUtil.generateToken(user.getUserId(), user.getEmail(), user.getRole());

            Map<String, Object> response = new HashMap<>();
            response.put("token", token);
            response.put("userId", user.getUserId());
            response.put("role", user.getRole());
            response.put("email", user.getEmail());
            response.put("name", user.getName());

            String responseBody = mapper.writeValueAsString(response);
            return createAPIResponse(responseBody, 200, Utility.createHeaders());

        } catch (SecurityException se) {
            context.getLogger().log("Security error verifying token: " + se.getMessage());
            return createAPIResponse("Invalid token", 401, Utility.createHeaders());
        } catch (Exception e) {
            context.getLogger().log("Error in handleGoogleCallback: " + e.getMessage());
            return createAPIResponse("Error handling callback: " + e.getMessage(), 500, Utility.createHeaders());
        }
    }

    private User findUserByProviderUserId(String providerUserId) {
        if (providerUserId == null) return null;
        DynamoDBScanExpression scanExpression = new DynamoDBScanExpression()
                .withFilterExpression("providerUserId = :pid")
                .withExpressionAttributeValues(Collections.singletonMap(":pid", new AttributeValue().withS(providerUserId)));
        List<User> list = dynamoDBMapper.scan(User.class, scanExpression);
        if (list != null && !list.isEmpty()) return list.get(0);
        return null;
    }

    private Map<String, Object> exchangeCodeForTokens(String code, Context context) throws IOException {
        String clientId = System.getenv("GOOGLE_CLIENT_ID");
        String clientSecret = System.getenv("GOOGLE_CLIENT_SECRET");
        String redirectUri = System.getenv("GOOGLE_REDIRECT_URI");

        if (clientId == null || clientSecret == null || redirectUri == null) {
            if (context != null) context.getLogger().log("Google OAuth env vars missing");
            return null;
        }

        String tokenUrl = "https://oauth2.googleapis.com/token";
        String params = "code=" + URLEncoder.encode(code, "UTF-8")
                + "&client_id=" + URLEncoder.encode(clientId, "UTF-8")
                + "&client_secret=" + URLEncoder.encode(clientSecret, "UTF-8")
                + "&redirect_uri=" + URLEncoder.encode(redirectUri, "UTF-8")
                + "&grant_type=authorization_code";

        URL url = new URL(tokenUrl);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setDoOutput(true);
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(5000);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(params.getBytes("UTF-8"));
            os.flush();
        }

        int respCode = conn.getResponseCode();
        InputStream is = (respCode >= 200 && respCode < 300) ? conn.getInputStream() : conn.getErrorStream();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            String json = sb.toString();
            @SuppressWarnings("unchecked")
            Map<String,Object> map = mapper.readValue(json, Map.class);
            return map;
        }
    }

    private APIGatewayProxyResponseEvent createAPIResponse(String body, int statusCode, Map<String, String> headers) {
        APIGatewayProxyResponseEvent responseEvent = new APIGatewayProxyResponseEvent();
        responseEvent.setBody(body);
        responseEvent.setHeaders(headers);
        responseEvent.setStatusCode(statusCode);
        return responseEvent;
    }
}
*/

package com.serverless.app.service;

import com.amazonaws.services.dynamodbv2.AmazonDynamoDB;
import com.amazonaws.services.dynamodbv2.AmazonDynamoDBClientBuilder;
import com.amazonaws.services.dynamodbv2.datamodeling.*;
import com.amazonaws.services.dynamodbv2.model.AttributeValue;
import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.amazonaws.services.sns.AmazonSNS;
import com.amazonaws.services.sns.AmazonSNSClientBuilder;
import com.amazonaws.services.sns.model.SubscribeRequest;
import com.amazonaws.services.sns.model.SubscribeResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serverless.app.entity.User;
import com.serverless.app.util.Utility;
import com.serverless.app.auth.GoogleJwtVerifier;
import com.serverless.app.util.JwtUtil;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.*;

public class GoogleAuthService {

    private static final ObjectMapper mapper = new ObjectMapper();
    private DynamoDBMapper dynamoDBMapper;
    private AmazonSNS snsClient;
    private final String ORDER_TOPIC_ARN = System.getenv("ORDER_TOPIC_ARN");

    public GoogleAuthService() {
        AmazonDynamoDB client = AmazonDynamoDBClientBuilder.standard().build();
        dynamoDBMapper = new DynamoDBMapper(client);
        initSNS();
    }

    public APIGatewayProxyResponseEvent getGoogleAuthUrl(APIGatewayProxyRequestEvent request, Context context) {
        try {
            String clientId = System.getenv("GOOGLE_CLIENT_ID");
            String redirectUri = System.getenv("GOOGLE_REDIRECT_URI");
            if (clientId == null || redirectUri == null) {
                return createAPIResponse("Google OAuth is not configured", 500, Utility.createHeaders());
            }

            String scope = URLEncoder.encode("openid email profile", "UTF-8");
            String authUrl = "https://accounts.google.com/o/oauth2/v2/auth"
                    + "?client_id=" + URLEncoder.encode(clientId, "UTF-8")
                    + "&response_type=code"
                    + "&scope=" + scope
                    + "&redirect_uri=" + URLEncoder.encode(redirectUri, "UTF-8")
                    + "&access_type=offline"
                    + "&prompt=consent";

            Map<String, String> headers = Utility.createHeaders();
            headers.put("Location", authUrl);
            APIGatewayProxyResponseEvent resp = new APIGatewayProxyResponseEvent();
            resp.setStatusCode(302);
            resp.setHeaders(headers);
            resp.setBody("");
            return resp;

        } catch (Exception e) {
            context.getLogger().log("Error building Google auth URL: " + e.getMessage());
            return createAPIResponse("Error building auth URL", 500, Utility.createHeaders());
        }
    }

    public APIGatewayProxyResponseEvent handleGoogleCallback(APIGatewayProxyRequestEvent request, Context context) {
        try {
            Map<String, String> qparams = request.getQueryStringParameters();
            if (qparams == null || !qparams.containsKey("code")) {
                return createAPIResponse("Missing code in callback", 400, Utility.createHeaders());
            }
            String code = qparams.get("code");

            Map<String, Object> tokenResponse = exchangeCodeForTokens(code, context);
            if (tokenResponse == null || tokenResponse.get("id_token") == null) {
                return createAPIResponse("Failed to obtain tokens from Google", 500, Utility.createHeaders());
            }
            String idToken = (String) tokenResponse.get("id_token");

            Map<String, Object> claims = GoogleJwtVerifier.verify(idToken, context);
            if (claims == null) {
                return createAPIResponse("Failed to verify id_token", 401, Utility.createHeaders());
            }

            String providerUserId = (String) claims.get("sub");
            String email = claims.containsKey("email") ? String.valueOf(claims.get("email")) : null;
            String name = claims.containsKey("name") ? String.valueOf(claims.get("name")) : null;

            User user = findUserByProviderUserId(providerUserId);
            if (user == null) {
                user = new User();
                user.setUserId(Utility.generateId());
                user.setEmail(email);
                user.setName(name);
                user.setRole("USER");
                user.setCreatedAt(Utility.getCurrentTimestamp());
                user.setProvider("google");
                user.setProviderUserId(providerUserId);

                dynamoDBMapper.save(user);

                // Subscribe user to SNS topic
                if (user.getEmail() != null && !user.getEmail().isEmpty()) {
                    String subscriptionArn = subscribeUserToSNS(user.getEmail(), user.getUserId(), context);
                    user.setSnsSubscriptionArn(subscriptionArn);
                    dynamoDBMapper.save(user);
                }
            }

            String token = JwtUtil.generateToken(user.getUserId(), user.getEmail(), user.getRole());

            Map<String, Object> response = new HashMap<>();
            response.put("token", token);
            response.put("userId", user.getUserId());
            response.put("role", user.getRole());
            response.put("email", user.getEmail());
            response.put("name", user.getName());

            String responseBody = mapper.writeValueAsString(response);
            return createAPIResponse(responseBody, 200, Utility.createHeaders());

        } catch (SecurityException se) {
            context.getLogger().log("Security error verifying token: " + se.getMessage());
            return createAPIResponse("Invalid token", 401, Utility.createHeaders());
        } catch (Exception e) {
            context.getLogger().log("Error in handleGoogleCallback: " + e.getMessage());
            return createAPIResponse("Error handling callback: " + e.getMessage(), 500, Utility.createHeaders());
        }
    }

    private String subscribeUserToSNS(String email, String userId, Context context) {
        try {
            SubscribeRequest subscribeRequest = new SubscribeRequest()
                    .withTopicArn(ORDER_TOPIC_ARN)
                    .withProtocol("email")
                    .withEndpoint(email)
                    .withReturnSubscriptionArn(true);

            SubscribeResult result = snsClient.subscribe(subscribeRequest);
            context.getLogger().log("Subscribed user " + userId + " to SNS topic. Subscription ARN: " + result.getSubscriptionArn());

            return result.getSubscriptionArn();
        } catch (Exception e) {
            context.getLogger().log("Error subscribing user to SNS: " + e.getMessage());
            return null;
        }
    }

    private User findUserByProviderUserId(String providerUserId) {
        if (providerUserId == null) return null;
        DynamoDBScanExpression scanExpression = new DynamoDBScanExpression()
                .withFilterExpression("providerUserId = :pid")
                .withExpressionAttributeValues(Collections.singletonMap(":pid", new AttributeValue().withS(providerUserId)));
        List<User> list = dynamoDBMapper.scan(User.class, scanExpression);
        if (list != null && !list.isEmpty()) return list.get(0);
        return null;
    }

    private Map<String, Object> exchangeCodeForTokens(String code, Context context) throws IOException {
        String clientId = System.getenv("GOOGLE_CLIENT_ID");
        String clientSecret = System.getenv("GOOGLE_CLIENT_SECRET");
        String redirectUri = System.getenv("GOOGLE_REDIRECT_URI");

        if (clientId == null || clientSecret == null || redirectUri == null) {
            if (context != null) context.getLogger().log("Google OAuth env vars missing");
            return null;
        }

        String tokenUrl = "https://oauth2.googleapis.com/token";
        String params = "code=" + URLEncoder.encode(code, "UTF-8")
                + "&client_id=" + URLEncoder.encode(clientId, "UTF-8")
                + "&client_secret=" + URLEncoder.encode(clientSecret, "UTF-8")
                + "&redirect_uri=" + URLEncoder.encode(redirectUri, "UTF-8")
                + "&grant_type=authorization_code";

        URL url = new URL(tokenUrl);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setDoOutput(true);
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(5000);

        try (OutputStream os = conn.getOutputStream()) {
            os.write(params.getBytes("UTF-8"));
            os.flush();
        }

        int respCode = conn.getResponseCode();
        InputStream is = (respCode >= 200 && respCode < 300) ? conn.getInputStream() : conn.getErrorStream();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            String json = sb.toString();
            @SuppressWarnings("unchecked")
            Map<String,Object> map = mapper.readValue(json, Map.class);
            return map;
        }
    }

    private void initSNS() {
        snsClient = AmazonSNSClientBuilder.standard().build();
    }

    private APIGatewayProxyResponseEvent createAPIResponse(String body, int statusCode, Map<String, String> headers) {
        APIGatewayProxyResponseEvent responseEvent = new APIGatewayProxyResponseEvent();
        responseEvent.setBody(body);
        responseEvent.setHeaders(headers);
        responseEvent.setStatusCode(statusCode);
        return responseEvent;
    }
}
