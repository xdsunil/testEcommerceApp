package com.serverless.app.service;

import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.amazonaws.services.dynamodbv2.datamodeling.DynamoDBMapper;
import com.amazonaws.services.dynamodbv2.datamodeling.DynamoDBScanExpression;
import com.amazonaws.services.dynamodbv2.AmazonDynamoDB;
import com.amazonaws.services.dynamodbv2.AmazonDynamoDBClientBuilder;
import com.amazonaws.services.dynamodbv2.model.AttributeValue;
import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.amazonaws.services.sns.AmazonSNS;
import com.amazonaws.services.sns.AmazonSNSClientBuilder;
import com.amazonaws.services.sns.model.PublishRequest;
import com.amazonaws.services.sqs.AmazonSQS;
import com.amazonaws.services.sqs.AmazonSQSClientBuilder;
import com.amazonaws.services.sqs.model.SendMessageRequest;
import com.serverless.app.entity.Order;
import com.serverless.app.entity.OrderItem;
import com.serverless.app.entity.Product;
import com.serverless.app.entity.User;
import com.serverless.app.util.Utility;
import com.serverless.app.auth.AuthInfo;

public class OrderService {

    private DynamoDBMapper dynamoDBMapper;
    private AmazonSNS snsClient;
    private AmazonSQS sqsClient;

    private final String ORDER_QUEUE_URL = System.getenv("ORDER_QUEUE_URL");
    private final String ORDER_TOPIC_ARN = System.getenv("ORDER_TOPIC_ARN");

    public APIGatewayProxyResponseEvent createOrder(APIGatewayProxyRequestEvent request, Context context) {
        initDynamoDB();
        initSNS();
        initSQS();

        try {
            AuthInfo auth = Utility.getAuthInfo(request, context);
            if (auth == null || auth.getUserId() == null) {
                return createAPIResponse("token expired or Authorization header missing", 401, Utility.createHeaders());
            }

            String userId = auth.getUserId();

            Order order = Utility.convertStringToObj(request.getBody(), Order.class, context);
            order.setOrderId(Utility.generateId());
            order.setUserId(userId);
            order.setStatus("PENDING");
            order.setCreatedAt(Utility.getCurrentTimestamp());
            order.setUpdatedAt(Utility.getCurrentTimestamp());

            double totalAmount = 0;
            for (OrderItem item : order.getItems()) {
                Product product = dynamoDBMapper.load(Product.class, item.getProductId());
                if (product == null) {
                    return createAPIResponse("Product not found: " + item.getProductId(), 404, Utility.createHeaders());
                }
                if (product.getStock() < item.getQuantity()) {
                    return createAPIResponse("Insufficient stock for product: " + product.getName(), 400, Utility.createHeaders());
                }
                item.setProductName(product.getName());
                item.setPrice(product.getPrice());
                totalAmount += product.getPrice() * item.getQuantity();
            }
            order.setTotalAmount(totalAmount);

            dynamoDBMapper.save(order);

            String orderMessage = Utility.convertObjToString(order, context);
            SendMessageRequest sqsRequest = new SendMessageRequest()
                    .withQueueUrl(ORDER_QUEUE_URL)
                    .withMessageBody(orderMessage);
            sqsClient.sendMessage(sqsRequest);

            String message = "New order created: " + order.getOrderId() + " by user: " + userId;
            PublishRequest snsRequest = new PublishRequest()
                    .withTopicArn(ORDER_TOPIC_ARN)
                    .withMessage(message);
            snsClient.publish(snsRequest);

            String responseBody = Utility.convertObjToString(order, context);
            return createAPIResponse(responseBody, 201, Utility.createHeaders());

        } catch (Exception e) {
            context.getLogger().log("Error creating order: " + e.getMessage());
            return createAPIResponse("Error creating order: " + e.getMessage(), 500, Utility.createHeaders());
        }
    }

