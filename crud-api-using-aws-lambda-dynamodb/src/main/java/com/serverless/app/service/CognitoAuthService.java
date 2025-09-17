/*
package com.serverless.app.service;

import com.amazonaws.services.dynamodbv2.AmazonDynamoDB;
import com.amazonaws.services.dynamodbv2.AmazonDynamoDBClientBuilder;
import com.amazonaws.services.dynamodbv2.datamodeling.DynamoDBMapper;
import com.amazonaws.services.dynamodbv2.datamodeling.DynamoDBScanExpression;
import com.amazonaws.services.dynamodbv2.model.AttributeValue;
import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.serverless.app.entity.User;
import com.serverless.app.util.JwtUtil;
import com.serverless.app.util.Utility;
import com.serverless.app.auth.CognitoJwtVerifier;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class CognitoAuthService {

    private static final ObjectMapper mapper = new ObjectMapper();
    private final DynamoDBMapper dynamoDBMapper;

    public CognitoAuthService() {
        AmazonDynamoDB client = AmazonDynamoDBClientBuilder.standard().build();
        dynamoDBMapper = new DynamoDBMapper(client);
    }

    public APIGatewayProxyResponseEvent getCognitoAuthUrl(APIGatewayProxyRequestEvent request, Context context) {
        try {
            String domain = System.getenv("COGNITO_DOMAIN");
            String clientId = System.getenv("COGNITO_APP_CLIENT_ID");
            String redirectUri = System.getenv("COGNITO_REDIRECT_URI");

            if (domain == null || clientId == null || redirectUri == null) {
                return createAPIResponse("Cognito environment variables not configured", 500, Utility.createHeaders());
            }

            String encodedRedirectUri = URLEncoder.encode(redirectUri, StandardCharsets.UTF_8.toString());
            String encodedScope = URLEncoder.encode("openid email profile", StandardCharsets.UTF_8.toString());

            String authUrl = domain + "/login"
                    + "?client_id=" + clientId
                    + "&response_type=code"
                    + "&scope=" + encodedScope
                    + "&redirect_uri=" + encodedRedirectUri;

            context.getLogger().log("Generated Cognito Auth URL: " + authUrl);

            Map<String, String> headers = Utility.createHeaders();
            headers.put("Location", authUrl);

            APIGatewayProxyResponseEvent resp = new APIGatewayProxyResponseEvent();
            resp.setStatusCode(302);
            resp.setHeaders(headers);
            resp.setBody("");

            return resp;

        } catch (Exception e) {
            context.getLogger().log("Error generating Cognito auth URL: " + e.getMessage());
            return createAPIResponse("Error generating Cognito auth URL", 500, Utility.createHeaders());
        }
    }

    public APIGatewayProxyResponseEvent handleCognitoCallback(APIGatewayProxyRequestEvent request, Context context) {
        try {
            Map<String, String> queryParams = request.getQueryStringParameters();
            if (queryParams == null || !queryParams.containsKey("code")) {
                return createAPIResponse("Missing 'code' parameter in callback", 400, Utility.createHeaders());
            }

            String code = queryParams.get("code");
            context.getLogger().log("Received Cognito code: " + code);

            Map<String, Object> tokenResponse = exchangeCodeForTokens(code, context);
            if (tokenResponse == null || !tokenResponse.containsKey("id_token")) {
                return createAPIResponse("Failed to obtain tokens from Cognito", 500, Utility.createHeaders());
            }

            String idToken = String.valueOf(tokenResponse.get("id_token"));
            Map<String, String> claims = CognitoJwtVerifier.validateAndExtract(idToken, context);

            if (claims.containsKey("error")) {
                return createAPIResponse(claims.get("error"), 401, Utility.createHeaders());
            }

            String cognitoSub = claims.get("sub");
            String email = claims.get("email");
            String name = claims.getOrDefault("name", email);
            String role = claims.getOrDefault("role", "USER");

            User user = findUserByProviderUserId(cognitoSub);
            if (user == null && email != null) {
                user = findUserByEmail(email);
                if (user != null) {
                    user.setProvider("cognito");
                    user.setProviderUserId(cognitoSub);
                    dynamoDBMapper.save(user);
                }
            }

            if (user == null) {
                user = new User();
                user.setUserId(Utility.generateId());
                user.setEmail(email);
                user.setName(name);
                user.setRole(role);
                user.setProvider("cognito");
                user.setProviderUserId(cognitoSub);
                user.setCreatedAt(Utility.getCurrentTimestamp());
                dynamoDBMapper.save(user);
            }

            String token = JwtUtil.generateToken(user.getUserId(), user.getEmail(), user.getRole());

            Map<String, Object> response = new HashMap<>();
            response.put("token", token);
            response.put("userId", user.getUserId());
            response.put("email", user.getEmail());
            response.put("name", user.getName());
            response.put("role", user.getRole());

            return createAPIResponse(mapper.writeValueAsString(response), 200, Utility.createHeaders());

        } catch (Exception e) {
            context.getLogger().log("Error handling Cognito callback: " + e.getMessage());
            return createAPIResponse("Error handling Cognito callback: " + e.getMessage(), 500, Utility.createHeaders());
        }
    }
    private Map<String, Object> exchangeCodeForTokens(String code, Context context) throws IOException {
        String domain = System.getenv("COGNITO_DOMAIN");
        String clientId = System.getenv("COGNITO_APP_CLIENT_ID");
        String clientSecret = System.getenv("COGNITO_APP_CLIENT_SECRET"); // Get the secret from env
        String redirectUri = System.getenv("COGNITO_REDIRECT_URI");

        String tokenUrl = domain + "/oauth2/token";

        String params = "grant_type=authorization_code"
                + "&code=" + URLEncoder.encode(code, StandardCharsets.UTF_8.toString())
                + "&redirect_uri=" + URLEncoder.encode(redirectUri, StandardCharsets.UTF_8.toString());

        URL url = new URL(tokenUrl);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setDoOutput(true);
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");

        String auth = clientId + ":" + clientSecret;
        String encodedAuth = Base64.getEncoder().encodeToString(auth.getBytes(StandardCharsets.UTF_8));
        conn.setRequestProperty("Authorization", "Basic " + encodedAuth);

        conn.setRequestProperty("Accept", "application/json");

        try (OutputStream os = conn.getOutputStream()) {
            os.write(params.getBytes(StandardCharsets.UTF_8));
            os.flush();
        }

        int respCode = conn.getResponseCode();
        InputStream is = (respCode >= 200 && respCode < 300) ? conn.getInputStream() : conn.getErrorStream();

        try (BufferedReader br = new BufferedReader(new InputStreamReader(is))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            String json = sb.toString();
            context.getLogger().log("Token exchange response code: " + respCode + ", body: " + json);

            @SuppressWarnings("unchecked")
            Map<String, Object> map = mapper.readValue(json, Map.class);
            return map;
        }
    }

    private User findUserByProviderUserId(String providerUserId) {
        if (providerUserId == null) return null;
        DynamoDBScanExpression scan = new DynamoDBScanExpression()
                .withFilterExpression("providerUserId = :pid")
                .withExpressionAttributeValues(Collections.singletonMap(":pid", new AttributeValue().withS(providerUserId)));
        List<User> list = dynamoDBMapper.scan(User.class, scan);
        return (list != null && !list.isEmpty()) ? list.get(0) : null;
    }

    private User findUserByEmail(String email) {
        if (email == null) return null;
        DynamoDBScanExpression scan = new DynamoDBScanExpression()
                .withFilterExpression("email = :email")
                .withExpressionAttributeValues(Collections.singletonMap(":email", new AttributeValue().withS(email)));
        List<User> list = dynamoDBMapper.scan(User.class, scan);
        return (list != null && !list.isEmpty()) ? list.get(0) : null;
    }

    private APIGatewayProxyResponseEvent createAPIResponse(String body, int statusCode, Map<String, String> headers) {
        APIGatewayProxyResponseEvent resp = new APIGatewayProxyResponseEvent();
        resp.setBody(body);
        resp.setStatusCode(statusCode);
        resp.setHeaders(headers);
        return resp;
    }
}
*/

