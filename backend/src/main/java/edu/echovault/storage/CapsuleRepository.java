package edu.echovault.storage;

import edu.echovault.model.Capsule;
import edu.echovault.api.dto.CapsuleMetadata;

import java.util.List;
import java.util.Optional;

/** Persistence boundary; implementations must not log capsules or their messages. */
public interface CapsuleRepository {
    /**
     * Saves a complete new capsule without replacing an existing capsule ID.
     * Does not perform creation-time validation or change status/timestamps.
     *
     * @throws IllegalArgumentException if the capsule or a required field is missing/blank
     * @throws CapsuleStorageException if the ID exists, serialization fails, or storage fails
     */
    void save(Capsule capsule);

    /**
     * Confirms PENDING-to-LOCKED with a conditional status-only update. Normal return
     * confirms LOCKED, including a bounded reconciliation of a lost update response.
     * Never creates a missing record or downgrades UNLOCKED. Failure must not be
     * interpreted as proof the update did not commit.
     *
     * @throws IllegalArgumentException if capsuleId is missing/blank
     * @throws CapsuleStorageException for missing/conflicting/malformed state or unknown outcome
     */
    void markScheduled(String capsuleId);

    /**
     * Retrieves a complete stored capsule, including its private message, for internal use.
     * This operation does not authorize access and is not a metadata listing operation.
     *
     * @return empty only when no capsule with that ID exists
     * @throws IllegalArgumentException if capsuleId is missing/blank
     * @throws CapsuleStorageException if the stored record is malformed or storage fails
     */
    Optional<Capsule> findById(String capsuleId);

    /** Strong message-free base-table snapshot for the unlock workflow. */
    Optional<StoredUnlockCapsule> findUnlockById(String capsuleId);

    /** Atomic LOCKED-to-UNLOCKED update against a service-validated snapshot.
     * Normal return confirms this transition; failures require bounded strong reconciliation.
     */
    void unlock(StoredUnlockCapsule expected, java.time.Instant unlockedAt);

    /** After queue acceptance, set only notificationPublished=true against the exact unlocked snapshot.
     * Failures require bounded strong reconciliation; never resets confirmed publication.
     */
    void confirmNotificationPublished(StoredUnlockCapsule expected);

    /** Strong base-table detail projection; untrusted fields are authorized/validated in the service. */
    Optional<StoredCapsuleDetail> findDetailById(String capsuleId);

    /**
     * Retrieves only this recipient's public metadata, ordered by ascending unlock time.
     * Consumes all storage pages; returns an empty list when no capsules exist.
     * Never fetches full records or private messages. Does not authorize the caller.
     *
     * @throws IllegalArgumentException if recipientId is missing/blank
     * @throws CapsuleStorageException if storage fails or projected data is invalid,
     *         including any returned recipient that differs from the requested one
     */
    List<CapsuleMetadata> findMetadataByRecipient(String recipientId);
}
