package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.LambdaLogger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UnlockCapsuleHandlerTest {
    private static final String ID = "550e8400-e29b-41d4-a716-446655440000";
    private static final String VALID = "{\"schemaVersion\":1,\"capsuleId\":\"" + ID + "\"}";
    private static final String SECRET = "PRIVATE_MESSAGE_SENTINEL credentials=secret";
    @SuppressWarnings("unchecked")
    private final java.util.function.Function<String, edu.echovault.service.UnlockService.Result> service = mock(java.util.function.Function.class);
    private final UnlockCapsuleHandler handler = new UnlockCapsuleHandler(service);
    @org.junit.jupiter.api.BeforeEach
    void serviceResult() {
        when(service.apply(ID)).thenReturn(new edu.echovault.service.UnlockService.Result(
                edu.echovault.service.UnlockService.Outcome.ALREADY_UNLOCKED, java.time.Instant.EPOCH, false));
    }
    private final Context context = mock(Context.class);
    private final LambdaLogger logger = mock(LambdaLogger.class);

    @Test
    void acceptsActualJsonAndLogsOutcomeWithoutClaimingFirstTransition() throws Exception {
        when(context.getLogger()).thenReturn(logger);
        when(context.getAwsRequestId()).thenReturn("safe-request-id");
        var output = invoke(VALID);
        var capture = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(logger).log(capture.capture());
        var log = JsonSupport.MAPPER.readTree(capture.getValue());
        assertEquals("scheduled_unlock_processed", log.get("event").asText());
        assertEquals(ID, log.get("capsuleId").asText());
        assertEquals(1, log.get("schemaVersion").intValue());
        assertEquals("ALREADY_UNLOCKED", log.get("outcome").asText());
        assertFalse(log.get("transitionConfirmed").asBoolean());
        assertEquals("safe-request-id", log.get("lambdaRequestId").asText());
        assertEquals("ALREADY_UNLOCKED", JsonSupport.MAPPER.readTree(output).get("outcome").asText());
    }

    @Test
    void duplicateInvocationsReportServiceOutcomesWithoutClaimingTransitions() throws Exception {
        when(context.getLogger()).thenReturn(logger);
        invoke(VALID);
        invoke("{ \"capsuleId\":\"" + ID + "\", \"schemaVersion\":1 }");
        verify(logger, times(2)).log(argThat((String line) -> line.contains(ID) && line.contains("\"transitionConfirmed\":false")));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "null", "[]", "{", "{}", "{} {}", "1", "true",
            "{\"schemaVersion\":1}", "{\"capsuleId\":\"550e8400-e29b-41d4-a716-446655440000\"}",
            "{\"schemaVersion\":2,\"capsuleId\":\"550e8400-e29b-41d4-a716-446655440000\"}",
            "{\"schemaVersion\":null,\"capsuleId\":\"550e8400-e29b-41d4-a716-446655440000\"}",
            "{\"schemaVersion\":\"1\",\"capsuleId\":\"550e8400-e29b-41d4-a716-446655440000\"}",
            "{\"schemaVersion\":1.0,\"capsuleId\":\"550e8400-e29b-41d4-a716-446655440000\"}",
            "{\"schemaVersion\":true,\"capsuleId\":\"550e8400-e29b-41d4-a716-446655440000\"}",
            "{\"schemaVersion\":1,\"capsuleId\":null}", "{\"schemaVersion\":1,\"capsuleId\":1}",
            "{\"schemaVersion\":1,\"capsuleId\":\"\"}", "{\"schemaVersion\":1,\"capsuleId\":\"1-1-1-1-1\"}",
            "{\"schemaVersion\":1,\"capsuleId\":\"550E8400-E29B-41D4-A716-446655440000\"}",
            "{\"schemaVersion\":1,\"schemaVersion\":1,\"capsuleId\":\"550e8400-e29b-41d4-a716-446655440000\"}"})
    void rejectsInvalidEventsWithoutLoggingInput(String json) {
        var failure = assertThrows(IllegalArgumentException.class, () -> invoke(json));
        assertEquals("Unsupported scheduled invocation event.", failure.getMessage());
        assertNull(failure.getCause());
        verifyNoInteractions(context, logger);
    }

    @Test
    void privateFieldsAndParserErrorsNeverAppearInDiagnostics() {
        for (String input : new String[]{VALID.substring(0, VALID.length()-1) + ",\"message\":\"" + SECRET + "\"}",
                "{\"schemaVersion\":\"" + SECRET, "x".repeat(4097)}) {
            var failure = assertThrows(IllegalArgumentException.class, () -> invoke(input));
            assertFalse(failure.toString().contains(SECRET));
            assertNull(failure.getCause());
        }
        verifyNoInteractions(context, logger);
    }

    @Test
    void excludesUnsafeRequestIdAndMasksLoggerFailures() throws Exception {
        when(context.getLogger()).thenReturn(logger);
        when(context.getAwsRequestId()).thenReturn("unsafe\n" + SECRET);
        invoke(VALID);
        verify(logger).log(argThat((String line) -> !line.contains(SECRET) && !line.contains("lambdaRequestId")));
        doThrow(new IllegalStateException(SECRET)).when(logger).log(anyString());
        var failure = assertThrows(IllegalStateException.class, () -> invoke(VALID));
        assertEquals("Invocation logging unavailable.", failure.getMessage());
        assertNull(failure.getCause());
    }

    @Test
    void confirmedFirstUnlockIsExplicitAndReturnsPersistedMetadata() throws Exception {
        when(context.getLogger()).thenReturn(logger);
        when(service.apply(ID)).thenReturn(new edu.echovault.service.UnlockService.Result(
                edu.echovault.service.UnlockService.Outcome.UNLOCKED, java.time.Instant.parse("2030-01-01T00:00:00Z"), false));
        var result = JsonSupport.MAPPER.readTree(invoke(VALID));
        assertEquals("UNLOCKED", result.get("outcome").asText());assertTrue(result.get("transitionConfirmed").asBoolean());
        assertEquals("2030-01-01T00:00:00Z", result.get("unlockedAt").asText());assertFalse(result.get("notificationPublished").asBoolean());
        verify(logger).log(argThat((String line) -> line.contains("\"transitionConfirmed\":true")));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(edu.echovault.service.UnlockException.Reason.class)
    void serviceFailuresAreLoggedSafelyAndStillFailTheInvocation(edu.echovault.service.UnlockException.Reason reason) {
        when(context.getLogger()).thenReturn(logger);
        when(service.apply(ID)).thenThrow(new edu.echovault.service.UnlockException(reason));
        var failure = assertThrows(edu.echovault.service.UnlockException.class, () -> invoke(VALID));
        assertEquals(reason, failure.reason());assertNull(failure.getCause());
        verify(logger).log(argThat((String line) -> line.contains(reason.name()) && !line.contains(SECRET)));
    }

    @Test void unexpectedServiceFailureHasNoRawCauseOrMessage() {
        when(context.getLogger()).thenReturn(logger);when(service.apply(ID)).thenThrow(new IllegalStateException(SECRET));
        var failure=assertThrows(edu.echovault.service.UnlockException.class,()->invoke(VALID));
        assertNull(failure.getCause());assertFalse(failure.toString().contains(SECRET));
        verify(logger).log(argThat((String line)->!line.contains(SECRET)));
    }

    @Test void invalidEventDoesNotInitializeProductionDependencies() {
        var lazy = new UnlockCapsuleHandler(() -> { throw new AssertionError("No initialization expected"); });
        assertThrows(IllegalArgumentException.class, () -> lazy.handleRequest(new ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8)),new ByteArrayOutputStream(),context));
    }

    @Test void missingLoggerPreventsMutation() {
        assertThrows(IllegalStateException.class, () -> invoke(VALID));verify(service,never()).apply(any());
    }

    @Test void loggerLookupFailureIsSanitizedBeforeMutation() {
        when(context.getLogger()).thenThrow(new IllegalStateException(SECRET));
        var failure=assertThrows(IllegalStateException.class,()->invoke(VALID));
        assertEquals("Invocation logging unavailable.",failure.getMessage());assertNull(failure.getCause());
        verify(service,never()).apply(any());
    }

    private String invoke(String json) throws Exception {
        var output = new ByteArrayOutputStream();
        handler.handleRequest(json == null ? null : new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), output, context);
        return output.toString(StandardCharsets.UTF_8);
    }
}
