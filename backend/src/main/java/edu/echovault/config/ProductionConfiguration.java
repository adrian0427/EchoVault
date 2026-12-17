package edu.echovault.config;

import edu.echovault.service.CapsuleService;
import edu.echovault.notification.aws.SqsUnlockEventPublisher;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.SqsClientBuilder;
import edu.echovault.service.UnlockService;
import edu.echovault.service.CapsuleDetailService;
import edu.echovault.scheduling.aws.EventBridgeScheduleService;
import edu.echovault.storage.dynamodb.DynamoDbCapsuleRepository;
import edu.echovault.validation.CapsuleCreationValidator;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.retries.StandardRetryStrategy;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;
import software.amazon.awssdk.services.scheduler.SchedulerClient;
import software.amazon.awssdk.services.scheduler.SchedulerClientBuilder;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.function.Supplier;

/** Lazy warm-invocation composition; listing never constructs a Scheduler client. */
public final class ProductionConfiguration {
    private static UnlockService unlockService;
    private static CapsuleService service;
    private static CapsuleService listingService;
    private static CapsuleDetailService detailService;
    private static DynamoDbClient client;
    private static SchedulerClient scheduler;
    private static SqsClient sqs;

    private ProductionConfiguration() { }

    public static synchronized CapsuleService capsuleService() {
        if (service == null) {
            service = createService(System.getenv(), ProductionConfiguration::client,
                    ProductionConfiguration::scheduler, Clock.systemUTC());
        }
        return service;
    }

    public static synchronized CapsuleService listingService() {
        if (listingService == null) {
            listingService = createListingService(System.getenv(), ProductionConfiguration::client);
        }
        return listingService;
    }

    public static synchronized CapsuleDetailService detailService() {
        if (detailService == null) {
            detailService = createDetailService(System.getenv(), ProductionConfiguration::client, Clock.systemUTC());
        }
        return detailService;
    }

    public static synchronized UnlockService unlockService() {
        if (unlockService == null) unlockService = createPublishingUnlockService(System.getenv(),
                ProductionConfiguration::client, ProductionConfiguration::sqs, Clock.systemUTC());
        return unlockService;
    }

    static UnlockService createUnlockService(Map<String, String> environment, Supplier<DynamoDbClient> clients, Clock clock) {
        String tableName = required(environment, "CAPSULE_TABLE_NAME");
        return new UnlockService(new DynamoDbCapsuleRepository(clients.get(), tableName), clock);
    }

    /** Production publishing composition; required configuration fails before any client construction. */
    static UnlockService createPublishingUnlockService(Map<String, String> environment, Supplier<DynamoDbClient> clients,
                                                       Supplier<SqsClient> queues, Clock clock) {
        String tableName = required(environment, "CAPSULE_TABLE_NAME");
        String queueUrl = required(environment, "UNLOCK_EVENTS_QUEUE_URL");
        SqsUnlockEventPublisher.validateQueueUrl(queueUrl);
        return new UnlockService(new DynamoDbCapsuleRepository(clients.get(), tableName), clock,
                new SqsUnlockEventPublisher(queues.get(), queueUrl));
    }

    // Called under the synchronized service accessor and reused for warm invocations.
    private static SqsClient sqs() {
        if (sqs == null) sqs = sqsBuilder().build();
        return sqs;
    }

    static SqsClientBuilder sqsBuilder() {
        return SqsClient.builder().overrideConfiguration(sdkConfiguration());
    }

    static CapsuleDetailService createDetailService(Map<String, String> environment,
                                                    Supplier<DynamoDbClient> clients, Clock clock) {
        String tableName = required(environment, "CAPSULE_TABLE_NAME");
        return new CapsuleDetailService(new DynamoDbCapsuleRepository(clients.get(), tableName), clock);
    }

    // Called under the synchronized service accessors; clients survive warm invocations.
    private static DynamoDbClient client() {
        if (client == null) client = dynamoBuilder().build();
        return client;
    }

    private static SchedulerClient scheduler() {
        if (scheduler == null) scheduler = schedulerBuilder().build();
        return scheduler;
    }

    static DynamoDbClientBuilder dynamoBuilder() {
        return DynamoDbClient.builder().overrideConfiguration(sdkConfiguration());
    }

    static SchedulerClientBuilder schedulerBuilder() {
        return SchedulerClient.builder().overrideConfiguration(sdkConfiguration());
    }

    static ClientOverrideConfiguration sdkConfiguration() {
        return ClientOverrideConfiguration.builder().apiCallTimeout(Duration.ofSeconds(3))
                .apiCallAttemptTimeout(Duration.ofSeconds(1))
                .retryStrategy(StandardRetryStrategy.builder().maxAttempts(2).build()).build();
    }

    public static String allowedOrigin() {
        String origin = System.getenv("ALLOWED_FRONTEND_ORIGIN");
        return origin == null || origin.isBlank() ? "http://localhost:5173" : origin;
    }

    static CapsuleService createService(Map<String, String> environment, Supplier<DynamoDbClient> clients,
                                        Supplier<SchedulerClient> schedulers, Clock clock) {
        String tableName = required(environment, "CAPSULE_TABLE_NAME");
        String group = required(environment, "SCHEDULE_GROUP_NAME");
        String target = required(environment, "UNLOCK_LAMBDA_ARN");
        String role = required(environment, "SCHEDULER_ROLE_ARN");
        EventBridgeScheduleService.validateConfiguration(group, target, role);
        return new CapsuleService(new DynamoDbCapsuleRepository(clients.get(), tableName),
                new CapsuleCreationValidator(clock), clock,
                new EventBridgeScheduleService(schedulers.get(), clock, group, target, role));
    }

    static CapsuleService createListingService(Map<String, String> environment, Supplier<DynamoDbClient> clients) {
        String tableName = required(environment, "CAPSULE_TABLE_NAME");
        String indexName = required(environment, "RECIPIENT_INDEX_NAME");
        return CapsuleService.metadataOnly(new DynamoDbCapsuleRepository(clients.get(), tableName, indexName), Clock.systemUTC());
    }

    private static String required(Map<String, String> environment, String name) {
        String value = environment.get(name);
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " is required");
        return value;
    }
}
