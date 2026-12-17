package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import edu.echovault.api.dto.CapsuleMetadata;
import edu.echovault.model.CapsuleStatus;
import edu.echovault.service.CapsuleService;
import edu.echovault.storage.CapsuleRepository;
import edu.echovault.storage.CapsuleStorageException;
import edu.echovault.validation.CapsuleCreationValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ListCapsulesHandlerTest {
    private static final String ORIGIN = "https://frontend.example";
    private static final String SECRET = "PRIVATE_MESSAGE_SENTINEL";
    private final CapsuleRepository repository = mock(CapsuleRepository.class);
    private final Clock clock = Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final CapsuleService service = CapsuleService.legacyUnscheduled(repository, new CapsuleCreationValidator(clock), clock);
    private final ListCapsulesHandler handler = new ListCapsulesHandler(service, new DemoUserResolver(), new ApiResponses(ORIGIN));

    @Test
    void returnsMultipleMetadataRecordsWithExactFieldsWithoutContentType() throws Exception {
        var records = List.of(
                new CapsuleMetadata("first", "Title", "user1", "2000-01-01T00:00:00Z", CapsuleStatus.PENDING),
                new CapsuleMetadata("second", "Title", "user2", "2099-01-01T00:00:00Z", CapsuleStatus.LOCKED),
                new CapsuleMetadata("third", "Title", "user1", "2099-02-01T00:00:00Z", CapsuleStatus.UNLOCKED));
        when(repository.findMetadataByRecipient("user2")).thenReturn(records);
        var response = handler.handleRequest(event(), null);
        assertEquals(200, response.getStatusCode());
        var json = JsonSupport.MAPPER.readTree(response.getBody());
        assertTrue(json.isArray());
        assertEquals(3, json.size());
        for (int i = 0; i < records.size(); i++) {
            Set<String> fields = new HashSet<>();
            json.get(i).fieldNames().forEachRemaining(fields::add);
            assertEquals(Set.of("id", "title", "sender", "unlockDateTime", "status"), fields);
            assertEquals(records.get(i).status().name(), json.get(i).get("status").asText());
            assertEquals(records.get(i).id(), json.get(i).get("id").asText());
        }
        assertFalse(response.getBody().contains(SECRET));
        assertCors(response);
        verify(repository).findMetadataByRecipient("user2");
        verifyNoMoreInteractions(repository);
    }

    @Test
    void emptyResultsAreAnEmptyArrayAndParametersOrBodiesCannotOverrideRecipient() {
        when(repository.findMetadataByRecipient("user2")).thenReturn(List.of());
        var event = event().withQueryStringParameters(Map.of("recipientId", "user1", "recipient", "user1"))
                .withMultiValueQueryStringParameters(Map.of("recipientId", List.of("user1")))
                .withBody("{\"recipientId\":\"user1\",\"message\":\"" + SECRET + "\"}");
        var response = handler.handleRequest(event, null);
        assertEquals(200, response.getStatusCode());
        assertEquals("[]", response.getBody());
        assertCors(response);
        verify(repository).findMetadataByRecipient("user2");
        verifyNoMoreInteractions(repository);
    }

    @Test
    void acceptsCaseInsensitiveMultiValueHeaders() {
        when(repository.findMetadataByRecipient("user1")).thenReturn(List.of());
        var event = event().withHeaders(null).withMultiValueHeaders(Map.of("x-DEMO-user", List.of("user1")));
        assertEquals(200, handler.handleRequest(event, null).getStatusCode());
        verify(repository).findMetadataByRecipient("user1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"user3", "", "user1,user2"})
    void invalidIdentityReturnsTheExistingErrorContract(String value) throws Exception {
        assertError(handler.handleRequest(event().withHeaders(Map.of("X-Demo-User", value)), null),
                400, "INVALID_DEMO_USER", "Select exactly one valid demo user using X-Demo-User.");
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsMissingAndAmbiguousIdentityBeforeServiceAccess() throws Exception {
        for (var event : List.of(event().withHeaders(null), event().withHeaders(Map.of()),
                event().withMultiValueHeaders(Map.of("X-Demo-User", List.of("user1"))),
                event().withMultiValueHeaders(Map.of("X-Demo-User", List.of("user2", "user2"))))) {
            assertError(handler.handleRequest(event, null), 400, "INVALID_DEMO_USER",
                    "Select exactly one valid demo user using X-Demo-User.");
        }
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @EnumSource(CapsuleStorageException.Reason.class)
    void mapsStorageFailuresToExistingSafeErrors(CapsuleStorageException.Reason reason) throws Exception {
        when(repository.findMetadataByRecipient("user2"))
                .thenThrow(new CapsuleStorageException(reason, SECRET, new RuntimeException(SECRET)));
        boolean dependency = reason == CapsuleStorageException.Reason.DEPENDENCY_FAILURE;
        assertError(handler.handleRequest(event(), null), dependency ? 503 : 500,
                dependency ? "STORAGE_UNAVAILABLE" : "INTERNAL_ERROR",
                dependency ? "Capsule storage is temporarily unavailable." : "Could not process request.");
    }

    @Test
    void unexpectedFailureIsASafe500() throws Exception {
        when(repository.findMetadataByRecipient("user2")).thenThrow(new IllegalStateException(SECRET));
        assertError(handler.handleRequest(event(), null), 500, "INTERNAL_ERROR", "Could not process request.");
    }

    @Test
    void missingConfigurationIsASafe500() throws Exception {
        var handler = new ListCapsulesHandler(() -> { throw new IllegalStateException(SECRET); },
                new DemoUserResolver(), new ApiResponses(ORIGIN));
        assertError(handler.handleRequest(event(), null), 500, "INTERNAL_ERROR", "Could not process request.");
        verifyNoInteractions(repository);
    }

    @Test
    void defaultHandlerConstructionAndMissingEventDoNotInitializeAwsDependencies() {
        assertEquals(400, new ListCapsulesHandler().handleRequest(null, null).getStatusCode());
    }

    private static APIGatewayProxyRequestEvent event() {
        return new APIGatewayProxyRequestEvent().withHttpMethod("GET").withPath("/api/capsules")
                .withHeaders(Map.of("X-Demo-User", "user2"));
    }

    private static void assertError(APIGatewayProxyResponseEvent response, int status, String code, String message) throws Exception {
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
