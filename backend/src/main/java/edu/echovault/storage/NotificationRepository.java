package edu.echovault.storage;

import edu.echovault.model.Notification;

import java.util.List;

/** Storage operations for recipient notifications. */
public interface NotificationRepository {

    /** Saves a notification, rejecting duplicate notification IDs for a recipient. */
    void save(Notification notification);

    /** Returns all notifications for a recipient, newest first. */
    List<Notification> findByRecipient(String recipientId);
}
