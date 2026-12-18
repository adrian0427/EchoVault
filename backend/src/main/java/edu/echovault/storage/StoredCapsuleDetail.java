package edu.echovault.storage;

/** Internal read projection. Untrusted fields are interpreted only after service authorization. */
public record StoredCapsuleDetail(String capsuleId, String recipientId, String senderId,
                                  String title, String message, String createdAt,
                                  String unlockDateTime, String status, String unlockedAt) {
    @Override
    public String toString() {
        return "StoredCapsuleDetail[content=<redacted>]";
    }
}
