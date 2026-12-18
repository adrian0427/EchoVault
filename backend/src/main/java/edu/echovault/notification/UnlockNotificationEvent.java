package edu.echovault.notification;

import edu.echovault.storage.StoredUnlockCapsule;
import java.time.Instant;
import java.time.DateTimeException;
import static edu.echovault.notification.PublicationException.Reason.INVALID_EVENT;

/** Story #5 / #66: exact immutable nine-field producer/consumer contract; no private message. */
public record UnlockNotificationEvent(int schemaVersion, String eventId, String eventType, String capsuleId,
                                     String recipientId, String senderId, String title,
                                     String unlockDateTime, String unlockedAt) {
    public UnlockNotificationEvent {
        if (schemaVersion != 1 || !"CAPSULE_UNLOCKED".equals(eventType) || capsuleId == null
                || !capsuleId.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
                || !("capsule-unlocked:" + capsuleId).equals(eventId)
                || !user(recipientId) || !user(senderId) || title == null || title.isBlank() || title.length() > 200
                || utc(unlockDateTime).isAfter(utc(unlockedAt))) throw new PublicationException(INVALID_EVENT);
    }
    public static UnlockNotificationEvent from(StoredUnlockCapsule stored) {
        if (stored == null || !"UNLOCKED".equals(stored.status()) || stored.notificationPublished() == null)
            throw new PublicationException(INVALID_EVENT);
        Instant scheduled = parse(stored.unlockDateTime()), actual = parse(stored.unlockedAt());
        if (parse(stored.createdAt()).isAfter(scheduled)) throw new PublicationException(INVALID_EVENT);
        return new UnlockNotificationEvent(1, "capsule-unlocked:" + stored.capsuleId(), "CAPSULE_UNLOCKED",
                stored.capsuleId(), stored.recipientId(), stored.senderId(), stored.title(), scheduled.toString(), actual.toString());
    }
    private static boolean user(String value) { return "user1".equals(value) || "user2".equals(value); }
    private static Instant utc(String value) {
        if (value == null || !value.endsWith("Z")) throw new PublicationException(INVALID_EVENT);
        return parse(value);
    }
    private static Instant parse(String value) {
        try {
            if (value == null) throw new PublicationException(INVALID_EVENT);
            Instant instant = Instant.parse(value);
            if (instant.isBefore(Instant.parse("0000-01-01T00:00:00Z"))
                    || instant.isAfter(Instant.parse("9999-12-31T23:59:59.999999999Z"))) throw new PublicationException(INVALID_EVENT);
            return instant;
        } catch (DateTimeException ignored) { throw new PublicationException(INVALID_EVENT); }
    }
    @Override public String toString() { return "UnlockNotificationEvent[redacted]"; }
}
