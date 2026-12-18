package edu.echovault.service;

import edu.echovault.notification.*;
import edu.echovault.storage.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import java.time.*;
import java.util.*;
import static edu.echovault.service.UnlockServiceTest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PublicationRecoveryTest {
    final CapsuleRepository repository = mock(CapsuleRepository.class);
    final UnlockEventPublisher publisher = mock(UnlockEventPublisher.class);
    final UnlockService service = new UnlockService(repository, Clock.fixed(NOW, ZoneOffset.UTC), publisher);
    void stored(StoredUnlockCapsule value) { when(repository.findUnlockById(ID)).thenReturn(Optional.of(value)); }

    @Test void discoveryIsReadOnlyAndRetryPreservesOriginalEventThenSkipsConfirmedPublication() {
        var original = change(unlocked(false), "actual", NOW.minusNanos(1).toString());
        var confirmed = change(original, "published", true);
        when(repository.findUnlockById(ID)).thenReturn(Optional.of(original), Optional.of(original), Optional.of(confirmed));
        assertEquals(UnlockService.RecoveryState.ELIGIBLE, service.publicationRecoveryState(ID));
        verifyNoInteractions(publisher);
        var result = service.recoverPublication(ID);
        assertFalse(result.transitionConfirmed()); assertTrue(result.notificationPublished());
        assertEquals(Instant.parse(original.unlockedAt()), result.unlockedAt());
        assertTrue(service.recoverPublication(ID).notificationPublished());
        verify(publisher, times(1)).publish(UnlockNotificationEvent.from(original));
        verify(repository, times(1)).confirmNotificationPublished(original);
        verify(repository, never()).unlock(any(), any());
    }

    @ParameterizedTest @ValueSource(strings={"LOCKED", "PENDING"})
    void staleDiscoveryCannotUnlockNonUnlockedCapsule(String status) {
        stored(change(locked(), "status", status));
        assertEquals(UnlockService.RecoveryState.INELIGIBLE, service.publicationRecoveryState(ID));
        assertEquals(UnlockService.Outcome.INELIGIBLE, service.recoverPublication(ID).outcome());
        verifyNoInteractions(publisher); verify(repository, never()).unlock(any(), any());
        verify(repository, never()).confirmNotificationPublished(any());
    }

    @Test void absentAndPublishedRecordsAreNotCandidates() {
        when(repository.findUnlockById(ID)).thenReturn(Optional.empty(), Optional.empty(), Optional.of(unlocked(true)));
        assertEquals(UnlockService.RecoveryState.MISSING, service.publicationRecoveryState(ID));
        assertEquals(UnlockService.Outcome.MISSING, service.recoverPublication(ID).outcome());
        assertEquals(UnlockService.RecoveryState.ALREADY_PUBLISHED, service.publicationRecoveryState(ID));
        verifyNoInteractions(publisher);
    }

    @ParameterizedTest @ValueSource(strings={"actual", "scheduled", "created", "recipient", "published"})
    void malformedRecordsAreNotReportedOrRetried(String field) {
        Object value = field.equals("published") ? null : "PRIVATE_MESSAGE_SENTINEL";
        stored(change(unlocked(false), field, value));
        assertThrows(UnlockException.class, () -> service.publicationRecoveryState(ID));
        assertThrows(UnlockException.class, () -> service.recoverPublication(ID));
        verifyNoInteractions(publisher); verify(repository, never()).unlock(any(), any());
    }

    @Test void failedReadIsNotAbsence() {
        when(repository.findUnlockById(ID)).thenThrow(failure(CapsuleStorageException.Reason.DEPENDENCY_FAILURE));
        assertThrows(UnlockException.class, () -> service.publicationRecoveryState(ID));
        assertThrows(UnlockException.class, () -> service.recoverPublication(ID));
        verifyNoInteractions(publisher);
    }

    @ParameterizedTest @EnumSource(value=PublicationException.Reason.class, names={"DEPENDENCY_FAILURE", "OUTCOME_UNKNOWN"})
    void rejectedOrUncertainSendRetainsUnpublishedStateAndCanBeRetried(PublicationException.Reason reason) {
        var original = unlocked(false); stored(original);
        doThrow(new PublicationException(reason)).doNothing().when(publisher).publish(any());
        assertEquals(reason, assertThrows(PublicationException.class, () -> service.recoverPublication(ID)).reason());
        verify(repository, never()).confirmNotificationPublished(any());
        assertTrue(service.recoverPublication(ID).notificationPublished());
        verify(publisher, times(2)).publish(UnlockNotificationEvent.from(original));
        verify(repository, never()).unlock(any(), any());
    }

    @Test void unknownConfirmationNeverBecomesSuccessWhileFalse() {
        stored(unlocked(false));
        doThrow(failure(CapsuleStorageException.Reason.OUTCOME_UNKNOWN)).when(repository).confirmNotificationPublished(any());
        assertEquals(PublicationException.Reason.CONFIRMATION_UNKNOWN,
                assertThrows(PublicationException.class, () -> service.recoverPublication(ID)).reason());
        assertEquals(UnlockService.RecoveryState.ELIGIBLE, service.publicationRecoveryState(ID));
        verify(repository, never()).unlock(any(), any());
    }

    @Test void concurrentConfirmationCanBeReconciledWithoutAnotherSend() {
        when(repository.findUnlockById(ID)).thenReturn(Optional.of(unlocked(false)), Optional.of(unlocked(true)));
        doThrow(failure(CapsuleStorageException.Reason.STATE_CONFLICT)).when(repository).confirmNotificationPublished(any());
        assertTrue(service.recoverPublication(ID).notificationPublished());
        verify(publisher).publish(UnlockNotificationEvent.from(unlocked(false)));
        verify(repository, never()).unlock(any(), any());
    }

    @Test void stateOnlyCompositionCannotClaimRecovery() {
        var stateOnly = new UnlockService(repository, Clock.fixed(NOW, ZoneOffset.UTC));
        assertThrows(IllegalStateException.class, () -> stateOnly.recoverPublication(ID));
        verifyNoInteractions(repository, publisher);
    }
}
