package edu.echovault.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class CapsuleTest {
    @Test
    void keepsPrivateMessageAvailableButExcludesItFromDiagnostics() {
        String secret = "PRIVATE_MESSAGE_SENTINEL";
        var capsule = capsule(secret, CapsuleStatus.PENDING);

        assertEquals(secret, capsule.message());
        assertFalse(capsule.toString().contains(secret));
        assertTrue(capsule.toString().contains("message=<redacted>"));
    }

    @ParameterizedTest
    @EnumSource(CapsuleStatus.class)
    void representsStoredCapsulesWithPastUnlockTimesAndExistingStatuses(CapsuleStatus status) {
        var capsule = capsule("Private message", status);

        assertEquals(Instant.parse("2000-01-02T12:00:00Z"), capsule.unlockDateTime());
        assertEquals(status, capsule.status());
    }

    private static Capsule capsule(String message, CapsuleStatus status) {
        return new Capsule("capsule-1", "user1", "user2", "Title", message,
                Instant.parse("2000-01-01T12:00:00Z"), Instant.parse("2000-01-02T12:00:00Z"), status);
    }
}
