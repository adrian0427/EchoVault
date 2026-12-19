package edu.echovault.recovery;

import edu.echovault.service.UnlockService;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.core.client.config.SdkClientConfiguration;
import software.amazon.awssdk.core.client.config.SdkClientOption;
import software.amazon.awssdk.protocols.json.AwsJsonProtocol;
import software.amazon.awssdk.protocols.json.AwsJsonProtocolFactory;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.ScanRequest;
import software.amazon.awssdk.services.dynamodb.model.ScanResponse;
import software.amazon.awssdk.services.dynamodb.transform.ScanRequestMarshaller;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URI;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Regression tests for the live DynamoDB discovery defect: the initial Scan supplied an explicit
 * empty exclusiveStartKey, which serializes as {} and DynamoDB rejects. The fix omits the key on
 * the first page and supplies it only for a non-empty continuation cursor, mirroring the existing
 * {@code DynamoDbCapsuleRepository.findMetadataByRecipient} pattern. These assert at the request
 * presence level and at the JSON serialization level, not only through a mocked successful Scan.
 */
class NotificationRecoveryScanKeyTest {
    static final String ID = "550e8400-e29b-41d4-a716-446655440000";
    static final String NEXT = "550e8400-e29b-41d4-a716-446655440002";
    static final String START = "550e8400-e29b-41d4-a716-446655440001";

    final DynamoDbClient dynamo = mock(DynamoDbClient.class);
    final NotificationRecoveryCommand.Workflow service = mock(NotificationRecoveryCommand.Workflow.class);
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    final PrintStream output = new PrintStream(bytes);

    static Map<String, AttributeValue> key(String id) { return Map.of("capsuleId", AttributeValue.fromS(id)); }

    static ScanResponse page(String id, String next) {
        return ScanResponse.builder().items(id == null ? List.of() : List.of(key(id)))
                .lastEvaluatedKey(next == null ? Map.of() : key(next)).build();
    }

    NotificationRecoveryCommand.Options defaultOptions() {
        return NotificationRecoveryCommand.Options.parse(new String[]{"--table", "capsules-dev"});
    }

    private static String marshalBody(ScanRequest request) throws Exception {
        var configuration = SdkClientConfiguration.builder()
                .option(SdkClientOption.ENDPOINT, URI.create("https://dynamodb.us-east-2.amazonaws.com"))
                .build();
        var factory = AwsJsonProtocolFactory.builder()
                .protocol(AwsJsonProtocol.AWS_JSON).protocolVersion("1.0")
                .clientConfiguration(configuration).build();
        var marshalled = new ScanRequestMarshaller(factory).marshall(request);
        return new String(marshalled.contentStreamProvider().orElseThrow().newStream().readAllBytes());
    }

    @Test void defaultDiscoveryOmitsInitialExclusiveStartKey() {
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(ID, null));
        when(service.publicationRecoveryState(ID)).thenReturn(UnlockService.RecoveryState.ELIGIBLE);
        assertEquals(0, NotificationRecoveryCommand.run(defaultOptions(), dynamo, service, output));
        var capture = org.mockito.ArgumentCaptor.forClass(ScanRequest.class);
        verify(dynamo, times(1)).scan(capture.capture());
        // The original defect set an explicit empty map; hasExclusiveStartKey() would then be true.
        assertFalse(capture.getValue().hasExclusiveStartKey(),
                "First-page Scan must not set an exclusiveStartKey");
    }

    @Test void startAfterSuppliesTheExpectedNonEmptyInitialKey() {
        var options = NotificationRecoveryCommand.Options.parse(
                new String[]{"--table", "capsules-dev", "--start-after", START});
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(ID, null));
        when(service.publicationRecoveryState(ID)).thenReturn(UnlockService.RecoveryState.ELIGIBLE);
        assertEquals(0, NotificationRecoveryCommand.run(options, dynamo, service, output));
        var capture = org.mockito.ArgumentCaptor.forClass(ScanRequest.class);
        verify(dynamo).scan(capture.capture());
        assertTrue(capture.getValue().hasExclusiveStartKey());
        assertEquals(key(START), capture.getValue().exclusiveStartKey());
    }

    @Test void subsequentPageUsesPreviousResponseContinuationKey() {
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(ID, NEXT), page(START, null));
        when(service.publicationRecoveryState(any())).thenReturn(UnlockService.RecoveryState.ELIGIBLE);
        assertEquals(0, NotificationRecoveryCommand.run(defaultOptions(), dynamo, service, output));
        var capture = org.mockito.ArgumentCaptor.forClass(ScanRequest.class);
        verify(dynamo, times(2)).scan(capture.capture());
        var requests = capture.getAllValues();
        assertFalse(requests.get(0).hasExclusiveStartKey(), "First page omits the key");
        assertTrue(requests.get(1).hasExclusiveStartKey(), "Second page uses the continuation key");
        assertEquals(key(NEXT), requests.get(1).exclusiveStartKey());
    }

    @Test void emptyContinuationKeyTerminatesPaginationAfterOnePage() {
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(ID, null));
        when(service.publicationRecoveryState(ID)).thenReturn(UnlockService.RecoveryState.ELIGIBLE);
        assertEquals(0, NotificationRecoveryCommand.run(defaultOptions(), dynamo, service, output));
        verify(dynamo, times(1)).scan(any(ScanRequest.class));
        assertTrue(bytes.toString().contains("\"truncated\":false"));
    }

    @Test void reportOnlyDiscoveryNeverMutatesOrRetries() {
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(ID, null));
        when(service.publicationRecoveryState(ID)).thenReturn(UnlockService.RecoveryState.ELIGIBLE);
        assertEquals(0, NotificationRecoveryCommand.run(defaultOptions(), dynamo, service, output));
        verify(dynamo, only()).scan(any(ScanRequest.class)); // scan is the only DynamoDB call
        verify(service, never()).recoverPublication(any());  // report-only never retries/publishes
    }

    // --- Serialization-level proof: the wire body must not carry an empty ExclusiveStartKey. ---

    @Test void defaultFirstPageRequestDoesNotSerializeAnEmptyExclusiveStartKey() throws Exception {
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(ID, null));
        when(service.publicationRecoveryState(ID)).thenReturn(UnlockService.RecoveryState.ELIGIBLE);
        NotificationRecoveryCommand.run(defaultOptions(), dynamo, service, output);
        var capture = org.mockito.ArgumentCaptor.forClass(ScanRequest.class);
        verify(dynamo).scan(capture.capture());
        String body = marshalBody(capture.getValue());
        assertFalse(body.contains("ExclusiveStartKey"),
                "First-page Scan must not serialize ExclusiveStartKey; body was: " + body);
    }

    /**
     * Guards the regression contract itself: the original defective shape (an explicit empty
     * exclusiveStartKey) does serialize the rejected {} object. If this ever stops holding, the
     * presence-based assertions above would no longer detect the original defect.
     */
    @Test void theOriginalDefectiveShapeWouldSerializeTheRejectedEmptyObject() throws Exception {
        var defective = ScanRequest.builder().tableName("capsules-dev")
                .exclusiveStartKey(Map.of()).build();
        assertTrue(defective.hasExclusiveStartKey());
        assertTrue(marshalBody(defective).contains("\"ExclusiveStartKey\":{}"));
    }
}
