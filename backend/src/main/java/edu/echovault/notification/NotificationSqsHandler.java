package edu.echovault.notification;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import edu.echovault.config.NotificationConfiguration;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Processes capsule-unlocked events delivered through SQS. */
public final class NotificationSqsHandler
        implements RequestHandler<SQSEvent, SQSBatchResponse> {

    private final java.util.function.Supplier<NotificationService> serviceSupplier;

    /** Creates the production handler using configured notification storage. */
    public NotificationSqsHandler() {
        this(() -> new NotificationService(
                NotificationConfiguration.notificationRepository(),
                Clock.systemUTC()));
    }

    /** Constructor used by tests. */
    public NotificationSqsHandler(NotificationService service) {
        this(() -> service);
        Objects.requireNonNull(service);
    }

    private NotificationSqsHandler(
            java.util.function.Supplier<NotificationService> serviceSupplier) {
        this.serviceSupplier = Objects.requireNonNull(serviceSupplier);
    }

    @Override
    public SQSBatchResponse handleRequest(SQSEvent event, Context context) {
        List<SQSBatchResponse.BatchItemFailure> failures = new ArrayList<>();

        if (event == null || event.getRecords() == null) {
            return new SQSBatchResponse(failures);
        }

        for (SQSEvent.SQSMessage message : event.getRecords()) {
            try {
                if (message == null || message.getMessageId() == null) {
                    throw new IllegalArgumentException(
                            "SQS message is missing its identifier");
                }

                CapsuleUnlockedEvent unlockedEvent =
                        NotificationEventParser.parse(message.getBody());

                serviceSupplier.get().process(unlockedEvent);
            } catch (RuntimeException exception) {
                if (message != null && message.getMessageId() != null) {
                    failures.add(new SQSBatchResponse.BatchItemFailure(
                            message.getMessageId()));
                }
            }
        }

        return new SQSBatchResponse(failures);
    }
}
