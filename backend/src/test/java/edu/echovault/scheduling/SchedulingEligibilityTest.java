package edu.echovault.scheduling;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

class SchedulingEligibilityTest {
    @Test
    void usesSuppliedInstantWithExactNanosecondBoundaryAndNoRounding() {
        Instant now = Instant.parse("2030-01-01T00:00:00.123456789Z");
        assertTrue(SchedulingEligibility.isEligible(now.plusSeconds(120), now));
        assertTrue(SchedulingEligibility.isEligible(now.plusSeconds(120).plusNanos(1), now));
        assertFalse(SchedulingEligibility.isEligible(now.plusSeconds(120).minusNanos(1), now));
        assertFalse(SchedulingEligibility.isEligible(now.minusSeconds(1), now));
        assertFalse(SchedulingEligibility.isEligible(null, now));
        assertFalse(SchedulingEligibility.isEligible(now, null));
        assertFalse(SchedulingEligibility.isEligible(Instant.MAX, Instant.MAX));
    }
}
