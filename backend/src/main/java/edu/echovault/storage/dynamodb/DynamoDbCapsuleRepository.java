package edu.echovault.storage.dynamodb;

import edu.echovault.model.Capsule;
import edu.echovault.model.CapsuleStatus;
import edu.echovault.storage.CapsuleRepository;
import edu.echovault.storage.CapsuleStorageException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.exception.SdkServiceException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import static edu.echovault.storage.CapsuleStorageException.Reason.*;

/** Explicit attribute mapping; owns neither client configuration nor client lifecycle. */
public final class DynamoDbCapsuleRepository implements CapsuleRepository {
    private static final DateTimeFormatter TIMESTAMP_FORMAT =
            new DateTimeFormatterBuilder().appendInstant(9).toFormatter();
    // Four-digit years keep the string sort order chronological. Reject, never truncate.
    private static final Instant MIN_TIMESTAMP = Instant.parse("0000-01-01T00:00:00Z");
    private static final Instant MAX_TIMESTAMP = Instant.parse("9999-12-31T23:59:59.999999999Z");

    private final DynamoDbClient client;
    private final String tableName;

    public DynamoDbCapsuleRepository(DynamoDbClient client, String tableName) {
        this.client = Objects.requireNonNull(client, "client is required");
        this.tableName = requireText(tableName, "tableName");
    }

    @Override
    public void save(Capsule capsule) {
        if (capsule == null) {
            throw new IllegalArgumentException("capsule is required");
        }
        if (capsule.status() == null) {
            throw new IllegalArgumentException("status is required");
        }
        var item = Map.of(
                "capsuleId", text(capsule.capsuleId(), "capsuleId"),
                "senderId", text(capsule.senderId(), "senderId"),
                "recipientId", text(capsule.recipientId(), "recipientId"),
                "title", text(capsule.title(), "title"),
                "message", text(capsule.message(), "message"),
                "createdAt", timestamp(capsule.createdAt()),
                "unlockDateTime", timestamp(capsule.unlockDateTime()),
                "status", text(capsule.status().name(), "status"));
        var request = PutItemRequest.builder()
                .tableName(tableName)
                .item(item)
                .conditionExpression("attribute_not_exists(#capsuleId)")
                .expressionAttributeNames(Map.of("#capsuleId", "capsuleId"))
                .build();
        try {
            client.putItem(request);
        } catch (ConditionalCheckFailedException exception) {
            throw sdkFailure(DUPLICATE_ID, "Capsule ID already exists", exception);
        } catch (SdkException exception) {
            throw sdkFailure(DEPENDENCY_FAILURE, "Could not save capsule", exception);
        }
    }

    @Override
    public Optional<Capsule> findById(String capsuleId) {
        requireText(capsuleId, "capsuleId");
        var request = GetItemRequest.builder()
                .tableName(tableName)
                .key(Map.of("capsuleId", text(capsuleId, "capsuleId")))
                .consistentRead(true)
                .build();
        Map<String, AttributeValue> item;
        try {
            item = client.getItem(request).item();
        } catch (SdkException exception) {
            throw sdkFailure(DEPENDENCY_FAILURE, "Could not retrieve capsule", exception);
        }
        if (item.isEmpty()) {
            return Optional.empty();
        }
        String storedId = storedText(item, "capsuleId");
        if (!capsuleId.equals(storedId)) {
            throw invalidRecord();
        }
        try {
            return Optional.of(new Capsule(storedId,
                    storedText(item, "senderId"), storedText(item, "recipientId"),
                    storedText(item, "title"), storedText(item, "message"),
                    parseTimestamp(storedText(item, "createdAt")),
                    parseTimestamp(storedText(item, "unlockDateTime")),
                    CapsuleStatus.valueOf(storedText(item, "status"))));
        } catch (DateTimeException | IllegalArgumentException exception) {
            // Parsing exceptions include stored values; deliberately do not retain them.
            throw invalidRecord();
        }
    }

    private static AttributeValue text(String value, String field) {
        return AttributeValue.builder().s(requireText(value, field)).build();
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required and cannot be blank");
        }
        return value;
    }

    private static AttributeValue timestamp(Instant value) {
        if (value == null) {
            throw new IllegalArgumentException("capsule timestamps are required");
        }
        checkTimestampRange(value);
        return AttributeValue.builder().s(TIMESTAMP_FORMAT.format(value)).build();
    }

    private static Instant parseTimestamp(String value) {
        Instant timestamp = Instant.parse(value);
        checkTimestampRange(timestamp);
        return timestamp;
    }

    private static void checkTimestampRange(Instant value) {
        if (value.isBefore(MIN_TIMESTAMP) || value.isAfter(MAX_TIMESTAMP)) {
            throw new CapsuleStorageException(INVALID_RECORD, "Capsule timestamp year must be between 0000 and 9999");
        }
    }

    private static String storedText(Map<String, AttributeValue> item, String field) {
        AttributeValue value = item.get(field);
        if (value == null || value.s() == null || value.s().isBlank()) {
            throw invalidRecord();
        }
        return value.s();
    }

    private static CapsuleStorageException invalidRecord() {
        return new CapsuleStorageException(INVALID_RECORD, "Stored capsule is incomplete or malformed");
    }

    private static CapsuleStorageException sdkFailure(CapsuleStorageException.Reason reason,
                                                     String message, SdkException exception) {
        // Raw SDK messages/causes may include item data. Preserve type, HTTP status,
        // and original stack frames, without retaining potentially sensitive values.
        String diagnostic = "AWS SDK failure: " + exception.getClass().getSimpleName();
        if (exception instanceof SdkServiceException serviceException) {
            diagnostic += " (HTTP " + serviceException.statusCode() + ")";
        }
        var safeCause = new RuntimeException(diagnostic);
        safeCause.setStackTrace(exception.getStackTrace());
        return new CapsuleStorageException(reason, message, safeCause);
    }
}
