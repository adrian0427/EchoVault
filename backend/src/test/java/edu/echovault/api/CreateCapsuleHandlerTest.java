package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.echovault.model.Capsule;
import edu.echovault.service.CapsuleService;
import edu.echovault.storage.CapsuleRepository;
import edu.echovault.storage.CapsuleStorageException;
import edu.echovault.validation.CapsuleCreationValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CreateCapsuleHandlerTest {
    private static final String SECRET = "PRIVATE_MESSAGE_SENTINEL";
    private static final String ORIGIN = "https://frontend.example";
    private static final Instant NOW = Instant.parse("2030-01-01T12:00:00Z");
    private final CapsuleRepository repository = mock(CapsuleRepository.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final CapsuleService service = CapsuleService.legacyUnscheduled(repository, new CapsuleCreationValidator(clock), clock);
    private final CreateCapsuleHandler handler = new CreateCapsuleHandler(service,
            new DemoUserResolver(), new ApiResponses(ORIGIN));

    @Test
    void returns201WithExactPublicFieldsAfterPersistence() throws Exception {
        var response = handler.handleRequest(event(body().toString()), null);
        assertEquals(201, response.getStatusCode());
        assertCors(response);
        var json = JsonSupport.MAPPER.readTree(response.getBody());
        Set<String> fields = new HashSet<>();
        json.fieldNames().forEachRemaining(fields::add);
        assertEquals(Set.of("id", "title", "recipient", "unlockDateTime", "status"), fields);
        assertEquals("PENDING", json.get("status").asText());
        assertEquals("user2", json.get("recipient").asText());
        assertEquals("2030-01-02T12:00:00.123456789Z", json.get("unlockDateTime").asText());
        var capture = ArgumentCaptor.forClass(Capsule.class);
        verify(repository).save(capture.capture());
        assertEquals(capture.getValue().capsuleId(), json.get("id").asText());
        assertEquals("user1", capture.getValue().senderId());
        assertEquals(SECRET, capture.getValue().message());
        assertFalse(response.getBody().contains(SECRET));
    }

    @ParameterizedTest(name = "invalid JSON case {index}")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "{", "[]", "null", "true", "123", "\"text\"", "{} {}",
            "{\"title\":\"one\",\"title\":\"two\"}"})
    void rejectsMissingMalformedOrNonObjectJson(String payload) throws Exception {
        assertError(handler.handleRequest(event(payload), null), 400, "INVALID_JSON");
        verifyNoInteractions(repository);
    }

    @ParameterizedTest(name = "incorrect field type {index}")
    @MethodSource("incorrectFieldTypes")
    void preventsStringCoercionAndRejectsStructuredFieldValues(String field, String jsonValue) throws Exception {
        var body = body();
        body.set(field, JsonSupport.MAPPER.readTree(jsonValue));
        assertError(handler.handleRequest(event(body.toString()), null), 400, "INVALID_JSON");
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"title", "message", "recipient", "unlockDateTime"})
    void rejectsMissingRequiredFields(String field) throws Exception {
        var body = body();
        body.remove(field);
        assertError(handler.handleRequest(event(body.toString()), null), 400, "VALIDATION_ERROR");
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"title", "message", "recipient", "unlockDateTime"})
    void rejectsNullFields(String field) throws Exception {
        var body = body().putNull(field);
        assertError(handler.handleRequest(event(body.toString()), null), 400, "VALIDATION_ERROR");
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"id", "capsuleId", "sender", "senderId", "createdAt", "status"})
    void rejectsClientSuppliedInternalFields(String field) throws Exception {
        var body = body().put(field, SECRET);
        assertError(handler.handleRequest(event(body.toString()), null), 400, "INVALID_JSON");
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2000-01-01T12:00:00Z", "2030-01-01T12:00:00Z", "2030-01-02T12:00:00",
            "+10000-01-01T00:00:00Z", "9999-12-31T23:59:59-01:00", "0000-01-01T00:00:00+01:00"})
    void rejectsPastEqualUnzonedAndUnsupportedUtcTimestamps(String timestamp) throws Exception {
        assertError(handler.handleRequest(event(body().put("unlockDateTime", timestamp).toString()), null),
                400, "VALIDATION_ERROR");
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsInvalidRecipientAndLengthLimits() throws Exception {
        for (var invalid : List.of(body().put("recipient", "user3"), body().put("title", "t".repeat(201)),
                body().put("message", "m".repeat(10_001)), body().put("title", " "))) {
            assertError(handler.handleRequest(event(invalid.toString()), null), 400, "VALIDATION_ERROR");
        }
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"user3", "", "user1,user2"})
    void rejectsInvalidDemoIdentity(String user) throws Exception {
        var event = event(body().toString()).withHeaders(Map.of("Content-Type", "application/json", "X-Demo-User", user));
        assertError(handler.handleRequest(event, null), 400, "INVALID_DEMO_USER");
        verifyNoInteractions(repository);
    }

    @Test
    void rejectsMissingAndAmbiguousDemoIdentity() throws Exception {
        var event = event(body().toString()).withHeaders(Map.of("Content-Type", "application/json"));
        assertError(handler.handleRequest(event, null), 400, "INVALID_DEMO_USER");
        event = event(body().toString()).withMultiValueHeaders(Map.of("x-demo-user", List.of("user2")));
        assertError(handler.handleRequest(event, null), 400, "INVALID_DEMO_USER");
        event = event(body().toString()).withMultiValueHeaders(Map.of("x-demo-user", List.of("user1", "user1")));
        assertError(handler.handleRequest(event, null), 400, "INVALID_DEMO_USER");
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"application/json", "application/json; charset=utf-8", "APPLICATION/JSON; charset=UTF-8"})
    void acceptsSupportedContentTypesAndCaseInsensitiveHeaders(String type) {
        var event = event(body().toString()).withHeaders(Map.of("content-type", type, "x-demo-user", "user1"));
        assertEquals(201, handler.handleRequest(event, null).getStatusCode());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"text/plain", "application/xml", "application/jsonp", " "})
    void rejectsUnsupportedOrMissingContentType(String type) throws Exception {
        Map<String, String> headers = type == null ? null : Map.of("Content-Type", type, "X-Demo-User", "user1");
        assertError(handler.handleRequest(event(body().toString()).withHeaders(headers), null), 415, "UNSUPPORTED_MEDIA_TYPE");
        verifyNoInteractions(repository);
    }

    @Test
    void acceptsMultiValueHeadersOnlyAndRejectsContentTypeConflicts() throws Exception {
        var event = event(body().toString()).withHeaders(null).withMultiValueHeaders(
                Map.of("Content-Type", List.of("application/json"), "X-Demo-User", List.of("user2")));
        assertEquals(201, handler.handleRequest(event, null).getStatusCode());
        event = event(body().toString()).withMultiValueHeaders(Map.of("Content-Type", List.of("text/plain")));
        assertError(handler.handleRequest(event, null), 415, "UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void explicitlyRejectsBase64EncodedBodies() throws Exception {
        var event = event("not decoded").withIsBase64Encoded(true);
        assertError(handler.handleRequest(event, null), 400, "UNSUPPORTED_ENCODING");
        verifyNoInteractions(repository);
    }

    @ParameterizedTest
    @EnumSource(CapsuleStorageException.Reason.class)
    void storageFailuresNeverReturnSuccessOrExposeDetails(CapsuleStorageException.Reason reason) throws Exception {
        doThrow(new CapsuleStorageException(reason, SECRET, new RuntimeException(SECRET)))
                .when(repository).save(any(Capsule.class));
        boolean dependency = reason == CapsuleStorageException.Reason.DEPENDENCY_FAILURE;
        assertError(handler.handleRequest(event(body().toString()), null), dependency ? 503 : 500,
                dependency ? "STORAGE_UNAVAILABLE" : "INTERNAL_ERROR");
        verify(repository, times(1)).save(any(Capsule.class));
    }

    @Test
    void unexpectedFailuresBecomeSafeInternalErrors() throws Exception {
        doThrow(new IllegalStateException(SECRET)).when(repository).save(any(Capsule.class));
        assertError(handler.handleRequest(event(body().toString()), null), 500, "INTERNAL_ERROR");
    }

    @Test
    void missingProductionConfigurationBecomesSafeInternalError() throws Exception {
        var handler = new CreateCapsuleHandler(() -> { throw new IllegalStateException(SECRET); },
                new DemoUserResolver(), new ApiResponses(ORIGIN));
        assertError(handler.handleRequest(event(body().toString()), null), 500, "INTERNAL_ERROR");
        verifyNoInteractions(repository);
    }

    @Test
    void defaultConstructionAndNullEventDoNotInitializeAwsClients() {
        assertEquals(400, new CreateCapsuleHandler().handleRequest(null, null).getStatusCode());
    }

    private static APIGatewayProxyRequestEvent event(String body) {
        return new APIGatewayProxyRequestEvent().withHttpMethod("POST").withPath("/api/capsules")
                .withHeaders(Map.of("Content-Type", "application/json", "X-Demo-User", "user1")).withBody(body);
    }

    private static ObjectNode body() {
        return JsonSupport.MAPPER.createObjectNode().put("title", "Title").put("message", SECRET)
                .put("recipient", "user2").put("unlockDateTime", "2030-01-02T14:00:00.123456789+02:00");
    }

    private static Stream<Arguments> incorrectFieldTypes() {
        return Stream.of("title", "message", "recipient", "unlockDateTime")
                .flatMap(field -> Stream.of("42", "1.5", "true", "false", "[]", "{}")
                        .map(value -> Arguments.of(field, value)));
    }

    private static void assertError(APIGatewayProxyResponseEvent response, int status, String code) throws Exception {
        assertEquals(status, response.getStatusCode());
        var json = JsonSupport.MAPPER.readTree(response.getBody());
        assertEquals(2, json.size());
        assertEquals(code, json.get("code").asText());
        assertFalse(response.getBody().contains(SECRET));
        assertFalse(response.getBody().contains("Exception"));
        assertCors(response);
    }

    private static void assertCors(APIGatewayProxyResponseEvent response) {
        assertEquals(ORIGIN, response.getHeaders().get("Access-Control-Allow-Origin"));
        assertEquals("application/json; charset=utf-8", response.getHeaders().get("Content-Type"));
        assertEquals("no-store", response.getHeaders().get("Cache-Control"));
    }
}
