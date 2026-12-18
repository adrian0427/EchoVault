package edu.echovault.notification;

import com.amazonaws.services.lambda.runtime.*;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.echovault.storage.NotificationRepository;
import edu.echovault.storage.NotificationStorageException;
import org.junit.jupiter.api.Test;
import java.time.Clock;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationFailureDiagnosticTest {
    static final String ID = "550e8400-e29b-41d4-a716-446655440000";
    static final String SECRET = "PRIVATE_MESSAGE_SENTINEL credentials=secret";
    final NotificationRepository repository = mock(NotificationRepository.class);
    final NotificationSqsHandler handler = new NotificationSqsHandler(new NotificationService(repository, Clock.systemUTC()));
    final Context context = mock(Context.class);
    final LambdaLogger logger = mock(LambdaLogger.class);
    SQSEvent event(String body) {
        var message = new SQSEvent.SQSMessage(); message.setMessageId("message-1"); message.setBody(body);
        var event = new SQSEvent(); event.setRecords(List.of(message)); return event;
    }
    String valid() {
        return "{\"schemaVersion\":1,\"eventId\":\"capsule-unlocked:"+ID+"\",\"eventType\":\"CAPSULE_UNLOCKED\","
                +"\"capsuleId\":\""+ID+"\",\"recipientId\":\"user2\",\"senderId\":\"user1\","
                +"\"title\":\""+SECRET+"\",\"unlockDateTime\":\"2026-01-01T00:00:00Z\",\"unlockedAt\":\"2026-01-01T00:00:01Z\"}";
    }
    @Test void storageFailureIsCorrelatedWithoutTitleBodyOrRawDependencyText() throws Exception {
        when(context.getLogger()).thenReturn(logger); when(context.getAwsRequestId()).thenReturn("request-1");
        doThrow(new NotificationStorageException(NotificationStorageException.Reason.DEPENDENCY_FAILURE, SECRET)).when(repository).save(any());
        assertEquals("message-1", handler.handleRequest(event(valid()), context).getBatchItemFailures().getFirst().getItemIdentifier());
        var capture = org.mockito.ArgumentCaptor.forClass(String.class); verify(logger).log(capture.capture());
        var log = new ObjectMapper().readTree(capture.getValue());
        assertEquals(ID, log.get("capsuleId").asText()); assertEquals("capsule-unlocked:"+ID, log.get("eventId").asText());
        assertEquals("DEPENDENCY_FAILURE", log.get("category").asText()); assertEquals("consumer", log.get("stage").asText());
        assertEquals("RETRY_PENDING", log.get("outcome").asText()); assertTrue(log.has("timestamp"));
        assertFalse(capture.getValue().contains(SECRET)); assertFalse(log.has("title")); assertFalse(log.has("body"));
    }
    @Test void invalidBodyAndUnsafeRequestIdAreNeverLogged() {
        when(context.getLogger()).thenReturn(logger); when(context.getAwsRequestId()).thenReturn(SECRET);
        assertEquals(1, handler.handleRequest(event(SECRET), context).getBatchItemFailures().size());
        verify(logger).log(argThat((String line) -> line.contains("INVALID_EVENT") && !line.contains(SECRET)
                && !line.contains("capsuleId") && !line.contains("lambdaRequestId")));
    }
    @Test void loggingFailureCannotRemovePartialBatchFailure() {
        when(context.getLogger()).thenReturn(logger); doThrow(new IllegalStateException(SECRET)).when(logger).log(anyString());
        assertEquals(1, handler.handleRequest(event(SECRET), context).getBatchItemFailures().size());
    }
    @Test void duplicatePersistenceStillAcknowledgesWithoutFailureDiagnostic() {
        when(context.getLogger()).thenReturn(logger);
        doThrow(new NotificationStorageException(NotificationStorageException.Reason.DUPLICATE_ID, SECRET)).when(repository).save(any());
        assertTrue(handler.handleRequest(event(valid()), context).getBatchItemFailures().isEmpty()); verifyNoInteractions(logger);
    }
}
