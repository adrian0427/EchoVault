package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.*;
import edu.echovault.notification.PublicationException;
import edu.echovault.service.UnlockService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.function.Function;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PublicationFailureLoggingTest {
    @ParameterizedTest @EnumSource(PublicationException.Reason.class)
    void publicationFailuresRetainSafeCategoryWithoutBodiesOrCauses(PublicationException.Reason reason) throws Exception {
        String id="550e8400-e29b-41d4-a716-446655440000";
        Function<String,UnlockService.Result> workflow=ignored->{throw new PublicationException(reason);};
        var handler=new UnlockCapsuleHandler(workflow);var context=mock(Context.class);var logger=mock(LambdaLogger.class);
        when(context.getLogger()).thenReturn(logger);when(context.getAwsRequestId()).thenReturn("unsafe\nPRIVATE_MESSAGE_SENTINEL");
        var error=assertThrows(PublicationException.class,()->handler.handleRequest(new ByteArrayInputStream(
                ("{\"schemaVersion\":1,\"capsuleId\":\""+id+"\"}").getBytes(StandardCharsets.UTF_8)),new ByteArrayOutputStream(),context));
        assertEquals(reason,error.reason());assertNull(error.getCause());
        var capture=org.mockito.ArgumentCaptor.forClass(String.class);verify(logger).log(capture.capture());var log=JsonSupport.MAPPER.readTree(capture.getValue());
        assertEquals("publication",log.get("stage").asText());assertEquals(reason.name(),log.get("category").asText());assertEquals(id,log.get("capsuleId").asText());
        assertFalse(capture.getValue().contains("PRIVATE_MESSAGE_SENTINEL"));assertFalse(log.has("lambdaRequestId"));assertFalse(log.has("message"));
    }
    @org.junit.jupiter.api.Test
    void loggerFailureCannotMaskOriginalPublicationFailure() {
        var handler = new UnlockCapsuleHandler((Function<String, UnlockService.Result>) id -> {
            throw new PublicationException(PublicationException.Reason.OUTCOME_UNKNOWN);
        });
        var context = mock(Context.class);
        when(context.getLogger()).thenThrow(new IllegalStateException("PRIVATE_MESSAGE_SENTINEL"));
        var error = assertThrows(PublicationException.class, () -> handler.handleRequest(
                new ByteArrayInputStream("{\"schemaVersion\":1,\"capsuleId\":\"550e8400-e29b-41d4-a716-446655440000\"}".getBytes(StandardCharsets.UTF_8)),
                new ByteArrayOutputStream(), context));
        assertEquals(PublicationException.Reason.OUTCOME_UNKNOWN, error.reason());
        assertNull(error.getCause());
    }
}
