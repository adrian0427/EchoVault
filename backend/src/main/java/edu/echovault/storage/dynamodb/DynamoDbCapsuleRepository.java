package edu.echovault.storage.dynamodb;

import edu.echovault.model.Capsule;
import edu.echovault.api.dto.CapsuleMetadata;
import edu.echovault.model.CapsuleStatus;
import edu.echovault.storage.CapsuleRepository;
import edu.echovault.storage.CapsuleStorageException;
import edu.echovault.storage.StorageFailureDetails;
import edu.echovault.storage.StoredCapsuleDetail;
import edu.echovault.storage.StoredUnlockCapsule;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.exception.SdkServiceException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.Map;
import java.util.ArrayList;
import java.util.List;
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
    private final String recipientIndexName;

    /** Creation/by-ID use remains valid without listing-specific configuration. */
    public DynamoDbCapsuleRepository(DynamoDbClient client, String tableName) {
        this(client, tableName, null);
    }

    public DynamoDbCapsuleRepository(DynamoDbClient client, String tableName, String recipientIndexName) {
        this.client = Objects.requireNonNull(client, "client is required");
        this.tableName = requireText(tableName, "tableName");
        this.recipientIndexName = recipientIndexName == null ? null : requireText(recipientIndexName, "recipientIndexName");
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
    public void markScheduled(String capsuleId) {
        requireText(capsuleId, "capsuleId");
        var update = UpdateItemRequest.builder().tableName(tableName)
                .key(Map.of("capsuleId", text(capsuleId, "capsuleId")))
                .updateExpression("SET #status = :locked")
                .conditionExpression("attribute_exists(#id) AND #status = :pending")
                .expressionAttributeNames(Map.of("#id", "capsuleId", "#status", "status"))
                .expressionAttributeValues(Map.of(":pending", text("PENDING", "status"),
                        ":locked", text("LOCKED", "status"))).build();
        try {
            client.updateItem(update);
        } catch (SdkException failure) {
            reconcileScheduled(capsuleId, failure);
        }
    }

    private void reconcileScheduled(String capsuleId, SdkException updateFailure) {
        var read = GetItemRequest.builder().tableName(tableName)
                .key(Map.of("capsuleId", text(capsuleId, "capsuleId")))
                .consistentRead(true).projectionExpression("#id, #status")
                .expressionAttributeNames(Map.of("#id", "capsuleId", "#status", "status")).build();
        Map<String, AttributeValue> item;
        try {
            item = client.getItem(read).item();
        } catch (SdkException failure) {
            throw sdkFailure(OUTCOME_UNKNOWN, "Could not confirm scheduled capsule status", failure);
        }
        // Including the key distinguishes a missing item from an item missing its status.
        if (item.isEmpty()) throw sdkFailure(NOT_FOUND, "Scheduled capsule was not found", updateFailure);
        if (!capsuleId.equals(storedText(item, "capsuleId"))) throw invalidRecord();
        String status = storedText(item, "status");
        switch (status) {
            case "LOCKED" -> { return; }
            case "UNLOCKED" -> throw sdkFailure(STATE_CONFLICT,
                    "Scheduled capsule status is incompatible", updateFailure);
            case "PENDING" -> throw sdkFailure(updateFailure instanceof ConditionalCheckFailedException
                            ? STATE_CONFLICT : OUTCOME_UNKNOWN,
                    "Scheduled capsule status was not confirmed", updateFailure);
            default -> throw invalidRecord();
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

    @Override
    public Optional<StoredUnlockCapsule> findUnlockById(String capsuleId) {
        requireText(capsuleId, "capsuleId");
        var names = Map.of("#id", "capsuleId", "#sender", "senderId", "#recipient", "recipientId",
                "#title", "title", "#created", "createdAt", "#scheduled", "unlockDateTime",
                "#status", "status", "#actual", "unlockedAt", "#published", "notificationPublished");
        var request = GetItemRequest.builder().tableName(tableName)
                .key(Map.of("capsuleId", text(capsuleId, "capsuleId"))).consistentRead(true)
                .expressionAttributeNames(names)
                .projectionExpression("#id,#sender,#recipient,#title,#created,#scheduled,#status,#actual,#published").build();
        Map<String, AttributeValue> item;
        try { item = client.getItem(request).item(); }
        catch (SdkException failure) { throw sdkFailure(DEPENDENCY_FAILURE, "Could not retrieve unlock state", failure); }
        if (item.isEmpty()) return Optional.empty();
        var actual = item.get("unlockedAt");
        var published = item.get("notificationPublished");
        if (!capsuleId.equals(storedText(item, "capsuleId"))
                || (actual != null && actual.s() == null) || (published != null && published.bool() == null))
            throw invalidRecord();
        return Optional.of(new StoredUnlockCapsule(capsuleId, storedText(item, "senderId"),
                storedText(item, "recipientId"), storedText(item, "title"), storedText(item, "createdAt"),
                storedText(item, "unlockDateTime"), storedText(item, "status"),
                actual == null ? null : actual.s(), published == null ? null : published.bool()));
    }

    @Override
    public void unlock(StoredUnlockCapsule expected, Instant unlockedAt) {
        Objects.requireNonNull(expected);
        var names = Map.of("#id", "capsuleId", "#status", "status", "#actual", "unlockedAt",
                "#published", "notificationPublished", "#created", "createdAt", "#scheduled", "unlockDateTime",
                "#sender", "senderId", "#recipient", "recipientId", "#title", "title");
        var values = Map.of(":locked", text("LOCKED", "status"), ":unlocked", text("UNLOCKED", "status"),
                ":actual", timestamp(unlockedAt), ":false", AttributeValue.builder().bool(false).build(),
                ":created", text(expected.createdAt(), "createdAt"), ":scheduled", text(expected.unlockDateTime(), "unlockDateTime"),
                ":sender", text(expected.senderId(), "senderId"), ":recipient", text(expected.recipientId(), "recipientId"),
                ":title", text(expected.title(), "title"));
        var request = UpdateItemRequest.builder().tableName(tableName)
                .key(Map.of("capsuleId", text(expected.capsuleId(), "capsuleId")))
                .updateExpression("SET #status = :unlocked, #actual = :actual, #published = :false")
                .conditionExpression("attribute_exists(#id) AND #status = :locked AND attribute_not_exists(#actual)"
                        + " AND attribute_not_exists(#published) AND #created = :created AND #scheduled = :scheduled"
                        + " AND #sender = :sender AND #recipient = :recipient AND #title = :title")
                .expressionAttributeNames(names).expressionAttributeValues(values).build();
        try { client.updateItem(request); }
        catch (ConditionalCheckFailedException failure) { throw sdkFailure(STATE_CONFLICT, "Unlock condition failed", failure); }
        catch (SdkException failure) {
            // Even a final 4xx may follow an earlier ambiguous SDK retry. Reconcile all SDK failures.
            throw sdkFailure(OUTCOME_UNKNOWN, "Unlock update was not confirmed", failure);
        }
    }

    @Override
    public void confirmNotificationPublished(StoredUnlockCapsule expected) {
        Objects.requireNonNull(expected);
        var request = UpdateItemRequest.builder().tableName(tableName)
                .key(Map.of("capsuleId", text(expected.capsuleId(), "capsuleId")))
                .updateExpression("SET #published = :true")
                .conditionExpression("attribute_exists(#id) AND #status = :unlocked AND #actual = :actual"
                        + " AND #published = :false AND #created = :created AND #scheduled = :scheduled"
                        + " AND #sender = :sender AND #recipient = :recipient AND #title = :title")
                .expressionAttributeNames(Map.of("#id", "capsuleId", "#status", "status", "#actual", "unlockedAt",
                        "#published", "notificationPublished", "#created", "createdAt", "#scheduled", "unlockDateTime",
                        "#sender", "senderId", "#recipient", "recipientId", "#title", "title"))
                .expressionAttributeValues(Map.of(":unlocked", text("UNLOCKED", "status"),
                        ":actual", text(expected.unlockedAt(), "unlockedAt"), ":true", AttributeValue.fromBool(true),
                        ":false", AttributeValue.fromBool(false), ":created", text(expected.createdAt(), "createdAt"),
                        ":scheduled", text(expected.unlockDateTime(), "unlockDateTime"), ":sender", text(expected.senderId(), "senderId"),
                        ":recipient", text(expected.recipientId(), "recipientId"), ":title", text(expected.title(), "title"))).build();
        try { client.updateItem(request); }
        catch (ConditionalCheckFailedException failure) { throw sdkFailure(STATE_CONFLICT, "Publication condition failed", failure); }
        catch (SdkException failure) { throw sdkFailure(OUTCOME_UNKNOWN, "Publication confirmation was not confirmed", failure); }
    }

    @Override
    public Optional<StoredCapsuleDetail> findDetailById(String capsuleId) {
        requireText(capsuleId, "capsuleId");
        var fields = Map.of("#id", "capsuleId", "#recipient", "recipientId", "#sender", "senderId",
                "#title", "title", "#message", "message", "#created", "createdAt", "#scheduled", "unlockDateTime",
                "#status", "status", "#actual", "unlockedAt");
        var request = GetItemRequest.builder().tableName(tableName)
                .key(Map.of("capsuleId", text(capsuleId, "capsuleId"))).consistentRead(true)
                .expressionAttributeNames(fields)
                .projectionExpression("#id,#recipient,#sender,#title,#message,#created,#scheduled,#status,#actual").build();
        Map<String, AttributeValue> item;
        try { item = client.getItem(request).item(); }
        catch (SdkException failure) { throw sdkFailure(DEPENDENCY_FAILURE, "Could not retrieve capsule", failure); }
        if (item.isEmpty()) return Optional.empty();
        if (!capsuleId.equals(storedText(item, "capsuleId"))) throw invalidRecord();
        String recipient = storedText(item, "recipientId");
        // Defer optional/status/time/content interpretation until the service confirms ownership.
        return Optional.of(new StoredCapsuleDetail(capsuleId, recipient,
                detailText(item, "senderId"), detailText(item, "title"), detailText(item, "message"),
                detailText(item, "createdAt"), detailText(item, "unlockDateTime"),
                detailText(item, "status"), detailText(item, "unlockedAt")));
    }

    private static String detailText(Map<String, AttributeValue> item, String field) {
        var value = item.get(field);
        return value == null ? null : value.s();
    }

    @Override
    public List<CapsuleMetadata> findMetadataByRecipient(String recipientId) {
        requireText(recipientId, "recipientId");
        if (recipientIndexName == null) {
            throw new IllegalStateException("Recipient index configuration is missing");
        }
        var query = QueryRequest.builder().tableName(tableName).indexName(recipientIndexName)
                .keyConditionExpression("#recipient = :recipientId")
                .expressionAttributeValues(Map.of(":recipientId", text(recipientId, "recipientId")))
                .expressionAttributeNames(Map.of("#recipient", "recipientId", "#id", "capsuleId",
                        "#title", "title", "#sender", "senderId", "#unlock", "unlockDateTime", "#status", "status"))
                .projectionExpression("#id, #title, #sender, #unlock, #status, #recipient")
                .scanIndexForward(true).consistentRead(false).build();
        List<CapsuleMetadata> metadata = new ArrayList<>();
        Map<String, AttributeValue> continuation = Map.of();
        try {
            do {
                // Explicit empty maps serialize as {}, which DynamoDB rejects as an invalid key.
                var request = query.toBuilder();
                if (!continuation.isEmpty()) request.exclusiveStartKey(continuation);
                var page = client.query(request.build());
                for (var item : page.items()) {
                    if (!recipientId.equals(storedText(item, "recipientId"))) {
                        throw invalidRecord();
                    }
                    metadata.add(metadata(item));
                }
                // An empty page can still have a continuation key: do not stop early.
                continuation = page.lastEvaluatedKey();
            } while (!continuation.isEmpty());
        } catch (SdkException exception) {
            throw sdkFailure(DEPENDENCY_FAILURE, "Could not retrieve capsule metadata", exception);
        }
        return List.copyOf(metadata);
    }

    private static CapsuleMetadata metadata(Map<String, AttributeValue> item) {
        try {
            return new CapsuleMetadata(storedText(item, "capsuleId"), storedText(item, "title"),
                    storedText(item, "senderId"), parseTimestamp(storedText(item, "unlockDateTime")).toString(),
                    CapsuleStatus.valueOf(storedText(item, "status")));
        } catch (DateTimeException | IllegalArgumentException exception) {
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
        Throwable root = exception;
        var seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Throwable, Boolean>());
        while (seen.add(root) && root.getCause() != null && !seen.contains(root.getCause())) {
            root = root.getCause();
        }
        var service = exception instanceof SdkServiceException value ? value : null;
        var aws = exception instanceof AwsServiceException value ? value : null;
        var details = new StorageFailureDetails(exception.getClass().getName(), root.getClass().getName(),
                aws == null || aws.awsErrorDetails() == null ? null : aws.awsErrorDetails().errorCode(),
                service == null ? null : service.statusCode(), service == null ? null : service.requestId(),
                exception.retryable(), service == null ? null : service.isRetryableException(), exception.numAttempts());
        return new CapsuleStorageException(reason, message, safeCause, details);
    }
}
