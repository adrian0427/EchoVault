package edu.echovault.storage;

/** Untrusted, message-free base-table snapshot. Raw timestamps support exact equality conditions. */
public record StoredUnlockCapsule(String capsuleId, String senderId, String recipientId, String title,
                                 String createdAt, String unlockDateTime, String status,
                                 String unlockedAt, Boolean notificationPublished) {
    @Override public String toString() { return "StoredUnlockCapsule[redacted]"; }
}
