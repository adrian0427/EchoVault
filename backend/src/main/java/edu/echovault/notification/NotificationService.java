package edu.echovault.notification;

import edu.echovault.model.Notification;
import edu.echovault.storage.NotificationRepository;
import edu.echovault.storage.NotificationStorageException;

import java.time.Clock;
import java.util.Objects;

/** Creates and persists notifications for unlocked capsules. */
public final class NotificationService {
    private static final String NOTIFICATION_MESSAGE =
            "Your time capsule is ready to open.";

    private final NotificationRepository repository;
    private final Clock clock;

    public NotificationService(NotificationRepository repository, Clock clock) {
        this.repository = Objects.requireNonNull(repository);
        this.clock = Objects.requireNonNull(clock);
    }

    public void process(CapsuleUnlockedEvent event) {
        CapsuleUnlockedEventValidator.validate(event);

        Notification notification = new Notification(
                event.recipientId(),
                event.eventId(),
                event.capsuleId(),
                event.senderId(),
                event.title(),
                event.eventType(),
                CapsuleUnlockedEventValidator.parseUtcInstant(
                        event.unlockDateTime(), "unlockDateTime"),
                CapsuleUnlockedEventValidator.parseUtcInstant(
                        event.unlockedAt(), "unlockedAt"),
                NOTIFICATION_MESSAGE,
                clock.instant());

        try {
            repository.save(notification);
        } catch (NotificationStorageException exception) {
            if (exception.reason()
                    != NotificationStorageException.Reason.DUPLICATE_ID) {
                throw exception;
            }
            // A duplicate means this event was already processed successfully.
        }
    }
}
