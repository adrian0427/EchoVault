package edu.echovault.recovery;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.echovault.notification.PublicationException;
import edu.echovault.notification.aws.SqsUnlockEventPublisher;
import edu.echovault.service.CapsuleDetailService;
import edu.echovault.service.UnlockException;
import edu.echovault.service.UnlockService;
import edu.echovault.storage.dynamodb.DynamoDbCapsuleRepository;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.retries.StandardRetryStrategy;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ScanRequest;
import software.amazon.awssdk.services.sqs.SqsClient;

import java.io.PrintStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** #90/#73: operator-only bounded discovery and publication retry. No Lambda or private-content access. */
public final class NotificationRecoveryCommand {
    private static final ObjectMapper JSON = new ObjectMapper();
    private NotificationRecoveryCommand() { }

    record Options(String table, String queueUrl, String profile, String region, int maxPages,
                   int pageSize, int maxCandidates, String startAfter, String capsuleId, boolean execute) {
        static Options parse(String[] args) {
            var values = new HashMap<String, String>();
            boolean execute = false;
            var allowed = Set.of("--table", "--queue-url", "--profile", "--region", "--max-pages",
                    "--page-size", "--max-candidates", "--start-after", "--capsule-id", "--confirm");
            for (int i = 0; i < args.length; i++) {
                if ("--execute".equals(args[i])) {
                    if (execute) throw new IllegalArgumentException();
                    execute = true;
                } else {
                    String key = args[i];
                    if (!allowed.contains(key) || i + 1 == args.length || values.containsKey(key))
                        throw new IllegalArgumentException();
                    values.put(key, args[++i]);
                }
            }
            String table = values.getOrDefault("--table", "");
            if (!table.matches("[A-Za-z0-9_.-]{3,255}")) throw new IllegalArgumentException();
            String profile = values.getOrDefault("--profile", "echovault");
            String region = values.getOrDefault("--region", "us-east-2");
            if (!profile.matches("[A-Za-z0-9_.-]{1,128}") || !region.matches("[a-z]{2}(?:-[a-z]+)+-[0-9]+"))
                throw new IllegalArgumentException();
            if (execute != "RETRY_PUBLICATIONS".equals(values.get("--confirm"))
                    || (!execute && values.containsKey("--confirm"))) throw new IllegalArgumentException();
            String queue = values.get("--queue-url");
            if (execute || queue != null) SqsUnlockEventPublisher.validateQueueUrl(queue);
            String start = values.get("--start-after"), id = values.get("--capsule-id");
            if (start != null) CapsuleDetailService.validateCapsuleId(start);
            if (id != null) CapsuleDetailService.validateCapsuleId(id);
            if (start != null && id != null) throw new IllegalArgumentException();
            return new Options(table, queue, profile, region, bounded(values, "--max-pages", 5, 20),
                    bounded(values, "--page-size", 25, 100), bounded(values, "--max-candidates", 10, 50),
                    start, id, execute);
        }
        private static int bounded(Map<String, String> values, String key, int fallback, int maximum) {
            int number = Integer.parseInt(values.getOrDefault(key, String.valueOf(fallback)));
            if (number < 1 || number > maximum) throw new IllegalArgumentException();
            return number;
        }
    }

    public static void main(String[] args) {
        if (args.length == 1 && "--help".equals(args[0])) {
            System.out.println("Usage: --table NAME [--profile echovault] [--region us-east-2]"
                    + " [--max-pages 5] [--page-size 25] [--max-candidates 10]"
                    + " [--start-after UUID | --capsule-id UUID]"
                    + " [--queue-url URL --execute --confirm RETRY_PUBLICATIONS]. Default: report only.");
            return;
        }
        int result;
        try {
            Options options = Options.parse(args); // Validate before constructing any AWS clients.
            var configuration = ClientOverrideConfiguration.builder()
                    .apiCallTimeout(Duration.ofSeconds(5)).apiCallAttemptTimeout(Duration.ofSeconds(3))
                    .retryStrategy(StandardRetryStrategy.builder().maxAttempts(1).build()).build();
            var credentials = OperatorCredentials.load(options.profile(), options.region());
            try (var dynamo = DynamoDbClient.builder().credentialsProvider(credentials)
                         .region(Region.of(options.region())).overrideConfiguration(configuration).build()) {
                var repository = new DynamoDbCapsuleRepository(dynamo, options.table());
                if (options.execute()) {
                    try (var queue = SqsClient.builder().credentialsProvider(credentials)
                            .region(Region.of(options.region())).overrideConfiguration(configuration).build()) {
                        result = run(options, dynamo, new UnlockService(repository, Clock.systemUTC(),
                                new SqsUnlockEventPublisher(queue, options.queueUrl())), System.out);
                    }
                } else {
                    result = run(options, dynamo, new UnlockService(repository, Clock.systemUTC()), System.out);
                }
            }
        } catch (RuntimeException failure) {
            emit(System.out, Map.of("event", "recovery_stopped", "category", "CONFIGURATION_OR_DEPENDENCY_FAILURE"));
            result = 1; // Never dump raw SDK/configuration exception text, stack traces or records.
        }
        if (result != 0) System.exit(result);
    }

