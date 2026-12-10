package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestStreamHandler;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.UUID;

/** Sprint 2 invocation-only target. It does not read storage, unlock, or publish events. */
public final class UnlockCapsuleHandler implements RequestStreamHandler {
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
        var log = JsonSupport.MAPPER.createObjectNode().put("event", "scheduled_invocation_received")
                .put("schemaVersion", 1).put("capsuleId", id)
                .put("phase", "invocation_only").put("unlockPerformed", false);
        try {
            if (context == null || context.getLogger() == null) throw new IllegalStateException();
            String requestId = context.getAwsRequestId();
            if (requestId != null && requestId.matches("[A-Za-z0-9-]{1,128}")) log.put("lambdaRequestId", requestId);
            context.getLogger().log(JsonSupport.MAPPER.writeValueAsString(log) + "\n");
        } catch (RuntimeException failure) {
            throw new IllegalStateException("Invocation logging unavailable.");
        }
        output.write("{\"invocationRecorded\":true,\"unlockPerformed\":false}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static IllegalArgumentException invalidEvent() {
        return new IllegalArgumentException("Unsupported scheduled invocation event.");
    }
}
