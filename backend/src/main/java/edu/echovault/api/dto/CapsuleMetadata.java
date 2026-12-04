package edu.echovault.api.dto;

import edu.echovault.model.CapsuleStatus;

/** Public metadata only, for every status; never carries private message contents. */
public record CapsuleMetadata(
        String id, String title, String sender, String unlockDateTime, CapsuleStatus status) {
    @Override
    public String toString() {
        return "CapsuleMetadata[id=" + id + ", status=" + status + "]";
    }
}
