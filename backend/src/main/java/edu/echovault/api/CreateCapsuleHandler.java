package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import edu.echovault.api.dto.CreateCapsuleRequest;
import edu.echovault.config.ProductionConfiguration;
import edu.echovault.service.CapsuleService;
import edu.echovault.storage.CapsuleStorageException;
import edu.echovault.validation.CapsuleValidationException;

import java.util.Objects;
import java.util.function.Supplier;

/** POST /api/capsules using API Gateway REST API proxy events. Never logs request data. */
public final class CreateCapsuleHandler implements
        RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {
    private final Supplier<CapsuleService> services;
    private final DemoUserResolver users;
    private final ApiResponses responses;

    public CreateCapsuleHandler() {
        this(ProductionConfiguration::capsuleService, new DemoUserResolver(),
                new ApiResponses(ProductionConfiguration.allowedOrigin()));
    }

    public CreateCapsuleHandler(CapsuleService service, DemoUserResolver users, ApiResponses responses) {
        this(() -> Objects.requireNonNull(service), users, responses);
    }

    CreateCapsuleHandler(Supplier<CapsuleService> services, DemoUserResolver users, ApiResponses responses) {
        this.services = Objects.requireNonNull(services);
        this.users = Objects.requireNonNull(users);
        this.responses = Objects.requireNonNull(responses);
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        if (event == null) return responses.error(400, "INVALID_JSON", "A JSON request is required.");
        try {
            String contentType = HttpHeaders.singleValue(event.getHeaders(), event.getMultiValueHeaders(), "Content-Type");
            if (!contentType.split(";", 2)[0].trim().equalsIgnoreCase("application/json")) {
                return unsupportedContentType();
            }
        } catch (IllegalArgumentException exception) {
            return unsupportedContentType();
        }
        String senderId;
        try {
            senderId = users.resolve(event.getHeaders(), event.getMultiValueHeaders());
        } catch (IllegalArgumentException exception) {
            return responses.error(400, "INVALID_DEMO_USER", "Select exactly one valid demo user using X-Demo-User.");
        }
        if (Boolean.TRUE.equals(event.getIsBase64Encoded())) {
            return responses.error(400, "UNSUPPORTED_ENCODING", "Base64-encoded request bodies are not supported.");
        }
        CreateCapsuleRequest request;
        try {
            if (event.getBody() == null || event.getBody().isBlank()) {
                return invalidJson();
            }
            request = JsonSupport.MAPPER.readValue(event.getBody(), CreateCapsuleRequest.class);
            if (request == null) return invalidJson();
        } catch (JsonProcessingException exception) {
            return invalidJson();
        }
        try {
            return responses.json(201, services.get().create(request, senderId));
        } catch (CapsuleValidationException exception) {
            return responses.error(400, "VALIDATION_ERROR", exception.getMessage());
        } catch (CapsuleStorageException exception) {
            if (exception.reason() == CapsuleStorageException.Reason.DEPENDENCY_FAILURE) {
                return responses.error(503, "STORAGE_UNAVAILABLE", "Capsule storage is temporarily unavailable.");
            }
            return internalError();
        } catch (RuntimeException exception) {
            return internalError();
        }
    }

    private APIGatewayProxyResponseEvent unsupportedContentType() {
        return responses.error(415, "UNSUPPORTED_MEDIA_TYPE", "Content-Type must be application/json.");
    }

    private APIGatewayProxyResponseEvent invalidJson() {
        return responses.error(400, "INVALID_JSON", "Provide one JSON object with the supported string fields.");
    }

    private APIGatewayProxyResponseEvent internalError() {
        return responses.error(500, "INTERNAL_ERROR", "Could not process request.");
    }
}
