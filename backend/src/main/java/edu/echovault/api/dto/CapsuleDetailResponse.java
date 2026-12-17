package edu.echovault.api.dto;

import edu.echovault.model.CapsuleStatus;

/** Authorized seven-field response; the message is deliberately excluded from diagnostics. */
public record CapsuleDetailResponse(String id, String title, String message, String sender,
                                    String unlockDateTime, String unlockedAt, CapsuleStatus status) {
    @Override
    public String toString() {
        return "CapsuleDetailResponse[content=<redacted>]";
    }
}
