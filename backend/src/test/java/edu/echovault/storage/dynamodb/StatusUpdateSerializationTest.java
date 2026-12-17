package edu.echovault.storage.dynamodb;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.interceptor.Context;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.retries.StandardRetryStrategy;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.UpdateItemRequest;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises real marshalling with dummy credentials, aborting before network transmission. */
class StatusUpdateSerializationTest {
    private static final class Captured extends RuntimeException { }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void serializesConditionalUpdateOrMinimumFieldStrongRead(boolean reconcile) throws Exception {
        var body = new AtomicReference<String>();
        try (var client = DynamoDbClient.builder().region(Region.US_EAST_2)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("local-test", "local-test")))
                .overrideConfiguration(config -> config.retryStrategy(StandardRetryStrategy.builder().maxAttempts(1).build()).addExecutionInterceptor(new ExecutionInterceptor() {
                    @Override
                    public void beforeTransmission(Context.BeforeTransmission context, ExecutionAttributes attributes) {
                        if (reconcile && context.request() instanceof UpdateItemRequest) throw SdkClientException.create("synthetic timeout");
                        try {
                            body.set(new String(context.requestBody().orElseThrow().contentStreamProvider()
                                    .newStream().readAllBytes(), StandardCharsets.UTF_8));
                        } catch (java.io.IOException failure) { throw new AssertionError(failure); }
                        throw new Captured();
                    }
                })).build()) {
            var repository = new DynamoDbCapsuleRepository(client, "test-table");
            assertThrows(Captured.class, () -> repository.markScheduled("capsule-1"));
        }
        var json = new ObjectMapper().readTree(body.get());
        assertEquals("capsule-1", json.get("Key").get("capsuleId").get("S").asText());
        if (reconcile) {
            assertTrue(json.get("ConsistentRead").asBoolean());
            assertEquals("#id, #status", json.get("ProjectionExpression").asText());
            assertEquals(2, json.get("ExpressionAttributeNames").size());
        } else {
            assertEquals("SET #status = :locked", json.get("UpdateExpression").asText());
            assertEquals("attribute_exists(#id) AND #status = :pending", json.get("ConditionExpression").asText());
            assertEquals("LOCKED", json.get("ExpressionAttributeValues").get(":locked").get("S").asText());
            assertEquals("PENDING", json.get("ExpressionAttributeValues").get(":pending").get("S").asText());
            assertFalse(json.has("Item"));
        }
        assertFalse(body.get().contains("message"));
        assertFalse(body.get().contains("unlockDateTime"));
    }
}
