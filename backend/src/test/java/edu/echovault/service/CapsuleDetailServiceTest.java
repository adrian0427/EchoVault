package edu.echovault.service;

import edu.echovault.model.CapsuleStatus;
import edu.echovault.storage.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.*;
import java.util.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static edu.echovault.service.CapsuleDetailException.Reason.*;

class CapsuleDetailServiceTest {
    static final String ID = "550e8400-e29b-41d4-a716-446655440000";
    static final String SECRET = "PRIVATE_MESSAGE_SENTINEL credentials=secret";
    static final Instant SCHEDULED = Instant.parse("2030-01-01T00:00:00.123456789Z");
    static final Instant NOW = Instant.parse("2030-01-01T01:00:00Z");
    final CapsuleRepository repository = mock(CapsuleRepository.class);
    final CapsuleDetailService service = new CapsuleDetailService(repository, Clock.fixed(NOW, ZoneOffset.UTC));

    static StoredCapsuleDetail valid() {
        return new StoredCapsuleDetail(ID,"user2","user1","Title",SECRET,"2029-01-01T00:00:00Z",
                SCHEDULED.toString(),"UNLOCKED",SCHEDULED.plusSeconds(30).toString());
    }
    static StoredCapsuleDetail changed(String field, String value) {
        var s=valid();
        return new StoredCapsuleDetail(field.equals("id")?value:s.capsuleId(),field.equals("recipient")?value:s.recipientId(),
                field.equals("sender")?value:s.senderId(),field.equals("title")?value:s.title(),field.equals("message")?value:s.message(),
                field.equals("created")?value:s.createdAt(),field.equals("scheduled")?value:s.unlockDateTime(),
                field.equals("status")?value:s.status(),field.equals("actual")?value:s.unlockedAt());
    }
    void read(StoredCapsuleDetail value) { when(repository.findDetailById(ID)).thenReturn(Optional.of(value)); }

