package edu.echovault.service;

import edu.echovault.model.Notification;
import edu.echovault.storage.NotificationRepository;

import java.util.List;
import java.util.Objects;

/** Notification retrieval workflows independent of AWS and HTTP. */
public final class NotificationQueryService {
    private final NotificationRepository repository;

    public NotificationQueryService(NotificationRepository repository) {
        this.repository = Objects.requireNonNull(repository);
    }

    public List<Notification> findByRecipient(String recipientId) {
        if (!"user1".equals(recipientId) && !"user2".equals(recipientId)) {
            throw new IllegalArgumentException("Invalid notification recipient.");
        }

        return repository.findByRecipient(recipientId);
    }
}
