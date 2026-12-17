package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import edu.echovault.model.Notification;
import edu.echovault.service.NotificationQueryService;
import edu.echovault.storage.NotificationRepository;
import edu.echovault.storage.NotificationStorageException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ListNotificationsHandlerTest {
    private static final String ORIGIN = "https://frontend.example";
    private static final String SECRET = "PRIVATE_MESSAGE_SENTINEL";

    private final NotificationRepository repository = mock(NotificationRepository.class);
    private final NotificationQueryService service = new NotificationQueryService(repository);
    private final ListNotificationsHandler handler =
            new ListNotificationsHandler(service, new DemoUserResolver(), new ApiResponses(ORIGIN));

    @Test
    void returnsNotificationsAsJsonWithIsoTimestamps() throws Exception {
        Instant now = Instant.parse("2030-01-01T12:00:00Z");
        var notification = notification("user2", now);

        when(repository.findByRecipient("user2")).thenReturn(List.of(notification));

        var response = handler.handleRequest(event(), null);

        assertEquals(200, response.getStatusCode());

        var json = JsonSupport.MAPPER.readTree(response.getBody());
        assertTrue(json.isArray());
        assertEquals(1, json.size());

        var record = json.get(0);
        assertEquals("user2", record.get("recipientId").asText());
        assertEquals("capsule-unlocked:capsule-123", record.get("notificationId").asText());
        assertEquals("capsule-123", record.get("capsuleId").asText());
        assertEquals("user1", record.get("senderId").asText());
        assertEquals("Graduation Letter", record.get("title").asText());
        assertEquals("CAPSULE_UNLOCKED", record.get("eventType").asText());
        assertEquals(now.toString(), record.get("unlockDateTime").asText());
        assertEquals(now.toString(), record.get("unlockedAt").asText());
        assertEquals("Your time capsule is ready to open.", record.get("message").asText());
        assertEquals(now.toString(), record.get("createdAt").asText());

        assertTrue(response.getBody().contains(SECRET) == false);
        assertCors(response);

        verify(repository).findByRecipient("user2");
        verifyNoMoreInteractions(repository);
    }

    @Test
    void emptyResultsAreAnEmptyArray() {
        when(repository.findByRecipient("user2")).thenReturn(List.of());

        var response = handler.handleRequest(event(), null);

        assertEquals(200, response.getStatusCode());
        assertEquals("[]", response.getBody());
        assertCors(response);

        verify(repository).findByRecipient("user2");
        verifyNoMoreInteractions(repository);
    }

    @Test
    void selectedDemoUserControlsWhichNotificationsAreQueried() {
        when(repository.findByRecipient("user1")).thenReturn(List.of());

        var response = handler.handleRequest(
                event().withHeaders(Map.of("X-Demo-User", "user1")), null);

        assertEquals(200, response.getStatusCode());
        verify(repository).findByRecipient("user1");
        verifyNoMoreInteractions(repository);
    }

    @Test
    void queryParametersAndRequestBodyCannotOverrideRecipient() {
        when(repository.findByRecipient("user2")).thenReturn(List.of());

        var request = event()
                .withQueryStringParameters(Map.of("recipientId", "user1"))
                .withBody("{\"recipientId\":\"user1\"}");

        var response = handler.handleRequest(request, null);

        assertEquals(200, response.getStatusCode());
        verify(repository).findByRecipient("user2");
        verifyNoMoreInteractions(repository);
    }

    @Test
    void acceptsCaseInsensitiveMultiValueHeaders() {
        when(repository.findByRecipient("user1")).thenReturn(List.of());

        var request = event()
                .withHeaders(null)
                .withMultiValueHeaders(Map.of("x-DEMO-user", List.of("user1")));

        assertEquals(200, handler.handleRequest(request, null).getStatusCode());
        verify(repository).findByRecipient("user1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"user3", "", "user1,user2"})
    void invalidIdentityReturnsBadRequest(String value) throws Exception {
        assertError(
                handler.handleRequest(event().withHeaders(Map.of("X-Demo-User", value)), null),
                400,
                "INVALID_DEMO_USER",
                "Select exactly one valid demo user using X-Demo-User."
        );

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsMissingAndAmbiguousIdentity() throws Exception {
        for (var request : List.of(
                event().withHeaders(null),
                event().withHeaders(Map.of()),
                event().withMultiValueHeaders(Map.of("X-Demo-User", List.of("user1"))),
                event().withMultiValueHeaders(Map.of("X-Demo-User", List.of("user2", "user2")))
        )) {
            assertError(
                    handler.handleRequest(request, null),
                    400,
                    "INVALID_DEMO_USER",
                    "Select exactly one valid demo user using X-Demo-User."
            );
        }

        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @EnumSource(NotificationStorageException.Reason.class)
    void mapsStorageFailuresToSafeErrors(NotificationStorageException.Reason reason) throws Exception {
        when(repository.findByRecipient("user2"))
                .thenThrow(new NotificationStorageException(reason, SECRET,
                        new RuntimeException(SECRET)));

        boolean dependency = reason == NotificationStorageException.Reason.DEPENDENCY_FAILURE;

        assertError(
                handler.handleRequest(event(), null),
                dependency ? 503 : 500,
                dependency ? "STORAGE_UNAVAILABLE" : "INTERNAL_ERROR",
                dependency ? "Notification storage is temporarily unavailable."
                        : "Could not process request."
        );
    }

    @Test
    void unexpectedFailureReturnsSafeInternalError() throws Exception {
        when(repository.findByRecipient("user2"))
                .thenThrow(new IllegalStateException(SECRET));

        assertError(
                handler.handleRequest(event(), null),
                500,
                "INTERNAL_ERROR",
                "Could not process request."
        );
    }

    @Test
    void missingConfigurationReturnsSafeInternalError() throws Exception {
        var missingConfigurationHandler = new ListNotificationsHandler(
                () -> { throw new IllegalStateException(SECRET); },
                new DemoUserResolver(),
                new ApiResponses(ORIGIN)
        );

        assertError(
                missingConfigurationHandler.handleRequest(event(), null),
                500,
                "INTERNAL_ERROR",
                "Could not process request."
        );

        verifyNoInteractions(repository);
    }

    @Test
    void defaultHandlerConstructionAndMissingEventDoNotInitializeAwsDependencies() {
        assertEquals(400, new ListNotificationsHandler().handleRequest(null, null).getStatusCode());
    }

    private static Notification notification(String recipientId, Instant now) {
        return new Notification(
                recipientId,
                "capsule-unlocked:capsule-123",
                "capsule-123",
                "user1",
                "Graduation Letter",
                "CAPSULE_UNLOCKED",
                now,
                now,
                "Your time capsule is ready to open.",
                now
        );
    }

    private static APIGatewayProxyRequestEvent event() {
        return new APIGatewayProxyRequestEvent()
                .withHttpMethod("GET")
                .withPath("/api/notifications")
                .withHeaders(Map.of("X-Demo-User", "user2"));
    }

    private static void assertError(
            APIGatewayProxyResponseEvent response,
            int status,
            String code,
            String message
    ) throws Exception {
        assertEquals(status, response.getStatusCode());

        var json = JsonSupport.MAPPER.readTree(response.getBody());
        assertEquals(2, json.size());
        assertEquals(code, json.get("code").asText());
        assertEquals(message, json.get("message").asText());

        assertFalse(response.getBody().contains(SECRET));
        assertFalse(response.getBody().contains("Exception"));
        assertCors(response);
    }

    private static void assertCors(APIGatewayProxyResponseEvent response) {
        assertEquals(ORIGIN, response.getHeaders().get("Access-Control-Allow-Origin"));
        assertEquals("no-store", response.getHeaders().get("Cache-Control"));
        assertEquals("GET,POST,OPTIONS", response.getHeaders().get("Access-Control-Allow-Methods"));
        assertEquals("Content-Type,X-Demo-User", response.getHeaders().get("Access-Control-Allow-Headers"));
    }
}