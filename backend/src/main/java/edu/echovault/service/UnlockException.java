package edu.echovault.service;

/** Fixed, value-free failures safe for Lambda's automatic exception reporting. */
public final class UnlockException extends RuntimeException {
    public enum Reason { INVALID_RECORD, DEPENDENCY_FAILURE, STATE_CONFLICT, OUTCOME_UNKNOWN }
    private final Reason reason;
    public UnlockException(Reason reason) {
        super("Scheduled unlock failed: " + reason.name());
        this.reason = reason;
    }
    public Reason reason() { return reason; }
}
