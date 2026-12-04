package edu.echovault.storage.dynamodb;

import edu.echovault.model.Capsule;
import edu.echovault.model.CapsuleStatus;
import edu.echovault.storage.CapsuleStorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ConditionalCheckFailedException;
import software.amazon.awssdk.services.dynamodb.model.DynamoDbException;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static edu.echovault.storage.CapsuleStorageException.Reason.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DynamoDbCapsuleRepositoryTest {
    private static final String TABLE = "echovault-capsules-test";
    private static final String SECRET = "PRIVATE_MESSAGE_SENTINEL";
    // The test resource selects subclass mocking, avoiding Java-agent attachment.
    private final DynamoDbClient client = mock(DynamoDbClient.class);
    private final DynamoDbCapsuleRepository repository = new DynamoDbCapsuleRepository(client, TABLE);

    @Test
    void constructionDoesNotContactAws() {
        verifyNoInteractions(client);
    }

    @Test
    void savesAllEightStringAttributesToConfiguredTableWithoutOverwriting() {
        var capsule = capsule();
        repository.save(capsule);
        var capture = ArgumentCaptor.forClass(PutItemRequest.class);
        verify(client).putItem(capture.capture());
        var request = capture.getValue();

        assertEquals(TABLE, request.tableName());
        assertEquals("attribute_not_exists(#capsuleId)", request.conditionExpression());
        assertEquals(Map.of("#capsuleId", "capsuleId"), request.expressionAttributeNames());
        assertEquals(Map.of(
                "capsuleId", string("capsule-1"), "senderId", string("user1"),
                "recipientId", string("user2"), "title", string("Title"), "message", string(SECRET),
                "createdAt", string("2000-01-01T12:00:00.123456789Z"),
                "unlockDateTime", string("2000-01-02T12:00:00.987654321Z"),
                "status", string("PENDING")), request.item());
        verifyNoMoreInteractions(client);
    }

    @Test
    void retrievesByExactKeyAndTableUsingGetItem() {
        var item = savedItem(capsule());
        stubRead(item);
        assertEquals(capsule(), repository.findById("capsule-1").orElseThrow());

        var capture = ArgumentCaptor.forClass(GetItemRequest.class);
        verify(client).getItem(capture.capture());
        assertEquals(TABLE, capture.getValue().tableName());
        assertEquals(Map.of("capsuleId", string("capsule-1")), capture.getValue().key());
        assertTrue(capture.getValue().consistentRead());
        verifyNoMoreInteractions(client);
    }

    @Test
    void returnsEmptyWhenNoItemExists() {
        when(client.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().build());
        assertTrue(repository.findById("absent").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "2000-01-01T12:00:00Z", "2000-01-01T12:00:00.001Z",
            "2000-01-01T12:00:00.123456789Z", "1969-12-31T23:59:59.999999999Z",
            "0000-01-01T00:00:00Z", "9999-12-31T23:59:59.999999999Z"
    })
    void roundTripsInstantPrecisionWithFixedNineDigitUtcFormat(String timestamp) {
        Instant instant = Instant.parse(timestamp);
        var capsule = capsule(instant, instant, CapsuleStatus.PENDING);
        var item = savedItem(capsule);
        assertTrue(item.get("createdAt").s().matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{9}Z"));
        assertEquals(item.get("createdAt"), item.get("unlockDateTime"));
        stubRead(item);
        assertEquals(capsule, repository.findById("capsule-1").orElseThrow());
    }

    @Test
    void normalizedStringsSortInChronologicalOrderIncludingFractionBoundaries() {
        List<Instant> instants = Stream.of(
                "1999-12-31T23:59:59.999999999Z", "2000-01-01T00:00:00Z",
                "2000-01-01T00:00:00.000000001Z", "2000-01-01T00:00:00.001Z",
                "2000-01-01T00:00:00.1Z", "2000-01-01T00:00:00.100000001Z",
                "2000-01-01T00:00:01Z", "2001-01-01T00:00:00Z")
                .map(Instant::parse).toList();
        List<String> serialized = instants.stream()
                .map(time -> savedItem(capsule(time, time, CapsuleStatus.PENDING)).get("unlockDateTime").s())
                .toList();
        assertEquals(serialized, serialized.stream().sorted().toList());
        assertEquals(instants, serialized.stream().map(Instant::parse).toList());
    }

    @ParameterizedTest
    @EnumSource(CapsuleStatus.class)
    void preservesExistingStatusesAndElapsedUnlockTimes(CapsuleStatus status) {
        var capsule = capsule(Instant.parse("2000-01-01T12:00:00Z"),
                Instant.parse("2000-01-02T12:00:00Z"), status);
        var item = savedItem(capsule);
        assertEquals(status.name(), item.get("status").s());
        stubRead(item);
        assertEquals(capsule, repository.findById("capsule-1").orElseThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"capsuleId", "senderId", "recipientId", "title", "message", "createdAt", "unlockDateTime", "status"})
    void rejectsMissingStoredAttributes(String field) {
        var item = new HashMap<>(savedItem(capsule()));
        item.remove(field);
        assertInvalidRecord(item);
    }

    @ParameterizedTest
    @ValueSource(strings = {"capsuleId", "senderId", "recipientId", "title", "message", "createdAt", "unlockDateTime", "status"})
    void rejectsNonStringStoredAttributes(String field) {
        var item = new HashMap<>(savedItem(capsule()));
        item.put(field, AttributeValue.builder().n("123").build());
        assertInvalidRecord(item);
    }

    @ParameterizedTest
    @ValueSource(strings = {"capsuleId", "senderId", "recipientId", "title", "message", "createdAt", "unlockDateTime", "status"})
    void rejectsBlankStoredAttributes(String field) {
        var item = new HashMap<>(savedItem(capsule()));
        item.put(field, string(" "));
        assertInvalidRecord(item);
    }

    @ParameterizedTest
    @ValueSource(strings = {"createdAt", "unlockDateTime", "status"})
    void malformedStoredValuesDoNotLeakThroughExceptionDiagnostics(String field) {
        var item = new HashMap<>(savedItem(capsule()));
        item.put(field, string(SECRET));
        assertInvalidRecord(item);
    }

    @Test
    void rejectsMismatchedStoredId() {
        var item = new HashMap<>(savedItem(capsule()));
        item.put("capsuleId", string("other-id"));
        assertInvalidRecord(item);
    }

    @Test
    void duplicateConditionalFailureIsDistinctAndSafe() {
        var failure = ConditionalCheckFailedException.builder().message(SECRET).statusCode(400).build();
        when(client.putItem(any(PutItemRequest.class))).thenThrow(failure);
        var exception = assertThrows(CapsuleStorageException.class, () -> repository.save(capsule()));
        assertEquals(DUPLICATE_ID, exception.reason());
        assertSafeSdkCause(exception, failure);
        verify(client, times(1)).putItem(any(PutItemRequest.class));
        verifyNoMoreInteractions(client);
    }

    @ParameterizedTest(name = "write failure case {index}")
    @MethodSource("sdkFailures")
    void translatesWriteFailuresWithoutExposingSdkMessages(SdkException failure) {
        when(client.putItem(any(PutItemRequest.class))).thenThrow(failure);
        var exception = assertThrows(CapsuleStorageException.class, () -> repository.save(capsule()));
        assertEquals(DEPENDENCY_FAILURE, exception.reason());
        assertSafeSdkCause(exception, failure);
    }

    @ParameterizedTest(name = "read failure case {index}")
    @MethodSource("sdkFailures")
    void translatesReadFailuresWithoutExposingSdkMessages(SdkException failure) {
        when(client.getItem(any(GetItemRequest.class))).thenThrow(failure);
        var exception = assertThrows(CapsuleStorageException.class, () -> repository.findById("capsule-1"));
        assertEquals(DEPENDENCY_FAILURE, exception.reason());
        assertSafeSdkCause(exception, failure);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void rejectsInvalidLookupIdWithoutCallingAws(String id) {
        assertThrows(IllegalArgumentException.class, () -> repository.findById(id));
        verifyNoInteractions(client);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void rejectsInvalidTableNameWithoutCallingAws(String table) {
        assertThrows(IllegalArgumentException.class, () -> new DynamoDbCapsuleRepository(client, table));
        verifyNoInteractions(client);
    }

    @Test
    void rejectsNullClient() {
        assertThrows(NullPointerException.class, () -> new DynamoDbCapsuleRepository(null, TABLE));
    }

    @Test
    void rejectsNullCapsuleBeforeCallingAws() {
        assertThrows(IllegalArgumentException.class, () -> repository.save(null));
        verifyNoInteractions(client);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0001-12-31T23:59:59Z", "+10000-01-01T00:00:00Z"})
    void rejectsOutOfRangeYearsInsteadOfBreakingChronologicalOrder(String timestamp) {
        Instant instant = Instant.parse(timestamp);
        var exception = assertThrows(CapsuleStorageException.class,
                () -> repository.save(capsule(instant, instant, CapsuleStatus.PENDING)));
        assertEquals(INVALID_RECORD, exception.reason());
        verifyNoInteractions(client);
    }

    private Map<String, AttributeValue> savedItem(Capsule capsule) {
        clearInvocations(client);
        repository.save(capsule);
        var capture = ArgumentCaptor.forClass(PutItemRequest.class);
        verify(client).putItem(capture.capture());
        clearInvocations(client);
        return capture.getValue().item();
    }

    private void stubRead(Map<String, AttributeValue> item) {
        when(client.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().item(item).build());
    }

    private void assertInvalidRecord(Map<String, AttributeValue> item) {
        stubRead(item);
        var exception = assertThrows(CapsuleStorageException.class, () -> repository.findById("capsule-1"));
        assertEquals(INVALID_RECORD, exception.reason());
        assertFalse(stackTrace(exception).contains(SECRET));
    }

    private static void assertSafeSdkCause(CapsuleStorageException exception, SdkException original) {
        assertNotNull(exception.getCause());
        assertTrue(exception.getCause().getMessage().contains(original.getClass().getSimpleName()));
        assertArrayEquals(original.getStackTrace(), exception.getCause().getStackTrace());
        assertFalse(stackTrace(exception).contains(SECRET));
        assertNull(exception.getCause().getCause());
    }

    private static String stackTrace(Throwable exception) {
        var output = new StringWriter();
        exception.printStackTrace(new PrintWriter(output));
        return output.toString();
    }

    private static Stream<SdkException> sdkFailures() {
        return Stream.of(DynamoDbException.builder().message(SECRET).statusCode(503).build(),
                SdkClientException.create(SECRET, new IllegalStateException(SECRET)));
    }

    private static AttributeValue string(String value) {
        return AttributeValue.builder().s(value).build();
    }

    private static Capsule capsule() {
        return capsule(Instant.parse("2000-01-01T12:00:00.123456789Z"),
                Instant.parse("2000-01-02T12:00:00.987654321Z"), CapsuleStatus.PENDING);
    }

    private static Capsule capsule(Instant createdAt, Instant unlockTime, CapsuleStatus status) {
        return new Capsule("capsule-1", "user1", "user2", "Title", SECRET, createdAt, unlockTime, status);
    }
}
