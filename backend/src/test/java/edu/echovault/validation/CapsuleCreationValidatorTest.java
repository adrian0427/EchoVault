package edu.echovault.validation;

import edu.echovault.api.dto.CreateCapsuleRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

class CapsuleCreationValidatorTest {
    private static final Instant NOW = Instant.parse("2030-01-01T12:00:00Z");
    private static final String FUTURE = "2030-01-02T12:00:00Z";
    private final CapsuleCreationValidator validator =
            new CapsuleCreationValidator(Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void acceptsValidCreationInputs() {
        assertEquals(Instant.parse(FUTURE), validator.validate(validRequest(), "user1"));
    }

    @Test
    void permitsSendingToOneself() {
        assertEquals(Instant.parse(FUTURE), validator.validate(validRequest(), "user2"));
    }

    @Test
    void acceptsTheOtherDemoRecipient() {
        var request = new CreateCapsuleRequest("Title", "Message", "user1", FUTURE);
        assertEquals(Instant.parse(FUTURE), validator.validate(request, "user2"));
    }

    @ParameterizedTest(name = "invalid title case {index}")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\n"})
    void rejectsMissingOrBlankTitle(String title) {
        assertInvalid(new CreateCapsuleRequest(title, "Message", "user2", FUTURE), "user1", "title");
    }

    @Test
    void rejectsTitleOverLimit() {
        assertInvalid(new CreateCapsuleRequest("t".repeat(201), "Message", "user2", FUTURE),
                "user1", "title must not exceed 200 characters");
    }

    @ParameterizedTest(name = "invalid message case {index}")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\n"})
    void rejectsMissingOrBlankMessage(String message) {
        assertInvalid(new CreateCapsuleRequest("Title", message, "user2", FUTURE), "user1", "message");
    }

    @Test
    void rejectsMessageOverLimit() {
        assertInvalid(new CreateCapsuleRequest("Title", "m".repeat(10_001), "user2", FUTURE),
                "user1", "message must not exceed 10000 characters");
    }

    @Test
    void acceptsExactLengthLimitsWithoutChangingText() {
        var request = new CreateCapsuleRequest("t".repeat(200), "m".repeat(10_000), "user2", FUTURE);
        assertEquals(Instant.parse(FUTURE), validator.validate(request, "user1"));
        assertEquals(200, request.title().length());
        assertEquals(10_000, request.message().length());
    }

    @ParameterizedTest(name = "invalid recipient case {index}")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "user3", "USER1", " user1 "})
    void rejectsMissingOrUnknownRecipient(String recipient) {
        assertInvalid(new CreateCapsuleRequest("Title", "Message", recipient, FUTURE),
                "user1", "recipient");
    }

    @ParameterizedTest(name = "invalid sender case {index}")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "user3", "USER1", " user1 "})
    void rejectsMissingOrUnknownSender(String senderId) {
        assertInvalid(validRequest(), senderId, "senderId");
    }

    @ParameterizedTest(name = "missing timestamp case {index}")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\n"})
    void rejectsMissingUnlockTimestamp(String timestamp) {
        assertInvalid(withTimestamp(timestamp), "user1", "unlockDateTime is required");
    }

    @ParameterizedTest(name = "malformed timestamp case {index}")
    @ValueSource(strings = {
            "not-a-timestamp", "2030-02-30T12:00:00Z", "2030-13-01T12:00:00Z",
            "2030-01-02", "2030-01-02T12:00:00+25:00", "2030-01-02T12:00:00Z trailing"
    })
    void rejectsMalformedUnlockTimestamp(String timestamp) {
        assertInvalid(withTimestamp(timestamp), "user1", "valid ISO-8601 timestamp");
    }

    @Test
    void rejectsTimestampWithoutTimezone() {
        assertInvalid(withTimestamp("2030-01-02T12:00:00"), "user1", "timezone offset");
    }

    @ParameterizedTest(name = "nonfuture timestamp case {index}")
    @ValueSource(strings = {
            "2029-12-31T12:00:00Z", "2030-01-01T11:59:59.999999999Z",
            "2030-01-01T12:00:00Z", "2030-01-01T14:00:00+02:00"
    })
    void rejectsPastAndEqualTimestampsIncludingEquivalentOffsets(String timestamp) {
        assertInvalid(withTimestamp(timestamp), "user1", "strictly in the future");
    }

    @Test
    void acceptsTimestampOneNanosecondInFuture() {
        var timestamp = NOW.plusNanos(1);
        assertEquals(timestamp, validator.validate(withTimestamp(timestamp.toString()), "user1"));
    }

    @ParameterizedTest(name = "UTC normalization case {index}")
    @ValueSource(strings = {"2030-01-02T14:00:00+02:00", "2030-01-02T07:00:00-05:00"})
    void normalizesOffsetTimestampsToSameUtcInstant(String timestamp) {
        assertEquals(Instant.parse(FUTURE), validator.validate(withTimestamp(timestamp), "user1"));
    }

    @Test
    void usesInjectedClockRatherThanSystemTimeOrClockZone() {
        var timestamp = "2030-01-01T12:00:01Z";
        var nonUtcValidator = new CapsuleCreationValidator(
                Clock.fixed(NOW, ZoneId.of("America/Los_Angeles")));
        assertEquals(Instant.parse(timestamp), nonUtcValidator.validate(withTimestamp(timestamp), "user1"));

        var laterValidator = new CapsuleCreationValidator(Clock.fixed(NOW.plusSeconds(2), ZoneOffset.UTC));
        assertThrows(IllegalArgumentException.class,
                () -> laterValidator.validate(withTimestamp(timestamp), "user1"));
    }

    @Test
    void doesNotExposeSubmittedValuesInValidationExceptionOrStackTrace() {
        String secret = "PRIVATE_MESSAGE_SENTINEL";
        var request = new CreateCapsuleRequest("Title", secret, "user2", secret);
        var exception = assertThrows(IllegalArgumentException.class,
                () -> validator.validate(request, "user1"));
        var trace = new StringWriter();
        exception.printStackTrace(new PrintWriter(trace));
        assertFalse(trace.toString().contains(secret));
        assertNull(exception.getCause());
    }

    @Test
    void doesNotExposeOversizedMessageInValidationError() {
        String secret = "PRIVATE_MESSAGE_SENTINEL".repeat(500);
        var exception = assertThrows(IllegalArgumentException.class,
                () -> validator.validate(new CreateCapsuleRequest("Title", secret, "user2", FUTURE), "user1"));
        assertEquals("message must not exceed 10000 characters", exception.getMessage());
    }

    @Test
    void rejectsNullRequestClearly() {
        assertInvalid(null, "user1", "request is required");
    }

    @Test
    void requiresClockAtConstruction() {
        assertThrows(NullPointerException.class, () -> new CapsuleCreationValidator(null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0001-12-31T23:59:59Z", "+10000-01-01T00:00:00Z",
            "0000-01-01T00:00:00+01:00", "9999-12-31T23:59:59-01:00"})
    void rejectsUnsupportedYearsAfterUtcNormalization(String timestamp) {
        var exception = assertThrows(CapsuleValidationException.class,
                () -> validator.validate(withTimestamp(timestamp), "user1"));
        assertTrue(exception.getMessage().contains("UTC year"));
        assertNull(exception.getCause());
    }

    @ParameterizedTest
    @ValueSource(strings = {"9999-12-31T23:59:59.999999999Z", "+10000-01-01T00:30:00+01:00"})
    void acceptsTimestampsWithinRangeAfterNormalizationWithoutTruncation(String timestamp) {
        assertEquals(java.time.OffsetDateTime.parse(timestamp).toInstant(),
                validator.validate(withTimestamp(timestamp), "user1"));
    }

    @Test
    void acceptsLowerUtcYearBoundaryWhenItIsFutureRelativeToFixedClock() {
        var validator = new CapsuleCreationValidator(Clock.fixed(Instant.parse("-0001-12-31T23:59:59Z"), ZoneOffset.UTC));
        assertEquals(Instant.parse("0000-01-01T00:00:00Z"),
                validator.validate(withTimestamp("0000-01-01T00:00:00Z"), "user1"));
    }

    private void assertInvalid(CreateCapsuleRequest request, String senderId, String expectedMessage) {
        var exception = assertThrows(IllegalArgumentException.class, () -> validator.validate(request, senderId));
        assertTrue(exception.getMessage().contains(expectedMessage), exception.getMessage());
    }

    private static CreateCapsuleRequest validRequest() {
        return withTimestamp(FUTURE);
    }

    private static CreateCapsuleRequest withTimestamp(String timestamp) {
        return new CreateCapsuleRequest("Title", "Private message", "user2", timestamp);
    }
}
