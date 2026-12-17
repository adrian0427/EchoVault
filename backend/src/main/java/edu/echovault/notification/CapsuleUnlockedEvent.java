package edu.echovault.notification;

/** SQS event published when a time capsule is unlocked. */
public record CapsuleUnlockedEvent(
        int schemaVersion,
        String eventId,
        String eventType,
        String capsuleId,
        String recipientId,
        String senderId,
        String title,
        String unlockDateTime,
        String unlockedAt) {

    /** Avoid exposing event contents in diagnostic output. */
    @Override
    public String toString() {
        return "CapsuleUnlockedEvent[eventId=" + eventId
                + ", capsuleId=" + capsuleId
                + ", recipientId=" + recipientId + "]";
    }
}
