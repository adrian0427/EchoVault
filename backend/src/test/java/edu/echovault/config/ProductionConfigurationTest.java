package edu.echovault.config;

import edu.echovault.api.dto.CreateCapsuleRequest;
import edu.echovault.model.CapsuleStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import software.amazon.awssdk.services.scheduler.SchedulerClient;
import software.amazon.awssdk.services.scheduler.model.CreateScheduleRequest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductionConfigurationTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC);
    private static final String TARGET = "arn:aws:lambda:us-east-2:123456789012:function:unlock";
    private static final String ROLE = "arn:aws:iam::123456789012:role/scheduler";
    private static Map<String, String> configuration() {
        return new java.util.HashMap<>(Map.of("CAPSULE_TABLE_NAME", "test-table", "SCHEDULE_GROUP_NAME", "echovault-test",
                "UNLOCK_LAMBDA_ARN", TARGET, "SCHEDULER_ROLE_ARN", ROLE));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void missingTableFailsBeforeAnyClientCreation(String table) {
        var environment = configuration();
        environment.put("CAPSULE_TABLE_NAME", table);
        assertThrows(IllegalStateException.class, () -> ProductionConfiguration.createService(environment,
                () -> { throw new AssertionError("No DynamoDB client expected"); },
                () -> { throw new AssertionError("No Scheduler client expected"); }, CLOCK));
    }

    @Test
    void wiresInjectedClientWithoutCallingAws() {
        var client = mock(DynamoDbClient.class);
        var scheduler = mock(SchedulerClient.class);
        assertNotNull(ProductionConfiguration.createService(configuration(), () -> client, () -> scheduler, CLOCK));
        verifyNoInteractions(client, scheduler);
    }

    @ParameterizedTest
    @ValueSource(strings = {"SCHEDULE_GROUP_NAME", "UNLOCK_LAMBDA_ARN", "SCHEDULER_ROLE_ARN"})
    void requiredConfigurationCannotFallBackToLegacy(String key) {
        for (String missing : new String[]{null, "", " "}) {
            var environment = configuration();
            environment.put(key, missing);
            var failure = assertThrows(IllegalStateException.class, () -> ProductionConfiguration.createService(environment,
                    () -> { throw new AssertionError("No DynamoDB client expected"); },
                    () -> { throw new AssertionError("No Scheduler client expected"); }, CLOCK));
            assertEquals(key + " is required", failure.getMessage());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"SCHEDULE_GROUP_NAME", "UNLOCK_LAMBDA_ARN", "SCHEDULER_ROLE_ARN"})
    void malformedConfigFailsBeforeClientsAndExcludesValues(String key) {
        var environment = configuration();
        String secret = "PRIVATE_MESSAGE_SENTINEL credentials=secret";
        environment.put(key, secret);
        var failure = assertThrows(IllegalArgumentException.class, () -> ProductionConfiguration.createService(environment,
                () -> { throw new AssertionError("No DynamoDB client expected"); },
                () -> { throw new AssertionError("No Scheduler client expected"); }, CLOCK));
        assertFalse(failure.toString().contains(secret));
        assertNull(failure.getCause());
    }

    @Test
    void composedCreationActuallySchedulesThenMarksLocked() {
        var client = mock(DynamoDbClient.class);
        var scheduler = mock(SchedulerClient.class);
        var service = ProductionConfiguration.createService(configuration(), () -> client, () -> scheduler, CLOCK);
        var response = service.create(new CreateCapsuleRequest("Title", "Private message", "user2", "2030-01-01T00:10:00Z"), "user1");
        assertEquals(CapsuleStatus.LOCKED, response.status());
        var create = org.mockito.ArgumentCaptor.forClass(CreateScheduleRequest.class);
        var order = inOrder(client, scheduler);
        order.verify(client).putItem(any(PutItemRequest.class));
        order.verify(scheduler).createSchedule(create.capture());
        order.verify(client).updateItem(any(UpdateItemRequest.class));
        order.verifyNoMoreInteractions();
        assertEquals(TARGET, create.getValue().target().arn());
        assertEquals(ROLE, create.getValue().target().roleArn());
        assertEquals("echovault-test", create.getValue().groupName());
    }

    @Test
    void realClientBuildersApplyIdenticalBoundedSettingsWithoutAwsAccess() {
        var credentials = StaticCredentialsProvider.create(AwsBasicCredentials.create("local-test", "local-test"));
        try (var dynamo = ProductionConfiguration.dynamoBuilder().region(Region.US_EAST_2).credentialsProvider(credentials).build();
             var scheduler = ProductionConfiguration.schedulerBuilder().region(Region.US_EAST_2).credentialsProvider(credentials).build()) {
            for (var config : java.util.List.of(dynamo.serviceClientConfiguration().overrideConfiguration(),
                    scheduler.serviceClientConfiguration().overrideConfiguration())) {
                assertEquals(Duration.ofSeconds(3), config.apiCallTimeout().orElseThrow());
                assertEquals(Duration.ofSeconds(1), config.apiCallAttemptTimeout().orElseThrow());
                assertEquals(2, config.retryStrategy().orElseThrow().maxAttempts());
            }
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void missingListingIndexFailsBeforeAnyClientCreation(String index) {
        var environment = new java.util.HashMap<String, String>();
        environment.put("CAPSULE_TABLE_NAME", "test-table");
        environment.put("RECIPIENT_INDEX_NAME", index);
        assertThrows(IllegalStateException.class, () -> ProductionConfiguration.createListingService(environment,
                () -> { throw new AssertionError("Client must not be constructed"); }));
    }

    @Test
    void missingListingTableFailsBeforeAnyClientCreation() {
        assertThrows(IllegalStateException.class, () -> ProductionConfiguration.createListingService(
                Map.of("RECIPIENT_INDEX_NAME", "custom-index"),
                () -> { throw new AssertionError("Client must not be constructed"); }));
    }

    @Test
    void missingListingConfigurationDoesNotPreventCreationWiring() {
        var client = mock(DynamoDbClient.class);
        var scheduler = mock(SchedulerClient.class);
        var environment = configuration();
        environment.put("RECIPIENT_INDEX_NAME", " ");
        assertNotNull(ProductionConfiguration.createService(environment, () -> client, () -> scheduler, CLOCK));
        verifyNoInteractions(client, scheduler);
    }

    @Test
    void passesConfiguredTableAndIndexToListingRepository() {
        var client = mock(DynamoDbClient.class);
        when(client.query(any(QueryRequest.class))).thenReturn(QueryResponse.builder().build());
        var service = ProductionConfiguration.createListingService(
                Map.of("CAPSULE_TABLE_NAME", "custom-table", "RECIPIENT_INDEX_NAME", "custom-index",
                        "SCHEDULE_GROUP_NAME", "malformed group", "UNLOCK_LAMBDA_ARN", "invalid"), () -> client);
        verifyNoInteractions(client);
        assertThrows(IllegalStateException.class, () -> service.create(null, "user1"));
        assertTrue(service.findMetadataByRecipient("user2").isEmpty());
        var capture = org.mockito.ArgumentCaptor.forClass(QueryRequest.class);
        verify(client).query(capture.capture());
        assertEquals("custom-table", capture.getValue().tableName());
        assertEquals("custom-index", capture.getValue().indexName());
        verifyNoMoreInteractions(client);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void missingDetailTableFailsBeforeBuildingClient(String table) {
        assertThrows(IllegalStateException.class, () -> ProductionConfiguration.createDetailService(
                java.util.Collections.singletonMap("CAPSULE_TABLE_NAME", table),
                () -> { throw new AssertionError("No client expected"); }, CLOCK));
    }

    @Test
    void detailCompositionUsesOnlyTableAndInjectedClockWithoutSchedulerOrIndex() {
        var client = mock(DynamoDbClient.class);
        var service = ProductionConfiguration.createDetailService(Map.of("CAPSULE_TABLE_NAME", "detail-table",
                "SCHEDULE_GROUP_NAME", "bad group", "UNLOCK_LAMBDA_ARN", "bad ARN", "RECIPIENT_INDEX_NAME", " "), () -> client, CLOCK);
        verifyNoInteractions(client);
        when(client.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().build());
        var failure = assertThrows(edu.echovault.service.CapsuleDetailException.class,
                () -> service.findDetail("550e8400-e29b-41d4-a716-446655440000", "user2"));
        assertEquals(edu.echovault.service.CapsuleDetailException.Reason.CAPSULE_NOT_FOUND, failure.reason());
        var captured = org.mockito.ArgumentCaptor.forClass(GetItemRequest.class);
        verify(client).getItem(captured.capture());
        assertEquals("detail-table", captured.getValue().tableName());assertTrue(captured.getValue().consistentRead());
        verifyNoMoreInteractions(client);
    }
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void missingUnlockTableFailsBeforeBuildingClient(String table) {
        assertThrows(IllegalStateException.class, () -> ProductionConfiguration.createUnlockService(
                java.util.Collections.singletonMap("CAPSULE_TABLE_NAME", table),
                () -> { throw new AssertionError("No client expected"); }, CLOCK));
    }

    @Test
    void unlockCompositionUsesOnlyTableAndClockAndPerformsRealConditionalUpdate() {
        var client = mock(DynamoDbClient.class);
        var service = ProductionConfiguration.createUnlockService(Map.of("CAPSULE_TABLE_NAME", "unlock-table",
                "SCHEDULE_GROUP_NAME", "bad", "RECIPIENT_INDEX_NAME", " "), () -> client, CLOCK);
        verifyNoInteractions(client);
        String id = "550e8400-e29b-41d4-a716-446655440000";
        var item = Map.of("capsuleId", AttributeValue.fromS(id), "senderId", AttributeValue.fromS("user1"),
                "recipientId", AttributeValue.fromS("user2"), "title", AttributeValue.fromS("Title"),
                "createdAt", AttributeValue.fromS("2029-01-01T00:00:00Z"),
                "unlockDateTime", AttributeValue.fromS(CLOCK.instant().toString()), "status", AttributeValue.fromS("LOCKED"));
        when(client.getItem(any(GetItemRequest.class))).thenReturn(GetItemResponse.builder().item(item).build());
        assertEquals(edu.echovault.service.UnlockService.Outcome.UNLOCKED, service.unlock(id).outcome());
        var read = org.mockito.ArgumentCaptor.forClass(GetItemRequest.class);
        var update = org.mockito.ArgumentCaptor.forClass(UpdateItemRequest.class);
        var order = inOrder(client);order.verify(client).getItem(read.capture());order.verify(client).updateItem(update.capture());order.verifyNoMoreInteractions();
        assertEquals("unlock-table", read.getValue().tableName());assertTrue(read.getValue().consistentRead());
        assertEquals("unlock-table", update.getValue().tableName());
        assertEquals("2030-01-01T00:00:00.000000000Z", update.getValue().expressionAttributeValues().get(":actual").s());
    }
}
