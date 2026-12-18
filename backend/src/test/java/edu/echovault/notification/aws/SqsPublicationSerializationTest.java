package edu.echovault.notification.aws;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.*;
import software.amazon.awssdk.core.interceptor.*;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class SqsPublicationSerializationTest {
    static class Captured extends RuntimeException { }
    @Test void realSdkSerializesStandardQueueRequestBeforeNetwork() throws Exception {
        var body=new AtomicReference<String>();
        try(var client=SqsClient.builder().region(Region.US_EAST_2)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("local-test","local-test")))
                .overrideConfiguration(config->config.addExecutionInterceptor(new ExecutionInterceptor(){
                    @Override public void beforeTransmission(Context.BeforeTransmission context,ExecutionAttributes attributes) {
                        try {body.set(new String(context.requestBody().orElseThrow().contentStreamProvider().newStream().readAllBytes(),StandardCharsets.UTF_8));}
                        catch(java.io.IOException error){throw new AssertionError(error);}throw new Captured();
                    }
                })).build()) {
            assertThrows(Captured.class,()->new SqsUnlockEventPublisher(client,SqsUnlockEventPublisherTest.URL).publish(SqsUnlockEventPublisherTest.event()));
        }
        var mapper=new ObjectMapper();var json=mapper.readTree(body.get());assertEquals(SqsUnlockEventPublisherTest.URL,json.get("QueueUrl").asText());
        assertEquals(mapper.valueToTree(SqsUnlockEventPublisherTest.event()),mapper.readTree(json.get("MessageBody").asText()));
        assertFalse(json.has("MessageGroupId"));assertFalse(json.has("MessageDeduplicationId"));assertFalse(body.get().contains("PRIVATE_MESSAGE_SENTINEL"));
    }
}
