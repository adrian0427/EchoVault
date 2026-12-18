package edu.echovault.recovery;

import edu.echovault.notification.PublicationException;
import edu.echovault.service.UnlockException;
import edu.echovault.service.UnlockService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.*;
import java.io.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationRecoveryCommandTest {
    static final String ID = "550e8400-e29b-41d4-a716-446655440000";
    static final String OTHER = "550e8400-e29b-41d4-a716-446655440001";
    static final String SECRET = "PRIVATE_MESSAGE_SENTINEL credentials=secret";
    final DynamoDbClient dynamo = mock(DynamoDbClient.class);
    final NotificationRecoveryCommand.Workflow service = mock(NotificationRecoveryCommand.Workflow.class);
    final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    final PrintStream output = new PrintStream(bytes);
    static Map<String, AttributeValue> key(String id) { return Map.of("capsuleId", AttributeValue.fromS(id)); }
    static ScanResponse page(String id, String next) {
        return ScanResponse.builder().items(id == null ? List.of() : List.of(key(id)))
                .lastEvaluatedKey(next == null ? Map.of() : key(next)).build();
    }
    NotificationRecoveryCommand.Options options(boolean execute) {
        return NotificationRecoveryCommand.Options.parse(execute
                ? new String[]{"--table", "capsules-dev", "--execute", "--confirm", "RETRY_PUBLICATIONS",
                    "--queue-url", "https://sqs.us-east-2.amazonaws.com/123456789012/events"}
                : new String[]{"--table", "capsules-dev"});
    }
    int run(NotificationRecoveryCommand.Options options) {
        int result = NotificationRecoveryCommand.run(options, dynamo, service, output);
        assertFalse(bytes.toString().contains(SECRET)); return result;
    }

    @Test void reportOnlyUsesMessageFreeProjectionAndConsumesEmptyFilteredPages() {
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(null, ID), page(OTHER, null));
        when(service.publicationRecoveryState(OTHER)).thenReturn(UnlockService.RecoveryState.ELIGIBLE);
        assertEquals(0, run(options(false)));
        var capture = org.mockito.ArgumentCaptor.forClass(ScanRequest.class);
        verify(dynamo, times(2)).scan(capture.capture());
        var requests = capture.getAllValues();
        assertTrue(requests.getFirst().consistentRead());
        assertEquals("#id", requests.getFirst().projectionExpression());
        assertFalse(requests.getFirst().expressionAttributeNames().containsValue("message"));
        assertEquals(key(ID), requests.getLast().exclusiveStartKey());
        verify(service).publicationRecoveryState(OTHER); verifyNoMoreInteractions(service);
        assertTrue(bytes.toString().contains("REPORT_ONLY"));
    }

    @Test void pageBoundStopsAndReportsResumeCursor() {
        var bounded = NotificationRecoveryCommand.Options.parse(new String[]{"--table", "capsules-dev", "--max-pages", "1", "--start-after", OTHER});
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(ID, ID));
        when(service.publicationRecoveryState(ID)).thenReturn(UnlockService.RecoveryState.ELIGIBLE);
        assertEquals(0, run(bounded)); verify(dynamo, times(1)).scan(any(ScanRequest.class));
        assertTrue(bytes.toString().contains("\"truncated\":true")); assertTrue(bytes.toString().contains("nextStartAfter"));
    }

    @Test void candidateBoundAlsoBoundsEvaluatedItemsWithoutSkippingPartOfAPage() {
        var bounded = NotificationRecoveryCommand.Options.parse(new String[]{"--table", "capsules-dev", "--max-candidates", "1"});
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(ID, ID));
        when(service.publicationRecoveryState(ID)).thenReturn(UnlockService.RecoveryState.ELIGIBLE);
        assertEquals(0, run(bounded));
        verify(dynamo).scan(argThat((ScanRequest request) -> request.limit() == 1));
        verify(service).publicationRecoveryState(ID); verifyNoMoreInteractions(service);
    }

    @Test void discoveryFailureBeforeOrAfterAPageDoesNotPublishOrReportAnEmptySuccess() {
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(ID, ID))
                .thenThrow(SdkClientException.create(SECRET));
        assertEquals(1, run(options(true))); verifyNoInteractions(service);
        assertTrue(bytes.toString().contains("DISCOVERY_UNCONFIRMED"));
    }

    @Test void malformedCandidateIdStopsWithoutPrintingItsValue() {
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(SECRET, null));
        assertEquals(1, run(options(true))); verifyNoInteractions(service);
    }

    @Test void reportValidationFailureDoesNotBecomeMissingOrLeakStoredValues() {
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(ID, null));
        when(service.publicationRecoveryState(ID)).thenThrow(new UnlockException(UnlockException.Reason.INVALID_RECORD));
        assertEquals(1, run(options(false)));
        assertTrue(bytes.toString().contains("INVALID_RECORD")); verify(service, never()).recoverPublication(any());
    }

    @ParameterizedTest @ValueSource(strings={"ALREADY_PUBLISHED", "MISSING", "INELIGIBLE"})
    void changedStatesNeverTriggerRetry(String state) {
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(ID, null));
        when(service.publicationRecoveryState(ID)).thenReturn(UnlockService.RecoveryState.valueOf(state));
        assertEquals(0, run(options(true))); verify(service, never()).recoverPublication(any());
    }

    @Test void confirmedPublicationIsReportedSeparatelyFromConsumption() {
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(ID, null));
        when(service.publicationRecoveryState(ID)).thenReturn(UnlockService.RecoveryState.ELIGIBLE);
        when(service.recoverPublication(ID)).thenReturn(new UnlockService.Result(UnlockService.Outcome.ALREADY_UNLOCKED, java.time.Instant.EPOCH, true));
        assertEquals(0, run(options(true))); assertTrue(bytes.toString().contains("PUBLICATION_CONFIRMED"));
        assertTrue(bytes.toString().contains("NOT_CHECKED"));
    }

    @Test void raceBetweenValidationAndRetryIsReportedAsSkipped() {
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(ID, null));
        when(service.publicationRecoveryState(ID)).thenReturn(UnlockService.RecoveryState.ELIGIBLE);
        when(service.recoverPublication(ID)).thenReturn(new UnlockService.Result(UnlockService.Outcome.INELIGIBLE, null, null));
        assertEquals(0, run(options(true))); assertTrue(bytes.toString().contains("SKIPPED_STATE_CHANGED"));
    }

    @ParameterizedTest @ValueSource(strings={"OUTCOME_UNKNOWN", "CONFIRMATION_UNKNOWN", "DEPENDENCY_FAILURE"})
    void uncertainOrRejectedPublicationRemainsUnconfirmed(PublicationException.Reason reason) {
        when(dynamo.scan(any(ScanRequest.class))).thenReturn(page(ID, null));
        when(service.publicationRecoveryState(ID)).thenReturn(UnlockService.RecoveryState.ELIGIBLE);
        when(service.recoverPublication(ID)).thenThrow(new PublicationException(reason));
        assertEquals(1, run(options(true))); assertTrue(bytes.toString().contains("UNCONFIRMED_REVIEW_REQUIRED"));
        assertFalse(bytes.toString().contains("PUBLICATION_CONFIRMED"));
    }

    @Test void explicitDiscoveredIdUsesNoScan() {
        var selected = NotificationRecoveryCommand.Options.parse(new String[]{"--table", "capsules-dev", "--capsule-id", ID});
        when(service.publicationRecoveryState(ID)).thenReturn(UnlockService.RecoveryState.ALREADY_PUBLISHED);
        assertEquals(0, run(selected)); verifyNoInteractions(dynamo); verify(service).publicationRecoveryState(ID);
    }

    @ParameterizedTest @ValueSource(strings={"0", "-1", "51", "not-a-number"})
    void invalidBoundsAreRejected(String count) {
        assertThrows(RuntimeException.class, () -> NotificationRecoveryCommand.Options.parse(new String[]{"--table", "capsules-dev", "--max-candidates", count}));
    }

    @Test void executeRequiresExplicitConfirmationAndAValidQueueBeforeClientsExist() {
        assertFalse(options(false).execute()); assertTrue(options(true).execute());
        assertThrows(RuntimeException.class, () -> NotificationRecoveryCommand.Options.parse(new String[]{"--table", "capsules-dev", "--execute"}));
        assertThrows(RuntimeException.class, () -> NotificationRecoveryCommand.Options.parse(new String[]{"--table", "capsules-dev", "--confirm", "RETRY_PUBLICATIONS"}));
        assertThrows(RuntimeException.class, () -> NotificationRecoveryCommand.Options.parse(new String[]{"--table", "capsules-dev", "--execute", "--confirm", "RETRY_PUBLICATIONS", "--queue-url", "http://invalid"}));
    }
}
