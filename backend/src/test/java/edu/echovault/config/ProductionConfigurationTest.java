package edu.echovault.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductionConfigurationTest {
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void missingTableFailsBeforeAnyClientCreation(String table) {
        assertThrows(IllegalStateException.class, () -> ProductionConfiguration.createService(
                Collections.singletonMap("CAPSULE_TABLE_NAME", table),
                () -> { throw new AssertionError("Client must not be constructed"); }));
    }

    @Test
    void wiresInjectedClientWithoutCallingAws() {
        var client = mock(DynamoDbClient.class);
        assertNotNull(ProductionConfiguration.createService(Map.of("CAPSULE_TABLE_NAME", "test-table"), () -> client));
        verifyNoInteractions(client);
    }
}
