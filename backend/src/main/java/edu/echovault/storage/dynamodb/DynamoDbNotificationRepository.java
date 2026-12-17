package edu.echovault.storage.dynamodb;

import edu.echovault.model.Notification;
import edu.echovault.storage.NotificationRepository;
import edu.echovault.storage.NotificationStorageException;
import edu.echovault.storage.StorageFailureDetails;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.exception.SdkServiceException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;

import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static edu.echovault.storage.NotificationStorageException.Reason.*;

 /** Explicit attribute mapping; does not own client configuration or lifecycle. */
public final class DynamoDbNotificationRepository implements NotificationRepository {
    private static final DateTimeFormatter TIMESTAMP_FORMAT =
            new DateTimeFormatterBuilder().appendInstant(9).toFormatter();

    private final DynamoDbClient client;
    private final String tableName;

    public DynamoDbNotificationRepository(DynamoDbClient client, String tableName) {
        this.client = Objects.requireNonNull(client, "client is required");
        this.tableName = requireText(tableName, "tableName");
    }

    @Override
    public void save(Notification notification) {
        if (notification == null) {
            throw new IllegalArgumentException("notification is required");
        }

        var item = Map.of(
                "recipientId", text(notification.recipientId(), "recipientId"),
                "notificationId", text(notification.notificationId(), "notificationId"),
                "capsuleId", text(notification.capsuleId(), "capsuleId"),
                "senderId", text(notification.senderId(), "senderId"),
                "title", text(notification.title(), "title"),
                "eventType", text(notification.eventType(), "eventType"),
                "unlockDateTime", timestamp(notification.unlockDateTime()),
                "unlockedAt", timestamp(notification.unlockedAt()),
                "message", text(notification.message(), "message"),
                "createdAt", timestamp(notification.createdAt()));

        var request = PutItemRequest.builder()
                .tableName(tableName)
                .item(item)
                .conditionExpression("attribute_not_exists(#notificationId)")
                .expressionAttributeNames(Map.of("#notificationId", "notificationId"))
                .build();

        try {
            client.putItem(request);
        } catch (ConditionalCheckFailedException exception) {
            throw new NotificationStorageException(
                    DUPLICATE_ID, "Notification already exists");
        } catch (SdkException exception) {
            throw sdkFailure("Could not save notification", exception);
        }
    }

    @Override
    public List<Notification> findByRecipient(String recipientId) {
        requireText(recipientId, "recipientId");

        var query = QueryRequest.builder()
                .tableName(tableName)
                .keyConditionExpression("#recipient = :recipientId")
                .expressionAttributeNames(Map.of("#recipient", "recipientId"))
                .expressionAttributeValues(Map.of(
                        ":recipientId", text(recipientId, "recipientId")))
                .scanIndexForward(false)
                .consistentRead(true)
                .build();

        List<Notification> notifications = new ArrayList<>();
        Map<String, AttributeValue> continuation = Map.of();

        try {
            do {
                var request = query.toBuilder();
                if (!continuation.isEmpty()) {
                    request.exclusiveStartKey(continuation);
                }

                var page = client.query(request.build());

                for (var item : page.items()) {
                    Notification notification = notification(item);
                    if (!recipientId.equals(notification.recipientId())) {
                        throw invalidRecord();
                    }
                    notifications.add(notification);
                }

                continuation = page.lastEvaluatedKey();
            } while (!continuation.isEmpty());

        } catch (SdkException exception) {
            throw sdkFailure("Could not retrieve notifications", exception);
        }

        notifications.sort(
                Comparator.comparing(Notification::createdAt).reversed()
                        .thenComparing(Notification::notificationId));

        return List.copyOf(notifications);
    }

    private static Notification notification(Map<String, AttributeValue> item) {
        try {
            return new Notification(
                    storedText(item, "recipientId"),
                    storedText(item, "notificationId"),
                    storedText(item, "capsuleId"),
                    storedText(item, "senderId"),
                    storedText(item, "title"),
                    storedText(item, "eventType"),
                    parseTimestamp(storedText(item, "unlockDateTime")),
                    parseTimestamp(storedText(item, "unlockedAt")),
                    storedText(item, "message"),
                    parseTimestamp(storedText(item, "createdAt")));
        } catch (java.time.DateTimeException | IllegalArgumentException exception) {
            throw invalidRecord();
        }
    }

    private static AttributeValue text(String value, String field) {
        return AttributeValue.builder()
                .s(requireText(value, field))
                .build();
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                    field + " is required and cannot be blank");
        }
        return value;
    }

    private static AttributeValue timestamp(Instant value) {
        if (value == null) {
            throw new IllegalArgumentException("Notification timestamps are required");
        }
        return AttributeValue.builder()
                .s(TIMESTAMP_FORMAT.format(value))
                .build();
    }

    private static Instant parseTimestamp(String value) {
        return Instant.parse(value);
    }

    private static String storedText(Map<String, AttributeValue> item, String field) {
        AttributeValue value = item.get(field);
        if (value == null || value.s() == null || value.s().isBlank()) {
            throw invalidRecord();
        }
        return value.s();
    }

    private static NotificationStorageException invalidRecord() {
        return new NotificationStorageException(
                INVALID_RECORD, "Stored notification is incomplete or malformed");
    }

    private static NotificationStorageException sdkFailure(
            String message, SdkException exception) {

        String diagnostic = "AWS SDK failure: "
                + exception.getClass().getSimpleName();

        if (exception instanceof SdkServiceException serviceException) {
            diagnostic += " (HTTP " + serviceException.statusCode() + ")";
        }

        var safeCause = new RuntimeException(diagnostic);
        safeCause.setStackTrace(exception.getStackTrace());

        Throwable root = exception;
        var seen = java.util.Collections.newSetFromMap(
                new java.util.IdentityHashMap<Throwable, Boolean>());

        while (seen.add(root)
                && root.getCause() != null
                && !seen.contains(root.getCause())) {
            root = root.getCause();
        }

        var service = exception instanceof SdkServiceException value ? value : null;
        var aws = exception instanceof AwsServiceException value ? value : null;

        var details = new StorageFailureDetails(
                exception.getClass().getName(),
                root.getClass().getName(),
                aws == null || aws.awsErrorDetails() == null
                        ? null : aws.awsErrorDetails().errorCode(),
                service == null ? null : service.statusCode(),
                service == null ? null : service.requestId(),
                exception.retryable(),
                service == null ? null : service.isRetryableException(),
                exception.numAttempts());

        return new NotificationStorageException(
                DEPENDENCY_FAILURE, message, safeCause, details);
    }
}
