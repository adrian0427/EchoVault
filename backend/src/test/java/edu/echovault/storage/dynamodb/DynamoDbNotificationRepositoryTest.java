package edu.echovault.storage.dynamodb;

import edu.echovault.model.Notification;
import edu.echovault.storage.NotificationStorageException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.DynamoDbException;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.List;

import static edu.echovault.storage.NotificationStorageException.Reason.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DynamoDbNotificationRepositoryTest {
    private static final String TABLE = "echovault-notifications-test";
    private static final String SECRET = "NOTIFICATION_MESSAGE_SENTINEL";

    private final DynamoDbClient client = mock(DynamoDbClient.class);
    private final DynamoDbNotificationRepository repository =
            new DynamoDbNotificationRepository(client, TABLE);

    @Test
    void constructionDoesNotContactAws() {
        verifyNoInteractions(client);
    }

    @Test
    void savesAllTenAttributesWithoutOverwriting() {
        repository.save(notification());

        var capture = ArgumentCaptor.forClass(PutItemRequest.class);
        verify(client).putItem(capture.capture());

        var request = capture.getValue();

        assertEquals(TABLE, request.tableName());
        assertEquals("attribute_not_exists(#notificationId)",
                request.conditionExpression());
        assertEquals(Map.of("#notificationId", "notificationId"),
                request.expressionAttributeNames());

        assertEquals(Map.of(
                "recipientId", string("user2"),
                "notificationId", string("capsule-unlocked:capsule-1"),
                "capsuleId", string("capsule-1"),
                "senderId", string("user1"),
                "title", string("Graduation Letter"),
                "eventType", string("CAPSULE_UNLOCKED"),
                "unlockDateTime", string("2027-06-15T18:00:00.000000000Z"),
                "unlockedAt", string("2027-06-15T18:00:02.000000000Z"),
                "message", string(SECRET),
                "createdAt", string("2027-06-15T18:00:03.000000000Z")),
                request.item());

        verifyNoMoreInteractions(client);
    }

    @Test
    void duplicateConditionalFailureHasDistinctReason() {
        var failure = ConditionalCheckFailedException.builder()
                .message(SECRET)
                .statusCode(400)
                .build();

        when(client.putItem(any(PutItemRequest.class))).thenThrow(failure);

        var exception = assertThrows(NotificationStorageException.class,
                () -> repository.save(notification()));

        assertEquals(DUPLICATE_ID, exception.reason());
        assertNull(exception.getCause());
        assertFalse(exception.getMessage().contains(SECRET));
    }

    @Test
    void rejectsNullNotificationWithoutCallingAws() {
        assertThrows(IllegalArgumentException.class,
                () -> repository.save(null));

        verifyNoInteractions(client);
    }

    @Test
    void retrievesNotificationsForRecipientAndSortsNewestFirst() {
        var older = notification("notification-1",
                Instant.parse("2027-06-15T18:00:03Z"));
        var newer = notification("notification-2",
                Instant.parse("2027-06-16T18:00:03Z"));

        when(client.query(any(QueryRequest.class))).thenReturn(
                QueryResponse.builder()
                        .items(item(older), item(newer))
                        .build());

        var results = repository.findByRecipient("user2");

        assertEquals(List.of(newer, older), results);

        var capture = ArgumentCaptor.forClass(QueryRequest.class);
        verify(client).query(capture.capture());

        assertEquals(TABLE, capture.getValue().tableName());
        assertEquals("#recipient = :recipientId",
                capture.getValue().keyConditionExpression());
        assertEquals(Map.of("#recipient", "recipientId"),
                capture.getValue().expressionAttributeNames());
        assertEquals(Map.of(":recipientId", string("user2")),
                capture.getValue().expressionAttributeValues());
        assertTrue(capture.getValue().consistentRead());

        verifyNoMoreInteractions(client);
    }

    @Test
    void retrievesAllPagesOfNotifications() {
        var first = notification("notification-1",
                Instant.parse("2027-06-15T18:00:03Z"));
        var second = notification("notification-2",
                Instant.parse("2027-06-16T18:00:03Z"));

        var continuation = Map.of(
                "recipientId", string("user2"),
                "notificationId", string("notification-1"));

        when(client.query(any(QueryRequest.class))).thenReturn(
                QueryResponse.builder()
                        .items(item(first))
                        .lastEvaluatedKey(continuation)
                        .build(),
                QueryResponse.builder()
                        .items(item(second))
                        .build());

        var results = repository.findByRecipient("user2");

        assertEquals(List.of(second, first), results);
        verify(client, times(2)).query(any(QueryRequest.class));

        var capture = ArgumentCaptor.forClass(QueryRequest.class);
        verify(client, times(2)).query(capture.capture());

        assertTrue(capture.getAllValues().get(0).exclusiveStartKey().isEmpty());
        assertEquals(continuation,
                capture.getAllValues().get(1).exclusiveStartKey());
    }

    @Test
    void rejectsMalformedStoredNotification() {
        var item = new HashMap<>(item(notification()));
        item.remove("title");

        when(client.query(any(QueryRequest.class))).thenReturn(
                QueryResponse.builder().items(item).build());

        var exception = assertThrows(NotificationStorageException.class,
                () -> repository.findByRecipient("user2"));

        assertEquals(INVALID_RECORD, exception.reason());
        assertFalse(exception.getMessage().contains(SECRET));
    }

    @Test
    void translatesAwsQueryFailureWithoutExposingMessage() {
        when(client.query(any(QueryRequest.class))).thenThrow(
                DynamoDbException.builder()
                        .message(SECRET)
                        .statusCode(503)
                        .build());

        var exception = assertThrows(NotificationStorageException.class,
                () -> repository.findByRecipient("user2"));

        assertEquals(DEPENDENCY_FAILURE, exception.reason());
        assertNotNull(exception.details());
        assertFalse(exception.toString().contains(SECRET));
        assertFalse(exception.getCause().getMessage().contains(SECRET));
    }

    @Test
    void translatesAwsWriteFailureWithoutExposingMessage() {
        when(client.putItem(any(PutItemRequest.class))).thenThrow(
                SdkClientException.create(SECRET));

        var exception = assertThrows(NotificationStorageException.class,
                () -> repository.save(notification()));

        assertEquals(DEPENDENCY_FAILURE, exception.reason());
        assertNotNull(exception.details());
        assertFalse(exception.getCause().getMessage().contains(SECRET));
    }

    private static Notification notification() {
        return notification("capsule-unlocked:capsule-1",
                Instant.parse("2027-06-15T18:00:03Z"));
    }

    private static Notification notification(String id, Instant createdAt) {
        return new Notification(
                "user2",
                id,
                "capsule-1",
                "user1",
                "Graduation Letter",
                "CAPSULE_UNLOCKED",
                Instant.parse("2027-06-15T18:00:00Z"),
                Instant.parse("2027-06-15T18:00:02Z"),
                SECRET,
                createdAt);
    }

    private static Map<String, AttributeValue> item(Notification notification) {
        return Map.of(
                "recipientId", string(notification.recipientId()),
                "notificationId", string(notification.notificationId()),
                "capsuleId", string(notification.capsuleId()),
                "senderId", string(notification.senderId()),
                "title", string(notification.title()),
                "eventType", string(notification.eventType()),
                "unlockDateTime", string(notification.unlockDateTime().toString()),
                "unlockedAt", string(notification.unlockedAt().toString()),
                "message", string(notification.message()),
                "createdAt", string(notification.createdAt().toString()));
    }

    private static AttributeValue string(String value) {
        return AttributeValue.builder().s(value).build();
    }
}
