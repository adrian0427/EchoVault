package edu.echovault.notification;

import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import edu.echovault.storage.NotificationRepository;
import edu.echovault.storage.NotificationStorageException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationSqsHandlerTest {

    private final NotificationRepository repository =
            mock(NotificationRepository.class);

    private final NotificationService service =
            new NotificationService(
                    repository,
                    Clock.fixed(
                            Instant.parse("2030-01-01T12:00:00Z"),
                            ZoneOffset.UTC));

    private final NotificationSqsHandler handler =
            new NotificationSqsHandler(service);

    @Test
    void processesValidMessageWithoutReportingFailure() {
        var response = handler.handleRequest(event(message("message-1", validBody())), null);

        assertTrue(response.getBatchItemFailures().isEmpty());
        verify(repository).save(any());
    }

    @Test
    void reportsInvalidJsonMessageAsFailed() {
        var response = handler.handleRequest(
                event(message("message-1", "{invalid-json")),
                null);

        assertEquals(List.of("message-1"), failedMessageIds(response));
        verifyNoInteractions(repository);
    }

    @Test
    void reportsInvalidEventAsFailed() {
        String invalidBody = validBody().replace(
                "capsule-unlocked:550e8400-e29b-41d4-a716-446655440000",
                "wrong-event-id");

        var response = handler.handleRequest(
                event(message("message-1", invalidBody)),
                null);

        assertEquals(List.of("message-1"), failedMessageIds(response));
        verifyNoInteractions(repository);
    }

    @Test
    void reportsStorageFailureAsFailed() {
        doThrow(new NotificationStorageException(
                NotificationStorageException.Reason.DEPENDENCY_FAILURE,
                "Storage unavailable"))
                .when(repository).save(any());

        var response = handler.handleRequest(
                event(message("message-1", validBody())),
                null);

        assertEquals(List.of("message-1"), failedMessageIds(response));
        verify(repository).save(any());
    }

    @Test
    void reportsOnlyFailedMessagesInMixedBatch() {
        var batch = event(
                message("valid-message", validBody()),
                message("invalid-message", "{invalid-json"));

        var response = handler.handleRequest(batch, null);

        assertEquals(List.of("invalid-message"), failedMessageIds(response));
        verify(repository).save(any());
    }

    @Test
    void treatsDuplicateNotificationAsSuccessfulMessage() {
        doThrow(new NotificationStorageException(
                NotificationStorageException.Reason.DUPLICATE_ID,
                "Duplicate notification"))
                .when(repository).save(any());

        var response = handler.handleRequest(
                event(message("message-1", validBody())),
                null);

        assertTrue(response.getBatchItemFailures().isEmpty());
    }

    @Test
    void handlesEmptyBatch() {
        var response = handler.handleRequest(event(), null);

        assertTrue(response.getBatchItemFailures().isEmpty());
        verifyNoInteractions(repository);
    }

    private static SQSEvent event(SQSEvent.SQSMessage... messages) {
        SQSEvent event = new SQSEvent();
        event.setRecords(List.of(messages));
        return event;
    }

    private static SQSEvent.SQSMessage message(String id, String body) {
        SQSEvent.SQSMessage message = new SQSEvent.SQSMessage();
        message.setMessageId(id);
        message.setBody(body);
        return message;
    }

    private static List<String> failedMessageIds(SQSBatchResponse response) {
        return response.getBatchItemFailures().stream()
                .map(SQSBatchResponse.BatchItemFailure::getItemIdentifier)
                .toList();
    }

    private static String validBody() {
        return """
                {
                  "schemaVersion": 1,
                  "eventId": "capsule-unlocked:550e8400-e29b-41d4-a716-446655440000",
                  "eventType": "CAPSULE_UNLOCKED",
                  "capsuleId": "550e8400-e29b-41d4-a716-446655440000",
                  "recipientId": "user2",
                  "senderId": "user1",
                  "title": "Graduation Letter",
                  "unlockDateTime": "2027-06-15T18:00:00Z",
                  "unlockedAt": "2027-06-15T18:00:02Z"
                }
                """;
    }
}