    @Test void intendedRecipientGetsOriginalMessageAndAuthoritativeUtcTimesWithoutWrites() {
        read(valid());var response=service.findDetail(ID,"user2");
        assertEquals(ID,response.id());assertEquals(SECRET,response.message());assertEquals("Title",response.title());
        assertEquals("user1",response.sender());assertEquals(SCHEDULED.toString(),response.unlockDateTime());
        assertEquals(SCHEDULED.plusSeconds(30).toString(),response.unlockedAt());assertEquals(CapsuleStatus.UNLOCKED,response.status());
        assertFalse(response.toString().contains(SECRET));assertFalse(valid().toString().contains(SECRET));
        verify(repository).findDetailById(ID);verifyNoMoreInteractions(repository);
    }
    @Test void missingAndOtherRecipientHaveIdenticalErrors() {
        when(repository.findDetailById(ID)).thenReturn(Optional.empty());
        var missing=assertThrows(CapsuleDetailException.class,()->service.findDetail(ID,"user2"));
        read(valid());var unauthorized=assertThrows(CapsuleDetailException.class,()->service.findDetail(ID,"user1"));
        assertEquals(CAPSULE_NOT_FOUND,missing.reason());assertEquals(missing.reason(),unauthorized.reason());
        assertEquals(missing.getMessage(),unauthorized.getMessage());assertNull(unauthorized.getCause());
    }
    @ParameterizedTest @ValueSource(strings={"status","actual","scheduled","created","message","sender"})
    void unauthorizedRecipientIsRejectedBeforeStoredFieldValidationOrClock(String field) {
        read(changed(field,null));Clock clock=mock(Clock.class);
        var failure=assertThrows(CapsuleDetailException.class,()->new CapsuleDetailService(repository,clock).findDetail(ID,"user1"));
        assertEquals(CAPSULE_NOT_FOUND,failure.reason());verifyNoInteractions(clock);
    }
    @ParameterizedTest @ValueSource(strings={"PENDING","LOCKED"})
    void nonUnlockedNeverOpensBeforeOrAfterDate(String status) {
        read(changed("status",status));
        for (Instant now:List.of(SCHEDULED.minusNanos(1),SCHEDULED,SCHEDULED.plusSeconds(3600))) {
            var failure=assertThrows(CapsuleDetailException.class,()->new CapsuleDetailService(repository,Clock.fixed(now,ZoneOffset.UTC)).findDetail(ID,"user2"));
            assertEquals(CAPSULE_LOCKED,failure.reason());assertFalse(failure.toString().contains(SECRET));
        }
    }
    @Test void futureUnlockedCannotExposeMessage() {
        read(changed("scheduled",NOW.plusNanos(1).toString()));
        assertEquals(CAPSULE_LOCKED,assertThrows(CapsuleDetailException.class,()->service.findDetail(ID,"user2")).reason());
    }
    @Test void exactScheduledAndActualBoundaryIsInclusive() {
        read(changed("actual",SCHEDULED.toString()));
        var exact=new CapsuleDetailService(repository,Clock.fixed(SCHEDULED,ZoneOffset.UTC));
        assertEquals(SECRET,exact.findDetail(ID,"user2").message());
        var early=new CapsuleDetailService(repository,Clock.fixed(SCHEDULED.minusNanos(1),ZoneOffset.UTC));
        assertEquals(CAPSULE_LOCKED,assertThrows(CapsuleDetailException.class,()->early.findDetail(ID,"user2")).reason());
    }
    static Stream<Arguments> invalidRecords() {
        var values=new ArrayList<Arguments>();
        for (String field:List.of("actual","scheduled","created")) {
            for(String value:new String[]{null,""," ",SECRET,"+10000-01-01T00:00:00Z","-0001-01-01T00:00:00Z"})values.add(Arguments.of(field,value));
        }
        for (String field:List.of("status","sender","title","message")) {
            for(String value:new String[]{null,""," "})values.add(Arguments.of(field,value));
        }
        values.add(Arguments.of("actual",SCHEDULED.minusNanos(1).toString()));
        values.add(Arguments.of("actual",NOW.plusNanos(1).toString()));
        values.add(Arguments.of("created",SCHEDULED.plusNanos(1).toString()));
        values.add(Arguments.of("status","UNKNOWN"));values.add(Arguments.of("sender","attacker"));
        values.add(Arguments.of("id","other"));values.add(Arguments.of("title","x".repeat(201)));
        values.add(Arguments.of("message","x".repeat(10001)));return values.stream();
    }
    @ParameterizedTest @MethodSource("invalidRecords")
    void invalidStoredDataNeverReturnsContentOrRawParsingCause(String field,String value) {
        read(changed(field,value));
        var failure=assertThrows(CapsuleStorageException.class,()->service.findDetail(ID,"user2"));
        assertEquals(CapsuleStorageException.Reason.INVALID_RECORD,failure.reason());assertNull(failure.getCause());
        var trace=new StringWriter();failure.printStackTrace(new PrintWriter(trace));assertFalse(trace.toString().contains(SECRET));
    }
    @ParameterizedTest @NullAndEmptySource
    @ValueSource(strings={" ","1-1-1-1-1","550E8400-E29B-41D4-A716-446655440000","550e8400-e29b-41d4-a716-446655440000 ","%2F","PRIVATE_MESSAGE_SENTINEL"})
    void invalidIdsNeverReachStorage(String id) {
        assertEquals(INVALID_CAPSULE_ID,assertThrows(CapsuleDetailException.class,()->service.findDetail(id,"user2")).reason());
        verifyNoInteractions(repository);
    }
    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={"user3","USER1","user1,user2"})
    void invalidRequestersNeverReachStorage(String user) {
        assertEquals(INVALID_DEMO_USER,assertThrows(CapsuleDetailException.class,()->service.findDetail(ID,user)).reason());verifyNoInteractions(repository);
    }
    @Test void storedOffsetsNormalizeToUtcWithoutGuessingActualUnlockTime() {
        read(changed("actual","2030-01-01T01:00:30.123456789+01:00"));
        assertEquals("2030-01-01T00:00:30.123456789Z",service.findDetail(ID,"user2").unlockedAt());
    }
    @Test void storageDependencyFailurePropagatesAndDoesNotTriggerAnotherRead() {
        var failure=new CapsuleStorageException(CapsuleStorageException.Reason.DEPENDENCY_FAILURE,"Storage unavailable");
        when(repository.findDetailById(ID)).thenThrow(failure);
        assertSame(failure,assertThrows(CapsuleStorageException.class,()->service.findDetail(ID,"user2")));
        verify(repository).findDetailById(ID);verifyNoMoreInteractions(repository);
    }
}
