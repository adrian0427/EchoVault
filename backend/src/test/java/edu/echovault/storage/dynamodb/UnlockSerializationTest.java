package edu.echovault.storage.dynamodb;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.echovault.storage.StoredUnlockCapsule;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.core.interceptor.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

/** Real SDK marshalling; interceptor aborts before any network transmission. */
class UnlockSerializationTest {
    private static class Captured extends RuntimeException { }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void serializesStrongProjectionAndAtomicUnlock(boolean update) throws Exception {
        var body=new AtomicReference<String>();
        try(var client=DynamoDbClient.builder().region(Region.US_EAST_2)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("local-test","local-test")))
                .overrideConfiguration(config->config.addExecutionInterceptor(new ExecutionInterceptor(){
                    @Override public void beforeTransmission(Context.BeforeTransmission context,ExecutionAttributes attributes) {
                        try {body.set(new String(context.requestBody().orElseThrow().contentStreamProvider().newStream().readAllBytes(),StandardCharsets.UTF_8));}
                        catch(java.io.IOException error){throw new AssertionError(error);}throw new Captured();
                    }
                })).build()) {
            var repository=new DynamoDbCapsuleRepository(client,"test-table");
            assertThrows(Captured.class,()->{if(update)repository.unlock(new StoredUnlockCapsule("capsule-1","user1","user2","Title",
                    "2030-01-01T00:00:00Z","2030-01-01T01:00:00Z","LOCKED",null,null),Instant.parse("2030-01-01T01:00:00Z"));
                else repository.findUnlockById("capsule-1");});
        }
        var json=new ObjectMapper().readTree(body.get());assertEquals("test-table",json.get("TableName").asText());
        assertEquals("capsule-1",json.get("Key").get("capsuleId").get("S").asText());assertFalse(body.get().contains("message"));
        if(update) {
            assertEquals("SET #status = :unlocked, #actual = :actual, #published = :false",json.get("UpdateExpression").asText());
            assertFalse(json.get("ExpressionAttributeValues").get(":false").get("BOOL").asBoolean());
            assertEquals("2030-01-01T01:00:00.000000000Z",json.get("ExpressionAttributeValues").get(":actual").get("S").asText());
            assertTrue(json.get("ConditionExpression").asText().contains("attribute_not_exists(#actual)"));assertFalse(json.has("Item"));
        } else {assertTrue(json.get("ConsistentRead").asBoolean());assertEquals(9,json.get("ExpressionAttributeNames").size());assertFalse(json.has("IndexName"));}
    }
}
