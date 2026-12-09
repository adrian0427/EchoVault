package edu.echovault.scheduling;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScheduleRequestTest {
    private static final String ID = "550e8400-e29b-41d4-a716-446655440000";
    private static final Instant UNLOCK = Instant.parse("2030-01-01T12:34:56.123456789Z");

    @Test
    void retainsCanonicalIdAndCompleteFractionalInstant() {
        var request = new ScheduleRequest(ID, UNLOCK);

        assertEquals(ID, request.capsuleId());
        assertEquals(UNLOCK, request.unlockDateTime());
        assertEquals(123456789, request.unlockDateTime().getNano());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\n", "capsule-1", "1-1-1-1-1",
            "550E8400-E29B-41D4-A716-446655440000",
            "550e8400e29b41d4a716446655440000",
            "550e8400-e29b-41d4-a716-44665544000g",
            " 550e8400-e29b-41d4-a716-446655440000",
            "550e8400-e29b-41d4-a716-446655440000\n",
            "PRIVATE_MESSAGE_SENTINEL credentials=secret"})
    void rejectsInvalidIdsWithoutEchoingSubmittedValues(String id) {
        var failure = assertThrows(IllegalArgumentException.class, () -> new ScheduleRequest(id, UNLOCK));

        assertEquals("capsuleId must be a canonical lowercase UUID", failure.getMessage());
        assertNull(failure.getCause());
    }

    @Test
    void rejectsNullUnlockTimestamp() {
        var failure = assertThrows(IllegalArgumentException.class, () -> new ScheduleRequest(ID, null));

        assertEquals("unlockDateTime is required", failure.getMessage());
    }

    @Test
    void representsHistoricalTimestampsWithoutConsultingCurrentTime() {
        Instant historical = Instant.parse("2000-01-01T00:00:00.987654321Z");

        assertEquals(historical, new ScheduleRequest(ID, historical).unlockDateTime());
    }

    @Test
    void contractContainsOnlyIdentifierAndTimestampWithoutPrivateContent() {
        var components = ScheduleRequest.class.getRecordComponents();

        assertEquals(List.of("capsuleId", "unlockDateTime"),
                Arrays.stream(components).map(component -> component.getName()).toList());
        assertEquals(List.of(String.class, Instant.class),
                Arrays.stream(components).map(component -> component.getType()).toList());
        assertEquals("ScheduleRequest[capsuleId=" + ID + ", unlockDateTime=" + UNLOCK + "]",
                new ScheduleRequest(ID, UNLOCK).toString());
    }
}
