package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import edu.echovault.config.ProductionConfiguration;
import edu.echovault.service.CapsuleDetailException;
import edu.echovault.service.CapsuleDetailService;
import edu.echovault.storage.CapsuleStorageException;
import java.util.Objects;
import java.util.function.Supplier;

/** GET /api/capsules/{capsuleId}; header identity and path ID only, never query/body overrides. */
public final class GetCapsuleDetailHandler implements RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {
    private final Supplier<CapsuleDetailService> services;
    private final DemoUserResolver users;
    private final ApiResponses responses;

    public GetCapsuleDetailHandler() {
        this(ProductionConfiguration::detailService, new DemoUserResolver(), new ApiResponses(ProductionConfiguration.allowedOrigin()));
    }
    public GetCapsuleDetailHandler(CapsuleDetailService service, DemoUserResolver users, ApiResponses responses) {
        this(() -> Objects.requireNonNull(service), users, responses);
    }
    GetCapsuleDetailHandler(Supplier<CapsuleDetailService> services, DemoUserResolver users, ApiResponses responses) {
        this.services = Objects.requireNonNull(services);
        this.users = Objects.requireNonNull(users);
        this.responses = Objects.requireNonNull(responses);
    }
    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        String requester;
        try {
            if (event == null) return responses.invalidDemoUser();
            requester = users.resolve(event.getHeaders(), event.getMultiValueHeaders());
        } catch (IllegalArgumentException ignored) { return responses.invalidDemoUser(); }
        try {
            String id = event.getPathParameters() == null ? null : event.getPathParameters().get("capsuleId");
            CapsuleDetailService.validateCapsuleId(id);
            return responses.json(200, services.get().findDetail(id, requester));
        } catch (CapsuleDetailException failure) {
            int status = switch (failure.reason()) {
                case INVALID_DEMO_USER, INVALID_CAPSULE_ID -> 400;
                case CAPSULE_NOT_FOUND -> 404;
                case CAPSULE_LOCKED -> 403;
            };
            return responses.error(status, failure.reason().name(), failure.getMessage());
        } catch (CapsuleStorageException failure) {
            StorageFailureLogger.log(context, "GetItem", failure);
            return responses.storageFailure(failure);
        } catch (RuntimeException ignored) { return responses.internalError(); }
    }
}
