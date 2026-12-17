package edu.echovault.service;

import edu.echovault.notification.*;
import edu.echovault.storage.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static edu.echovault.service.UnlockServiceTest.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UnlockPublicationTest {
    final CapsuleRepository repository=mock(CapsuleRepository.class);
    final UnlockEventPublisher publisher=mock(UnlockEventPublisher.class);
    final UnlockService service=new UnlockService(repository,Clock.fixed(NOW,ZoneOffset.UTC),publisher);
    void stored(StoredUnlockCapsule record) {when(repository.findUnlockById(ID)).thenReturn(Optional.of(record));}
    @Test void unlockAcknowledgementPrecedesSendAndConfirmation() {
        stored(locked());var result=service.unlock(ID);
        assertEquals(UnlockService.Outcome.UNLOCKED,result.outcome());assertTrue(result.transitionConfirmed());assertEquals(true,result.notificationPublished());
        var snapshot=org.mockito.ArgumentCaptor.forClass(StoredUnlockCapsule.class);var event=org.mockito.ArgumentCaptor.forClass(UnlockNotificationEvent.class);
        var order=inOrder(repository,publisher);order.verify(repository).findUnlockById(ID);order.verify(repository).unlock(locked(),NOW);
        order.verify(publisher).publish(event.capture());order.verify(repository).confirmNotificationPublished(snapshot.capture());order.verifyNoMoreInteractions();
        assertEquals(NOW.toString(),event.getValue().unlockedAt());assertEquals(NOW.toString(),snapshot.getValue().unlockedAt());
        assertEquals("capsule-unlocked:"+ID,event.getValue().eventId());assertEquals(locked().unlockDateTime(),snapshot.getValue().unlockDateTime());
        assertEquals(false,snapshot.getValue().notificationPublished());
    }
    @Test void alreadyPublishedDoesNotSendOrWrite() {stored(unlocked(true));assertEquals(true,service.unlock(ID).notificationPublished());verifyNoInteractions(publisher);verify(repository,never()).unlock(any(),any());verify(repository,never()).confirmNotificationPublished(any());}
    @Test void pendingPublicationRetryRetainsPersistedActualAndNeverRepeatsTransition() {
        var old=change(unlocked(false),"actual",NOW.minusNanos(1).toString());stored(old);
        assertEquals(UnlockService.Outcome.ALREADY_UNLOCKED,service.unlock(ID).outcome());
        verify(publisher).publish(UnlockNotificationEvent.from(old));verify(repository).confirmNotificationPublished(old);verify(repository,never()).unlock(any(),any());
    }
    @ParameterizedTest @ValueSource(strings={"missing","pending","early","invalid"})
    void ineligibleStatesNeverPublish(String kind) {
        switch(kind) {
            case "missing" -> when(repository.findUnlockById(ID)).thenReturn(Optional.empty());
            case "pending" -> stored(change(locked(),"status","PENDING"));
            case "early" -> stored(change(locked(),"scheduled",NOW.plusSeconds(1).toString()));
            default -> stored(change(locked(),"recipient","bad"));
        }
        if(kind.equals("invalid"))assertThrows(UnlockException.class,()->service.unlock(ID));else service.unlock(ID);
        verifyNoInteractions(publisher);verify(repository,never()).confirmNotificationPublished(any());verify(repository,never()).unlock(any(),any());
    }
    @Test void unknownUnlockStillLockedNeverPublishes() {
        stored(locked());doThrow(failure(CapsuleStorageException.Reason.OUTCOME_UNKNOWN)).when(repository).unlock(any(),any());
        assertThrows(UnlockException.class,()->service.unlock(ID));verifyNoInteractions(publisher);verify(repository,never()).confirmNotificationPublished(any());
    }
    @Test void reconciledUnlockCanPublishWithoutClaimingFirstTransition() {
        when(repository.findUnlockById(ID)).thenReturn(Optional.of(locked()),Optional.of(unlocked(false)));
        doThrow(failure(CapsuleStorageException.Reason.OUTCOME_UNKNOWN)).when(repository).unlock(any(),any());
        var result=service.unlock(ID);assertEquals(UnlockService.Outcome.RECONCILED_UNLOCKED,result.outcome());assertFalse(result.transitionConfirmed());assertEquals(true,result.notificationPublished());
        verify(publisher).publish(UnlockNotificationEvent.from(unlocked(false)));verify(repository).confirmNotificationPublished(unlocked(false));
    }
    @ParameterizedTest @EnumSource(value=PublicationException.Reason.class,names={"DEPENDENCY_FAILURE","OUTCOME_UNKNOWN"})
    void publicationFailureLeavesUnlockedAndDoesNotConfirm(PublicationException.Reason reason) {
        stored(locked());doThrow(new PublicationException(reason)).when(publisher).publish(any());
        assertEquals(reason,assertThrows(PublicationException.class,()->service.unlock(ID)).reason());
        verify(repository).unlock(locked(),NOW);verify(repository,never()).confirmNotificationPublished(any());verify(repository).findUnlockById(ID);verifyNoMoreInteractions(repository);
    }
    @Test void retryAfterUnknownSendPreservesEventIdentityAndOriginalTime() {
        when(repository.findUnlockById(ID)).thenReturn(Optional.of(locked()),Optional.of(unlocked(false)));
        doThrow(new PublicationException(PublicationException.Reason.OUTCOME_UNKNOWN)).doNothing().when(publisher).publish(any());
        assertThrows(PublicationException.class,()->service.unlock(ID));assertEquals(true,service.unlock(ID).notificationPublished());
        var events=org.mockito.ArgumentCaptor.forClass(UnlockNotificationEvent.class);verify(publisher,times(2)).publish(events.capture());
        assertEquals(events.getAllValues().get(0),events.getAllValues().get(1));verify(repository).unlock(locked(),NOW);
    }
    @ParameterizedTest @EnumSource(value=CapsuleStorageException.Reason.class,names={"STATE_CONFLICT","OUTCOME_UNKNOWN"})
    void confirmationReconcilesTrueWithoutRepeatingSendOrUpdate(CapsuleStorageException.Reason reason) {
        when(repository.findUnlockById(ID)).thenReturn(Optional.of(unlocked(false)),Optional.of(unlocked(true)));
        doThrow(failure(reason)).when(repository).confirmNotificationPublished(any());
        assertEquals(true,service.unlock(ID).notificationPublished());verify(publisher).publish(any());
        verify(repository).confirmNotificationPublished(unlocked(false));verify(repository,times(2)).findUnlockById(ID);verify(repository,never()).unlock(any(),any());
    }
    @ParameterizedTest @EnumSource(value=CapsuleStorageException.Reason.class,names={"STATE_CONFLICT","OUTCOME_UNKNOWN"})
    void confirmationStillFalseRemainsUnresolved(CapsuleStorageException.Reason reason) {
        stored(unlocked(false));doThrow(failure(reason)).when(repository).confirmNotificationPublished(any());
        var error=assertThrows(PublicationException.class,()->service.unlock(ID));assertEquals(reason==CapsuleStorageException.Reason.STATE_CONFLICT
                ?PublicationException.Reason.CONFIRMATION_CONFLICT:PublicationException.Reason.CONFIRMATION_UNKNOWN,error.reason());
        verify(repository).confirmNotificationPublished(unlocked(false));verify(publisher).publish(any());
    }
    @Test void failedConfirmationReadIsUnknown() {
        when(repository.findUnlockById(ID)).thenReturn(Optional.of(unlocked(false))).thenThrow(failure(CapsuleStorageException.Reason.DEPENDENCY_FAILURE));
        doThrow(failure(CapsuleStorageException.Reason.OUTCOME_UNKNOWN)).when(repository).confirmNotificationPublished(any());
        assertEquals(PublicationException.Reason.CONFIRMATION_UNKNOWN,assertThrows(PublicationException.class,()->service.unlock(ID)).reason());
    }
    @ParameterizedTest @ValueSource(strings={"missing","actual","title","recipient","status"})
    void incompatibleConfirmationCannotBecomeSuccess(String field) {
        var changed=switch(field){case "actual" -> change(unlocked(true),"actual",NOW.minusNanos(1).toString());case "title" -> change(unlocked(true),"title","Other");
            case "recipient" -> change(unlocked(true),"recipient","user1");case "status" -> locked();default -> null;};
        when(repository.findUnlockById(ID)).thenReturn(Optional.of(unlocked(false)),Optional.ofNullable(changed));
        doThrow(failure(CapsuleStorageException.Reason.OUTCOME_UNKNOWN)).when(repository).confirmNotificationPublished(any());
        assertThrows(PublicationException.class,()->service.unlock(ID));verify(publisher).publish(any());
    }
    @Test void initialReadFailureNeverPublishes() {
        when(repository.findUnlockById(ID)).thenThrow(failure(CapsuleStorageException.Reason.DEPENDENCY_FAILURE));
        assertThrows(UnlockException.class,()->service.unlock(ID));verifyNoInteractions(publisher);
        verify(repository,never()).confirmNotificationPublished(any());
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void publicationOrConfirmationFailureRetainsDurableUnlockedState(boolean accepted) {
        var state=new AtomicReference<>(locked());
        when(repository.findUnlockById(ID)).thenAnswer(invocation->Optional.of(state.get()));
        doAnswer(invocation->{state.set(unlocked(false));return null;}).when(repository).unlock(any(),any());
        if(accepted)doThrow(failure(CapsuleStorageException.Reason.OUTCOME_UNKNOWN)).when(repository).confirmNotificationPublished(any());
        else doThrow(new PublicationException(PublicationException.Reason.OUTCOME_UNKNOWN)).when(publisher).publish(any());
        assertThrows(PublicationException.class,()->service.unlock(ID));
        assertEquals("UNLOCKED",state.get().status());assertEquals(NOW.toString(),state.get().unlockedAt());
        assertEquals(false,state.get().notificationPublished());assertEquals(locked().unlockDateTime(),state.get().unlockDateTime());
        verify(repository).unlock(locked(),NOW);
    }
    @Test void concurrentSendsHaveIdenticalEventsAndDoNotRepeatUnlock() throws Exception {
        var state=new AtomicReference<>(unlocked(false));var barrier=new CyclicBarrier(2);var events=ConcurrentHashMap.<UnlockNotificationEvent>newKeySet();
        when(repository.findUnlockById(ID)).thenAnswer(invocation->Optional.of(state.get()));
        doAnswer(invocation->{events.add(invocation.getArgument(0));barrier.await(5,TimeUnit.SECONDS);return null;}).when(publisher).publish(any());
        doAnswer(invocation->{if(!state.compareAndSet(invocation.getArgument(0),unlocked(true)))throw failure(CapsuleStorageException.Reason.STATE_CONFLICT);return null;})
                .when(repository).confirmNotificationPublished(any());
        try(var executor=Executors.newFixedThreadPool(2)) {
            var first=executor.submit(()->service.unlock(ID));var second=executor.submit(()->service.unlock(ID));
            assertEquals(true,first.get(5,TimeUnit.SECONDS).notificationPublished());assertEquals(true,second.get(5,TimeUnit.SECONDS).notificationPublished());
        }
        assertEquals(Set.of(UnlockNotificationEvent.from(unlocked(false))),events);verify(publisher,times(2)).publish(any());verify(repository,never()).unlock(any(),any());
    }
}
