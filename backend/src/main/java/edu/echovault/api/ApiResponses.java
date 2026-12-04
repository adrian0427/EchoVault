package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.core.JsonProcessingException;

import java.util.Map;
import java.util.Objects;

/** Shared JSON/CORS response formatting for current and future handlers. */
public final class ApiResponses {
    private final Map<String, String> headers;

    public ApiResponses(String allowedOrigin) {
        headers = Map.of("Content-Type", "application/json; charset=utf-8",
                "Access-Control-Allow-Origin", Objects.requireNonNull(allowedOrigin),
                "Access-Control-Allow-Methods", "POST,OPTIONS",
                "Access-Control-Allow-Headers", "Content-Type,X-Demo-User",
                "Cache-Control", "no-store");
    }

    public APIGatewayProxyResponseEvent json(int status, Object body) {
        try {
            return response(status, JsonSupport.MAPPER.writeValueAsString(body));
        } catch (JsonProcessingException exception) {
            return response(500, "{\"code\":\"INTERNAL_ERROR\",\"message\":\"Could not process request.\"}");
        }
    }

    public APIGatewayProxyResponseEvent error(int status, String code, String safeMessage) {
        return json(status, Map.of("code", code, "message", safeMessage));
    }

    private APIGatewayProxyResponseEvent response(int status, String body) {
        return new APIGatewayProxyResponseEvent().withStatusCode(status).withHeaders(headers)
                .withBody(body).withIsBase64Encoded(false);
    }
}
