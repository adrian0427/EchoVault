package edu.echovault.storage.dynamodb;

import edu.echovault.storage.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import software.amazon.awssdk.core.exception.SdkClientException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PublicationConfirmationTest {
    final DynamoDbClient client=mock(DynamoDbClient.class);
    final DynamoDbCapsuleRepository repository=new DynamoDbCapsuleRepository(client,"test-table");
    static StoredUnlockCapsule snapshot() {return new StoredUnlockCapsule("550e8400-e29b-41d4-a716-446655440000","user1","user2","Title",
            "2030-01-01T00:00:00Z","2030-01-01T01:00:00Z","UNLOCKED","2030-01-01T01:00:30.000Z",false);}
    @Test void exactAtomicFlagOnlyUpdateMatchesOriginalRawSnapshot() {
        var s=snapshot();repository.confirmNotificationPublished(s);
        var capture=org.mockito.ArgumentCaptor.forClass(UpdateItemRequest.class);verify(client).updateItem(capture.capture());
        var request=capture.getValue();assertEquals("test-table",request.tableName());assertEquals(Map.of("capsuleId",AttributeValue.fromS(s.capsuleId())),request.key());
        assertEquals("SET #published = :true",request.updateExpression());
        assertEquals("attribute_exists(#id) AND #status = :unlocked AND #actual = :actual AND #published = :false AND #created = :created AND #scheduled = :scheduled AND #sender = :sender AND #recipient = :recipient AND #title = :title",request.conditionExpression());
        assertEquals(Map.of("#id","capsuleId","#status","status","#actual","unlockedAt","#published","notificationPublished",
                "#created","createdAt","#scheduled","unlockDateTime","#sender","senderId","#recipient","recipientId","#title","title"),request.expressionAttributeNames());
        assertEquals(Map.of(":unlocked",AttributeValue.fromS("UNLOCKED"),":actual",AttributeValue.fromS(s.unlockedAt()),":true",AttributeValue.fromBool(true),":false",AttributeValue.fromBool(false),
                ":created",AttributeValue.fromS(s.createdAt()),":scheduled",AttributeValue.fromS(s.unlockDateTime()),":sender",AttributeValue.fromS("user1"),":recipient",AttributeValue.fromS("user2"),":title",AttributeValue.fromS("Title")),request.expressionAttributeValues());
        assertFalse(request.toString().contains("message"));verifyNoMoreInteractions(client);
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void conflictAndAmbiguousWriteAreSanitizedAndDoNotPerformHiddenRetries(boolean conflict) {
        String secret="PRIVATE_MESSAGE_SENTINEL";
        doThrow(conflict?ConditionalCheckFailedException.builder().message(secret).build():SdkClientException.create(secret)).when(client).updateItem(any(UpdateItemRequest.class));
        var error=assertThrows(CapsuleStorageException.class,()->repository.confirmNotificationPublished(snapshot()));
        assertEquals(conflict?CapsuleStorageException.Reason.STATE_CONFLICT:CapsuleStorageException.Reason.OUTCOME_UNKNOWN,error.reason());
        assertFalse(error.getCause().toString().contains(secret));verify(client).updateItem(any(UpdateItemRequest.class));verifyNoMoreInteractions(client);
    }
}
