package com.serverless.app.service;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.amazonaws.services.dynamodbv2.datamodeling.DynamoDBMapper;
import com.amazonaws.services.dynamodbv2.datamodeling.DynamoDBScanExpression;
import com.amazonaws.services.dynamodbv2.AmazonDynamoDB;
import com.amazonaws.services.dynamodbv2.AmazonDynamoDBClientBuilder;
import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.serverless.app.entity.Product;
import com.serverless.app.util.Utility;
import com.serverless.app.auth.AuthInfo;

public class ProductService {

    private DynamoDBMapper dynamoDBMapper;

    public APIGatewayProxyResponseEvent createProduct(APIGatewayProxyRequestEvent request, Context context) {
        initDynamoDB();

        try {
            AuthInfo auth = Utility.getAuthInfo(request, context);
            if (auth == null || auth.getUserId() == null) {
                return createAPIResponse("Authorization header required", 401, Utility.createHeaders());
            }
            if (!"ADMIN".equals(auth.getRole())) {
                return createAPIResponse("Admin access required", 403, Utility.createHeaders());
            }

            Product product = Utility.convertStringToObj(request.getBody(), Product.class, context);
            product.setProductId(Utility.generateId());
            product.setCreatedAt(Utility.getCurrentTimestamp());
            product.setUpdatedAt(Utility.getCurrentTimestamp());
            product.setCreatedBy(auth.getUserId());

            dynamoDBMapper.save(product);

            String responseBody = Utility.convertObjToString(product, context);
            return createAPIResponse(responseBody, 201, Utility.createHeaders());

        } catch (Exception e) {
            context.getLogger().log("Error creating product: " + e.getMessage());
            return createAPIResponse("Error creating product: " + e.getMessage(), 500, Utility.createHeaders());
        }
    }

    public APIGatewayProxyResponseEvent getProducts(APIGatewayProxyRequestEvent request, Context context) {
        initDynamoDB();

        try {
            DynamoDBScanExpression scanExpression = new DynamoDBScanExpression();
            List<Product> products = dynamoDBMapper.scan(Product.class, scanExpression);

            String responseBody = Utility.convertObjToString(products, context);
            return createAPIResponse(responseBody, 200, Utility.createHeaders());

        } catch (Exception e) {
            context.getLogger().log("Error fetching products: " + e.getMessage());
            return createAPIResponse("Error fetching products: " + e.getMessage(), 500, Utility.createHeaders());
        }
    }

    public APIGatewayProxyResponseEvent getProductById(APIGatewayProxyRequestEvent request, Context context) {
        initDynamoDB();

        try {
            String productId = request.getPathParameters().get("productId");
            Product product = dynamoDBMapper.load(Product.class, productId);

            if (product == null) {
                return createAPIResponse("Product not found", 404, Utility.createHeaders());
            }

            String responseBody = Utility.convertObjToString(product, context);
            return createAPIResponse(responseBody, 200, Utility.createHeaders());

        } catch (Exception e) {
            context.getLogger().log("Error fetching product: " + e.getMessage());
            return createAPIResponse("Error fetching product: " + e.getMessage(), 500, Utility.createHeaders());
        }
    }

    public APIGatewayProxyResponseEvent updateProduct(APIGatewayProxyRequestEvent request, Context context) {
        initDynamoDB();

        try {
            AuthInfo auth = Utility.getAuthInfo(request, context);
            if (auth == null || auth.getUserId() == null) {
                return createAPIResponse("Authorization header required", 401, Utility.createHeaders());
            }
            if (!"ADMIN".equals(auth.getRole())) {
                return createAPIResponse("Admin access required", 403, Utility.createHeaders());
            }

            String productId = request.getPathParameters().get("productId");
            Product existingProduct = dynamoDBMapper.load(Product.class, productId);

            if (existingProduct == null) {
                return createAPIResponse("Product not found", 404, Utility.createHeaders());
            }

            Product updatedProduct = Utility.convertStringToObj(request.getBody(), Product.class, context);
            updatedProduct.setProductId(productId);
            updatedProduct.setUpdatedAt(Utility.getCurrentTimestamp());

            dynamoDBMapper.save(updatedProduct);

            String responseBody = Utility.convertObjToString(updatedProduct, context);
            return createAPIResponse(responseBody, 200, Utility.createHeaders());

        } catch (Exception e) {
            context.getLogger().log("Error updating product: " + e.getMessage());
            return createAPIResponse("Error updating product: " + e.getMessage(), 500, Utility.createHeaders());
        }
    }

    public APIGatewayProxyResponseEvent deleteProduct(APIGatewayProxyRequestEvent request, Context context) {
        initDynamoDB();

        try {
            AuthInfo auth = Utility.getAuthInfo(request, context);
            if (auth == null || auth.getUserId() == null) {
                return createAPIResponse("Authorization header required", 401, Utility.createHeaders());
            }
            if (!"ADMIN".equals(auth.getRole())) {
                return createAPIResponse("Admin access required", 403, Utility.createHeaders());
            }

            String productId = request.getPathParameters().get("productId");
            Product product = dynamoDBMapper.load(Product.class, productId);

            if (product == null) {
                return createAPIResponse("Product not found", 404, Utility.createHeaders());
            }

            dynamoDBMapper.delete(product);
            return createAPIResponse("Product deleted successfully", 200, Utility.createHeaders());

        } catch (Exception e) {
            context.getLogger().log("Error deleting product: " + e.getMessage());
            return createAPIResponse("Error deleting product: " + e.getMessage(), 500, Utility.createHeaders());
        }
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
