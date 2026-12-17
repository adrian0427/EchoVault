package edu.echovault.config;

import edu.echovault.storage.NotificationRepository;
import edu.echovault.storage.dynamodb.DynamoDbNotificationRepository;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

/** Lazy production configuration for notification storage. */
public final class NotificationConfiguration {
    private static NotificationRepository repository;
    private static DynamoDbClient client;

    private NotificationConfiguration() { }

    public static synchronized NotificationRepository notificationRepository() {
        if (repository == null) {
            String tableName = System.getenv("NOTIFICATIONS_TABLE_NAME");
            if (tableName == null || tableName.isBlank()) {
                throw new IllegalStateException(
                        "Notification storage configuration is missing");
            }

            if (client == null) {
                client = ProductionConfiguration.dynamoBuilder().build();
            }

            repository = new DynamoDbNotificationRepository(client, tableName);
        }

        return repository;
    }
}
