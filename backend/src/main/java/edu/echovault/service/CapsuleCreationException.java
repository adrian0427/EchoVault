package edu.echovault.service;

import edu.echovault.scheduling.ScheduleException;
import edu.echovault.storage.CapsuleStorageException;

/** Incomplete creation after initial persistence; retains only safe recovery diagnostics. */
public final class CapsuleCreationException extends RuntimeException {
    public enum Kind { SCHEDULING_FAILED, SCHEDULING_OUTCOME_UNKNOWN, SCHEDULING_INCOMPLETE }
    public enum Stage { SCHEDULING, STATUS_CONFIRMATION }

    private final String capsuleId;
    private final Kind kind;
    private final ScheduleException.Reason schedulingReason;
    private final CapsuleStorageException.Reason storageReason;
    private final String exceptionClass;
    private final String rootCauseClass;

    private CapsuleCreationException(String capsuleId, Kind kind, ScheduleException.Reason reason, Throwable failure) {
        super(messageFor(kind), null, false, true);
        this.capsuleId = capsuleId;
        this.kind = kind;
        this.schedulingReason = reason;
        // Reuse the scheduling boundary's class-only sanitization; never retain raw causes.
        var diagnostic = failure instanceof ScheduleException scheduled ? scheduled
                : new ScheduleException(ScheduleException.Reason.OUTCOME_UNKNOWN, failure);
        this.storageReason = failure instanceof CapsuleStorageException stored ? stored.reason() : null;
        this.exceptionClass = diagnostic.exceptionClass() == null
                ? failure.getClass().getName() : diagnostic.exceptionClass();
        this.rootCauseClass = diagnostic.rootCauseClass();
    }

    public static CapsuleCreationException scheduling(String capsuleId, ScheduleException failure) {
        Kind kind = failure.reason() == ScheduleException.Reason.OUTCOME_UNKNOWN
                ? Kind.SCHEDULING_OUTCOME_UNKNOWN : Kind.SCHEDULING_FAILED;
        // The boundary already sanitized the source; preserve its useful original type names.
        return new CapsuleCreationException(capsuleId, kind, failure.reason(), failure);
    }

    public static CapsuleCreationException statusConfirmation(String capsuleId, RuntimeException failure) {
        return new CapsuleCreationException(capsuleId, Kind.SCHEDULING_INCOMPLETE, null, failure);
    }

    public String capsuleId() { return capsuleId; }
    public CapsuleStorageException.Reason storageReason() { return storageReason; }
    public Kind kind() { return kind; }
    public Stage stage() { return scheduleConfirmed() ? Stage.STATUS_CONFIRMATION : Stage.SCHEDULING; }
    public ScheduleException.Reason schedulingReason() { return schedulingReason; }
    public boolean scheduleConfirmed() { return kind == Kind.SCHEDULING_INCOMPLETE; }
    public boolean statusConfirmed() { return false; }
    public String exceptionClass() { return exceptionClass; }
    public String rootCauseClass() { return rootCauseClass; }

    private static String messageFor(Kind kind) {
        String detail = switch (kind) {
            case SCHEDULING_FAILED -> "Capsule scheduling could not be completed.";
            case SCHEDULING_OUTCOME_UNKNOWN -> "Capsule scheduling outcome is unknown.";
            case SCHEDULING_INCOMPLETE -> "Scheduling was confirmed, but the saved capsule status could not be confirmed.";
        };
        return detail + " A capsule may already have been saved. Check your records before creating another.";
    }
}
