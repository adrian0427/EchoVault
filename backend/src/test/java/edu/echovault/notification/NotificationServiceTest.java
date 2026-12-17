package edu.echovault.notification;

import edu.echovault.model.Notification;
import edu.echovault.storage.NotificationRepository;
import edu.echovault.storage.NotificationStorageException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class NotificationServiceTest {
    private static final Instant NOW =
            Instant.parse("2030-01-01T12:00:00.123456789Z");

    private final NotificationRepository repository =
            mock(NotificationRepository.class);

    private final NotificationService service =
            new NotificationService(repository, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void createsAndPersistsNotificationFromUnlockEvent() {
        service.process(event());

        var capture = ArgumentCaptor.forClass(Notification.class);
        verify(repository).save(capture.capture());

        Notification notification = capture.getValue();

        assertEquals("user2", notification.recipientId());
        assertEquals("capsule-unlocked:550e8400-e29b-41d4-a716-446655440000", notification.notificationId());
        assertEquals("550e8400-e29b-41d4-a716-446655440000", notification.capsuleId());
        assertEquals("user1", notification.senderId());
        assertEquals("Graduation Letter", notification.title());
        assertEquals("CAPSULE_UNLOCKED", notification.eventType());
        assertEquals(Instant.parse("2027-06-15T18:00:00Z"),
                notification.unlockDateTime());
        assertEquals(Instant.parse("2027-06-15T18:00:02Z"),
                notification.unlockedAt());
        assertEquals("Your time capsule is ready to open.", notification.message());
        assertEquals(NOW, notification.createdAt());

        verifyNoMoreInteractions(repository);
    }

    @Test
    void treatsDuplicateNotificationAsSuccessfulProcessing() {
        doThrow(new NotificationStorageException(
                NotificationStorageException.Reason.DUPLICATE_ID,
                "Duplicate notification"))
                .when(repository).save(any(Notification.class));

        assertDoesNotThrow(() -> service.process(event()));

        verify(repository).save(any(Notification.class));
        verifyNoMoreInteractions(repository);
    }

    @Test
    void propagatesNonDuplicateStorageFailure() {
        var failure = new NotificationStorageException(
                NotificationStorageException.Reason.DEPENDENCY_FAILURE,
                "Storage failed");

        doThrow(failure).when(repository).save(any(Notification.class));

        assertSame(failure, assertThrows(NotificationStorageException.class,
                () -> service.process(event())));

        verify(repository).save(any(Notification.class));
        verifyNoMoreInteractions(repository);
    }

    @Test
    void invalidEventNeverReachesPersistence() {
        var invalid = new CapsuleUnlockedEvent(
                1, "wrong-id", "CAPSULE_UNLOCKED", "550e8400-e29b-41d4-a716-446655440000",
                "user2", "user1", "Title",
                "2027-06-15T18:00:00Z", "2027-06-15T18:00:02Z");

        assertThrows(IllegalArgumentException.class,
                () -> service.process(invalid));

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsNullRepository() {
        assertThrows(NullPointerException.class,
                () -> new NotificationService(null, Clock.systemUTC()));
    }

    @Test
    void rejectsNullClock() {
        assertThrows(NullPointerException.class,
                () -> new NotificationService(repository, null));
    }

    private static CapsuleUnlockedEvent event() {
        return new CapsuleUnlockedEvent(
                1,
                "capsule-unlocked:550e8400-e29b-41d4-a716-446655440000",
                "CAPSULE_UNLOCKED",
                "550e8400-e29b-41d4-a716-446655440000",
                "user2",
                "user1",
                "Graduation Letter",
                "2027-06-15T18:00:00Z",
                "2027-06-15T18:00:02Z");
    }
}
