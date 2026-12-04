package edu.echovault.service;

import edu.echovault.api.dto.CreateCapsuleRequest;
import edu.echovault.api.dto.CreateCapsuleResponse;
import edu.echovault.api.dto.CapsuleMetadata;
import edu.echovault.model.Capsule;
import edu.echovault.model.CapsuleStatus;
import edu.echovault.storage.CapsuleRepository;
import edu.echovault.validation.CapsuleCreationValidator;
import edu.echovault.validation.CapsuleValidationException;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.List;
import java.util.UUID;

/** Capsule workflows independent of AWS and HTTP. */
public final class CapsuleService {
    private final CapsuleRepository repository;
    private final CapsuleCreationValidator validator;
    private final Clock clock;

    public CapsuleService(CapsuleRepository repository, CapsuleCreationValidator validator, Clock clock) {
        this.repository = Objects.requireNonNull(repository);
        this.validator = Objects.requireNonNull(validator);
        this.clock = Objects.requireNonNull(clock);
    }

    public CreateCapsuleResponse create(CreateCapsuleRequest request, String senderId) {
        Instant now = clock.instant();
        Instant unlockTime = validator.validate(request, senderId, now);
        var capsule = new Capsule(UUID.randomUUID().toString(), senderId, request.recipient(),
                request.title(), request.message(), now, unlockTime, CapsuleStatus.PENDING);
        // Conditional storage prevents overwrites; duplicate UUIDs propagate as safe internal errors.
        repository.save(capsule);
        return new CreateCapsuleResponse(capsule.capsuleId(), capsule.title(), capsule.recipientId(),
                capsule.unlockDateTime().toString(), capsule.status());
    }

    public List<CapsuleMetadata> findMetadataByRecipient(String recipientId) {
        if (!"user1".equals(recipientId) && !"user2".equals(recipientId)) {
            throw new CapsuleValidationException("recipientId must be user1 or user2");
        }
        return repository.findMetadataByRecipient(recipientId);
    }
}
