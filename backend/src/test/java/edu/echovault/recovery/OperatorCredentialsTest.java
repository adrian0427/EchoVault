package edu.echovault.recovery;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class OperatorCredentialsTest {
    @Test void usesSyntheticCliSessionResponseWithoutAnyAwsInvocation() {
        var provider = OperatorCredentials.parse("{\"Version\":1,\"AccessKeyId\":\"synthetic-key\",\"SecretAccessKey\":\"synthetic-secret\",\"SessionToken\":\"synthetic-token\",\"Expiration\":\"2099-01-01T00:00:00Z\"}".getBytes(StandardCharsets.UTF_8));
        assertEquals("synthetic-key", provider.resolveCredentials().accessKeyId());
        assertInstanceOf(software.amazon.awssdk.auth.credentials.AwsSessionCredentials.class, provider.resolveCredentials());
    }
    @ParameterizedTest @ValueSource(strings={"{}", "null", "PRIVATE_MESSAGE_SENTINEL", "{\"Version\":1,\"AccessKeyId\":\"PRIVATE_MESSAGE_SENTINEL\"}",
            "{\"Version\":1,\"AccessKeyId\":\"synthetic\",\"SecretAccessKey\":\"PRIVATE_MESSAGE_SENTINEL\",\"Expiration\":\"2000-01-01T00:00:00Z\"}"})
    void failedCredentialResponsesAreSanitized(String body) {
        var failure = assertThrows(IllegalStateException.class, () -> OperatorCredentials.parse(body.getBytes(StandardCharsets.UTF_8)));
        assertEquals("Operator authentication unavailable.", failure.getMessage()); assertNull(failure.getCause());
    }
}
