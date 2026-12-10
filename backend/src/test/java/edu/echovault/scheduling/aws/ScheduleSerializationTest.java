package edu.echovault.scheduling.aws;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.echovault.scheduling.ScheduleRequest;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.interceptor.Context;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.scheduler.SchedulerClient;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Real SDK marshalling, stopped before any network transmission using dummy credentials. */
class ScheduleSerializationTest {
    private static final class Captured extends RuntimeException { }

    @Test
    void serializesIdentifierOnlyInputAndExplicitSchedulerSettings() throws Exception {
        var body = new AtomicReference<String>();
        try (var client = SchedulerClient.builder().region(Region.US_EAST_2)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("local-test", "local-test")))
                .overrideConfiguration(config -> config.addExecutionInterceptor(new ExecutionInterceptor() {
                    @Override
                    public void beforeTransmission(Context.BeforeTransmission context, ExecutionAttributes attributes) {
                        try {
                            body.set(new String(context.requestBody().orElseThrow().contentStreamProvider()
                                    .newStream().readAllBytes(), StandardCharsets.UTF_8));
                        } catch (java.io.IOException failure) {
                            throw new AssertionError(failure);
                        }
                        throw new Captured();
                    }
                })).build()) {
            var service = new EventBridgeScheduleService(client,
                    Clock.fixed(Instant.parse("2027-01-01T00:00:00Z"), ZoneOffset.UTC), "echovault-dev",
                    "arn:aws:lambda:us-east-2:123456789012:function:unlock",
                    "arn:aws:iam::123456789012:role/scheduler-unlock");
            assertThrows(Captured.class, () -> service.schedule(new ScheduleRequest(
                    "550e8400-e29b-41d4-a716-446655440000", Instant.parse("2027-01-15T18:00:00.000000001Z"))));
        }
        var mapper = new ObjectMapper();
        var json = mapper.readTree(body.get());
        assertEquals("at(2027-01-15T18:01:00)", json.get("ScheduleExpression").asText());
        assertEquals("UTC", json.get("ScheduleExpressionTimezone").asText());
        assertEquals("ENABLED", json.get("State").asText());
        assertEquals("DELETE", json.get("ActionAfterCompletion").asText());
        assertEquals("OFF", json.get("FlexibleTimeWindow").get("Mode").asText());
        assertTrue(json.get("ClientToken").asText().matches("[a-f0-9]{64}"));
        var target = json.get("Target");
        assertEquals(3, target.get("RetryPolicy").get("MaximumRetryAttempts").asInt());
        assertEquals(300, target.get("RetryPolicy").get("MaximumEventAgeInSeconds").asInt());
        assertEquals(mapper.readTree("{\"schemaVersion\":1,\"capsuleId\":\"550e8400-e29b-41d4-a716-446655440000\"}"),
                mapper.readTree(target.get("Input").asText()));
    }
}
