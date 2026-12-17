package edu.echovault.service;

import edu.echovault.model.Notification;
import edu.echovault.storage.NotificationRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationQueryServiceTest {
    private final NotificationRepository repository = mock(NotificationRepository.class);
    private final NotificationQueryService service = new NotificationQueryService(repository);

    @Test
    void returnsNotificationsForUser1() {
        var notification = notification("user1");
        when(repository.findByRecipient("user1")).thenReturn(List.of(notification));

        var result = service.findByRecipient("user1");

        assertEquals(List.of(notification), result);
        verify(repository).findByRecipient("user1");
        verifyNoMoreInteractions(repository);
    }

    @Test
    void returnsNotificationsForUser2() {
        var notification = notification("user2");
        when(repository.findByRecipient("user2")).thenReturn(List.of(notification));

        var result = service.findByRecipient("user2");

        assertEquals(List.of(notification), result);
        verify(repository).findByRecipient("user2");
        verifyNoMoreInteractions(repository);
    }

    @Test
    void returnsEmptyListWhenRecipientHasNoNotifications() {
        when(repository.findByRecipient("user1")).thenReturn(List.of());

        var result = service.findByRecipient("user1");

        assertTrue(result.isEmpty());
        verify(repository).findByRecipient("user1");
    }

    @Test
    void rejectsInvalidRecipientWithoutQueryingRepository() {
        assertThrows(IllegalArgumentException.class,
                () -> service.findByRecipient("user3"));

        verifyNoInteractions(repository);
    }

    @Test
    void rejectsNullRecipientWithoutQueryingRepository() {
        assertThrows(IllegalArgumentException.class,
                () -> service.findByRecipient(null));

        verifyNoInteractions(repository);
    }

    private static Notification notification(String recipientId) {
        Instant now = Instant.parse("2030-01-01T12:00:00Z");

        return new Notification(
                recipientId,
                "capsule-unlocked:capsule-123",
                "capsule-123",
                "user1",
                "Graduation Letter",
                "CAPSULE_UNLOCKED",
                now,
                now,
                "Your time capsule is ready to open.",
                now
        );
    }
}
