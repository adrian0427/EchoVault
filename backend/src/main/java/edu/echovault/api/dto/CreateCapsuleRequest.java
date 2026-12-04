package edu.echovault.api.dto;

/** Matches the frontend request fields; sender identity is supplied separately. */
public record CreateCapsuleRequest(
        String title,
        String message,
        String recipient,
        String unlockDateTime) {

    @Override
    public String toString() {
        return "CreateCapsuleRequest[message=<redacted>]";
    }
}
