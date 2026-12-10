package edu.echovault.storage.dynamodb;

import edu.echovault.storage.CapsuleStorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Map;

import static edu.echovault.storage.CapsuleStorageException.Reason.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MarkScheduledTest {
    private static final String ID = "550e8400-e29b-41d4-a716-446655440000";
    private static final String SECRET = "PRIVATE_MESSAGE_SENTINEL credentials=secret";
    private final DynamoDbClient client = mock(DynamoDbClient.class);
    private final DynamoDbCapsuleRepository repository = new DynamoDbCapsuleRepository(client, "test-table");

    @Test
    void changesOnlyStatusAndRequiresExistingPendingRecord() {
        repository.markScheduled(ID);
        var capture = org.mockito.ArgumentCaptor.forClass(UpdateItemRequest.class);
        verify(client).updateItem(capture.capture());
        var request = capture.getValue();
        assertEquals("test-table", request.tableName());
        assertEquals(Map.of("capsuleId", text(ID)), request.key());
        assertEquals("SET #status = :locked", request.updateExpression());
        assertEquals("attribute_exists(#id) AND #status = :pending", request.conditionExpression());
        assertEquals(Map.of("#id", "capsuleId", "#status", "status"), request.expressionAttributeNames());
        assertEquals(Map.of(":pending", text("PENDING"), ":locked", text("LOCKED")), request.expressionAttributeValues());
        assertFalse(request.hasAttributeUpdates());
        assertNull(request.returnValues());
        verifyNoMoreInteractions(client);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void alreadyLockedConfirmsSuccessAfterConditionalOrAmbiguousFailure(boolean conditional) {
        failUpdate(conditional);
        when(client.getItem(any(GetItemRequest.class))).thenReturn(status("LOCKED"));
        assertDoesNotThrow(() -> repository.markScheduled(ID));
        verify(client).updateItem(any(UpdateItemRequest.class));
        var capture = org.mockito.ArgumentCaptor.forClass(GetItemRequest.class);
        verify(client).getItem(capture.capture());
        var read = capture.getValue();
        assertTrue(read.consistentRead());
        assertEquals(Map.of("capsuleId", text(ID)), read.key());
        assertEquals("test-table", read.tableName());
        assertEquals("#id, #status", read.projectionExpression());
        assertEquals(Map.of("#id", "capsuleId", "#status", "status"), read.expressionAttributeNames());
        verifyNoMoreInteractions(client);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void neverDowngradesUnlockedRecord(boolean conditional) {
        failUpdate(conditional);
        when(client.getItem(any(GetItemRequest.class))).thenReturn(status("UNLOCKED"));
        assertFailure(STATE_CONFLICT);
        verifyBounded();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void absentRecordCannotBeCreatedByMarkScheduled(boolean conditional) {
        failUpdate(conditional);
        when(client.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().build());
        assertFailure(NOT_FOUND);
        verifyBounded();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void pendingReadDoesNotProveAmbiguousUpdateWillNeverCommit(boolean conditional) {
        failUpdate(conditional);
        when(client.getItem(any(GetItemRequest.class))).thenReturn(status("PENDING"));
        assertFailure(conditional ? STATE_CONFLICT : OUTCOME_UNKNOWN);
        verifyBounded();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "MALFORMED", SECRET})
    void rejectsMissingOrMalformedStatusWithoutExposingIt(String status) {
        failUpdate(true);
        var item = status == null ? Map.of("capsuleId", text(ID))
                : Map.of("capsuleId", text(ID), "status", text(status));
        when(client.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().item(item).build());
        assertFailure(INVALID_RECORD);
        verifyBounded();
    }

    @Test
    void rejectsWronglyTypedStatusAndIncompatibleKey() {
        failUpdate(true);
        when(client.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder()
                .item(Map.of("capsuleId", text(ID), "status", AttributeValue.builder().n("1").build())).build());
        assertFailure(INVALID_RECORD);
        clearInvocations(client);
        when(client.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder()
                .item(Map.of("capsuleId", text("different"), "status", text("LOCKED"))).build());
        assertFailure(INVALID_RECORD);
        verifyBounded();
    }

    @Test
    void failedReconciliationIsUnknownAndDiagnosticsAreSanitized() {
        failUpdate(false);
        when(client.getItem(any(GetItemRequest.class))).thenThrow(DynamoDbException.builder().message(SECRET).statusCode(503).build());
        var failure = assertFailure(OUTCOME_UNKNOWN);
        var output = new StringWriter();
        failure.printStackTrace(new PrintWriter(output));
        assertFalse(output.toString().contains(SECRET));
        assertEquals(503, failure.details().httpStatus());
        assertEquals(DynamoDbException.class.getName(), failure.details().exceptionClass());
        verifyBounded();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void rejectsMissingIdBeforeSdkCall(String id) {
        assertThrows(IllegalArgumentException.class, () -> repository.markScheduled(id));
        verifyNoInteractions(client);
    }

    private void failUpdate(boolean conditional) {
        when(client.updateItem(any(UpdateItemRequest.class))).thenThrow(conditional
                ? ConditionalCheckFailedException.builder().message(SECRET).build() : SdkClientException.create(SECRET));
    }

    private static GetItemResponse status(String status) {
        return GetItemResponse.builder().item(Map.of("capsuleId", text(ID), "status", text(status))).build();
    }

    private static AttributeValue text(String value) { return AttributeValue.builder().s(value).build(); }

    private CapsuleStorageException assertFailure(CapsuleStorageException.Reason reason) {
        var failure = assertThrows(CapsuleStorageException.class, () -> repository.markScheduled(ID));
        assertEquals(reason, failure.reason());
        assertFalse(failure.toString().contains(SECRET));
        return failure;
    }

    private void verifyBounded() {
        verify(client).updateItem(any(UpdateItemRequest.class));
        verify(client).getItem(any(GetItemRequest.class));
        verifyNoMoreInteractions(client);
    }
}
