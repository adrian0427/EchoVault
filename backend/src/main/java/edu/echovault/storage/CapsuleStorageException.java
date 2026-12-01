package edu.echovault.storage;

/** Storage failure category independent of AWS; messages and causes must be value-free. */
public final class CapsuleStorageException extends RuntimeException {
    public enum Reason {
        DUPLICATE_ID,
        DEPENDENCY_FAILURE,
        INVALID_RECORD
    }

    private final Reason reason;

    public CapsuleStorageException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public CapsuleStorageException(Reason reason, String message, Throwable safeCause) {
        super(message, safeCause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
