package edu.echovault.storage.dynamodb;

import edu.echovault.model.CapsuleStatus;
import edu.echovault.storage.CapsuleStorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.DynamoDbException;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static edu.echovault.storage.CapsuleStorageException.Reason.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DynamoDbMetadataQueryTest {
    private static final String SECRET = "PRIVATE_MESSAGE_SENTINEL";
    private final DynamoDbClient client = mock(DynamoDbClient.class);
    private final DynamoDbCapsuleRepository repository = new DynamoDbCapsuleRepository(client, "capsules-test", "custom-recipient-index");

    @Test
    void queriesConfiguredIndexWithRecipientKeyMetadataProjectionAndAscendingOrder() {
        when(client.query(any(QueryRequest.class))).thenReturn(QueryResponse.builder().items(item("first", "2099-01-01T00:00:00.123456789Z")).build());
        var result = repository.findMetadataByRecipient("user2");
        assertEquals(1, result.size());
        var metadata = result.getFirst();
        assertEquals("first", metadata.id());
        assertEquals("Title", metadata.title());
        assertEquals("user1", metadata.sender());
        assertEquals("2099-01-01T00:00:00.123456789Z", metadata.unlockDateTime());
        assertEquals(CapsuleStatus.PENDING, metadata.status());
        var capture = ArgumentCaptor.forClass(QueryRequest.class);
        verify(client).query(capture.capture());
        var request = capture.getValue();
        assertEquals("capsules-test", request.tableName());
        assertEquals("custom-recipient-index", request.indexName());
        assertEquals("#recipient = :recipientId", request.keyConditionExpression());
        assertEquals(Map.of(":recipientId", string("user2")), request.expressionAttributeValues());
        assertEquals(Set.of("capsuleId", "title", "senderId", "unlockDateTime", "status", "recipientId"),
                Set.copyOf(request.expressionAttributeNames().values()));
        assertEquals(Set.of("#id", "#title", "#sender", "#unlock", "#status", "#recipient"),
                Set.of(request.projectionExpression().split(", ")));
        assertFalse(request.expressionAttributeNames().containsValue("message"));
        assertNull(request.filterExpression());
        assertTrue(request.scanIndexForward());
        assertFalse(request.consistentRead());
        // The only SDK call is Query: no Scan or per-item GetItem.
        verifyNoMoreInteractions(client);
    }

    @Test
    void emptyQueryReturnsEmptyList() {
        when(client.query(any(QueryRequest.class))).thenReturn(QueryResponse.builder().build());
        assertEquals(List.of(), repository.findMetadataByRecipient("user2"));
    }

    @Test
    void consumesAllPagesIncludingEmptyIntermediatePageAndPreservesOrder() {
        var first = item("first", "2099-01-01T00:00:00.000000001Z");
        var second = item("second", "2099-01-01T00:00:00.001000000Z");
        var third = item("third", "2099-02-01T00:00:00.000000000Z");
        var key1 = key("first", first.get("unlockDateTime"));
        var key2 = key("second", second.get("unlockDateTime"));
        when(client.query(any(QueryRequest.class))).thenReturn(
                QueryResponse.builder().items(first).lastEvaluatedKey(key1).build(),
                QueryResponse.builder().lastEvaluatedKey(key2).build(),
                QueryResponse.builder().items(second, third).build());
        var result = repository.findMetadataByRecipient("user2");
        assertEquals(List.of("first", "second", "third"), result.stream().map(m -> m.id()).toList());
        assertEquals(List.of("2099-01-01T00:00:00.000000001Z", "2099-01-01T00:00:00.001Z", "2099-02-01T00:00:00Z"),
                result.stream().map(m -> m.unlockDateTime()).toList());
        var capture = ArgumentCaptor.forClass(QueryRequest.class);
        verify(client, times(3)).query(capture.capture());
        var requests = capture.getAllValues();
        assertTrue(requests.get(0).exclusiveStartKey().isEmpty());
        assertEquals(key1, requests.get(1).exclusiveStartKey());
        assertEquals(key2, requests.get(2).exclusiveStartKey());
        for (var request : requests) {
            assertTrue(request.scanIndexForward());
            assertFalse(request.consistentRead());
            assertEquals("#recipient = :recipientId", request.keyConditionExpression());
        }
        verifyNoMoreInteractions(client);
    }

    @ParameterizedTest
    @EnumSource(CapsuleStatus.class)
    void excludesUnexpectedMessageAttributesForEveryStatusAndKeepsOverdueStatus(CapsuleStatus status) {
        var item = new HashMap<>(item("capsule", "2000-01-01T00:00:00.000000000Z"));
        item.put("status", string(status.name()));
        item.put("message", string(SECRET));
        when(client.query(any(QueryRequest.class))).thenReturn(QueryResponse.builder().items(item).build());
        var metadata = repository.findMetadataByRecipient("user2").getFirst();
        assertEquals(status, metadata.status());
        assertEquals("2000-01-01T00:00:00Z", metadata.unlockDateTime());
        assertFalse(metadata.toString().contains(SECRET));
    }

    @Test
    void recipientMismatchAbortsRatherThanReturningPartialOrForeignMetadata() {
        var other = new HashMap<>(item(SECRET, "2099-01-01T00:00:00.000000000Z"));
        other.put("recipientId", string("user1"));
        when(client.query(any(QueryRequest.class))).thenReturn(QueryResponse.builder()
                .items(item("valid", "2099-01-01T00:00:00.000000000Z"), other).build());
        assertInvalidRecord();
    }

    @ParameterizedTest
    @ValueSource(strings = {"capsuleId", "title", "senderId", "recipientId", "unlockDateTime", "status"})
    void rejectsMissingProjectedFields(String field) {
        var item = new HashMap<>(item("capsule", "2099-01-01T00:00:00.000000000Z"));
        item.remove(field);
        when(client.query(any(QueryRequest.class))).thenReturn(QueryResponse.builder().items(item).build());
        assertInvalidRecord();
    }

    @ParameterizedTest
    @ValueSource(strings = {"unlockDateTime", "status"})
    void malformedParsedValuesAreSafeStorageErrors(String field) {
        var item = new HashMap<>(item("capsule", "2099-01-01T00:00:00.000000000Z"));
        item.put(field, string(SECRET));
        when(client.query(any(QueryRequest.class))).thenReturn(QueryResponse.builder().items(item).build());
        assertInvalidRecord();
    }

    @Test
    void rejectsWrongTypeBlankAndOutOfRangeMetadata() {
        for (var invalid : List.of(AttributeValue.builder().n("1").build(), string(" "), string("+10000-01-01T00:00:00Z"))) {
            var item = new HashMap<>(item("capsule", "2099-01-01T00:00:00.000000000Z"));
            item.put("unlockDateTime", invalid);
            when(client.query(any(QueryRequest.class))).thenReturn(QueryResponse.builder().items(item).build());
            assertInvalidRecord();
        }
    }

    @Test
    void translatesSdkAndContinuationFailuresWithoutLeakingMessagesOrReturningPartialResults() {
        var first = item("first", "2099-01-01T00:00:00.000000000Z");
        when(client.query(any(QueryRequest.class))).thenReturn(QueryResponse.builder().items(first)
                        .lastEvaluatedKey(key("first", first.get("unlockDateTime"))).build())
                .thenThrow(SdkClientException.create(SECRET));
        var failure = assertThrows(CapsuleStorageException.class, () -> repository.findMetadataByRecipient("user2"));
        assertEquals(DEPENDENCY_FAILURE, failure.reason());
        assertSafe(failure);
    }

    @Test
    void translatesServiceFailureSafely() {
        when(client.query(any(QueryRequest.class))).thenThrow(DynamoDbException.builder().message(SECRET).statusCode(503).build());
        var failure = assertThrows(CapsuleStorageException.class, () -> repository.findMetadataByRecipient("user2"));
        assertEquals(DEPENDENCY_FAILURE, failure.reason());
        assertSafe(failure);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void rejectsMissingRecipientBeforeQuery(String recipient) {
        assertThrows(IllegalArgumentException.class, () -> repository.findMetadataByRecipient(recipient));
        verifyNoInteractions(client);
    }

    @Test
    void existingTwoArgumentConstructionDoesNotRequireListingConfiguration() {
        var creationOnly = new DynamoDbCapsuleRepository(client, "capsules-test");
        assertThrows(IllegalStateException.class, () -> creationOnly.findMetadataByRecipient("user2"));
        verifyNoInteractions(client);
    }

    private void assertInvalidRecord() {
        var exception = assertThrows(CapsuleStorageException.class, () -> repository.findMetadataByRecipient("user2"));
        assertEquals(INVALID_RECORD, exception.reason());
        assertSafe(exception);
    }

    private static void assertSafe(Throwable exception) {
        var trace = new StringWriter();
        exception.printStackTrace(new PrintWriter(trace));
        assertFalse(trace.toString().contains(SECRET));
    }

    private static Map<String, AttributeValue> item(String id, String timestamp) {
        return Map.of("capsuleId", string(id), "recipientId", string("user2"), "title", string("Title"),
                "senderId", string("user1"), "unlockDateTime", string(timestamp), "status", string("PENDING"));
    }

    private static Map<String, AttributeValue> key(String id, AttributeValue timestamp) {
        return Map.of("capsuleId", string(id), "recipientId", string("user2"), "unlockDateTime", timestamp);
    }

    private static AttributeValue string(String value) {
        return AttributeValue.builder().s(value).build();
    }
}
