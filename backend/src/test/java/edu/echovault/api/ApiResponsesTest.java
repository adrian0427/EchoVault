package edu.echovault.api;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ApiResponsesTest {
    private final ApiResponses responses = new ApiResponses("https://frontend.example");

    @Test
    void serializesJsonAndIncludesCorsForErrors() throws Exception {
        var response = responses.error(400, "INVALID_JSON", "Invalid JSON.");
        assertEquals(400, response.getStatusCode());
        assertEquals(Map.of("code", "INVALID_JSON", "message", "Invalid JSON."),
                JsonSupport.MAPPER.readValue(response.getBody(), Map.class));
        assertEquals("https://frontend.example", response.getHeaders().get("Access-Control-Allow-Origin"));
        assertEquals("no-store", response.getHeaders().get("Cache-Control"));
        assertEquals("GET,POST,OPTIONS", response.getHeaders().get("Access-Control-Allow-Methods"));
        assertEquals("Content-Type,X-Demo-User", response.getHeaders().get("Access-Control-Allow-Headers"));
        assertFalse(response.getIsBase64Encoded());
    }

    @Test
    void serializationFailureReturnsSafe500WithCors() {
        var response = responses.json(201, new Unserializable());
        assertEquals(500, response.getStatusCode());
        assertTrue(response.getBody().contains("INTERNAL_ERROR"));
        assertFalse(response.getBody().contains("PRIVATE_MESSAGE_SENTINEL"));
        assertEquals("https://frontend.example", response.getHeaders().get("Access-Control-Allow-Origin"));
    }

    public static final class Unserializable {
        public String getValue() {
            throw new IllegalStateException("PRIVATE_MESSAGE_SENTINEL");
        }
    }
}
