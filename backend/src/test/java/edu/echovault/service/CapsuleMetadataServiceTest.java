package edu.echovault.service;

import edu.echovault.api.dto.CapsuleMetadata;
import edu.echovault.model.CapsuleStatus;
import edu.echovault.storage.CapsuleRepository;
import edu.echovault.storage.CapsuleStorageException;
import edu.echovault.validation.CapsuleCreationValidator;
import edu.echovault.validation.CapsuleValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CapsuleMetadataServiceTest {
    private final CapsuleRepository repository = mock(CapsuleRepository.class);
    private final Clock clock = Clock.fixed(Instant.parse("2030-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final CapsuleService service = CapsuleService.legacyUnscheduled(repository, new CapsuleCreationValidator(clock), clock);

    @ParameterizedTest
    @ValueSource(strings = {"user1", "user2"})
    void delegatesOnlyTheResolvedRecipientAndPreservesAllStatusesIncludingOverduePending(String recipient) {
        var metadata = List.of(
                new CapsuleMetadata("one", "Title", "user1", "2000-01-01T00:00:00Z", CapsuleStatus.PENDING),
                new CapsuleMetadata("two", "Title", "user2", "2001-01-01T00:00:00Z", CapsuleStatus.LOCKED),
                new CapsuleMetadata("three", "Title", "user1", "2002-01-01T00:00:00Z", CapsuleStatus.UNLOCKED));
        when(repository.findMetadataByRecipient(recipient)).thenReturn(metadata);
        assertEquals(metadata, service.findMetadataByRecipient(recipient));
        verify(repository).findMetadataByRecipient(recipient);
        verifyNoMoreInteractions(repository);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "user3", "USER1"})
    void invalidIdentityDoesNotReachStorage(String recipient) {
        assertThrows(CapsuleValidationException.class, () -> service.findMetadataByRecipient(recipient));
        verifyNoInteractions(repository);
    }

    @Test
    void returnsEmptyList() {
        when(repository.findMetadataByRecipient("user2")).thenReturn(List.of());
        assertEquals(List.of(), service.findMetadataByRecipient("user2"));
    }

    @Test
    void propagatesStorageFailures() {
        var failure = new CapsuleStorageException(CapsuleStorageException.Reason.DEPENDENCY_FAILURE, "Storage failed");
        when(repository.findMetadataByRecipient("user2")).thenThrow(failure);
        assertSame(failure, assertThrows(CapsuleStorageException.class, () -> service.findMetadataByRecipient("user2")));
    }
}
