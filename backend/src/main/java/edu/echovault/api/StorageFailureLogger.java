package edu.echovault.api;

import com.amazonaws.services.lambda.runtime.Context;
import edu.echovault.storage.CapsuleStorageException;
import edu.echovault.storage.NotificationStorageException;
import edu.echovault.storage.StorageFailureDetails;

import java.util.LinkedHashMap;
import java.util.Map;

/** Lambda's built-in logger needs no SLF4J binding. Only allowlisted metadata is serialized. */
final class StorageFailureLogger {
    private StorageFailureLogger() { }

    static void log(Context context, String operation, CapsuleStorageException failure) {
        log(context, operation, failure.reason().name(), failure.getClass().getName(), failure.details());
    }

    static void log(Context context, String operation, NotificationStorageException failure) {
        log(context, operation, failure.reason().name(), failure.getClass().getName(), failure.details());
    }

    private static void log(Context context, String operation, String reason,
                             String exceptionClass, StorageFailureDetails details) {
        if (context == null) return;
        try {
            Map<String, Object> fields = new LinkedHashMap<>();
            fields.put("event", "storage_failure");
            fields.put("operation", operation);
            fields.put("reason", reason);
            putToken(fields, "lambdaRequestId", context.getAwsRequestId(), "[A-Za-z0-9-]{1,128}");

            if (details == null) {
                fields.put("exceptionClass", exceptionClass);
            } else {
                putToken(fields, "exceptionClass", details.exceptionClass(), "[A-Za-z0-9_.$]{1,256}");
                putToken(fields, "rootCauseClass", details.rootCauseClass(), "[A-Za-z0-9_.$]{1,256}");
                putToken(fields, "awsErrorCode", details.awsErrorCode(), "[A-Za-z][A-Za-z0-9]{0,127}");
                putToken(fields, "awsRequestId", details.awsRequestId(), "[A-Za-z0-9-]{1,128}");
                if (details.httpStatus() != null) fields.put("httpStatus", details.httpStatus());
                fields.put("sdkRetryable", details.sdkRetryable());
                if (details.serviceRetryable() != null) fields.put("serviceRetryable", details.serviceRetryable());
                if (details.attempts() != null) fields.put("attempts", details.attempts());
            }

            context.getLogger().log(JsonSupport.MAPPER.writeValueAsString(fields) + "\n");
        } catch (Exception ignored) {
            // Diagnostics must never replace the existing safe HTTP failure response.
        }
    }

    private static void putToken(Map<String, Object> fields, String key, String value, String pattern) {
        if (value != null && value.matches(pattern)) fields.put(key, value);
    }
}