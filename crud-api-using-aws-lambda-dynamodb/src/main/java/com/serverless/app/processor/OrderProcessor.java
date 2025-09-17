package com.serverless.app.processor;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.amazonaws.services.lambda.runtime.events.SQSEvent.SQSMessage;
import com.serverless.app.entity.Order;
import com.serverless.app.entity.OrderItem;
import com.serverless.app.entity.Product;
import com.serverless.app.util.Utility;
import com.amazonaws.services.dynamodbv2.datamodeling.DynamoDBMapper;
import com.amazonaws.services.dynamodbv2.AmazonDynamoDB;
import com.amazonaws.services.dynamodbv2.AmazonDynamoDBClientBuilder;
import com.amazonaws.services.sns.AmazonSNS;
import com.amazonaws.services.sns.AmazonSNSClientBuilder;
import com.amazonaws.services.sns.model.PublishRequest;

public class OrderProcessor implements RequestHandler<SQSEvent, Void> {

    private DynamoDBMapper dynamoDBMapper;
    private AmazonSNS snsClient;
    private final String ORDER_TOPIC_ARN = System.getenv("ORDER_TOPIC_ARN");

    @Override
    public Void handleRequest(SQSEvent event, Context context) {
        initDynamoDB();
        initSNS();

        for (SQSMessage message : event.getRecords()) {
            try {
                Order order = Utility.convertStringToObj(message.getBody(), Order.class, context);
                context.getLogger().log("Processing order: " + order.getOrderId());

                for (OrderItem item : order.getItems()) {
                    Product product = dynamoDBMapper.load(Product.class, item.getProductId());
                    if (product != null) {
                        int newStock = product.getStock() - item.getQuantity();
                        product.setStock(Math.max(0, newStock));
                        product.setUpdatedAt(Utility.getCurrentTimestamp());
                        dynamoDBMapper.save(product);

                        context.getLogger().log("Updated stock for product: " + product.getProductId() +
                                ", new stock: " + product.getStock());
                    }
                }

                sendOrderProcessedNotification(order, context);

                context.getLogger().log("Successfully processed order: " + order.getOrderId());

            } catch (Exception e) {
                context.getLogger().log("Error processing message: " + e.getMessage());
            }
        }

        return null;
    }

    private void sendOrderProcessedNotification(Order order, Context context) {
        try {
            String message = "Order " + order.getOrderId() + " has been processed successfully. ";
            message += "Items processed: " + order.getItems().size();
            message += ", Total amount: $" + order.getTotalAmount();

            PublishRequest snsRequest = new PublishRequest()
                    .withTopicArn(ORDER_TOPIC_ARN)
                    .withMessage(message)
                    .withSubject("Order Processed Successfully");

            snsClient.publish(snsRequest);
            context.getLogger().log("Order processed notification sent for: " + order.getOrderId());

        } catch (Exception e) {
            context.getLogger().log("Failed to send processed notification: " + e.getMessage());
        }
    }

    private void initDynamoDB() {
        AmazonDynamoDB client = AmazonDynamoDBClientBuilder.standard().build();
        dynamoDBMapper = new DynamoDBMapper(client);
    }

    private void initSNS() {
        snsClient = AmazonSNSClientBuilder.standard().build();
    }
}
