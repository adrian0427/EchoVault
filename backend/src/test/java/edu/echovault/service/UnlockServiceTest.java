package edu.echovault.service;

import edu.echovault.storage.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.EnumSource;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static edu.echovault.service.UnlockService.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UnlockServiceTest {
    static final String ID = "550e8400-e29b-41d4-a716-446655440000";
    static final Instant NOW = Instant.parse("2030-01-01T01:00:00.123456789Z");
    final CapsuleRepository repository = mock(CapsuleRepository.class);
    final Clock clock = mock(Clock.class);
    final UnlockService service = new UnlockService(repository, clock);
    UnlockServiceTest() { when(clock.instant()).thenReturn(NOW); }
    static StoredUnlockCapsule locked() {
        return new StoredUnlockCapsule(ID,"user1","user2","Title","2030-01-01T00:00:00Z",
                "2030-01-01T01:00:00Z","LOCKED",null,null);
    }
    static StoredUnlockCapsule change(StoredUnlockCapsule s, String field, Object value) {
        return new StoredUnlockCapsule(field.equals("id")?(String)value:s.capsuleId(),
                field.equals("sender")?(String)value:s.senderId(), field.equals("recipient")?(String)value:s.recipientId(),
                field.equals("title")?(String)value:s.title(),field.equals("created")?(String)value:s.createdAt(),
                field.equals("scheduled")?(String)value:s.unlockDateTime(), field.equals("status")?(String)value:s.status(),
                field.equals("actual")?(String)value:s.unlockedAt(), field.equals("published")?(Boolean)value:s.notificationPublished());
    }
    static StoredUnlockCapsule unlocked(boolean published) {
        return change(change(change(locked(),"status","UNLOCKED"),"actual",NOW.toString()),"published",published);
    }
    void stored(StoredUnlockCapsule value) { when(repository.findUnlockById(ID)).thenReturn(Optional.of(value)); }
    static CapsuleStorageException failure(CapsuleStorageException.Reason reason) {
        return new CapsuleStorageException(reason,"PRIVATE_MESSAGE_SENTINEL credentials=secret");
    }
    @Test void eligibleUsesOneAuthoritativeInstantAndOriginalSnapshot() {
        stored(locked());
        var result=service.unlock(ID);
        assertEquals(UNLOCKED,result.outcome());assertTrue(result.transitionConfirmed());
        assertEquals(NOW,result.unlockedAt());assertEquals(false,result.notificationPublished());
        verify(repository).unlock(locked(),NOW);verify(clock).instant();verifyNoMoreInteractions(clock);
    }
    @Test void exactBoundaryAccepted() {
        stored(change(locked(),"scheduled",NOW.toString()));
        assertEquals(UNLOCKED,service.unlock(ID).outcome());
    }
    @Test void equivalentTimestampFormatsComparedAsInstants() {
        stored(change(locked(),"scheduled","2030-01-01T02:00:00+01:00"));
        assertEquals(UNLOCKED,service.unlock(ID).outcome());
    }
    @Test void earlyDoesNotWrite() {
        stored(change(locked(),"scheduled",NOW.plusNanos(1).toString()));
        assertEquals(EARLY,service.unlock(ID).outcome());verify(repository,never()).unlock(any(),any());
    }
    @ParameterizedTest @ValueSource(strings={"2030-01-01T00:30:00Z","2030-01-02T00:00:00Z"})
    void pendingBeforeOrAfterScheduleNeverUnlocks(String scheduled) {
        stored(change(change(locked(),"status","PENDING"),"scheduled",scheduled));
        assertEquals(INELIGIBLE,service.unlock(ID).outcome());verify(repository,never()).unlock(any(),any());
    }
    @Test void missing() {
        when(repository.findUnlockById(ID)).thenReturn(Optional.empty());
        assertEquals(MISSING,service.unlock(ID).outcome());verify(repository,never()).unlock(any(),any());
    }
    @ParameterizedTest @ValueSource(booleans={false,true})
    void duplicatesPreserveActualTimestampAndBothPublicationStates(boolean published) {
        stored(unlocked(published));
        for(int n=0;n<2;n++) {
            var result=service.unlock(ID);assertEquals(ALREADY_UNLOCKED,result.outcome());
            assertEquals(NOW,result.unlockedAt());assertEquals(published,result.notificationPublished());
            assertFalse(result.transitionConfirmed());
        }
        verify(repository,never()).unlock(any(),any());
    }
    @ParameterizedTest @ValueSource(strings={"id","sender","recipient","title","created","scheduled","status"})
    void missingRequiredFieldRejected(String field) { invalid(change(locked(),field,null)); }
    @ParameterizedTest @ValueSource(strings={"id","sender","recipient","title","created","scheduled","status"})
    void invalidRequiredFieldRejected(String field) { invalid(change(locked(),field," ")); }
    @ParameterizedTest @ValueSource(strings={"created","scheduled"})
    void malformedTimestampsRejected(String field) { invalid(change(locked(),field,"PRIVATE_MESSAGE_SENTINEL")); }
    @ParameterizedTest @ValueSource(strings={"0000-01-01T00:00:00Z","+10000-01-01T00:00:00Z","2029-01-01T00:00:00Z"})
    void scheduleBeforeCreationOrOutsideRangeRejected(String time) { invalid(change(locked(),"scheduled",time)); }
    @Test void futureCreationRejected() { invalid(change(locked(),"created",NOW.plusSeconds(1).toString())); }
    @Test void longTitleRejected() { invalid(change(locked(),"title","x".repeat(201))); }
    @ParameterizedTest @ValueSource(strings={"sender","recipient"})
    void unsupportedUsersRejected(String field) { invalid(change(locked(),field,"user3")); }
    @Test void unsupportedStatusRejected() { invalid(change(locked(),"status","DELETED")); }
    @Test void lockedWithActualRejected() { invalid(change(locked(),"actual",NOW.toString())); }
    @Test void lockedWithPublicationRejected() { invalid(change(locked(),"published",false)); }
    @ParameterizedTest @ValueSource(strings={"", "bad", "2030-01-01T00:59:59Z", "2030-01-02T00:00:00Z"})
    void unlockedInvalidActualRejected(String actual) { invalid(change(unlocked(false),"actual",actual)); }
    @Test void unlockedMissingActualRejected() { invalid(change(unlocked(false),"actual",null)); }
    @Test void unlockedMissingPublicationRejected() { invalid(change(unlocked(false),"published",null)); }
    void invalid(StoredUnlockCapsule value) {
        stored(value);var failure=assertThrows(UnlockException.class,()->service.unlock(ID));
        assertEquals(UnlockException.Reason.INVALID_RECORD,failure.reason());assertNull(failure.getCause());
        assertFalse(failure.toString().contains("PRIVATE_MESSAGE_SENTINEL"));verify(repository,never()).unlock(any(),any());
    }
    @Test void initialReadFailureIsNotSuccessfulProcessing() {
        when(repository.findUnlockById(ID)).thenThrow(failure(CapsuleStorageException.Reason.DEPENDENCY_FAILURE));
        assertEquals(UnlockException.Reason.DEPENDENCY_FAILURE,assertThrows(UnlockException.class,()->service.unlock(ID)).reason());
    }
    @Test void malformedReadFailureIsInvalidRecord() {
        when(repository.findUnlockById(ID)).thenThrow(failure(CapsuleStorageException.Reason.INVALID_RECORD));
        assertEquals(UnlockException.Reason.INVALID_RECORD,assertThrows(UnlockException.class,()->service.unlock(ID)).reason());
    }
    @ParameterizedTest @EnumSource(value=CapsuleStorageException.Reason.class,names={"STATE_CONFLICT","OUTCOME_UNKNOWN","DEPENDENCY_FAILURE"})
    void unsuccessfulWriteThenConfirmedUnlockNeverClaimsFirstTransition(CapsuleStorageException.Reason reason) {
        when(repository.findUnlockById(ID)).thenReturn(Optional.of(locked()),Optional.of(unlocked(true)));
        doThrow(failure(reason)).when(repository).unlock(any(),any());
        var result=service.unlock(ID);assertEquals(RECONCILED_UNLOCKED,result.outcome());
        assertFalse(result.transitionConfirmed());assertEquals(true,result.notificationPublished());
        verify(repository,times(2)).findUnlockById(ID);verify(repository).unlock(locked(),NOW);
    }
    @ParameterizedTest @EnumSource(value=CapsuleStorageException.Reason.class,names={"STATE_CONFLICT","OUTCOME_UNKNOWN","DEPENDENCY_FAILURE"})
    void stillLockedIsFailureNotSuccess(CapsuleStorageException.Reason reason) {
        stored(locked());doThrow(failure(reason)).when(repository).unlock(any(),any());
        assertEquals(reason.name(),assertThrows(UnlockException.class,()->service.unlock(ID)).reason().name());
        verify(repository,times(2)).findUnlockById(ID);verify(repository).unlock(any(),any());
    }
    @Test void failedReconciliationReadHasUnknownOutcomeAndNoSensitiveCause() {
        when(repository.findUnlockById(ID)).thenReturn(Optional.of(locked())).thenThrow(failure(CapsuleStorageException.Reason.DEPENDENCY_FAILURE));
        doThrow(failure(CapsuleStorageException.Reason.OUTCOME_UNKNOWN)).when(repository).unlock(any(),any());
        var error=assertThrows(UnlockException.class,()->service.unlock(ID));
        assertEquals(UnlockException.Reason.OUTCOME_UNKNOWN,error.reason());assertNull(error.getCause());
        assertFalse(error.toString().contains("PRIVATE_MESSAGE_SENTINEL"));
    }
    @Test void disappearedAfterUpdateIsConflict() {
        when(repository.findUnlockById(ID)).thenReturn(Optional.of(locked()),Optional.empty());
        doThrow(failure(CapsuleStorageException.Reason.STATE_CONFLICT)).when(repository).unlock(any(),any());
        assertEquals(UnlockException.Reason.STATE_CONFLICT,assertThrows(UnlockException.class,()->service.unlock(ID)).reason());
    }
    @ParameterizedTest @ValueSource(strings={"title","sender","recipient","created","scheduled","status"})
    void incompatibleReconciledSnapshotIsNotAccepted(String field) {
        Object value=switch(field){case "title" -> "Other";case "sender" -> "user2";case "recipient" -> "user1";
            case "created" -> "2029-12-31T00:00:00Z";case "scheduled" -> "2030-01-01T00:59:00Z";default -> "PENDING";};
        when(repository.findUnlockById(ID)).thenReturn(Optional.of(locked()),Optional.of(change(unlocked(false),field,value)));
        doThrow(failure(CapsuleStorageException.Reason.STATE_CONFLICT)).when(repository).unlock(any(),any());
        assertThrows(UnlockException.class,()->service.unlock(ID));
    }
    @Test void repeatedEventPerformsOneTransition() {
        when(repository.findUnlockById(ID)).thenReturn(Optional.of(locked()),Optional.of(unlocked(false)));
        assertEquals(UNLOCKED,service.unlock(ID).outcome());assertEquals(ALREADY_UNLOCKED,service.unlock(ID).outcome());
        verify(repository).unlock(locked(),NOW);
    }
    @Test void laterConcurrentTimestampIsValidatedAgainstReconciliationObservationOnly() {
        Instant later = NOW.plusSeconds(1);
        when(clock.instant()).thenReturn(NOW, later);
        when(repository.findUnlockById(ID)).thenReturn(Optional.of(locked()),
                Optional.of(change(unlocked(false),"actual",later.toString())));
        doThrow(failure(CapsuleStorageException.Reason.STATE_CONFLICT)).when(repository).unlock(any(),any());
        var result=service.unlock(ID);
        assertEquals(RECONCILED_UNLOCKED,result.outcome());assertEquals(later,result.unlockedAt());
        verify(repository).unlock(locked(),NOW);verify(clock,times(2)).instant();
    }
    @Test void validPendingAfterConditionalConflictIsIncompatible() {
        when(repository.findUnlockById(ID)).thenReturn(Optional.of(locked()),Optional.of(change(locked(),"status","PENDING")));
        doThrow(failure(CapsuleStorageException.Reason.STATE_CONFLICT)).when(repository).unlock(any(),any());
        assertEquals(UnlockException.Reason.STATE_CONFLICT,assertThrows(UnlockException.class,()->service.unlock(ID)).reason());
    }
    @Test void malformedReconciliationIsInvalidNotSuccessful() {
        when(repository.findUnlockById(ID)).thenReturn(Optional.of(locked()),Optional.of(change(unlocked(false),"actual",null)));
        doThrow(failure(CapsuleStorageException.Reason.OUTCOME_UNKNOWN)).when(repository).unlock(any(),any());
        assertEquals(UnlockException.Reason.INVALID_RECORD,assertThrows(UnlockException.class,()->service.unlock(ID)).reason());
    }
    @Test void concurrentInvocationsHaveOnlyOneConfirmedTransition() throws Exception {
        var state=new AtomicReference<>(locked());var reads=new AtomicInteger();var barrier=new CyclicBarrier(2);
        when(repository.findUnlockById(ID)).thenAnswer(invocation->{
            if(reads.incrementAndGet()<=2) { var snapshot=state.get();barrier.await(5,TimeUnit.SECONDS);return Optional.of(snapshot); }
            return Optional.of(state.get());
        });
        doAnswer(invocation->{if(!state.compareAndSet(invocation.getArgument(0),unlocked(false)))
            throw failure(CapsuleStorageException.Reason.STATE_CONFLICT);return null;}).when(repository).unlock(any(),any());
        try(var executor=Executors.newFixedThreadPool(2)) {
            var a=executor.submit(()->service.unlock(ID));var b=executor.submit(()->service.unlock(ID));
            var outcomes=Set.of(a.get(5,TimeUnit.SECONDS).outcome(),b.get(5,TimeUnit.SECONDS).outcome());
            assertEquals(Set.of(UNLOCKED,RECONCILED_UNLOCKED),outcomes);
        }
        assertEquals(NOW.toString(),state.get().unlockedAt());assertEquals(false,state.get().notificationPublished());
    }
}
