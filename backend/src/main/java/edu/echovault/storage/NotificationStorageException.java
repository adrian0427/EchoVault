package edu.echovault.storage;

/** Notification storage failure category independent of AWS. */
public final class NotificationStorageException extends RuntimeException {
    public enum Reason {
        DUPLICATE_ID,
        DEPENDENCY_FAILURE,
        INVALID_RECORD
    }

    private final Reason reason;
    private final StorageFailureDetails details;

    public NotificationStorageException(Reason reason, String message) {
        this(reason, message, null, null);
    }

    public NotificationStorageException(Reason reason, String message, Throwable safeCause) {
        this(reason, message, safeCause, null);
    }

    public NotificationStorageException(Reason reason, String message, Throwable safeCause,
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
