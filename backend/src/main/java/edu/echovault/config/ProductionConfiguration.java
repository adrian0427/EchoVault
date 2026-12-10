package edu.echovault.config;

import edu.echovault.service.CapsuleService;
import edu.echovault.storage.dynamodb.DynamoDbCapsuleRepository;
import edu.echovault.validation.CapsuleCreationValidator;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.Clock;
import java.util.Map;
import java.util.function.Supplier;

/** Lazy production-only composition; no SDK client exists merely from loading this class. */
public final class ProductionConfiguration {
    private static CapsuleService service;
    private static CapsuleService listingService;
    private static DynamoDbClient client;

    private ProductionConfiguration() { }

    public static synchronized CapsuleService capsuleService() {
        if (service == null) {
            service = createService(System.getenv(), ProductionConfiguration::client);
        }
        return service;
    }

    public static synchronized CapsuleService listingService() {
        if (listingService == null) {
            listingService = createListingService(System.getenv(), ProductionConfiguration::client);
        }
        return listingService;
    }

    // Called under the synchronized service accessors; one client per warm JVM.
    private static DynamoDbClient client() {
        if (client == null) client = DynamoDbClient.builder().build();
        return client;
    }

    public static String allowedOrigin() {
        String origin = System.getenv("ALLOWED_FRONTEND_ORIGIN");
        return origin == null || origin.isBlank() ? "http://localhost:5173" : origin;
    }

    static CapsuleService createService(Map<String, String> environment, Supplier<DynamoDbClient> clients) {
        String tableName = required(environment, "CAPSULE_TABLE_NAME");
        return compose(new DynamoDbCapsuleRepository(clients.get(), tableName));
    }

    static CapsuleService createListingService(Map<String, String> environment, Supplier<DynamoDbClient> clients) {
        String tableName = required(environment, "CAPSULE_TABLE_NAME");
        String indexName = required(environment, "RECIPIENT_INDEX_NAME");
        return compose(new DynamoDbCapsuleRepository(clients.get(), tableName, indexName));
    }

    private static CapsuleService compose(DynamoDbCapsuleRepository repository) {
        Clock clock = Clock.systemUTC();
        return CapsuleService.legacyUnscheduled(repository, new CapsuleCreationValidator(clock), clock);
    }

    private static String required(Map<String, String> environment, String name) {
        String value = environment.get(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Capsule storage configuration is missing");
        }
        return value;
    }
}
