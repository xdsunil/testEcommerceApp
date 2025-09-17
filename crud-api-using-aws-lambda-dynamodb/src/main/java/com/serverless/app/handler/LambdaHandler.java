package com.serverless.app.handler;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.serverless.app.service.*;
import com.serverless.app.util.Utility;

import java.util.Map;

public class LambdaHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final AuthService authService = new AuthService();
    private final ProductService productService = new ProductService();
    private final OrderService orderService = new OrderService();
    private final GoogleAuthService googleAuthService = new GoogleAuthService();
    private final GitHubAuthService githubAuthService = new GitHubAuthService();
    private final CognitoAuthService cognitoAuthService = new CognitoAuthService();



    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent apiGatewayRequest, Context context) {
        String path = apiGatewayRequest.getPath();
        String httpMethod = apiGatewayRequest.getHttpMethod();

        try {

            if ("/register".equals(path) && "POST".equals(httpMethod)) {
                return authService.registerUser(apiGatewayRequest, context);
            }
            if ("/login".equals(path) && "POST".equals(httpMethod)) {
                return authService.loginUser(apiGatewayRequest, context);
            }

            if ("/auth/google".equals(path) && "GET".equals(httpMethod)) {
                return googleAuthService.getGoogleAuthUrl(apiGatewayRequest, context);
            }

            if ("/auth/callback".equals(path) && "GET".equals(httpMethod)) {
                return googleAuthService.handleGoogleCallback(apiGatewayRequest, context);
            }
            if ("/auth/github".equals(path) && "GET".equals(httpMethod)) {
                return githubAuthService.getGitHubAuthUrl(apiGatewayRequest, context);
            }
            if ("/auth/github/callback".equals(path) && "GET".equals(httpMethod)) {
                return githubAuthService.handleGitHubCallback(apiGatewayRequest, context);
            }
            if ("/auth/cognito".equals(path) && "GET".equals(httpMethod)) {
                return cognitoAuthService.getCognitoAuthUrl(apiGatewayRequest, context);
            }
            if ("/auth/cognito/callback".equals(path) && "GET".equals(httpMethod)) {
                return cognitoAuthService.handleCognitoCallback(apiGatewayRequest, context);
            }


            if ("/products".equals(path)) {
                if ("GET".equals(httpMethod)) {
                    return productService.getProducts(apiGatewayRequest, context);
                } else if ("POST".equals(httpMethod)) {
                    return productService.createProduct(apiGatewayRequest, context);
                }
            }
            if (path.startsWith("/products/")) {
                String productId = path.substring("/products/".length());
                apiGatewayRequest.getPathParameters().put("productId", productId);

                if ("GET".equals(httpMethod)) {
                    return productService.getProductById(apiGatewayRequest, context);
                } else if ("PUT".equals(httpMethod)) {
                    return productService.updateProduct(apiGatewayRequest, context);
                } else if ("DELETE".equals(httpMethod)) {
                    return productService.deleteProduct(apiGatewayRequest, context);
                }
            }

            if ("/orders".equals(path)) {
                if ("GET".equals(httpMethod)) {
                    return orderService.getOrders(apiGatewayRequest, context);
                } else if ("POST".equals(httpMethod)) {
                    return orderService.createOrder(apiGatewayRequest, context);
                }
            }
            if (path.startsWith("/orders/") && path.endsWith("/status")) {
                String orderId = path.substring("/orders/".length(), path.length() - "/status".length());
                apiGatewayRequest.getPathParameters().put("orderId", orderId);

                if ("PUT".equals(httpMethod)) {
                    return orderService.updateOrderStatus(apiGatewayRequest, context);
                }
            }

            return createAPIResponse("Route not found: " + path, 404, Utility.createHeaders());

        } catch (Exception e) {
            context.getLogger().log("Error in handler: " + e.getMessage());
            return createAPIResponse("Internal server error: " + e.getMessage(), 500, Utility.createHeaders());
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
