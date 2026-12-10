package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.LambdaLogger;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import edu.echovault.service.CapsuleService;
import edu.echovault.storage.CapsuleStorageException;
import edu.echovault.storage.StorageFailureDetails;
import edu.echovault.storage.dynamodb.DynamoDbCapsuleRepository;
import edu.echovault.validation.CapsuleCreationValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.DynamoDbException;
import software.amazon.awssdk.services.dynamodb.model.PutItemRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;

import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StorageFailureLoggingTest {
    private static final String SECRET = "PRIVATE_MESSAGE_SENTINEL credentials=secret token=secret";
    private final Context context = mock(Context.class);
    private final LambdaLogger logger = mock(LambdaLogger.class);
    private final DynamoDbClient client = mock(DynamoDbClient.class);
    private final Clock clock = Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final CapsuleService service = CapsuleService.legacyUnscheduled(
            new DynamoDbCapsuleRepository(client, "test-table", "test-index"), new CapsuleCreationValidator(clock), clock);

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void logsServiceMetadataForBothHandlersWithoutMessagesOrChangingResponse(boolean create) throws Exception {
        var exception = DynamoDbException.builder().message(SECRET).statusCode(400)
                .requestId("12345678-abcd-1234-abcd-123456789abc")
                .awsErrorDetails(AwsErrorDetails.builder().errorCode("AccessDeniedException").errorMessage(SECRET).build())
                .cause(new SocketTimeoutException(SECRET)).build();
        failStorage(create, exception);
        prepareLogger();
        var response = invoke(create);
        assertEquals(503, response.getStatusCode());
        assertEquals(JsonSupport.MAPPER.readTree("{\"code\":\"STORAGE_UNAVAILABLE\",\"message\":\"Capsule storage is temporarily unavailable.\"}"),
                JsonSupport.MAPPER.readTree(response.getBody()));
        var capture = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(logger).log(capture.capture());
        String log = capture.getValue();
        var json = JsonSupport.MAPPER.readTree(log);
        assertEquals(create ? "PutItem" : "Query", json.get("operation").asText());
        assertEquals("lambda-request-id", json.get("lambdaRequestId").asText());
        assertEquals(DynamoDbException.class.getName(), json.get("exceptionClass").asText());
        assertEquals(SocketTimeoutException.class.getName(), json.get("rootCauseClass").asText());
        assertEquals("AccessDeniedException", json.get("awsErrorCode").asText());
        assertEquals(400, json.get("httpStatus").asInt());
        assertEquals("12345678-abcd-1234-abcd-123456789abc", json.get("awsRequestId").asText());
        assertTrue(json.has("sdkRetryable"));
        assertTrue(json.has("serviceRetryable"));
        assertFalse(log.contains(SECRET));
        assertFalse(log.contains("private-title"));
        assertFalse(log.contains("recipientId"));
        assertFalse(log.contains("errorMessage"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void logsClientRootCauseWithoutServiceFields(boolean create) throws Exception {
        failStorage(create, SdkClientException.create(SECRET, new SocketTimeoutException(SECRET)));
        prepareLogger();
        assertEquals(503, invoke(create).getStatusCode());
        var capture = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(logger).log(capture.capture());
        var json = JsonSupport.MAPPER.readTree(capture.getValue());
        assertEquals(SocketTimeoutException.class.getName(), json.get("rootCauseClass").asText());
        assertFalse(json.has("httpStatus"));
        assertFalse(json.has("awsErrorCode"));
        assertFalse(capture.getValue().contains(SECRET));
    }

    @Test
    void rejectsMalformedMetadataAndNeverLogsExceptionMessages() throws Exception {
        prepareLogger();
        when(context.getAwsRequestId()).thenReturn("request\n" + SECRET);
        var details = new StorageFailureDetails("invalid\n" + SECRET, "invalid\n" + SECRET,
                "invalid\n" + SECRET, 503, "invalid\n" + SECRET, true, true, 3);
        StorageFailureLogger.log(context, "Query", new CapsuleStorageException(
                CapsuleStorageException.Reason.DEPENDENCY_FAILURE, SECRET, new RuntimeException(SECRET), details));
        var capture = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(logger).log(capture.capture());
        var json = JsonSupport.MAPPER.readTree(capture.getValue());
        assertEquals(3, json.get("attempts").asInt());
        assertFalse(json.has("lambdaRequestId"));
        assertFalse(json.has("awsErrorCode"));
        assertFalse(json.has("awsRequestId"));
        assertFalse(json.has("exceptionClass"));
        assertFalse(capture.getValue().contains(SECRET));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void loggingFailureDoesNotReplaceSafeResponse(boolean create) {
        failStorage(create, SdkClientException.create(SECRET));
        prepareLogger();
        doThrow(new IllegalStateException(SECRET)).when(logger).log(anyString());
        assertEquals(503, invoke(create).getStatusCode());
    }

    @Test
    void handlesMissingContextAndLegacyStorageException() {
        var failure = new CapsuleStorageException(CapsuleStorageException.Reason.INVALID_RECORD, SECRET);
        assertDoesNotThrow(() -> StorageFailureLogger.log(null, "Query", failure));
        prepareLogger();
        StorageFailureLogger.log(context, "Query", failure);
        verify(logger).log(argThat((String text) -> text.contains("INVALID_RECORD") && !text.contains(SECRET)));
    }

    private void prepareLogger() {
        when(context.getLogger()).thenReturn(logger);
        when(context.getAwsRequestId()).thenReturn("lambda-request-id");
    }

    private void failStorage(boolean create, RuntimeException exception) {
        if (create) when(client.putItem(any(PutItemRequest.class))).thenThrow(exception);
        else when(client.query(any(QueryRequest.class))).thenThrow(exception);
    }

    private com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent invoke(boolean create) {
        var event = new APIGatewayProxyRequestEvent().withHeaders(Map.of("X-Demo-User", "user1", "Content-Type", "application/json"))
                .withBody("{\"title\":\"private-title\",\"message\":\"" + SECRET
                        + "\",\"recipient\":\"user2\",\"unlockDateTime\":\"2099-01-01T00:00:00Z\"}");
        var responses = new ApiResponses("http://localhost:5173");
        return create ? new CreateCapsuleHandler(service, new DemoUserResolver(), responses).handleRequest(event, context)
                : new ListCapsulesHandler(service, new DemoUserResolver(), responses).handleRequest(event, context);
    }
}
