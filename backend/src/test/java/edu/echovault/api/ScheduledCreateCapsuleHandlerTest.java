package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.LambdaLogger;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import edu.echovault.model.Capsule;
import edu.echovault.scheduling.ScheduleException;
import edu.echovault.scheduling.ScheduleService;
import edu.echovault.service.CapsuleService;
import edu.echovault.storage.CapsuleRepository;
import edu.echovault.storage.CapsuleStorageException;
import edu.echovault.storage.dynamodb.DynamoDbCapsuleRepository;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemRequest;
import software.amazon.awssdk.services.dynamodb.model.GetItemResponse;
import edu.echovault.validation.CapsuleCreationValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ScheduledCreateCapsuleHandlerTest {
    private static final Instant NOW = Instant.parse("2030-01-01T12:00:00Z");
    private static final String SECRET = "PRIVATE_MESSAGE_SENTINEL credentials=secret";
    private static final String ORIGIN = "http://localhost:5173";
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final CapsuleRepository repository = mock(CapsuleRepository.class);
    private final ScheduleService scheduler = mock(ScheduleService.class);
    private final CreateCapsuleHandler handler = new CreateCapsuleHandler(
            new CapsuleService(repository, new CapsuleCreationValidator(clock), clock, scheduler),
            new DemoUserResolver(), new ApiResponses(ORIGIN));

    @Test
    void returns201AndExactFiveFieldLockedResponse() throws Exception {
        var response = handler.handleRequest(event(NOW.plusSeconds(120)), null);
        assertEquals(201, response.getStatusCode());
        assertHeaders(response);
        var json = JsonSupport.MAPPER.readTree(response.getBody());
        var fields = new HashSet<String>();
        json.fieldNames().forEachRemaining(fields::add);
        assertEquals(Set.of("id", "title", "recipient", "unlockDateTime", "status"), fields);
        assertEquals("LOCKED", json.get("status").asText());
        assertEquals("user2", json.get("recipient").asText());
        assertEquals(NOW.plusSeconds(120).toString(), json.get("unlockDateTime").asText());
        var capture = org.mockito.ArgumentCaptor.forClass(Capsule.class);
        verify(repository).save(capture.capture());
        verify(repository).markScheduled(capture.getValue().capsuleId());
        assertEquals(capture.getValue().capsuleId(), json.get("id").asText());
        assertFalse(response.getBody().contains(SECRET));
    }

    @Test
    void initialInsufficientLeadIs400WithNoSideEffects() throws Exception {
        var response = handler.handleRequest(event(NOW.plusSeconds(120).minusNanos(1)), null);
        assertError(response, 400, "VALIDATION_ERROR");
        verifyNoInteractions(repository, scheduler);
    }

    @ParameterizedTest
    @EnumSource(ScheduleException.Reason.class)
    void postPersistenceSchedulingFailuresAreSafe503s(ScheduleException.Reason reason) throws Exception {
        doThrow(new ScheduleException(reason, new IllegalStateException(SECRET))).when(scheduler).schedule(any());
        var response = handler.handleRequest(event(NOW.plusSeconds(600)), null);
        assertError(response, 503, reason == ScheduleException.Reason.OUTCOME_UNKNOWN
                ? "SCHEDULING_OUTCOME_UNKNOWN" : "SCHEDULING_FAILED");
        assertTrue(response.getBody().contains("may already have been saved"));
        assertTrue(response.getBody().contains("Check your records"));
        verify(repository).save(any(Capsule.class));
        verify(scheduler).schedule(any());
        verifyNoMoreInteractions(repository, scheduler);
    }

    @Test
    void confirmedScheduleWithFailedStatusUpdateIs503Incomplete() throws Exception {
        doThrow(new CapsuleStorageException(CapsuleStorageException.Reason.OUTCOME_UNKNOWN, SECRET)).when(repository).markScheduled(any());
        var response = handler.handleRequest(event(NOW.plusSeconds(600)), null);
        assertError(response, 503, "SCHEDULING_INCOMPLETE");
        assertTrue(response.getBody().contains("Scheduling was confirmed"));
        verify(scheduler).schedule(any());
        verify(repository).save(any(Capsule.class));
        verify(repository).markScheduled(any());
        verifyNoMoreInteractions(repository, scheduler);
    }

    @ParameterizedTest
    @ValueSource(strings = {"LOCKED", "UNLOCKED"})
    void lostUpdateResponseIsResolvedThroughRealRepositoryBeforeHttpSuccess(String storedStatus) throws Exception {
        var dynamo = mock(DynamoDbClient.class);
        var id = new java.util.concurrent.atomic.AtomicReference<String>();
        when(dynamo.putItem(any(PutItemRequest.class))).thenAnswer(call -> {
            PutItemRequest put = call.getArgument(0);
            assertEquals("PENDING", put.item().get("status").s());
            id.set(put.item().get("capsuleId").s());
            return null;
        });
        when(dynamo.updateItem(any(UpdateItemRequest.class))).thenThrow(SdkClientException.create(SECRET));
        when(dynamo.getItem(any(GetItemRequest.class))).thenAnswer(call -> GetItemResponse.builder()
                .item(Map.of("capsuleId", AttributeValue.builder().s(id.get()).build(),
                        "status", AttributeValue.builder().s(storedStatus).build())).build());
        var integrated = new CreateCapsuleHandler(new CapsuleService(new DynamoDbCapsuleRepository(dynamo, "test-table"),
                new CapsuleCreationValidator(clock), clock, scheduler), new DemoUserResolver(), new ApiResponses(ORIGIN));
        var response = integrated.handleRequest(event(NOW.plusSeconds(600)), null);
        if (storedStatus.equals("LOCKED")) {
            assertEquals(201, response.getStatusCode());
            assertEquals("LOCKED", JsonSupport.MAPPER.readTree(response.getBody()).get("status").asText());
        } else {
            assertError(response, 503, "SCHEDULING_INCOMPLETE");
        }
        var order = inOrder(dynamo, scheduler);
        order.verify(dynamo).putItem(any(PutItemRequest.class));
        order.verify(scheduler).schedule(any());
        order.verify(dynamo).updateItem(any(UpdateItemRequest.class));
        order.verify(dynamo).getItem(any(GetItemRequest.class));
        order.verifyNoMoreInteractions();
    }

    @Test
    void initialStorageFailureKeepsExistingSemanticsAndDoesNotSchedule() throws Exception {
        doThrow(new CapsuleStorageException(CapsuleStorageException.Reason.DEPENDENCY_FAILURE, SECRET)).when(repository).save(any());
        assertError(handler.handleRequest(event(NOW.plusSeconds(600)), null), 503, "STORAGE_UNAVAILABLE");
        verifyNoInteractions(scheduler);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{", "[]", "null", "{} {}"})
    void malformedJsonIsRejectedBeforeScheduledWorkflow(String body) throws Exception {
        assertError(handler.handleRequest(event(NOW.plusSeconds(600)).withBody(body), null), 400, "INVALID_JSON");
        verifyNoInteractions(repository, scheduler);
    }

    @Test
    void invalidIdentityIsRejectedBeforeScheduledWorkflow() throws Exception {
        var event = event(NOW.plusSeconds(600)).withHeaders(Map.of("Content-Type", "application/json", "X-Demo-User", "user3"));
        assertError(handler.handleRequest(event, null), 400, "INVALID_DEMO_USER");
        verifyNoInteractions(repository, scheduler);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void logsSafeRecoveryStageAndFlagsWithoutPrivateValues(boolean statusFailure) throws Exception {
        var context = mock(Context.class);
        var logger = mock(LambdaLogger.class);
        when(context.getLogger()).thenReturn(logger);
        when(context.getAwsRequestId()).thenReturn("request\n" + SECRET);
        if (statusFailure) {
            doThrow(new CapsuleStorageException(CapsuleStorageException.Reason.OUTCOME_UNKNOWN, SECRET,
                    new RuntimeException(SECRET))).when(repository).markScheduled(any());
        } else {
            doThrow(new ScheduleException(ScheduleException.Reason.OUTCOME_UNKNOWN,
                    new IllegalStateException(SECRET))).when(scheduler).schedule(any());
        }
        var response = handler.handleRequest(event(NOW.plusSeconds(600)), context);
        assertEquals(503, response.getStatusCode());
        var capture = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(logger).log(capture.capture());
        String log = capture.getValue();
        var json = JsonSupport.MAPPER.readTree(log);
        assertEquals("capsule_creation_incomplete", json.get("event").asText());
        assertEquals(statusFailure ? "STATUS_CONFIRMATION" : "SCHEDULING", json.get("stage").asText());
        assertTrue(json.get("initialPersistenceConfirmed").asBoolean());
        assertEquals(statusFailure, json.get("scheduleConfirmed").asBoolean());
        assertFalse(json.get("statusConfirmed").asBoolean());
        var capsule = org.mockito.ArgumentCaptor.forClass(Capsule.class);
        verify(repository).save(capsule.capture());
        assertEquals(capsule.getValue().capsuleId(), json.get("capsuleId").asText());
        if (!statusFailure) assertEquals(IllegalStateException.class.getName(), json.get("exceptionClass").asText());
        assertFalse(json.has("lambdaRequestId"));
        assertFalse(log.contains(SECRET));
        assertFalse(log.contains("private-title"));
        assertFalse(log.contains("recipient"));
        assertFalse(log.contains("user2"));
    }

    @Test
    void failedDiagnosticLoggingCannotReplaceSafe503() throws Exception {
        var context = mock(Context.class);
        var logger = mock(LambdaLogger.class);
        when(context.getLogger()).thenReturn(logger);
        doThrow(new IllegalStateException(SECRET)).when(logger).log(anyString());
        doThrow(new ScheduleException(ScheduleException.Reason.DEPENDENCY_FAILURE)).when(scheduler).schedule(any());
        assertError(handler.handleRequest(event(NOW.plusSeconds(600)), context), 503, "SCHEDULING_FAILED");
    }

    private static APIGatewayProxyRequestEvent event(Instant unlock) {
        var body = JsonSupport.MAPPER.createObjectNode().put("title", "private-title")
                .put("message", SECRET).put("recipient", "user2").put("unlockDateTime", unlock.toString());
        return new APIGatewayProxyRequestEvent().withBody(body.toString())
                .withHeaders(Map.of("Content-Type", "application/json", "X-Demo-User", "user1"));
    }

    private static void assertError(APIGatewayProxyResponseEvent response, int status, String code) throws Exception {
        assertEquals(status, response.getStatusCode());
        var json = JsonSupport.MAPPER.readTree(response.getBody());
        assertEquals(2, json.size());
        assertEquals(code, json.get("code").asText());
        assertFalse(response.getBody().contains(SECRET));
        assertHeaders(response);
    }

    private static void assertHeaders(APIGatewayProxyResponseEvent response) {
        assertEquals(ORIGIN, response.getHeaders().get("Access-Control-Allow-Origin"));
        assertEquals("GET,POST,OPTIONS", response.getHeaders().get("Access-Control-Allow-Methods"));
        assertEquals("Content-Type,X-Demo-User", response.getHeaders().get("Access-Control-Allow-Headers"));
        assertEquals("application/json; charset=utf-8", response.getHeaders().get("Content-Type"));
        assertEquals("no-store", response.getHeaders().get("Cache-Control"));
    }
}
