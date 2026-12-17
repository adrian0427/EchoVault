package edu.echovault.storage;

/** Storage failure category independent of AWS; messages and causes must be value-free. */
public final class CapsuleStorageException extends RuntimeException {
    public enum Reason {
        DUPLICATE_ID,
        DEPENDENCY_FAILURE,
        NOT_FOUND,
        STATE_CONFLICT,
        OUTCOME_UNKNOWN,
        INVALID_RECORD
    }

    private final Reason reason;
    private final StorageFailureDetails details;

    public CapsuleStorageException(Reason reason, String message) {
        this(reason, message, null, null);
    }

    public CapsuleStorageException(Reason reason, String message, Throwable safeCause) {
        this(reason, message, safeCause, null);
    }

    public CapsuleStorageException(Reason reason, String message, Throwable safeCause,
                                   StorageFailureDetails details) {
        super(message, safeCause);
        this.reason = reason;
        this.details = details;
    }

    public StorageFailureDetails details() {
        return details;
    }

    public Reason reason() {
        return reason;
    }
}
