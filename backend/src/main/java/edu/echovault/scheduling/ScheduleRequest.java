package edu.echovault.scheduling;

import java.time.Instant;
import java.util.regex.Pattern;

/**
 * Minimal scheduling input; retains the exact requested timestamp, including nanoseconds.
 * Only structural validation belongs here. Past instants remain representable; later
 * workflows/adapters must use an injected Clock to decide scheduling eligibility.
 */
public record ScheduleRequest(String capsuleId, Instant unlockDateTime) {
    private static final Pattern CAPSULE_ID = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    /** @throws IllegalArgumentException with a value-free message for invalid structure */
    public ScheduleRequest {
        // Match UUID.randomUUID().toString() without accepting shortened UUID groups
        // or normalizing an identifier that must identify the authoritative stored record.
        if (capsuleId == null || !CAPSULE_ID.matcher(capsuleId).matches()) {
            throw new IllegalArgumentException("capsuleId must be a canonical lowercase UUID");
        }
        if (unlockDateTime == null) {
            throw new IllegalArgumentException("unlockDateTime is required");
        }
    }
}
