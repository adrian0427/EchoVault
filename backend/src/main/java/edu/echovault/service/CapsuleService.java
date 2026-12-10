package edu.echovault.service;

import edu.echovault.api.dto.CreateCapsuleRequest;
import edu.echovault.api.dto.CreateCapsuleResponse;
import edu.echovault.api.dto.CapsuleMetadata;
import edu.echovault.model.Capsule;
import edu.echovault.model.CapsuleStatus;
import edu.echovault.storage.CapsuleRepository;
import edu.echovault.scheduling.ScheduleException;
import edu.echovault.scheduling.ScheduleRequest;
import edu.echovault.scheduling.ScheduleService;
import edu.echovault.scheduling.SchedulingEligibility;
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

    private enum CreationMode { SCHEDULED, LEGACY, DISABLED }
    private final CreationMode creationMode;
    private final ScheduleService scheduler;

    /** Scheduled creation: a missing scheduler is an error, never a legacy fallback. */
    public CapsuleService(CapsuleRepository repository, CapsuleCreationValidator validator,
                          Clock clock, ScheduleService scheduler) {
        this(repository, validator, clock, Objects.requireNonNull(scheduler, "scheduler is required"), CreationMode.SCHEDULED);
    }

    /** Explicit Sprint 1 regression-test path only; never used by production configuration. */
    public static CapsuleService legacyUnscheduled(CapsuleRepository repository,
                                                   CapsuleCreationValidator validator, Clock clock) {
        return new CapsuleService(repository, validator, clock, null, CreationMode.LEGACY);
    }

    private CapsuleService(CapsuleRepository repository, CapsuleCreationValidator validator,
                           Clock clock, ScheduleService scheduler, CreationMode mode) {
        this.repository = Objects.requireNonNull(repository);
        this.validator = Objects.requireNonNull(validator);
        this.clock = Objects.requireNonNull(clock);
        this.creationMode = mode;
        this.scheduler = mode == CreationMode.SCHEDULED ? Objects.requireNonNull(scheduler) : null;
    }

    /** Metadata-only production construction cannot accidentally create unscheduled capsules. */
    public static CapsuleService metadataOnly(CapsuleRepository repository, Clock clock) {
        return new CapsuleService(repository, new CapsuleCreationValidator(clock), clock, null, CreationMode.DISABLED);
    }

    public CreateCapsuleResponse create(CreateCapsuleRequest request, String senderId) {
        if (creationMode == CreationMode.DISABLED) throw new IllegalStateException("Creation is unavailable in metadata-only service");
        Instant now = clock.instant();
        Instant unlockTime = validator.validate(request, senderId, now);
        if (scheduler != null && !SchedulingEligibility.isEligible(unlockTime, now)) {
            throw new CapsuleValidationException("unlockDateTime must be at least two minutes in the future");
        }
        var capsule = new Capsule(UUID.randomUUID().toString(), senderId, request.recipient(),
                request.title(), request.message(), now, unlockTime, CapsuleStatus.PENDING);
        // Conditional storage prevents overwrites; duplicate UUIDs propagate as safe internal errors.
        repository.save(capsule);
        CapsuleStatus confirmedStatus = CapsuleStatus.PENDING;
        if (scheduler != null) {
            try {
                scheduler.schedule(new ScheduleRequest(capsule.capsuleId(), unlockTime));
            } catch (ScheduleException failure) {
                throw CapsuleCreationException.scheduling(capsule.capsuleId(), failure);
            } catch (RuntimeException failure) {
                throw CapsuleCreationException.scheduling(capsule.capsuleId(),
                        new ScheduleException(ScheduleException.Reason.OUTCOME_UNKNOWN, failure));
            }
            try {
                repository.markScheduled(capsule.capsuleId());
            } catch (RuntimeException failure) {
                throw CapsuleCreationException.statusConfirmation(capsule.capsuleId(), failure);
            }
            confirmedStatus = CapsuleStatus.LOCKED;
        }
        return new CreateCapsuleResponse(capsule.capsuleId(), capsule.title(), capsule.recipientId(),
                capsule.unlockDateTime().toString(), confirmedStatus);
    }

    public List<CapsuleMetadata> findMetadataByRecipient(String recipientId) {
        if (!"user1".equals(recipientId) && !"user2".equals(recipientId)) {
            throw new CapsuleValidationException("recipientId must be user1 or user2");
        }
        return repository.findMetadataByRecipient(recipientId);
    }
}
