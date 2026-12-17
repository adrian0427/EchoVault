package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import edu.echovault.storage.CapsuleStorageException;
import edu.echovault.storage.NotificationStorageException;
import edu.echovault.storage.NotificationStorageException;

import java.util.Map;
import java.util.Objects;

/** Shared JSON/CORS response formatting for current and future handlers. */
public final class ApiResponses {
    private final Map<String, String> headers;

    public ApiResponses(String allowedOrigin) {
        headers = Map.of("Content-Type", "application/json; charset=utf-8",
                "Access-Control-Allow-Origin", Objects.requireNonNull(allowedOrigin),
                "Access-Control-Allow-Methods", "GET,POST,OPTIONS",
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

    public APIGatewayProxyResponseEvent invalidDemoUser() {
        return error(400, "INVALID_DEMO_USER", "Select exactly one valid demo user using X-Demo-User.");
    }

    public APIGatewayProxyResponseEvent storageFailure(CapsuleStorageException exception) {
        if (exception.reason() == CapsuleStorageException.Reason.DEPENDENCY_FAILURE) {
            return error(503, "STORAGE_UNAVAILABLE", "Capsule storage is temporarily unavailable.");
        }
        return internalError();
    }

    public APIGatewayProxyResponseEvent notificationStorageFailure(NotificationStorageException exception) {
        if (exception.reason() == NotificationStorageException.Reason.DEPENDENCY_FAILURE) {
            return error(503, "STORAGE_UNAVAILABLE",
                    "Notification storage is temporarily unavailable.");
        }
        return internalError();
    }

    public APIGatewayProxyResponseEvent internalError() {
        return error(500, "INTERNAL_ERROR", "Could not process request.");
    }

    private APIGatewayProxyResponseEvent response(int status, String body) {
        return new APIGatewayProxyResponseEvent().withStatusCode(status).withHeaders(headers)
                .withBody(body).withIsBase64Encoded(false);
    }
}