    public APIGatewayProxyResponseEvent getOrders(APIGatewayProxyRequestEvent request, Context context) {
        initDynamoDB();

        try {
            AuthInfo auth = Utility.getAuthInfo(request, context);
            if (auth == null || auth.getUserId() == null) {
                return createAPIResponse("token expired or Authorization header missing", 401, Utility.createHeaders());
            }

            String userId = auth.getUserId();
            String role = auth.getRole();

            List<Order> orders;
            if ("ADMIN".equals(role)) {
                DynamoDBScanExpression scanExpression = new DynamoDBScanExpression();
                orders = dynamoDBMapper.scan(Order.class, scanExpression);
            } else {
                Map<String, AttributeValue> expressionAttributes = new HashMap<>();
                expressionAttributes.put(":userId", new AttributeValue().withS(userId));

                DynamoDBScanExpression scanExpression = new DynamoDBScanExpression()
                        .withFilterExpression("userId = :userId")
                        .withExpressionAttributeValues(expressionAttributes);

                orders = dynamoDBMapper.scan(Order.class, scanExpression);
            }

            String responseBody = Utility.convertObjToString(orders, context);
            return createAPIResponse(responseBody, 200, Utility.createHeaders());

        } catch (Exception e) {
            context.getLogger().log("Error fetching orders: " + e.getMessage());
            return createAPIResponse("Error fetching orders: " + e.getMessage(), 500, Utility.createHeaders());
        }
    }

    public APIGatewayProxyResponseEvent updateOrderStatus(APIGatewayProxyRequestEvent request, Context context) {
        initDynamoDB();
        initSNS();

        try {
            AuthInfo auth = Utility.getAuthInfo(request, context);
            if (auth == null || auth.getUserId() == null) {
                return createAPIResponse("token expired or Authorization header missing", 401, Utility.createHeaders());
            }
            if (!"ADMIN".equals(auth.getRole())) {
                return createAPIResponse("Admin access required", 403, Utility.createHeaders());
            }

            String orderId = request.getPathParameters().get("orderId");
            Order order = dynamoDBMapper.load(Order.class, orderId);

            if (order == null) {
                return createAPIResponse("Order not found", 404, Utility.createHeaders());
            }

            Map<String, String> requestBody = Utility.convertStringToObj(request.getBody(), Map.class, context);
            String newStatus = requestBody.get("status");

            if (!isValidStatusTransition(order.getStatus(), newStatus)) {
                return createAPIResponse("Invalid status transition", 400, Utility.createHeaders());
            }

            order.setStatus(newStatus);
            order.setUpdatedAt(Utility.getCurrentTimestamp());
            dynamoDBMapper.save(order);

            User user = dynamoDBMapper.load(User.class, order.getUserId());
            if (user != null) {
                String message = "Your order " + orderId + " status has been updated to: " + newStatus;
                PublishRequest snsRequest = new PublishRequest()
                        .withTopicArn(ORDER_TOPIC_ARN)
                        .withMessage(message)
                        .withSubject("Order Status Update");
                snsClient.publish(snsRequest);
            }

            String responseBody = Utility.convertObjToString(order, context);
            return createAPIResponse(responseBody, 200, Utility.createHeaders());

        } catch (Exception e) {
            context.getLogger().log("Error updating order status: " + e.getMessage());
            return createAPIResponse("Error updating order status: " + e.getMessage(), 500, Utility.createHeaders());
        }
    }

    private boolean isValidStatusTransition(String currentStatus, String newStatus) {
        switch (currentStatus) {
            case "PENDING":
                return "APPROVED".equals(newStatus) || "REJECTED".equals(newStatus);
            case "APPROVED":
                return "SHIPPED".equals(newStatus);
            case "SHIPPED":
                return "DELIVERED".equals(newStatus);
            case "REJECTED":
            case "DELIVERED":
                return false;
            default:
                return false;
        }
    }

    private void initDynamoDB() {
        AmazonDynamoDB client = AmazonDynamoDBClientBuilder.standard().build();
        dynamoDBMapper = new DynamoDBMapper(client);
    }

    private void initSNS() {
        snsClient = AmazonSNSClientBuilder.standard().build();
    }

    private void initSQS() {
        sqsClient = AmazonSQSClientBuilder.standard().build();
    }

    private APIGatewayProxyResponseEvent createAPIResponse(String body, int statusCode, Map<String, String> headers) {
        APIGatewayProxyResponseEvent responseEvent = new APIGatewayProxyResponseEvent();
        responseEvent.setBody(body);
        responseEvent.setHeaders(headers);
        responseEvent.setStatusCode(statusCode);
        return responseEvent;
    }
}
