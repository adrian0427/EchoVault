package edu.echovault.service;

import edu.echovault.api.dto.CreateCapsuleRequest;
import edu.echovault.model.Capsule;
import edu.echovault.model.CapsuleStatus;
import edu.echovault.storage.CapsuleRepository;
import edu.echovault.storage.CapsuleStorageException;
import edu.echovault.validation.CapsuleCreationValidator;
import edu.echovault.validation.CapsuleValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CapsuleServiceTest {
    private static final Instant NOW = Instant.parse("2030-01-01T12:00:00.123456789Z");
    private static final String SECRET = "PRIVATE_MESSAGE_SENTINEL";
    private final CapsuleRepository repository = mock(CapsuleRepository.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final CapsuleService service = CapsuleService.legacyUnscheduled(repository, new CapsuleCreationValidator(clock), clock);

    @Test
    void createsPendingCapsuleAndReturnsOnlyAfterSuccessfulPersistence() {
        var request = request();
        boolean[] saved = {false};
        doAnswer(invocation -> { saved[0] = true; return null; }).when(repository).save(any(Capsule.class));
        var response = service.create(request, "user1");
        var capture = ArgumentCaptor.forClass(Capsule.class);
        verify(repository).save(capture.capture());
        Capsule capsule = capture.getValue();
        assertTrue(saved[0]);
        assertEquals(4, UUID.fromString(capsule.capsuleId()).version());
        assertEquals("user1", capsule.senderId());
        assertEquals("user2", capsule.recipientId());
        assertEquals(request.title(), capsule.title());
        assertEquals(SECRET, capsule.message());
        assertEquals(NOW, capsule.createdAt());
        assertEquals(Instant.parse("2030-01-02T12:00:00.987654321Z"), capsule.unlockDateTime());
        assertEquals(CapsuleStatus.PENDING, capsule.status());
        assertEquals(capsule.capsuleId(), response.id());
        assertEquals(capsule.title(), response.title());
        assertEquals(capsule.recipientId(), response.recipient());
        assertEquals(capsule.unlockDateTime().toString(), response.unlockDateTime());
        assertEquals(CapsuleStatus.PENDING, response.status());
        assertFalse(response.toString().contains(SECRET));
        verifyNoMoreInteractions(repository);
    }

    @Test
    void usesOneCapturedClockInstantEvenWhenValidatorHasAnotherClock() {
        Clock advancing = mock(Clock.class);
        when(advancing.instant()).thenReturn(NOW, NOW.plusSeconds(10));
        var validator = new CapsuleCreationValidator(Clock.fixed(NOW.plusSeconds(100), ZoneOffset.UTC));
        var consistentService = CapsuleService.legacyUnscheduled(repository, validator, advancing);
        consistentService.create(new CreateCapsuleRequest("Title", SECRET, "user1", NOW.plusNanos(1).toString()), "user1");
        var capture = ArgumentCaptor.forClass(Capsule.class);
        verify(repository).save(capture.capture());
        assertEquals(NOW, capture.getValue().createdAt());
        verify(advancing, times(1)).instant();
    }

    @Test
    void generatesDifferentIdsForSeparateCreations() {
        var first = service.create(request(), "user1");
        var second = service.create(request(), "user1");
        assertNotEquals(first.id(), second.id());
        verify(repository, times(2)).save(any(Capsule.class));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "user3"})
    void invalidSenderNeverReachesPersistence(String sender) {
        assertThrows(CapsuleValidationException.class, () -> service.create(request(), sender));
        verifyNoInteractions(repository);
    }

    @Test
    void invalidRequestNeverReachesPersistence() {
        assertThrows(CapsuleValidationException.class, () -> service.create(null, "user1"));
        verifyNoInteractions(repository);
    }

    @Test
    void propagatesStorageFailureWithoutReturningSuccessOrRetrying() {
        var failure = new CapsuleStorageException(CapsuleStorageException.Reason.DEPENDENCY_FAILURE, "Storage failed");
        doThrow(failure).when(repository).save(any(Capsule.class));
        assertSame(failure, assertThrows(CapsuleStorageException.class, () -> service.create(request(), "user1")));
        verify(repository, times(1)).save(any(Capsule.class));
    }

    private static CreateCapsuleRequest request() {
        return new CreateCapsuleRequest("Title", SECRET, "user2", "2030-01-02T14:00:00.987654321+02:00");
    }
}
