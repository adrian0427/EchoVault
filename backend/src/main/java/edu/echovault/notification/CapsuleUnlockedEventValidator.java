package edu.echovault.notification;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Set;

/** Validates the shared capsule-unlocked SQS event contract. */
public final class CapsuleUnlockedEventValidator {
    private static final Set<String> DEMO_USERS = Set.of("user1", "user2");

    private CapsuleUnlockedEventValidator() { }

    public static void validate(CapsuleUnlockedEvent event) {
        if (event == null) {
            throw new IllegalArgumentException("Unlock event is required.");
        }

        if (event.schemaVersion() != 1) {
            throw new IllegalArgumentException("Unsupported event schema version.");
        }

        requireValue(event.eventId(), "eventId");
        requireValue(event.eventType(), "eventType");
        requireValue(event.capsuleId(), "capsuleId");
        requireValue(event.recipientId(), "recipientId");
        requireValue(event.senderId(), "senderId");
        requireValue(event.title(), "title");

        if (!"CAPSULE_UNLOCKED".equals(event.eventType())) {
            throw new IllegalArgumentException("Unsupported event type.");
        }

        if (!event.eventId().equals("capsule-unlocked:" + event.capsuleId())) {
            throw new IllegalArgumentException("Event ID does not match capsule ID.");
        }

        if (!DEMO_USERS.contains(event.recipientId())
                || !DEMO_USERS.contains(event.senderId())
                || event.recipientId().equals(event.senderId())) {
            throw new IllegalArgumentException("Invalid sender or recipient.");
        }

        parseUtcInstant(event.unlockDateTime(), "unlockDateTime");
        parseUtcInstant(event.unlockedAt(), "unlockedAt");
    }

    static Instant parseUtcInstant(String value, String field) {
        requireValue(value, field);

        if (!value.endsWith("Z")) {
            throw new IllegalArgumentException(field + " must use UTC.");
        }

        try {
            return Instant.parse(value);
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException(field + " must be a valid ISO-8601 timestamp.");
        }
    }

    private static void requireValue(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required.");
        }
    }
}
