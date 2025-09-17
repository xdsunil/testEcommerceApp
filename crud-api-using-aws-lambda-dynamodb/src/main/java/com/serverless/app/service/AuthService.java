/*
package com.serverless.app.service;

import java.util.Map;
import java.util.HashMap;
import java.util.List;
import java.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;

import com.amazonaws.services.dynamodbv2.AmazonDynamoDB;
import com.amazonaws.services.dynamodbv2.AmazonDynamoDBClientBuilder;
import com.amazonaws.services.dynamodbv2.datamodeling.DynamoDBMapper;
import com.amazonaws.services.dynamodbv2.datamodeling.DynamoDBScanExpression;
import com.amazonaws.services.dynamodbv2.model.AttributeValue;
import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.serverless.app.entity.User;
import com.serverless.app.util.Utility;
import com.serverless.app.util.JwtUtil;

public class AuthService {

    private DynamoDBMapper dynamoDBMapper;

    public APIGatewayProxyResponseEvent registerUser(APIGatewayProxyRequestEvent request, Context context) {
        initDynamoDB();

        try {
            User user = Utility.convertStringToObj(request.getBody(), User.class, context);
            if (user == null || user.getEmail() == null || user.getPassword() == null) {
                return createAPIResponse("email and password required", 400, Utility.createHeaders());
            }

            DynamoDBScanExpression scanExpression = new DynamoDBScanExpression();
            scanExpression.withFilterExpression("email = :email")
                    .withExpressionAttributeValues(Collections.singletonMap(":email",
                            new AttributeValue().withS(user.getEmail())));

            List<User> existingUsers = dynamoDBMapper.scan(User.class, scanExpression);
            if (!existingUsers.isEmpty()) {
                return createAPIResponse("User already exists with this email", 400, Utility.createHeaders());
            }

            user.setUserId(Utility.generateId());
            user.setPassword(hashPassword(user.getPassword()));
            user.setCreatedAt(Utility.getCurrentTimestamp());
            if (user.getRole() == null) user.setRole("USER");

            user.setProvider("local");
            user.setProviderUserId(null);

            dynamoDBMapper.save(user);

            user.setPassword(null);

            Map<String, Object> response = new HashMap<>();
            response.put("userId", user.getUserId());
            response.put("email", user.getEmail());
            response.put("name", user.getName());
            response.put("role", user.getRole());
            response.put("provider", user.getProvider());
            response.put("message", "User registered successfully. Please login to continue.");

            String responseBody = Utility.convertObjToString(response, context);
            return createAPIResponse(responseBody, 201, Utility.createHeaders());

        } catch (Exception e) {
            context.getLogger().log("Error in user registration: " + e.getMessage());
            return createAPIResponse("Error in registration: " + e.getMessage(), 500, Utility.createHeaders());
        }
    }

    public APIGatewayProxyResponseEvent loginUser(APIGatewayProxyRequestEvent request, Context context) {
        initDynamoDB();

        try {
            Map<String, String> requestBody = Utility.convertStringToObj(request.getBody(), Map.class, context);
            String email = requestBody.get("email");
            String password = requestBody.get("password");

            if (email == null || password == null) {
                return createAPIResponse("Email and password are required", 400, Utility.createHeaders());
            }

            DynamoDBScanExpression scanExpression = new DynamoDBScanExpression();
            scanExpression.withFilterExpression("email = :email")
                    .withExpressionAttributeValues(Collections.singletonMap(":email", new AttributeValue().withS(email)));

            List<User> users = dynamoDBMapper.scan(User.class, scanExpression);

            if (users.isEmpty()) {
                context.getLogger().log("No user found with email: " + email);
                return createAPIResponse("Invalid email or password", 401, Utility.createHeaders());
            }

            User user = users.get(0);

            String hashedInputPassword = hashPassword(password);
            if (!user.getPassword().equals(hashedInputPassword)) {
                context.getLogger().log("Password mismatch for user: " + email);
                return createAPIResponse("Invalid email or password", 401, Utility.createHeaders());
            }

            String token = JwtUtil.generateToken(user.getUserId(), user.getEmail(), user.getRole());

            Map<String, Object> response = new HashMap<>();
            response.put("token", token);
            response.put("userId", user.getUserId());
            response.put("role", user.getRole());
            response.put("name", user.getName());
            response.put("email", user.getEmail());

            String responseBody = Utility.convertObjToString(response, context);
            return createAPIResponse(responseBody, 200, Utility.createHeaders());

        } catch (Exception e) {
            context.getLogger().log("Error in user login: " + e.getMessage());
            return createAPIResponse("Error in login: " + e.getMessage(), 500, Utility.createHeaders());
        }
    }

    private String hashPassword(String password) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] encodedHash = digest.digest(password.getBytes(StandardCharsets.UTF_8));

        StringBuilder hexString = new StringBuilder();
        for (byte b : encodedHash) {
            String hex = Integer.toHexString(0xff & b);
            if (hex.length() == 1) hexString.append('0');
            hexString.append(hex);
        }
        return hexString.toString();
    }

    private void initDynamoDB() {
        AmazonDynamoDB client = AmazonDynamoDBClientBuilder.standard().build();
        dynamoDBMapper = new DynamoDBMapper(client);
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

import java.util.Map;
import java.util.HashMap;
import java.util.List;
import java.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;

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
import com.serverless.app.entity.User;
import com.serverless.app.util.Utility;
import com.serverless.app.util.JwtUtil;

public class AuthService {

    private DynamoDBMapper dynamoDBMapper;
    private AmazonSNS snsClient;
    private final String ORDER_TOPIC_ARN = System.getenv("ORDER_TOPIC_ARN");

    public APIGatewayProxyResponseEvent registerUser(APIGatewayProxyRequestEvent request, Context context) {
        initDynamoDB();
        initSNS();

        try {
            User user = Utility.convertStringToObj(request.getBody(), User.class, context);
            if (user == null || user.getEmail() == null || user.getPassword() == null) {
                return createAPIResponse("email and password required", 400, Utility.createHeaders());
            }

            DynamoDBScanExpression scanExpression = new DynamoDBScanExpression();
            scanExpression.withFilterExpression("email = :email")
                    .withExpressionAttributeValues(Collections.singletonMap(":email",
                            new AttributeValue().withS(user.getEmail())));

            List<User> existingUsers = dynamoDBMapper.scan(User.class, scanExpression);
            if (!existingUsers.isEmpty()) {
                return createAPIResponse("User already exists with this email", 400, Utility.createHeaders());
            }

            user.setUserId(Utility.generateId());
            user.setPassword(hashPassword(user.getPassword()));
            user.setCreatedAt(Utility.getCurrentTimestamp());
            if (user.getRole() == null) user.setRole("USER");
            user.setProvider("local");
            user.setProviderUserId(null);

            dynamoDBMapper.save(user);

            // Subscribe user to SNS topic for order notifications
            if (user.getEmail() != null && !user.getEmail().isEmpty()) {
                String subscriptionArn = subscribeUserToSNS(user.getEmail(), user.getUserId(), context);
                user.setSnsSubscriptionArn(subscriptionArn);
                dynamoDBMapper.save(user); // Update user with subscription ARN
            }

            user.setPassword(null);

            Map<String, Object> response = new HashMap<>();
            response.put("userId", user.getUserId());
            response.put("email", user.getEmail());
            response.put("name", user.getName());
            response.put("role", user.getRole());
            response.put("provider", user.getProvider());
            response.put("snsSubscriptionArn", user.getSnsSubscriptionArn());
            response.put("message", "User registered successfully. Please login to continue.");

            String responseBody = Utility.convertObjToString(response, context);
            return createAPIResponse(responseBody, 201, Utility.createHeaders());

        } catch (Exception e) {
            context.getLogger().log("Error in user registration: " + e.getMessage());
            return createAPIResponse("Error in registration: " + e.getMessage(), 500, Utility.createHeaders());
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

    public APIGatewayProxyResponseEvent loginUser(APIGatewayProxyRequestEvent request, Context context) {
        initDynamoDB();

        try {
            Map<String, String> requestBody = Utility.convertStringToObj(request.getBody(), Map.class, context);
            String email = requestBody.get("email");
            String password = requestBody.get("password");

            if (email == null || password == null) {
                return createAPIResponse("Email and password are required", 400, Utility.createHeaders());
            }

            DynamoDBScanExpression scanExpression = new DynamoDBScanExpression();
            scanExpression.withFilterExpression("email = :email")
                    .withExpressionAttributeValues(Collections.singletonMap(":email", new AttributeValue().withS(email)));

            List<User> users = dynamoDBMapper.scan(User.class, scanExpression);

            if (users.isEmpty()) {
                context.getLogger().log("No user found with email: " + email);
                return createAPIResponse("Invalid email or password", 401, Utility.createHeaders());
            }

            User user = users.get(0);

            String hashedInputPassword = hashPassword(password);
            if (!user.getPassword().equals(hashedInputPassword)) {
                context.getLogger().log("Password mismatch for user: " + email);
                return createAPIResponse("Invalid email or password", 401, Utility.createHeaders());
            }

            String token = JwtUtil.generateToken(user.getUserId(), user.getEmail(), user.getRole());

            Map<String, Object> response = new HashMap<>();
            response.put("token", token);
            response.put("userId", user.getUserId());
            response.put("role", user.getRole());
            response.put("name", user.getName());
            response.put("email", user.getEmail());

            String responseBody = Utility.convertObjToString(response, context);
            return createAPIResponse(responseBody, 200, Utility.createHeaders());

        } catch (Exception e) {
            context.getLogger().log("Error in user login: " + e.getMessage());
            return createAPIResponse("Error in login: " + e.getMessage(), 500, Utility.createHeaders());
        }
    }

    private String hashPassword(String password) throws NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] encodedHash = digest.digest(password.getBytes(StandardCharsets.UTF_8));

        StringBuilder hexString = new StringBuilder();
        for (byte b : encodedHash) {
            String hex = Integer.toHexString(0xff & b);
            if (hex.length() == 1) hexString.append('0');
            hexString.append(hex);
        }
        return hexString.toString();
    }

    private void initDynamoDB() {
        AmazonDynamoDB client = AmazonDynamoDBClientBuilder.standard().build();
        dynamoDBMapper = new DynamoDBMapper(client);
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