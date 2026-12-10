package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.Context;
import edu.echovault.service.CapsuleCreationException;

import java.util.LinkedHashMap;
import java.util.Map;

/** Allowlisted recovery diagnostics; never serializes the throwable or capsule/request objects. */
final class SchedulingFailureLogger {
    private SchedulingFailureLogger() { }

    static void log(Context context, CapsuleCreationException failure) {
        if (context == null) return;
        try {
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("event", "capsule_creation_incomplete");
            fields.put("stage", failure.stage().name());
            fields.put("code", failure.kind().name());
            fields.put("initialPersistenceConfirmed", true);
            fields.put("scheduleConfirmed", failure.scheduleConfirmed());
            fields.put("statusConfirmed", failure.statusConfirmed());
            if (failure.schedulingReason() != null) fields.put("schedulingReason", failure.schedulingReason().name());
            if (failure.storageReason() != null) fields.put("storageReason", failure.storageReason().name());
            putToken(fields, "capsuleId", failure.capsuleId(), "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
            putToken(fields, "exceptionClass", failure.exceptionClass(), "[A-Za-z0-9_.$]{1,256}");
            putToken(fields, "rootCauseClass", failure.rootCauseClass(), "[A-Za-z0-9_.$]{1,256}");
            putToken(fields, "lambdaRequestId", context.getAwsRequestId(), "[A-Za-z0-9-]{1,128}");
            context.getLogger().log(JsonSupport.MAPPER.writeValueAsString(fields) + "\n");
        } catch (Exception ignored) {
            // Failed diagnostics must never replace a safe partial-creation response.
        }
    }

    private static void putToken(Map<String, Object> fields, String key, String value, String pattern) {
        if (value != null && value.matches(pattern)) fields.put(key, value);
    }
}
