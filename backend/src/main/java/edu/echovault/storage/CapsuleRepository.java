package edu.echovault.storage;

import edu.echovault.model.Capsule;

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
     * Retrieves a complete stored capsule, including its private message, for internal use.
     * This operation does not authorize access and is not a metadata listing operation.
     *
     * @return empty only when no capsule with that ID exists
     * @throws IllegalArgumentException if capsuleId is missing/blank
     * @throws CapsuleStorageException if the stored record is malformed or storage fails
     */
    Optional<Capsule> findById(String capsuleId);
}
