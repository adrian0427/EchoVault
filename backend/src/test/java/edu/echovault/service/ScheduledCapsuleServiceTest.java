package edu.echovault.service;

import edu.echovault.api.dto.CreateCapsuleRequest;
import edu.echovault.model.Capsule;
import edu.echovault.model.CapsuleStatus;
import edu.echovault.scheduling.*;
import edu.echovault.scheduling.aws.EventBridgeScheduleService;
import edu.echovault.storage.CapsuleRepository;
import edu.echovault.storage.CapsuleStorageException;
import edu.echovault.validation.CapsuleCreationValidator;
import edu.echovault.validation.CapsuleValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.services.scheduler.SchedulerClient;
import software.amazon.awssdk.services.scheduler.model.GetScheduleRequest;
import software.amazon.awssdk.services.scheduler.model.ResourceNotFoundException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ScheduledCapsuleServiceTest {
    private static final Instant NOW = Instant.parse("2030-01-01T12:00:00.123456789Z");
    private static final String SECRET = "PRIVATE_MESSAGE_SENTINEL credentials=secret";
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final CapsuleRepository repository = mock(CapsuleRepository.class);
    private final ScheduleService scheduler = mock(ScheduleService.class);
    private final CapsuleService service = new CapsuleService(repository, new CapsuleCreationValidator(clock), clock, scheduler);

    @Test
    void persistsPendingThenSchedulesOriginalInstantThenConfirmsLocked() {
        Instant unlock = NOW.plusSeconds(600).plusNanos(1);
        var response = service.create(request(unlock), "user1");
        var capsule = org.mockito.ArgumentCaptor.forClass(Capsule.class);
        var scheduled = org.mockito.ArgumentCaptor.forClass(ScheduleRequest.class);
        var order = inOrder(repository, scheduler);
        order.verify(repository).save(capsule.capture());
        order.verify(scheduler).schedule(scheduled.capture());
        order.verify(repository).markScheduled(capsule.getValue().capsuleId());
        order.verifyNoMoreInteractions();
        assertEquals(CapsuleStatus.PENDING, capsule.getValue().status());
        assertEquals(4, UUID.fromString(capsule.getValue().capsuleId()).version());
        assertEquals(capsule.getValue().capsuleId(), scheduled.getValue().capsuleId());
        assertEquals(unlock, scheduled.getValue().unlockDateTime());
        assertEquals(CapsuleStatus.LOCKED, response.status());
        assertEquals(capsule.getValue().capsuleId(), response.id());
        assertEquals(unlock.toString(), response.unlockDateTime());
        assertFalse(response.toString().contains(SECRET));
    }

    @ParameterizedTest
    @ValueSource(longs = {120, 121, 600})
    void acceptsOriginalTimestampAtOrAboveLeadBoundary(long seconds) {
        assertEquals(CapsuleStatus.LOCKED, service.create(request(NOW.plusSeconds(seconds)), "user2").status());
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 60, 119})
    void insufficientLeadPreventsPersistenceAndScheduling(long seconds) {
        assertThrows(CapsuleValidationException.class, () -> service.create(request(NOW.plusSeconds(seconds)), "user1"));
        verifyNoInteractions(repository, scheduler);
    }

    @Test
    void oneNanosecondBelowLeadAndExistingValidationFailuresHaveNoSideEffects() {
        assertThrows(CapsuleValidationException.class, () -> service.create(request(NOW.plusSeconds(120).minusNanos(1)), "user1"));
        assertThrows(CapsuleValidationException.class, () -> service.create(null, "user1"));
        assertThrows(CapsuleValidationException.class, () -> service.create(request(NOW.plusSeconds(600)), "user3"));
        assertThrows(CapsuleValidationException.class, () -> service.create(new CreateCapsuleRequest("", SECRET, "user2", NOW.plusSeconds(600).toString()), "user1"));
        verifyNoInteractions(repository, scheduler);
    }

    @Test
    void initialStorageFailureNeverSchedulesAndKeepsExistingError() {
        var failure = new CapsuleStorageException(CapsuleStorageException.Reason.DEPENDENCY_FAILURE, SECRET);
        doThrow(failure).when(repository).save(any(Capsule.class));
        assertSame(failure, assertThrows(CapsuleStorageException.class, () -> service.create(request(NOW.plusSeconds(600)), "user1")));
        verify(repository).save(any(Capsule.class));
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(scheduler);
    }

    @ParameterizedTest
    @EnumSource(ScheduleException.Reason.class)
    void schedulingFailureRetainsSinglePendingRecordAndItsRecoveryIdentity(ScheduleException.Reason reason) {
        var saved = new AtomicReference<Capsule>();
        doAnswer(call -> { saved.set(call.getArgument(0)); return null; }).when(repository).save(any(Capsule.class));
        doThrow(new ScheduleException(reason, new IllegalStateException(SECRET))).when(scheduler).schedule(any());
        var failure = assertThrows(CapsuleCreationException.class, () -> service.create(request(NOW.plusSeconds(600)), "user1"));
        assertEquals(saved.get().capsuleId(), failure.capsuleId());
        assertEquals(CapsuleStatus.PENDING, saved.get().status());
        assertEquals(reason, failure.schedulingReason());
        assertEquals(reason == ScheduleException.Reason.OUTCOME_UNKNOWN
                ? CapsuleCreationException.Kind.SCHEDULING_OUTCOME_UNKNOWN : CapsuleCreationException.Kind.SCHEDULING_FAILED, failure.kind());
        assertFalse(failure.scheduleConfirmed());
        assertFalse(failure.statusConfirmed());
        assertNull(failure.getCause());
        assertFalse(failure.toString().contains(SECRET));
        verify(repository).save(saved.get());
        verify(scheduler).schedule(new ScheduleRequest(saved.get().capsuleId(), saved.get().unlockDateTime()));
        verifyNoMoreInteractions(repository, scheduler);
    }

    @Test
    void unexpectedSchedulingFailureIsSafelyUnknown() {
        doThrow(new IllegalStateException(SECRET)).when(scheduler).schedule(any());
        var failure = assertThrows(CapsuleCreationException.class, () -> service.create(request(NOW.plusSeconds(600)), "user1"));
        assertEquals(CapsuleCreationException.Kind.SCHEDULING_OUTCOME_UNKNOWN, failure.kind());
        assertEquals(IllegalStateException.class.getName(), failure.exceptionClass());
        assertFalse(failure.getMessage().contains(SECRET));
        verify(repository, never()).markScheduled(any());
    }

    @ParameterizedTest
    @EnumSource(CapsuleStorageException.Reason.class)
    void statusFailureAfterConfirmedScheduleCannotReturnSuccess(CapsuleStorageException.Reason reason) {
        doThrow(new CapsuleStorageException(reason, SECRET)).when(repository).markScheduled(any());
        var failure = assertThrows(CapsuleCreationException.class, () -> service.create(request(NOW.plusSeconds(600)), "user1"));
        assertEquals(CapsuleCreationException.Kind.SCHEDULING_INCOMPLETE, failure.kind());
        assertEquals(CapsuleCreationException.Stage.STATUS_CONFIRMATION, failure.stage());
        assertTrue(failure.scheduleConfirmed());
        assertFalse(failure.statusConfirmed());
        assertEquals(reason, failure.storageReason());
        assertNull(failure.getCause());
        assertTrue(failure.getMessage().contains("Check your records"));
        verify(repository).save(any(Capsule.class));
        verify(scheduler).schedule(any());
        verify(repository).markScheduled(failure.capsuleId());
        verifyNoMoreInteractions(repository, scheduler);
    }

    @Test
    void elapsedTimeAfterPersistenceProducesIncompleteCreationNotOrdinaryValidation() {
        Clock advancing = mock(Clock.class);
        when(advancing.instant()).thenReturn(NOW, NOW.plusSeconds(1));
        SchedulerClient aws = mock(SchedulerClient.class);
        when(aws.getSchedule(any(GetScheduleRequest.class))).thenThrow(ResourceNotFoundException.builder().build());
        var adapter = new EventBridgeScheduleService(aws, advancing, "echovault-test",
                "arn:aws:lambda:us-east-2:123456789012:function:unlock", "arn:aws:iam::123456789012:role/scheduler");
        var scheduled = new CapsuleService(repository, new CapsuleCreationValidator(advancing), advancing, adapter);
        var failure = assertThrows(CapsuleCreationException.class,
                () -> scheduled.create(request(NOW.plusSeconds(120)), "user1"));
        assertEquals(CapsuleCreationException.Kind.SCHEDULING_FAILED, failure.kind());
        assertEquals(ScheduleException.Reason.INVALID_REQUEST, failure.schedulingReason());
        verify(repository).save(any(Capsule.class));
        verifyNoMoreInteractions(repository);
        verify(aws).getSchedule(any(GetScheduleRequest.class));
        verifyNoMoreInteractions(aws);
    }

    @Test
    void absentSchedulerCannotSelectLegacyBehavior() {
        assertThrows(NullPointerException.class,
                () -> new CapsuleService(repository, new CapsuleCreationValidator(clock), clock, null));
        verifyNoInteractions(repository);
    }

    private static CreateCapsuleRequest request(Instant unlock) {
        return new CreateCapsuleRequest("Title", SECRET, "user2", unlock.toString());
    }
}
