package edu.echovault.storage.dynamodb;

import edu.echovault.storage.*;
import edu.echovault.service.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import software.amazon.awssdk.core.exception.SdkClientException;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UnlockRepositoryTest {
    static final String ID="550e8400-e29b-41d4-a716-446655440000",SECRET="PRIVATE_MESSAGE_SENTINEL";
    static final Instant NOW=Instant.parse("2030-01-01T01:00:00.123456789Z");
    final DynamoDbClient client=mock(DynamoDbClient.class);
    final DynamoDbCapsuleRepository repository=new DynamoDbCapsuleRepository(client,"test-table");
    static AttributeValue text(String value) {return AttributeValue.builder().s(value).build();}
    static Map<String,AttributeValue> item() {
        return new HashMap<>(Map.of("capsuleId",text(ID),"senderId",text("user1"),"recipientId",text("user2"),
                "title",text("Title"),"createdAt",text("2030-01-01T00:00:00Z"),"unlockDateTime",text("2030-01-01T01:00:00Z"),
                "status",text("LOCKED")));
    }
    void stub(Map<String,AttributeValue> fields) {when(client.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().item(fields).build());}
    @Test void strongMinimalBaseTableProjectionExcludesMessageAndIndex() {
        stub(item());var value=repository.findUnlockById(ID).orElseThrow();assertEquals("LOCKED",value.status());
        assertNull(value.unlockedAt());assertNull(value.notificationPublished());
        var capture=org.mockito.ArgumentCaptor.forClass(GetItemRequest.class);verify(client).getItem(capture.capture());
        var request=capture.getValue();assertTrue(request.consistentRead());assertEquals("test-table",request.tableName());
        assertEquals(Map.of("capsuleId",text(ID)),request.key());
        assertEquals(Set.of("capsuleId","senderId","recipientId","title","createdAt","unlockDateTime","status","unlockedAt","notificationPublished"),new HashSet<>(request.expressionAttributeNames().values()));
        assertEquals(9,request.projectionExpression().split(",").length);assertFalse(request.toString().contains("message"));verifyNoMoreInteractions(client);
    }
    @Test void missingReturnsEmpty() {stub(Map.of());assertTrue(repository.findUnlockById(ID).isEmpty());}
    @ParameterizedTest @ValueSource(strings={"capsuleId","senderId","recipientId","title","createdAt","unlockDateTime","status"})
    void missingRequiredAttributeFailsSafely(String field) {
        var fields=item();fields.remove(field);stub(fields);
        assertEquals(CapsuleStorageException.Reason.INVALID_RECORD,assertThrows(CapsuleStorageException.class,()->repository.findUnlockById(ID)).reason());
    }
    @ParameterizedTest @ValueSource(strings={"capsuleId","senderId","recipientId","title","createdAt","unlockDateTime","status","unlockedAt","notificationPublished"})
    void wrongAttributeTypeFailsSafely(String field) {
        var fields=item();fields.put(field,AttributeValue.builder().n("123").build());stub(fields);
        assertEquals(CapsuleStorageException.Reason.INVALID_RECORD,assertThrows(CapsuleStorageException.class,()->repository.findUnlockById(ID)).reason());
    }
    @ParameterizedTest @ValueSource(booleans={true,false})
    void publicationBooleanAndActualAreReadWithoutFabrication(boolean published) {
        var fields=item();fields.put("status",text("UNLOCKED"));fields.put("unlockedAt",text(NOW.toString()));
        fields.put("notificationPublished",AttributeValue.builder().bool(published).build());stub(fields);
        var value=repository.findUnlockById(ID).orElseThrow();assertEquals(published,value.notificationPublished());
        assertEquals(NOW.toString(),value.unlockedAt());assertEquals("StoredUnlockCapsule[redacted]",value.toString());
    }
    @Test void mismatchedKeyRejected() {var fields=item();fields.put("capsuleId",text("other"));stub(fields);assertThrows(CapsuleStorageException.class,()->repository.findUnlockById(ID));}
    @Test void exactAtomicUpdatePreservesAllOtherFieldsAndSnapshotFormats() {
        stub(item());var snapshot=repository.findUnlockById(ID).orElseThrow();repository.unlock(snapshot,NOW);
        var capture=org.mockito.ArgumentCaptor.forClass(UpdateItemRequest.class);verify(client).updateItem(capture.capture());
        var request=capture.getValue();assertEquals("test-table",request.tableName());assertEquals(Map.of("capsuleId",text(ID)),request.key());
        assertEquals("SET #status = :unlocked, #actual = :actual, #published = :false",request.updateExpression());
        assertEquals("attribute_exists(#id) AND #status = :locked AND attribute_not_exists(#actual) AND attribute_not_exists(#published) AND #created = :created AND #scheduled = :scheduled AND #sender = :sender AND #recipient = :recipient AND #title = :title",request.conditionExpression());
        assertEquals(Map.of(":locked",text("LOCKED"),":unlocked",text("UNLOCKED"),":actual",text("2030-01-01T01:00:00.123456789Z"),
                ":false",AttributeValue.builder().bool(false).build(),":created",text(snapshot.createdAt()),":scheduled",text(snapshot.unlockDateTime()),
                ":sender",text("user1"),":recipient",text("user2"),":title",text("Title")),request.expressionAttributeValues());
        assertEquals(Map.of("#id","capsuleId","#status","status","#actual","unlockedAt","#published","notificationPublished",
                "#created","createdAt","#scheduled","unlockDateTime","#sender","senderId","#recipient","recipientId","#title","title"),request.expressionAttributeNames());
        assertFalse(request.toString().contains("message"));assertFalse(request.conditionExpression().contains("<"));
        verify(client).getItem(any(GetItemRequest.class));verifyNoMoreInteractions(client);
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void conditionalAndAmbiguousFailuresAreSanitizedWithoutHiddenRead(boolean conditional) {
        stub(item());var snapshot=repository.findUnlockById(ID).orElseThrow();
        doThrow(conditional?ConditionalCheckFailedException.builder().message(SECRET).build():SdkClientException.create(SECRET))
                .when(client).updateItem(any(UpdateItemRequest.class));
        var error=assertThrows(CapsuleStorageException.class,()->repository.unlock(snapshot,NOW));
        assertEquals(conditional?CapsuleStorageException.Reason.STATE_CONFLICT:CapsuleStorageException.Reason.OUTCOME_UNKNOWN,error.reason());
        assertFalse(error.toString().contains(SECRET));assertFalse(error.getCause().toString().contains(SECRET));
        verify(client).getItem(any(GetItemRequest.class));verify(client).updateItem(any(UpdateItemRequest.class));verifyNoMoreInteractions(client);
    }
    @Test void readDependencyFailureSanitized() {
        when(client.getItem(any(GetItemRequest.class))).thenThrow(SdkClientException.create(SECRET));
        var error=assertThrows(CapsuleStorageException.class,()->repository.findUnlockById(ID));
        assertEquals(CapsuleStorageException.Reason.DEPENDENCY_FAILURE,error.reason());assertFalse(error.getCause().toString().contains(SECRET));
    }
    @Test void realUnlockThenRecipientDetailAndMetadataKeepOriginalContentBoundaries() {
        var fields=item();fields.put("message",text(SECRET));
        when(client.getItem(any(GetItemRequest.class))).thenAnswer(invocation->{
            GetItemRequest request=invocation.getArgument(0);var projected=new HashMap<String,AttributeValue>();
            for(String field:request.expressionAttributeNames().values()) if(fields.containsKey(field))projected.put(field,fields.get(field));
            return GetItemResponse.builder().item(projected).build();
        });
        doAnswer(invocation->{UpdateItemRequest request=invocation.getArgument(0);
            fields.put("status",request.expressionAttributeValues().get(":unlocked"));
            fields.put("unlockedAt",request.expressionAttributeValues().get(":actual"));
            fields.put("notificationPublished",request.expressionAttributeValues().get(":false"));return UpdateItemResponse.builder().build();
        }).when(client).updateItem(any(UpdateItemRequest.class));
        var clock=Clock.fixed(NOW,ZoneOffset.UTC);var detail=new CapsuleDetailService(repository,clock);
        assertEquals(CapsuleDetailException.Reason.CAPSULE_LOCKED,assertThrows(CapsuleDetailException.class,()->detail.findDetail(ID,"user2")).reason());
        assertEquals(UnlockService.Outcome.UNLOCKED,new UnlockService(repository,clock).unlock(ID).outcome());
        var response=detail.findDetail(ID,"user2");assertEquals(SECRET,response.message());assertEquals(NOW.toString(),response.unlockedAt());
        assertEquals("2030-01-01T01:00:00Z",response.unlockDateTime());assertEquals(text(SECRET),fields.get("message"));
        assertEquals(CapsuleDetailException.Reason.CAPSULE_NOT_FOUND,assertThrows(CapsuleDetailException.class,()->detail.findDetail(ID,"user1")).reason());
        assertEquals(7,response.getClass().getRecordComponents().length);
        when(client.query(any(QueryRequest.class))).thenReturn(QueryResponse.builder().items(fields).build());
        var listing=new DynamoDbCapsuleRepository(client,"test-table","recipient-index").findMetadataByRecipient("user2");
        assertEquals(1,listing.size());assertFalse(listing.toString().contains(SECRET));
    }
}
