package edu.echovault.scheduling;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.SocketTimeoutException;

import static org.junit.jupiter.api.Assertions.*;

class ScheduleExceptionTest {
    private static final String SECRET = "PRIVATE_MESSAGE_SENTINEL credentials=secret raw-response=secret";

    @ParameterizedTest
    @EnumSource(ScheduleException.Reason.class)
    void preservesFailureCategoryAndUsesOnlyCategoryOwnedMessages(ScheduleException.Reason reason) {
        var failure = new ScheduleException(reason);

        String expected = switch (reason) {
            case INVALID_REQUEST -> "Scheduling request is invalid.";
            case DEPENDENCY_FAILURE -> "Scheduling dependency failed.";
            case CONFLICT -> "Existing schedule has incompatible configuration.";
            case OUTCOME_UNKNOWN -> "Scheduling outcome is unknown; reconciliation is required.";
        };
        assertEquals(reason, failure.reason());
        assertEquals(expected, failure.getMessage());
        assertNull(failure.exceptionClass());
        assertNull(failure.rootCauseClass());
        assertNull(failure.getCause());
    }

    @Test
    void representsAmbiguousTimeoutWithoutClaimingConfirmedFailure() {
        var source = new IllegalStateException(SECRET, new SocketTimeoutException(SECRET));
        var failure = new ScheduleException(ScheduleException.Reason.OUTCOME_UNKNOWN, source);

        assertEquals(ScheduleException.Reason.OUTCOME_UNKNOWN, failure.reason());
        assertTrue(failure.getMessage().contains("reconciliation"));
        assertEquals(IllegalStateException.class.getName(), failure.exceptionClass());
        assertEquals(SocketTimeoutException.class.getName(), failure.rootCauseClass());
        assertNull(failure.getCause());
    }

    @ParameterizedTest
    @EnumSource(ScheduleException.Reason.class)
    void excludesRawMessagesCausesAndSuppressedFailuresFromDiagnostics(ScheduleException.Reason reason) {
        var source = new IllegalStateException(SECRET, new SocketTimeoutException(SECRET));
        source.addSuppressed(new RuntimeException(SECRET));
        var failure = new ScheduleException(reason, source);
        failure.addSuppressed(source);
        var output = new StringWriter();
        failure.printStackTrace(new PrintWriter(output));

        assertFalse(output.toString().contains(SECRET));
        assertFalse(failure.toString().contains(SECRET));
        assertFalse(failure.getLocalizedMessage().contains(SECRET));
        assertEquals(0, failure.getSuppressed().length);
        assertThrows(IllegalStateException.class, () -> failure.initCause(source));
        assertEquals(IllegalStateException.class.getName(), failure.exceptionClass());
        assertEquals(SocketTimeoutException.class.getName(), failure.rootCauseClass());
    }

    @Test
    void handlesCyclicCauseChainsWithoutRetainingThem() {
        var first = new IllegalStateException(SECRET);
        var second = new RuntimeException(SECRET, first);
        first.initCause(second);

        var failure = new ScheduleException(ScheduleException.Reason.DEPENDENCY_FAILURE, first);

        assertEquals(RuntimeException.class.getName(), failure.rootCauseClass());
        assertNull(failure.getCause());
    }

    @Test
    void rejectsMissingFailureCategory() {
        assertThrows(NullPointerException.class, () -> new ScheduleException(null));
    }
}
