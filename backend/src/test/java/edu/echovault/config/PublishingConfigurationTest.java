package edu.echovault.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PublishingConfigurationTest {
    static final String URL="https://sqs.us-east-2.amazonaws.com/123456789012/unlock-events";
    static final Clock CLOCK=Clock.fixed(Instant.parse("2030-01-01T01:00:30Z"),ZoneOffset.UTC);
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings=" ")
    void requiredQueueFailsBeforeClients(String url) {
        var environment=new HashMap<String,String>();environment.put("CAPSULE_TABLE_NAME","table");environment.put("UNLOCK_EVENTS_QUEUE_URL",url);
        assertThrows(IllegalStateException.class,()->ProductionConfiguration.createPublishingUnlockService(environment,
                ()->{throw new AssertionError("No DynamoDB initialization");},()->{throw new AssertionError("No SQS initialization");},CLOCK));
    }
    @Test void malformedQueueFailsBeforeClientsAndHidesConfigurationValues() {
        var error=assertThrows(IllegalArgumentException.class,()->ProductionConfiguration.createPublishingUnlockService(
                Map.of("CAPSULE_TABLE_NAME","table","UNLOCK_EVENTS_QUEUE_URL","PRIVATE_MESSAGE_SENTINEL"),
                ()->{throw new AssertionError();},()->{throw new AssertionError();},CLOCK));
        assertFalse(error.toString().contains("PRIVATE_MESSAGE_SENTINEL"));
    }
    @Test void requiredTableFailsBeforeClients() {
        assertThrows(IllegalStateException.class,()->ProductionConfiguration.createPublishingUnlockService(Map.of("UNLOCK_EVENTS_QUEUE_URL",URL),
                ()->{throw new AssertionError();},()->{throw new AssertionError();},CLOCK));
    }
    @Test void composedWorkflowUsesRealAdaptersAndOrderedExactTableUpdatesWithoutScheduler() {
        var database=mock(DynamoDbClient.class);var sqs=mock(SqsClient.class);
        var service=ProductionConfiguration.createPublishingUnlockService(Map.of("CAPSULE_TABLE_NAME","table","UNLOCK_EVENTS_QUEUE_URL",URL),()->database,()->sqs,CLOCK);
        verifyNoInteractions(database,sqs);
        String id="550e8400-e29b-41d4-a716-446655440000";
        when(database.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().item(Map.of(
                "capsuleId",AttributeValue.fromS(id),"senderId",AttributeValue.fromS("user1"),"recipientId",AttributeValue.fromS("user2"),"title",AttributeValue.fromS("Title"),
                "createdAt",AttributeValue.fromS("2030-01-01T00:00:00Z"),"unlockDateTime",AttributeValue.fromS("2030-01-01T01:00:00Z"),"status",AttributeValue.fromS("LOCKED"))).build());
        when(sqs.sendMessage(any(SendMessageRequest.class))).thenReturn(SendMessageResponse.builder().messageId("accepted").build());
        assertEquals(true,service.unlock(id).notificationPublished());
        var unlock=org.mockito.ArgumentCaptor.forClass(UpdateItemRequest.class);var confirm=org.mockito.ArgumentCaptor.forClass(UpdateItemRequest.class);
        var order=inOrder(database,sqs);order.verify(database).getItem(any(GetItemRequest.class));order.verify(database).updateItem(unlock.capture());
        order.verify(sqs).sendMessage(any(SendMessageRequest.class));order.verify(database).updateItem(confirm.capture());order.verifyNoMoreInteractions();
        assertEquals("table",confirm.getValue().tableName());assertEquals("SET #published = :true",confirm.getValue().updateExpression());
        assertEquals(unlock.getValue().expressionAttributeValues().get(":actual"),confirm.getValue().expressionAttributeValues().get(":actual"));
    }
    @Test void sqsBuilderUsesSharedBoundedSettingsWithoutCallingAws() {
        try(var client=ProductionConfiguration.sqsBuilder().region(Region.US_EAST_2)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("local-test","local-test"))).build()) {
            var config=client.serviceClientConfiguration().overrideConfiguration();assertEquals(Duration.ofSeconds(3),config.apiCallTimeout().orElseThrow());
            assertEquals(Duration.ofSeconds(1),config.apiCallAttemptTimeout().orElseThrow());assertEquals(2,config.retryStrategy().orElseThrow().maxAttempts());
        }
    }
}
