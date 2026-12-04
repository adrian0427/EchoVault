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

    private ProductionConfiguration() { }

    public static synchronized CapsuleService capsuleService() {
        if (service == null) {
            service = createService(System.getenv(), () -> DynamoDbClient.builder().build());
        }
        return service;
    }

    public static String allowedOrigin() {
        String origin = System.getenv("ALLOWED_FRONTEND_ORIGIN");
        return origin == null || origin.isBlank() ? "http://localhost:5173" : origin;
    }

    static CapsuleService createService(Map<String, String> environment, Supplier<DynamoDbClient> clients) {
        String tableName = environment.get("CAPSULE_TABLE_NAME");
        if (tableName == null || tableName.isBlank()) {
            throw new IllegalStateException("Capsule storage configuration is missing");
        }
        Clock clock = Clock.systemUTC();
        return new CapsuleService(new DynamoDbCapsuleRepository(clients.get(), tableName),
                new CapsuleCreationValidator(clock), clock);
    }
}
