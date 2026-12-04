package edu.echovault.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.QueryRequest;
import software.amazon.awssdk.services.dynamodb.model.QueryResponse;
import org.mockito.ArgumentCaptor;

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

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void missingListingIndexFailsBeforeAnyClientCreation(String index) {
        var environment = new java.util.HashMap<String, String>();
        environment.put("CAPSULE_TABLE_NAME", "test-table");
        environment.put("RECIPIENT_INDEX_NAME", index);
        assertThrows(IllegalStateException.class, () -> ProductionConfiguration.createListingService(environment,
                () -> { throw new AssertionError("Client must not be constructed"); }));
    }

    @Test
    void missingListingTableFailsBeforeAnyClientCreation() {
        assertThrows(IllegalStateException.class, () -> ProductionConfiguration.createListingService(
                Map.of("RECIPIENT_INDEX_NAME", "custom-index"),
                () -> { throw new AssertionError("Client must not be constructed"); }));
    }

    @Test
    void missingListingConfigurationDoesNotPreventCreationWiring() {
        var client = mock(DynamoDbClient.class);
        assertNotNull(ProductionConfiguration.createService(
                Map.of("CAPSULE_TABLE_NAME", "test-table", "RECIPIENT_INDEX_NAME", " "), () -> client));
        verifyNoInteractions(client);
    }

    @Test
    void passesConfiguredTableAndIndexToListingRepository() {
        var client = mock(DynamoDbClient.class);
        when(client.query(any(QueryRequest.class))).thenReturn(QueryResponse.builder().build());
        var service = ProductionConfiguration.createListingService(
                Map.of("CAPSULE_TABLE_NAME", "custom-table", "RECIPIENT_INDEX_NAME", "custom-index"), () -> client);
        verifyNoInteractions(client);
        assertTrue(service.findMetadataByRecipient("user2").isEmpty());
        var capture = ArgumentCaptor.forClass(QueryRequest.class);
        verify(client).query(capture.capture());
        assertEquals("custom-table", capture.getValue().tableName());
        assertEquals("custom-index", capture.getValue().indexName());
    }
}
