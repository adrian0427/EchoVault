package edu.echovault.storage.dynamodb;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.interceptor.Context;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises real SDK marshalling; interception stops execution before any network transmission. */
class DynamoDbQuerySerializationTest {
    private static final class Captured extends RuntimeException { }

    @Test
    void firstRepositoryQueryOmitsStartingKeyOnTheWire() throws Exception {
        var body = new AtomicReference<String>();
        try (var client = client(body)) {
            var repository = new DynamoDbCapsuleRepository(client, "capsules-test", "recipientId-index");
            assertThrows(Captured.class, () -> repository.findMetadataByRecipient("user1"));
        }
        var json = new ObjectMapper().readTree(body.get());
        assertFalse(json.has("ExclusiveStartKey"));
        assertEquals("recipientId-index", json.get("IndexName").asText());
        assertFalse(json.get("ConsistentRead").asBoolean());
        assertTrue(json.get("ScanIndexForward").asBoolean());
        assertEquals("#id, #title, #sender, #unlock, #status, #recipient", json.get("ProjectionExpression").asText());
    }

    @Test
    void explicitlyEmptyStartingKeySerializesAsInvalidEmptyObject() throws Exception {
        var body = new AtomicReference<String>();
        try (var client = client(body)) {
            assertThrows(Captured.class, () -> client.query(QueryRequest.builder()
                    .tableName("capsules-test").exclusiveStartKey(Map.of()).build()));
        }
        assertEquals("{}", new ObjectMapper().readTree(body.get()).get("ExclusiveStartKey").toString());
    }

    private DynamoDbClient client(AtomicReference<String> body) {
        return DynamoDbClient.builder().region(Region.US_EAST_2)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("local-test", "local-test")))
                .overrideConfiguration(config -> config.addExecutionInterceptor(new ExecutionInterceptor() {
                    @Override
                    public void beforeTransmission(Context.BeforeTransmission context, ExecutionAttributes attributes) {
                        try {
                            body.set(new String(context.requestBody().orElseThrow().contentStreamProvider()
                                    .newStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
                        } catch (java.io.IOException exception) {
                            throw new AssertionError(exception);
                        }
                        throw new Captured();
                    }
                })).build();
    }
}
