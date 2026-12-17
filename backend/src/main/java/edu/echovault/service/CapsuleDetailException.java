package edu.echovault.service;

/** Fixed domain errors: no submitted/stored values, causes or private contents. */
public final class CapsuleDetailException extends RuntimeException {
    public enum Reason { INVALID_DEMO_USER, INVALID_CAPSULE_ID, CAPSULE_NOT_FOUND, CAPSULE_LOCKED }
    private final Reason reason;

    public CapsuleDetailException(Reason reason) {
        super(switch (reason) {
            case INVALID_DEMO_USER -> "Select exactly one valid demo user using X-Demo-User.";
            case INVALID_CAPSULE_ID -> "capsuleId must be a canonical lowercase UUID.";
            case CAPSULE_NOT_FOUND -> "Capsule not found.";
            case CAPSULE_LOCKED -> "This capsule is not available to open yet.";
        });
        this.reason = reason;
    }

    public Reason reason() { return reason; }
}
