package edu.echovault.scheduling;

import java.time.DateTimeException;
import java.time.Instant;

/** Shared original-time policy; callers supply a captured or freshly read clock instant. */
public final class SchedulingEligibility {
    private SchedulingEligibility() { }

    public static boolean isEligible(Instant unlockDateTime, Instant now) {
        if (unlockDateTime == null || now == null) return false;
        try {
            return !unlockDateTime.isBefore(now.plusSeconds(120));
        } catch (DateTimeException | ArithmeticException failure) {
            return false;
        }
    }
}