package com.serverless.app.service;

import com.amazonaws.services.dynamodbv2.AmazonDynamoDB;
import com.amazonaws.services.dynamodbv2.AmazonDynamoDBClientBuilder;
import com.amazonaws.services.dynamodbv2.datamodeling.DynamoDBMapper;
import com.amazonaws.services.dynamodbv2.datamodeling.DynamoDBScanExpression;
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
import com.serverless.app.util.JwtUtil;
import com.serverless.app.util.Utility;
import com.serverless.app.auth.CognitoJwtVerifier;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class CognitoAuthService {

    private static final ObjectMapper mapper = new ObjectMapper();
    private final DynamoDBMapper dynamoDBMapper;
    private AmazonSNS snsClient;
    private final String ORDER_TOPIC_ARN = System.getenv("ORDER_TOPIC_ARN");

    public CognitoAuthService() {
        AmazonDynamoDB client = AmazonDynamoDBClientBuilder.standard().build();
        dynamoDBMapper = new DynamoDBMapper(client);
        initSNS();
    }

    public APIGatewayProxyResponseEvent getCognitoAuthUrl(APIGatewayProxyRequestEvent request, Context context) {
        try {
            String domain = System.getenv("COGNITO_DOMAIN");
            String clientId = System.getenv("COGNITO_APP_CLIENT_ID");
            String redirectUri = System.getenv("COGNITO_REDIRECT_URI");

            if (domain == null || clientId == null || redirectUri == null) {
                return createAPIResponse("Cognito environment variables not configured", 500, Utility.createHeaders());
            }

            String encodedRedirectUri = URLEncoder.encode(redirectUri, StandardCharsets.UTF_8.toString());
            String encodedScope = URLEncoder.encode("openid email profile", StandardCharsets.UTF_8.toString());

            String authUrl = domain + "/login"
                    + "?client_id=" + clientId
                    + "&response_type=code"
                    + "&scope=" + encodedScope
                    + "&redirect_uri=" + encodedRedirectUri;

            context.getLogger().log("Generated Cognito Auth URL: " + authUrl);

            Map<String, String> headers = Utility.createHeaders();
            headers.put("Location", authUrl);

            APIGatewayProxyResponseEvent resp = new APIGatewayProxyResponseEvent();
            resp.setStatusCode(302);
            resp.setHeaders(headers);
            resp.setBody("");

            return resp;

        } catch (Exception e) {
            context.getLogger().log("Error generating Cognito auth URL: " + e.getMessage());
            return createAPIResponse("Error generating Cognito auth URL", 500, Utility.createHeaders());
        }
    }

    public APIGatewayProxyResponseEvent handleCognitoCallback(APIGatewayProxyRequestEvent request, Context context) {
        try {
            Map<String, String> queryParams = request.getQueryStringParameters();
            if (queryParams == null || !queryParams.containsKey("code")) {
                return createAPIResponse("Missing 'code' parameter in callback", 400, Utility.createHeaders());
            }

            String code = queryParams.get("code");
            context.getLogger().log("Received Cognito code: " + code);

            Map<String, Object> tokenResponse = exchangeCodeForTokens(code, context);
            if (tokenResponse == null || !tokenResponse.containsKey("id_token")) {
                return createAPIResponse("Failed to obtain tokens from Cognito", 500, Utility.createHeaders());
            }

            String idToken = String.valueOf(tokenResponse.get("id_token"));
            Map<String, String> claims = CognitoJwtVerifier.validateAndExtract(idToken, context);

            if (claims.containsKey("error")) {
                return createAPIResponse(claims.get("error"), 401, Utility.createHeaders());
            }

            String cognitoSub = claims.get("sub");
            String email = claims.get("email");
            String name = claims.getOrDefault("name", email);
            String role = claims.getOrDefault("role", "USER");

            User user = findUserByProviderUserId(cognitoSub);
            if (user == null && email != null) {
                user = findUserByEmail(email);
                if (user != null) {
                    user.setProvider("cognito");
                    user.setProviderUserId(cognitoSub);
                    dynamoDBMapper.save(user);
                }
            }

            if (user == null) {
                user = new User();
                user.setUserId(Utility.generateId());
                user.setEmail(email);
                user.setName(name);
                user.setRole(role);
                user.setProvider("cognito");
                user.setProviderUserId(cognitoSub);
                user.setCreatedAt(Utility.getCurrentTimestamp());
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
            response.put("email", user.getEmail());
            response.put("name", user.getName());
            response.put("role", user.getRole());
            response.put("snsSubscriptionArn", user.getSnsSubscriptionArn());

            return createAPIResponse(mapper.writeValueAsString(response), 200, Utility.createHeaders());

        } catch (Exception e) {
            context.getLogger().log("Error handling Cognito callback: " + e.getMessage());
            return createAPIResponse("Error handling Cognito callback: " + e.getMessage(), 500, Utility.createHeaders());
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

    private void initSNS() {
        snsClient = AmazonSNSClientBuilder.standard().build();
    }

    private Map<String, Object> exchangeCodeForTokens(String code, Context context) throws IOException {
        String domain = System.getenv("COGNITO_DOMAIN");
        String clientId = System.getenv("COGNITO_APP_CLIENT_ID");
        String clientSecret = System.getenv("COGNITO_APP_CLIENT_SECRET");
        String redirectUri = System.getenv("COGNITO_REDIRECT_URI");

        String tokenUrl = domain + "/oauth2/token";

        String params = "grant_type=authorization_code"
                + "&code=" + URLEncoder.encode(code, StandardCharsets.UTF_8.toString())
                + "&redirect_uri=" + URLEncoder.encode(redirectUri, StandardCharsets.UTF_8.toString());

        URL url = new URL(tokenUrl);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setDoOutput(true);
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");

        String auth = clientId + ":" + clientSecret;
        String encodedAuth = Base64.getEncoder().encodeToString(auth.getBytes(StandardCharsets.UTF_8));
        conn.setRequestProperty("Authorization", "Basic " + encodedAuth);

        conn.setRequestProperty("Accept", "application/json");

        try (OutputStream os = conn.getOutputStream()) {
            os.write(params.getBytes(StandardCharsets.UTF_8));
            os.flush();
        }

        int respCode = conn.getResponseCode();
        InputStream is = (respCode >= 200 && respCode < 300) ? conn.getInputStream() : conn.getErrorStream();

        try (BufferedReader br = new BufferedReader(new InputStreamReader(is))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            String json = sb.toString();
            context.getLogger().log("Token exchange response code: " + respCode + ", body: " + json);

            @SuppressWarnings("unchecked")
            Map<String, Object> map = mapper.readValue(json, Map.class);
            return map;
        }
    }

    private User findUserByProviderUserId(String providerUserId) {
        if (providerUserId == null) return null;
        DynamoDBScanExpression scan = new DynamoDBScanExpression()
                .withFilterExpression("providerUserId = :pid")
                .withExpressionAttributeValues(Collections.singletonMap(":pid", new AttributeValue().withS(providerUserId)));
        List<User> list = dynamoDBMapper.scan(User.class, scan);
        return (list != null && !list.isEmpty()) ? list.get(0) : null;
    }

    private User findUserByEmail(String email) {
        if (email == null) return null;
        DynamoDBScanExpression scan = new DynamoDBScanExpression()
                .withFilterExpression("email = :email")
                .withExpressionAttributeValues(Collections.singletonMap(":email", new AttributeValue().withS(email)));
        List<User> list = dynamoDBMapper.scan(User.class, scan);
        return (list != null && !list.isEmpty()) ? list.get(0) : null;
    }

    private APIGatewayProxyResponseEvent createAPIResponse(String body, int statusCode, Map<String, String> headers) {
        APIGatewayProxyResponseEvent resp = new APIGatewayProxyResponseEvent();
        resp.setBody(body);
        resp.setStatusCode(statusCode);
        resp.setHeaders(headers);
        return resp;
    }
}
