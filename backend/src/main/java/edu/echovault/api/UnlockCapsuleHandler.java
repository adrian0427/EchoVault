package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestStreamHandler;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;
import java.util.Objects;
import java.util.function.Supplier;
import edu.echovault.config.ProductionConfiguration;
import edu.echovault.service.UnlockService;
import edu.echovault.service.UnlockException;

/** Story #5 scheduled target. Strict event parsing precedes lazy production initialization. */
public final class UnlockCapsuleHandler implements RequestStreamHandler {
    private final java.util.function.Function<String, UnlockService.Result> workflow;
    public UnlockCapsuleHandler() { this(ProductionConfiguration::unlockService); }
    public UnlockCapsuleHandler(UnlockService service) { this(() -> service); }
    UnlockCapsuleHandler(Supplier<UnlockService> services) {
        Objects.requireNonNull(services);
        this.workflow = id -> services.get().unlock(id);
    }
    UnlockCapsuleHandler(java.util.function.Function<String, UnlockService.Result> workflow) {
        this.workflow = Objects.requireNonNull(workflow);
    }

    @Override
    public void handleRequest(InputStream input, OutputStream output, Context context) throws IOException {
        JsonNode event;
        try {
            if (input == null) throw invalidEvent();
            byte[] bytes = input.readNBytes(4097);
            if (bytes.length > 4096) throw invalidEvent();
            event = JsonSupport.MAPPER.readTree(bytes);
        } catch (IOException failure) {
            // Parser/stream messages can contain input values; never attach the cause.
            throw invalidEvent();
        }
        if (event == null || !event.isObject() || event.size() != 2
                || !event.has("schemaVersion") || !event.get("schemaVersion").isInt()
                || event.get("schemaVersion").intValue() != 1
                || !event.has("capsuleId") || !event.get("capsuleId").isTextual()) throw invalidEvent();
        String id = event.get("capsuleId").textValue();
        try {
            if (!UUID.fromString(id).toString().equals(id)) throw invalidEvent();
        } catch (IllegalArgumentException failure) {
            throw invalidEvent();
        }
        try {
            if (context == null || context.getLogger() == null) throw new IllegalStateException();
        } catch (RuntimeException failure) {
            throw new IllegalStateException("Invocation logging unavailable.");
        }
        UnlockService.Result result;
        try { result = workflow.apply(id); }
        catch (edu.echovault.notification.PublicationException failure) {
            publicationDiagnostic(context, id, failure.reason().name());
            throw new edu.echovault.notification.PublicationException(failure.reason());
        }
        catch (RuntimeException failure) {
            var category = failure instanceof UnlockException known ? known.reason() : UnlockException.Reason.DEPENDENCY_FAILURE;
            // Do not retain arbitrary configuration, mock, SDK, or storage exception causes.
            diagnostic(context, id, category.name(), false);
            throw new UnlockException(category);
        }
        diagnostic(context, id, result.outcome().name(), result.transitionConfirmed());
        var response = JsonSupport.MAPPER.createObjectNode().put("outcome", result.outcome().name())
                .put("transitionConfirmed", result.transitionConfirmed());
        if (result.unlockedAt() != null) response.put("unlockedAt", result.unlockedAt().toString());
        if (result.notificationPublished() != null) response.put("notificationPublished", result.notificationPublished());
        output.write(JsonSupport.MAPPER.writeValueAsBytes(response));
    }

    private static void diagnostic(Context context, String id, String outcome, boolean transitioned) throws IOException {
        var log = JsonSupport.MAPPER.createObjectNode().put("event", "scheduled_unlock_processed")
                .put("schemaVersion", 1).put("capsuleId", id).put("stage", "unlock")
                .put("outcome", outcome).put("transitionConfirmed", transitioned);
        try {
            String requestId = context.getAwsRequestId();
            if (requestId != null && requestId.matches("[A-Za-z0-9-]{1,128}")) log.put("lambdaRequestId", requestId);
            context.getLogger().log(JsonSupport.MAPPER.writeValueAsString(log) + "\n");
        } catch (RuntimeException failure) {
            throw new IllegalStateException("Invocation logging unavailable.");
        }
    }

    private static void publicationDiagnostic(Context context, String id, String category) throws IOException {
        var log = JsonSupport.MAPPER.createObjectNode().put("event", "unlock_publication_failed")
                .put("capsuleId", id).put("stage", "publication").put("category", category);
        try {
            String requestId = context.getAwsRequestId();
            if (requestId != null && requestId.matches("[A-Za-z0-9-]{1,128}")) log.put("lambdaRequestId", requestId);
            context.getLogger().log(JsonSupport.MAPPER.writeValueAsString(log) + "\n");
        } catch (RuntimeException failure) { throw new IllegalStateException("Invocation logging unavailable."); }
    }

    private static IllegalArgumentException invalidEvent() {
        return new IllegalArgumentException("Unsupported scheduled invocation event.");
    }
}
