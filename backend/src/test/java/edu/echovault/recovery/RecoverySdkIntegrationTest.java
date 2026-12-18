package edu.echovault.recovery;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.echovault.notification.aws.SqsUnlockEventPublisher;
import edu.echovault.service.UnlockService;
import edu.echovault.storage.dynamodb.DynamoDbCapsuleRepository;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.*;
import java.io.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RecoverySdkIntegrationTest {
    static final String ID = "550e8400-e29b-41d4-a716-446655440000";
    static final String ACTUAL = "2030-01-01T01:00:02.123456789Z";
    @Test void ambiguousSendThenOperatorRetryUsesExistingAdaptersAndOnlyConfirmsFlag() throws Exception {
        var dynamo = mock(DynamoDbClient.class); var queue = mock(SqsClient.class);
        var published = new AtomicBoolean(false);
        var item = new HashMap<String, AttributeValue>();
        Map.of("capsuleId", ID, "senderId", "user1", "recipientId", "user2", "title", "Synthetic",
                "createdAt", "2030-01-01T00:00:00Z", "unlockDateTime", "2030-01-01T01:00:00Z",
                "status", "UNLOCKED", "unlockedAt", ACTUAL).forEach((key, value) -> item.put(key, AttributeValue.fromS(value)));
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(ScanResponse.builder()
                .items(Map.of("capsuleId", AttributeValue.fromS(ID))).build());
        when(dynamo.getItem(any(GetItemRequest.class))).thenAnswer(call -> {
            var state = new HashMap<>(item); state.put("notificationPublished", AttributeValue.fromBool(published.get()));
            return GetItemResponse.builder().item(state).build();
        });
        when(dynamo.updateItem(any(UpdateItemRequest.class))).thenAnswer(call -> {
            var request = (UpdateItemRequest) call.getArgument(0);
            assertEquals("SET #published = :true", request.updateExpression());
            assertEquals(ACTUAL, request.expressionAttributeValues().get(":actual").s());
            assertTrue(request.conditionExpression().contains("#status = :unlocked"));
            assertTrue(request.conditionExpression().contains("#published = :false"));
            published.set(true); return UpdateItemResponse.builder().build();
        });
        when(queue.sendMessage(any(SendMessageRequest.class))).thenThrow(SdkClientException.create("PRIVATE_MESSAGE_SENTINEL"))
                .thenReturn(SendMessageResponse.builder().messageId("accepted").build());
        String url = "https://sqs.us-east-2.amazonaws.com/123456789012/events";
        var service = new UnlockService(new DynamoDbCapsuleRepository(dynamo, "capsules-dev"),
                Clock.fixed(Instant.parse("2030-01-01T02:00:00Z"), ZoneOffset.UTC), new SqsUnlockEventPublisher(queue, url));
        var options = NotificationRecoveryCommand.Options.parse(new String[]{"--table", "capsules-dev", "--queue-url", url,
                "--execute", "--confirm", "RETRY_PUBLICATIONS"});
        var bytes = new ByteArrayOutputStream(); var out = new PrintStream(bytes);
        assertEquals(1, NotificationRecoveryCommand.run(options, dynamo, service, out));
        assertFalse(published.get()); verify(dynamo, never()).updateItem(any(UpdateItemRequest.class));
        assertEquals(0, NotificationRecoveryCommand.run(options, dynamo, service, out)); assertTrue(published.get());
        assertEquals(0, NotificationRecoveryCommand.run(options, dynamo, service, out));
        verify(dynamo, times(1)).updateItem(any(UpdateItemRequest.class));
        var sends = org.mockito.ArgumentCaptor.forClass(SendMessageRequest.class);
        verify(queue, times(2)).sendMessage(sends.capture());
        assertEquals(sends.getAllValues().getFirst().messageBody(), sends.getAllValues().getLast().messageBody());
        var event = new ObjectMapper().readTree(sends.getValue().messageBody());
        assertEquals(9, event.size()); assertEquals(ACTUAL, event.get("unlockedAt").asText());
        assertEquals("capsule-unlocked:"+ID, event.get("eventId").asText()); assertFalse(event.has("message"));
        assertFalse(bytes.toString().contains("PRIVATE_MESSAGE_SENTINEL"));
        assertTrue(bytes.toString().contains("PUBLICATION_CONFIRMED")); assertTrue(bytes.toString().contains("ALREADY_PUBLISHED"));
        verify(dynamo, atLeastOnce()).getItem(argThat((GetItemRequest request) -> request.consistentRead()
                && !request.expressionAttributeNames().containsValue("message")));
    }
}
