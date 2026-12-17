package edu.echovault.model;

import java.time.Instant;

/** Immutable notification generated when a capsule is unlocked. */
public record Notification(
        String recipientId,
        String notificationId,
        String capsuleId,
        String senderId,
        String title,
        String eventType,
        Instant unlockDateTime,
        Instant unlockedAt,
        String message,
        Instant createdAt) {

    /** Keep notification contents out of diagnostic output. */
    @Override
    public String toString() {
        return "Notification[notificationId=" + notificationId
                + ", recipientId=" + recipientId
                + ", capsuleId=" + capsuleId + "]";
    }
}
