package edu.echovault.storage.dynamodb;

import edu.echovault.storage.*;
import edu.echovault.service.CapsuleDetailService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import software.amazon.awssdk.core.exception.SdkClientException;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CapsuleDetailReadTest {
    static final String ID="550e8400-e29b-41d4-a716-446655440000",SECRET="PRIVATE_MESSAGE_SENTINEL credentials=secret";
    final DynamoDbClient client=mock(DynamoDbClient.class);
    final DynamoDbCapsuleRepository repository=new DynamoDbCapsuleRepository(client,"test-table");
    static AttributeValue text(String s) {return AttributeValue.builder().s(s).build();}
    static Map<String,AttributeValue> item() {
        return new HashMap<>(Map.of("capsuleId",text(ID),"recipientId",text("user2"),"senderId",text("user1"),
                "title",text("Title"),"message",text(SECRET),"createdAt",text("2029-01-01T00:00:00Z"),
                "unlockDateTime",text("2030-01-01T00:00:00Z"),"status",text("UNLOCKED"),"unlockedAt",text("2030-01-01T00:00:30Z")));
    }
    void stub(Map<String,AttributeValue> fields) {when(client.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().item(fields).build());}
    @Test void strongExactTableReadProjectsNineKnownAttributesAndNormalizesOnlyAfterAuthorization() {
        stub(item());var detail=new CapsuleDetailService(repository,Clock.fixed(Instant.parse("2030-01-01T01:00:00Z"),ZoneOffset.UTC)).findDetail(ID,"user2");
        assertEquals(SECRET,detail.message());assertEquals("2030-01-01T00:00:30Z",detail.unlockedAt());
        var c=org.mockito.ArgumentCaptor.forClass(GetItemRequest.class);verify(client).getItem(c.capture());var request=c.getValue();
        assertTrue(request.consistentRead());assertEquals("test-table",request.tableName());assertEquals(Map.of("capsuleId",text(ID)),request.key());
        assertEquals(Set.of("capsuleId","recipientId","senderId","title","message","createdAt","unlockDateTime","status","unlockedAt"),new HashSet<>(request.expressionAttributeNames().values()));
        assertEquals(9,request.projectionExpression().split(",").length);verifyNoMoreInteractions(client);
    }
    @Test void absentRecordReturnsEmpty() {stub(Map.of());assertTrue(repository.findDetailById(ID).isEmpty());}
    @ParameterizedTest @ValueSource(strings={"PENDING","LOCKED","UNLOCKED"})
    void historicalRecordsWithoutActualUnlockMetadataAreRepresentable(String status) {
        var fields=item();fields.remove("unlockedAt");fields.put("status",text(status));stub(fields);
        var record=repository.findDetailById(ID).orElseThrow();assertNull(record.unlockedAt());assertEquals(status,record.status());
    }
    @ParameterizedTest @ValueSource(strings={"senderId","title","message","createdAt","unlockDateTime","status","unlockedAt"})
    void malformedFieldsAreDeferredToServiceSoOwnershipCanBeCheckedFirst(String field) {
        var fields=item();fields.put(field,AttributeValue.builder().n("123").build());stub(fields);
        var record=repository.findDetailById(ID).orElseThrow();assertEquals("user2",record.recipientId());assertFalse(record.toString().contains(SECRET));
    }
    @ParameterizedTest @ValueSource(strings={"capsuleId","recipientId"})
    void untrustworthyIdentityFieldsFailSafely(String field) {
        var fields=item();fields.remove(field);stub(fields);
        var failure=assertThrows(CapsuleStorageException.class,()->repository.findDetailById(ID));
        assertEquals(CapsuleStorageException.Reason.INVALID_RECORD,failure.reason());assertNull(failure.getCause());assertFalse(failure.toString().contains(SECRET));
    }
    @Test void mismatchedReturnedKeyIsNeverTrusted() {
        var fields=item();fields.put("capsuleId",text("other-id"));stub(fields);assertThrows(CapsuleStorageException.class,()->repository.findDetailById(ID));
    }
    @Test void sdkErrorsAreClassifiedAndExcludePrivateCauseMessages() {
        when(client.getItem(any(GetItemRequest.class))).thenThrow(SdkClientException.create(SECRET));
        var failure=assertThrows(CapsuleStorageException.class,()->repository.findDetailById(ID));
        assertEquals(CapsuleStorageException.Reason.DEPENDENCY_FAILURE,failure.reason());assertFalse(failure.toString().contains(SECRET));
        assertFalse(failure.getCause().toString().contains(SECRET));verify(client).getItem(any(GetItemRequest.class));verifyNoMoreInteractions(client);
    }
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings=" ")
    void blankInternalKeyNeverCallsSdk(String id) {assertThrows(IllegalArgumentException.class,()->repository.findDetailById(id));verifyNoInteractions(client);}
}
