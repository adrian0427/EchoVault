package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import edu.echovault.config.ProductionConfiguration;
import edu.echovault.service.CapsuleService;
import edu.echovault.storage.CapsuleStorageException;
import edu.echovault.validation.CapsuleValidationException;

import java.util.Objects;
import java.util.function.Supplier;

/** GET /api/capsules: recipient comes only from the demo header, never body/parameters. */
public final class ListCapsulesHandler implements
        RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {
    private final Supplier<CapsuleService> services;
    private final DemoUserResolver users;
    private final ApiResponses responses;

    public ListCapsulesHandler() {
        this(ProductionConfiguration::listingService, new DemoUserResolver(),
                new ApiResponses(ProductionConfiguration.allowedOrigin()));
    }

    public ListCapsulesHandler(CapsuleService service, DemoUserResolver users, ApiResponses responses) {
        this(() -> Objects.requireNonNull(service), users, responses);
    }

    ListCapsulesHandler(Supplier<CapsuleService> services, DemoUserResolver users, ApiResponses responses) {
        this.services = Objects.requireNonNull(services);
        this.users = Objects.requireNonNull(users);
        this.responses = Objects.requireNonNull(responses);
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(APIGatewayProxyRequestEvent event, Context context) {
        String recipientId;
        try {
            if (event == null) return responses.invalidDemoUser();
            recipientId = users.resolve(event.getHeaders(), event.getMultiValueHeaders());
        } catch (IllegalArgumentException exception) {
            return responses.invalidDemoUser();
        }
        try {
            return responses.json(200, services.get().findMetadataByRecipient(recipientId));
        } catch (CapsuleValidationException exception) {
            return responses.error(400, "VALIDATION_ERROR", exception.getMessage());
        } catch (CapsuleStorageException exception) {
            StorageFailureLogger.log(context, "Query", exception);
            return responses.storageFailure(exception);
        } catch (RuntimeException exception) {
            return responses.internalError();
        }
    }
}
