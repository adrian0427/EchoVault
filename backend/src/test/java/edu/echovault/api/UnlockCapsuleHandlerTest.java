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
    private final UnlockCapsuleHandler handler = new UnlockCapsuleHandler();
    private final Context context = mock(Context.class);
    private final LambdaLogger logger = mock(LambdaLogger.class);

    @Test
    void acceptsActualJsonAndLogsInvocationWithoutClaimingUnlock() throws Exception {
        when(context.getLogger()).thenReturn(logger);
        when(context.getAwsRequestId()).thenReturn("safe-request-id");
        var output = invoke(VALID);
        var capture = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(logger).log(capture.capture());
        var log = JsonSupport.MAPPER.readTree(capture.getValue());
        assertEquals("scheduled_invocation_received", log.get("event").asText());
        assertEquals(ID, log.get("capsuleId").asText());
        assertEquals(1, log.get("schemaVersion").intValue());
        assertEquals("invocation_only", log.get("phase").asText());
        assertFalse(log.get("unlockPerformed").asBoolean());
        assertEquals("safe-request-id", log.get("lambdaRequestId").asText());
        assertFalse(JsonSupport.MAPPER.readTree(output).get("unlockPerformed").asBoolean());
    }

    @Test
    void duplicateInvocationsProduceOnlyRepeatableMarkersWithoutStateChanges() throws Exception {
        when(context.getLogger()).thenReturn(logger);
        invoke(VALID);
        invoke("{ \"capsuleId\":\"" + ID + "\", \"schemaVersion\":1 }");
        verify(logger, times(2)).log(argThat((String line) -> line.contains(ID) && line.contains("\"unlockPerformed\":false")));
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

    private String invoke(String json) throws Exception {
        var output = new ByteArrayOutputStream();
        handler.handleRequest(json == null ? null : new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), output, context);
        return output.toString(StandardCharsets.UTF_8);
    }
}
