package edu.echovault.storage.dynamodb;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.core.interceptor.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class PublicationConfirmationSerializationTest {
    static class Captured extends RuntimeException { }
    @Test void realSdkMarshalsOnlyPublicationFlagMutationBeforeNetwork() throws Exception {
        var body=new AtomicReference<String>();
        try(var client=DynamoDbClient.builder().region(Region.US_EAST_2)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("local-test","local-test")))
                .overrideConfiguration(config->config.addExecutionInterceptor(new ExecutionInterceptor(){
                    @Override public void beforeTransmission(Context.BeforeTransmission context,ExecutionAttributes attributes) {
                        try {body.set(new String(context.requestBody().orElseThrow().contentStreamProvider().newStream().readAllBytes(),StandardCharsets.UTF_8));}
                        catch(java.io.IOException error){throw new AssertionError(error);}throw new Captured();
                    }
                })).build()) {
            assertThrows(Captured.class,()->new DynamoDbCapsuleRepository(client,"test-table").confirmNotificationPublished(PublicationConfirmationTest.snapshot()));
        }
        var json=new ObjectMapper().readTree(body.get());assertEquals("SET #published = :true",json.get("UpdateExpression").asText());
        var values=json.get("ExpressionAttributeValues");assertTrue(values.get(":true").get("BOOL").asBoolean());assertFalse(values.get(":false").get("BOOL").asBoolean());
        assertEquals(PublicationConfirmationTest.snapshot().unlockedAt(),values.get(":actual").get("S").asText());assertFalse(body.get().contains("message"));assertFalse(json.has("Item"));
    }
}
