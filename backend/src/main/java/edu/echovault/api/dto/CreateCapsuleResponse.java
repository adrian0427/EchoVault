package edu.echovault.api.dto;

import edu.echovault.model.CapsuleStatus;

/** Public creation response; private message and internal storage fields are absent. */
public record CreateCapsuleResponse(
        String id, String title, String recipient, String unlockDateTime, CapsuleStatus status) {
    @Override
    public String toString() {
        return "CreateCapsuleResponse[id=" + id + ", status=" + status + "]";
    }
}
