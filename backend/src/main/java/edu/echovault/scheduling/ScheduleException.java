package edu.echovault.scheduling;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;

/**
 * Scheduling failure with category-owned messages and value-free type diagnostics.
 * Never retains the original throwable, its messages, response bodies, or suppressed
 * exceptions. No HTTP mapping is defined in Batch 1.
 */
public final class ScheduleException extends RuntimeException {
    public enum Reason {
        INVALID_REQUEST,
        DEPENDENCY_FAILURE,
        CONFLICT,
        OUTCOME_UNKNOWN
    }

    private final Reason reason;
    private final String exceptionClass;
    private final String rootCauseClass;

    public ScheduleException(Reason reason) {
        this(reason, null);
    }

    /** Extracts class names only; a timeout may warrant OUTCOME_UNKNOWN, not confirmed failure. */
    public ScheduleException(Reason reason, Throwable failure) {
        // Fix the cause as null and disable suppression so raw exceptions cannot be attached later.
        super(messageFor(reason), null, false, true);
        this.reason = reason;
        this.exceptionClass = failure == null ? null : failure.getClass().getName();
        this.rootCauseClass = failure == null ? null : rootCause(failure).getClass().getName();
    }

    public Reason reason() {
        return reason;
    }

    public String exceptionClass() {
        return exceptionClass;
    }

    public String rootCauseClass() {
        return rootCauseClass;
    }

    private static String messageFor(Reason reason) {
        return switch (Objects.requireNonNull(reason, "reason is required")) {
            case INVALID_REQUEST -> "Scheduling request is invalid.";
            case DEPENDENCY_FAILURE -> "Scheduling dependency failed.";
            case CONFLICT -> "Existing schedule has incompatible configuration.";
            case OUTCOME_UNKNOWN -> "Scheduling outcome is unknown; reconciliation is required.";
        };
    }

    private static Throwable rootCause(Throwable failure) {
        var seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        Throwable root = failure;
        while (seen.add(root) && root.getCause() != null && !seen.contains(root.getCause())) {
            root = root.getCause();
        }
        return root;
    }
}
