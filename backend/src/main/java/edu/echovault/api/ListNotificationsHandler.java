package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyResponseEvent;
import edu.echovault.config.NotificationConfiguration;
import edu.echovault.service.NotificationQueryService;
import edu.echovault.storage.NotificationStorageException;
import edu.echovault.config.ProductionConfiguration;

import java.util.Objects;
import java.util.function.Supplier;

/** API endpoint for listing notifications belonging to the selected demo user. */
public final class ListNotificationsHandler implements
        RequestHandler<APIGatewayProxyRequestEvent, APIGatewayProxyResponseEvent> {

    private final Supplier<NotificationQueryService> services;
    private final DemoUserResolver users;
    private final ApiResponses responses;

    public ListNotificationsHandler() {
        this(() -> new NotificationQueryService(NotificationConfiguration.notificationRepository()),
                new DemoUserResolver(),
                new ApiResponses(ProductionConfiguration.allowedOrigin()));
    }

    public ListNotificationsHandler(NotificationQueryService service,
                                    DemoUserResolver users,
                                    ApiResponses responses) {
        this(() -> Objects.requireNonNull(service), users, responses);
    }

    ListNotificationsHandler(Supplier<NotificationQueryService> services,
                             DemoUserResolver users,
                             ApiResponses responses) {
        this.services = Objects.requireNonNull(services);
        this.users = Objects.requireNonNull(users);
        this.responses = Objects.requireNonNull(responses);
    }

    @Override
    public APIGatewayProxyResponseEvent handleRequest(
            APIGatewayProxyRequestEvent event, Context context) {

        String recipientId;

        try {
            if (event == null) {
                return responses.invalidDemoUser();
            }

            recipientId = users.resolve(event.getHeaders(), event.getMultiValueHeaders());
        } catch (IllegalArgumentException exception) {
            return responses.invalidDemoUser();
        }

        try {
            return responses.json(200, services.get().findByRecipient(recipientId));
        } catch (NotificationStorageException exception) {
            StorageFailureLogger.log(context, "QueryNotifications", exception);
            return responses.notificationStorageFailure(exception);
        } catch (RuntimeException exception) {
            return responses.internalError();
        }
    }
}