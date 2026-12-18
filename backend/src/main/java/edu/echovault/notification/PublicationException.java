package edu.echovault.notification;

/** Value-free failures safe for automatic Lambda reporting. No SDK/body causes retained. */
public final class PublicationException extends RuntimeException {
    public enum Reason { INVALID_EVENT, DEPENDENCY_FAILURE, OUTCOME_UNKNOWN, CONFIRMATION_CONFLICT, CONFIRMATION_UNKNOWN }
    private final Reason reason;
    public PublicationException(Reason reason) {
        super("Unlock event publication failed: " + reason.name());
        this.reason = reason;
    }
    public Reason reason() { return reason; }
}
