package edu.echovault.model;

import java.time.Instant;

/**
 * Immutable stored capsule. Creation-time validation belongs at the input boundary,
 * so existing capsules remain representable after their unlock time has passed.
 */
public record Capsule(
        String capsuleId,
        String senderId,
        String recipientId,
        String title,
        String message,
        Instant createdAt,
        Instant unlockDateTime,
        CapsuleStatus status) {

    /** Never include private message contents in diagnostic output. */
    @Override
    public String toString() {
        return "Capsule[capsuleId=" + capsuleId + ", status=" + status + ", message=<redacted>]";
    }
}
