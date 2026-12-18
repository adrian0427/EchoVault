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
            CapsuleUnlockedEvent validated = null;
            try {
                if (message == null || message.getMessageId() == null) {
                    throw new IllegalArgumentException(
                            "SQS message is missing its identifier");
                }

                CapsuleUnlockedEvent unlockedEvent =
                        NotificationEventParser.parse(message.getBody());

                validated = unlockedEvent;
                serviceSupplier.get().process(unlockedEvent);
            } catch (RuntimeException exception) {
                failureDiagnostic(context, message, validated, exception);
                if (message != null && message.getMessageId() != null) {
                    failures.add(new SQSBatchResponse.BatchItemFailure(
                            message.getMessageId()));
                }
            }
        }

        return new SQSBatchResponse(failures);
    }
    private static void failureDiagnostic(Context context, SQSEvent.SQSMessage message,
                                          CapsuleUnlockedEvent validated, RuntimeException failure) {
        try {
            if (context == null || context.getLogger() == null) return;
            var log = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode()
                    .put("event", "notification_processing_failed").put("stage", "consumer")
                    .put("timestamp", java.time.Instant.now().toString())
                    .put("category", validated == null ? "INVALID_EVENT"
                            : failure instanceof edu.echovault.storage.NotificationStorageException known
                            ? known.reason().name() : "DEPENDENCY_FAILURE")
                    .put("outcome", "RETRY_PENDING");
            if (validated != null) {
                log.put("capsuleId", validated.capsuleId()).put("eventId", validated.eventId());
            }
            String request = context.getAwsRequestId();
            if (request != null && request.matches("[A-Za-z0-9-]{1,128}")) log.put("lambdaRequestId", request);
            if (message != null && message.getMessageId() != null
                    && message.getMessageId().matches("[A-Za-z0-9-]{1,128}")) log.put("sqsMessageId", message.getMessageId());
            context.getLogger().log(log.toString() + "\n");
        } catch (RuntimeException ignored) {
            // The partial batch failure, never diagnostics, controls retry eligibility.
        }
    }

}
