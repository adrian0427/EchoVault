package edu.echovault.notification;

/** Normal return confirms queue acceptance only, never consumer persistence or delivery. */
@FunctionalInterface
public interface UnlockEventPublisher {
    void publish(UnlockNotificationEvent event);
}
