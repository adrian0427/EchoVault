package edu.echovault.notification;

import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.echovault.notification.aws.SqsUnlockEventPublisher;
import edu.echovault.service.*;
import edu.echovault.storage.*;
import edu.echovault.storage.dynamodb.DynamoDbNotificationRepository;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real services, producer serialization, consumer parser and persistence adapter; SDK/transport simulated. */
class ProducerConsumerIntegrationTest {
    @ParameterizedTest @ValueSource(booleans={false,true})
    void actualWireContractDeduplicatesRetriedPublicationAndSupportsSelfAddressedCapsules(boolean selfAddressed) throws Exception {
        String id="550e8400-e29b-41d4-a716-446655440000",recipient=selfAddressed?"user1":"user2",secret="PRIVATE_MESSAGE_SENTINEL";
        Instant now=Instant.parse("2030-01-01T01:00:00.123456789Z");Clock clock=Clock.fixed(now,ZoneOffset.UTC);
        var capsules=mock(CapsuleRepository.class);var database=mock(DynamoDbClient.class);var sqs=mock(SqsClient.class);
        var state=new AtomicReference<>(new StoredUnlockCapsule(id,"user1",recipient,"Title","2030-01-01T00:00:00Z",
                "2030-01-01T01:00:00Z","LOCKED",null,null));
        var persisted=new ConcurrentHashMap<String,Map<String,AttributeValue>>();
        when(database.putItem(any(PutItemRequest.class))).thenAnswer(invocation->{
            PutItemRequest request=invocation.getArgument(0);
            assertEquals("attribute_not_exists(#notificationId)",request.conditionExpression());
            String key=request.item().get("recipientId").s()+"/"+request.item().get("notificationId").s();
            if(persisted.putIfAbsent(key,Map.copyOf(request.item()))!=null)throw ConditionalCheckFailedException.builder().build();
            return PutItemResponse.builder().build();
        });
        when(database.query(any(QueryRequest.class))).thenAnswer(invocation->{
            QueryRequest request=invocation.getArgument(0);String user=request.expressionAttributeValues().get(":recipientId").s();
            return QueryResponse.builder().items(persisted.values().stream().filter(v->user.equals(v.get("recipientId").s())).toList()).build();
        });
        var notificationRepository=new DynamoDbNotificationRepository(database,"notifications");
        var consumer=new NotificationSqsHandler(new NotificationService(notificationRepository,clock));
        var bodies=new ArrayList<String>();
        when(sqs.sendMessage(any(SendMessageRequest.class))).thenAnswer(invocation->{
            SendMessageRequest request=invocation.getArgument(0);bodies.add(request.messageBody());
            var parsed=NotificationEventParser.parse(request.messageBody());assertEquals(recipient,parsed.recipientId());
            var message=new SQSEvent.SQSMessage();message.setMessageId("delivery-"+bodies.size());message.setBody(request.messageBody());
            var batch=new SQSEvent();batch.setRecords(List.of(message));assertTrue(consumer.handleRequest(batch,null).getBatchItemFailures().isEmpty());
            return SendMessageResponse.builder().messageId(message.getMessageId()).build();
        });
        when(capsules.findUnlockById(id)).thenAnswer(invocation->Optional.of(state.get()));
        doAnswer(invocation->{var s=state.get();state.set(new StoredUnlockCapsule(id,s.senderId(),s.recipientId(),s.title(),s.createdAt(),s.unlockDateTime(),"UNLOCKED",now.toString(),false));return null;})
                .when(capsules).unlock(any(),eq(now));
        var confirmations=new AtomicInteger();
        doAnswer(invocation->{
            if(confirmations.incrementAndGet()==1)throw new CapsuleStorageException(CapsuleStorageException.Reason.OUTCOME_UNKNOWN,"Synthetic confirmation failure");
            var s=state.get();state.set(new StoredUnlockCapsule(id,s.senderId(),s.recipientId(),s.title(),s.createdAt(),s.unlockDateTime(),s.status(),s.unlockedAt(),true));return null;
        }).when(capsules).confirmNotificationPublished(any());
        var service=new UnlockService(capsules,clock,new SqsUnlockEventPublisher(sqs,"https://sqs.us-east-2.amazonaws.com/123456789012/events"));
        assertEquals(PublicationException.Reason.CONFIRMATION_UNKNOWN,assertThrows(PublicationException.class,()->service.unlock(id)).reason());
        assertEquals("UNLOCKED",state.get().status());assertEquals(false,state.get().notificationPublished());
        assertEquals(true,service.unlock(id).notificationPublished());assertEquals(true,service.unlock(id).notificationPublished());
        assertEquals(2,bodies.size());assertEquals(bodies.get(0),bodies.get(1));assertEquals(1,persisted.size());
        var json=new ObjectMapper().readTree(bodies.get(0));assertEquals(9,json.size());assertEquals(now.toString(),json.get("unlockedAt").asText());
        assertFalse(bodies.get(0).contains(secret));assertFalse(json.has("message"));
        var notifications=new NotificationQueryService(notificationRepository).findByRecipient(recipient);
        assertEquals(1,notifications.size());var n=notifications.get(0);
        assertEquals("capsule-unlocked:"+id,n.notificationId());assertEquals("user1",n.senderId());assertEquals(recipient,n.recipientId());
        assertEquals(now,n.unlockedAt());assertEquals(Instant.parse(state.get().unlockDateTime()),n.unlockDateTime());
        assertEquals("Your time capsule is ready to open.",n.message());
        String other=recipient.equals("user1")?"user2":"user1";
        assertTrue(new NotificationQueryService(notificationRepository).findByRecipient(other).isEmpty());
        when(capsules.findDetailById(id)).thenReturn(Optional.of(new StoredCapsuleDetail(id,recipient,"user1","Title",secret,
                state.get().createdAt(),state.get().unlockDateTime(),"UNLOCKED",state.get().unlockedAt())));
        var detail=new CapsuleDetailService(capsules,clock);assertEquals(secret,detail.findDetail(id,recipient).message());
        assertThrows(CapsuleDetailException.class,()->detail.findDetail(id,other));verify(capsules).unlock(any(),eq(now));
    }
}