    interface Workflow {
        UnlockService.RecoveryState publicationRecoveryState(String id);
        UnlockService.Result recoverPublication(String id);
    }

    static int run(Options options, DynamoDbClient dynamo, UnlockService service, PrintStream output) {
        return run(options, dynamo, new Workflow() {
            public UnlockService.RecoveryState publicationRecoveryState(String id) { return service.publicationRecoveryState(id); }
            public UnlockService.Result recoverPublication(String id) { return service.recoverPublication(id); }
        }, output);
    }

    static int run(Options options, DynamoDbClient dynamo, Workflow service, PrintStream output) {
        var ids = new LinkedHashSet<String>();
        int pages = 0, inspected = 0;
        Map<String, AttributeValue> cursor = options.startAfter() == null ? Map.of()
                : Map.of("capsuleId", AttributeValue.fromS(options.startAfter()));
        try {
            if (options.capsuleId() != null) ids.add(options.capsuleId());
            else do {
                // Limit counts evaluated items, not matching results. Projection never includes a message.
                var request = ScanRequest.builder().tableName(options.table()).consistentRead(true)
                        .projectionExpression("#id").filterExpression("#status = :unlocked AND #published = :false")
                        .expressionAttributeNames(Map.of("#id", "capsuleId", "#status", "status", "#published", "notificationPublished"))
                        .expressionAttributeValues(Map.of(":unlocked", AttributeValue.fromS("UNLOCKED"), ":false", AttributeValue.fromBool(false)))
                        .limit(Math.min(options.pageSize(), options.maxCandidates() - inspected));
                // An explicit empty map serializes as {}, which DynamoDB rejects. Omit the key on the first page.
                if (!cursor.isEmpty()) request.exclusiveStartKey(cursor);
                var page = dynamo.scan(request.build());
                pages++;
                for (var item : page.items()) {
                    inspected++;
                    String id = item.containsKey("capsuleId") ? item.get("capsuleId").s() : null;
                    CapsuleDetailService.validateCapsuleId(id);
                    ids.add(id);
                }
                cursor = page.lastEvaluatedKey();
                // Do not silently restart or accept malformed cursors from an unexpected schema.
                if (!cursor.isEmpty()) {
                    if (cursor.size() != 1 || !cursor.containsKey("capsuleId")) throw new IllegalStateException();
                    CapsuleDetailService.validateCapsuleId(cursor.get("capsuleId").s());
                }
            } while (!cursor.isEmpty() && pages < options.maxPages() && inspected < options.maxCandidates());
        } catch (RuntimeException failure) {
            emit(output, Map.of("event", "recovery_discovery_failed", "category", "DISCOVERY_UNCONFIRMED"));
            return 1; // Discovery failure means no publication attempts, not an empty result.
        }
        var summary = new LinkedHashMap<String, Object>();
        summary.put("event", "recovery_discovery"); summary.put("mode", options.execute() ? "EXECUTE" : "REPORT_ONLY");
        summary.put("pages", pages); summary.put("candidates", ids.size()); summary.put("truncated", !cursor.isEmpty());
        if (!cursor.isEmpty()) summary.put("nextStartAfter", cursor.get("capsuleId").s());
        emit(output, summary);
        int failures = 0;
        for (String id : ids) {
            try {
                // Every candidate is strongly re-read and fully validated; scan results are not authority.
                var state = service.publicationRecoveryState(id);
                String outcome = state.name();
                if (options.execute() && state == UnlockService.RecoveryState.ELIGIBLE) {
                    // Recovery re-reads again and has no code path to repository.unlock.
                    var result = service.recoverPublication(id);
                    outcome = result.outcome() == UnlockService.Outcome.ALREADY_UNLOCKED
                            && Boolean.TRUE.equals(result.notificationPublished()) ? "PUBLICATION_CONFIRMED"
                            : "SKIPPED_STATE_CHANGED";
                }
                emit(output, Map.of("event", "recovery_candidate", "capsuleId", id,
                        "outcome", outcome, "consumption", "NOT_CHECKED"));
            } catch (RuntimeException failure) {
                failures++;
                String category = failure instanceof PublicationException known ? known.reason().name()
                        : failure instanceof UnlockException known ? known.reason().name() : "DEPENDENCY_FAILURE";
                emit(output, Map.of("event", "recovery_candidate_failed", "capsuleId", id,
                        "category", category, "outcome", "UNCONFIRMED_REVIEW_REQUIRED"));
            }
        }
        return failures == 0 ? 0 : 1;
    }

    private static void emit(PrintStream output, Map<String, Object> fields) {
        var log = JSON.valueToTree(fields);
        ((com.fasterxml.jackson.databind.node.ObjectNode) log).put("timestamp", Instant.now().toString());
        output.println(log);
    }
}
