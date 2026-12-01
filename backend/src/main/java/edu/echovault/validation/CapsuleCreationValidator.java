package edu.echovault.validation;

import edu.echovault.api.dto.CreateCapsuleRequest;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Objects;
import java.util.Set;

/** Stateless creation validation apart from the injected time source. */
public final class CapsuleCreationValidator {
    public static final int MAX_TITLE_LENGTH = 200;
    public static final int MAX_MESSAGE_LENGTH = 10_000;
    private static final Set<String> DEMO_USERS = Set.of("user1", "user2");

    private final Clock clock;

    public CapsuleCreationValidator(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock is required");
    }

    /**
     * Validates all creation inputs and returns the unlock time as a UTC instant.
     * Length limits count Java String UTF-16 code units on the original input,
     * matching JavaScript string.length. Input text is not silently modified.
     *
     * @throws IllegalArgumentException with a field-specific, value-free message
     */
    public Instant validate(CreateCapsuleRequest request, String senderId) {
        if (request == null) {
            throw new IllegalArgumentException("request is required");
        }
        validateText(request.title(), "title", MAX_TITLE_LENGTH);
        validateText(request.message(), "message", MAX_MESSAGE_LENGTH);
        if (request.recipient() == null || request.recipient().isBlank()) {
            throw new IllegalArgumentException("recipient is required");
        }
        if (!DEMO_USERS.contains(request.recipient())) {
            throw new IllegalArgumentException("recipient must be user1 or user2");
        }
        if (senderId == null || !DEMO_USERS.contains(senderId)) {
            throw new IllegalArgumentException("senderId must be user1 or user2");
        }

        String timestamp = request.unlockDateTime();
        if (timestamp == null || timestamp.isBlank()) {
            throw new IllegalArgumentException("unlockDateTime is required");
        }

        Instant unlockTime;
        try {
            unlockTime = OffsetDateTime.parse(timestamp, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                    .toInstant();
        } catch (DateTimeParseException exception) {
            // Do not attach the parser exception: it contains the submitted value.
            throw new IllegalArgumentException(
                    "unlockDateTime must be a valid ISO-8601 timestamp with a timezone offset");
        }

        if (!unlockTime.isAfter(clock.instant())) {
            throw new IllegalArgumentException("unlockDateTime must be strictly in the future");
        }
        return unlockTime;
    }

    private static void validateText(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required and cannot be blank");
        }
        if (value.length() > maxLength) {
            throw new IllegalArgumentException(field + " must not exceed " + maxLength + " characters");
        }
    }
}
