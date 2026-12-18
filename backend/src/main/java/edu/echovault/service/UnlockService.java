package edu.echovault.service;

import edu.echovault.storage.CapsuleRepository;
import edu.echovault.notification.UnlockEventPublisher;
import edu.echovault.notification.UnlockNotificationEvent;
import edu.echovault.notification.PublicationException;
import edu.echovault.storage.CapsuleStorageException;
import edu.echovault.storage.StoredUnlockCapsule;
import java.time.Clock;
import java.time.Instant;
import java.time.DateTimeException;
import java.util.Objects;
import static edu.echovault.service.UnlockException.Reason.*;

/** Story #5 / #63-67: no private message or AWS request types. Publication is explicitly injected. */
public final class UnlockService {
    public enum Outcome { UNLOCKED, ALREADY_UNLOCKED, RECONCILED_UNLOCKED, MISSING, EARLY, INELIGIBLE }
    public record Result(Outcome outcome, Instant unlockedAt, Boolean notificationPublished) {
        public boolean transitionConfirmed() { return outcome == Outcome.UNLOCKED; }
    }
    private final CapsuleRepository repository;
    private final Clock clock;
    private final UnlockEventPublisher publisher;
    public UnlockService(CapsuleRepository repository, Clock clock) {
        this.repository = Objects.requireNonNull(repository);
        this.clock = Objects.requireNonNull(clock);
        this.publisher = null; // Explicit Batch 2 state-only composition while queue integration is unavailable.
    }
    public UnlockService(CapsuleRepository repository, Clock clock, UnlockEventPublisher publisher) {
        this.repository = Objects.requireNonNull(repository);
        this.clock = Objects.requireNonNull(clock);
        this.publisher = Objects.requireNonNull(publisher);
    }

    public enum RecoveryState { ELIGIBLE, ALREADY_PUBLISHED, MISSING, INELIGIBLE }

    /** Operator discovery validation; strong message-free read, never writes or publishes. */
    public RecoveryState publicationRecoveryState(String capsuleId) {
        StoredUnlockCapsule stored = recoverySnapshot(capsuleId);
        if (stored == null) return RecoveryState.MISSING;
        if (!"UNLOCKED".equals(stored.status())) return RecoveryState.INELIGIBLE;
        return stored.notificationPublished() ? RecoveryState.ALREADY_PUBLISHED : RecoveryState.ELIGIBLE;
    }

    /** #90/#73: re-read and validate; this entry point cannot execute an unlock transition. */
    public Result recoverPublication(String capsuleId) {
        if (publisher == null) throw new IllegalStateException("Recovery publisher is required.");
        StoredUnlockCapsule stored = recoverySnapshot(capsuleId);
        if (stored == null) return result(Outcome.MISSING);
        if (!"UNLOCKED".equals(stored.status())) return result(Outcome.INELIGIBLE);
        return complete(Outcome.ALREADY_UNLOCKED, stored);
    }

    private StoredUnlockCapsule recoverySnapshot(String capsuleId) {
        CapsuleDetailService.validateCapsuleId(capsuleId);
        Instant now = clock.instant();
        checkRange(now);
        StoredUnlockCapsule stored = read(capsuleId, false);
        if (stored != null) validate(stored, capsuleId, now);
        return stored;
    }

    public Result unlock(String capsuleId) {
        CapsuleDetailService.validateCapsuleId(capsuleId);
        Instant now = clock.instant(); // One eligibility/actual-time authority; never recomputed for the write.
        checkRange(now);
        StoredUnlockCapsule stored = read(capsuleId, false);
        if (stored == null) return result(Outcome.MISSING);
        validate(stored, capsuleId, now);
        if ("UNLOCKED".equals(stored.status())) return complete(Outcome.ALREADY_UNLOCKED, stored);
        if (!"LOCKED".equals(stored.status())) return result(Outcome.INELIGIBLE);
        if (instant(stored.unlockDateTime()).isAfter(now)) return result(Outcome.EARLY);
        try {
            repository.unlock(stored, now);
            // Acknowledged atomic update + snapshot conditions confirm this persisted state.
        } catch (CapsuleStorageException failure) {
            // A transport failure may follow a committed write. Never retry the mutation here.
            StoredUnlockCapsule confirmed = read(capsuleId, true);
            if (confirmed == null) throw new UnlockException(STATE_CONFLICT);
            // A competing invocation may commit a later timestamp than our attempt's start.
            // This fresh observation is only for reconciliation, never for eligibility or a second write.
            Instant observedNow = clock.instant();
            checkRange(observedNow);
            validate(confirmed, capsuleId, observedNow);
            // A valid unlocked record must also refer to the same immutable capsule snapshot.
            if (!sameMetadata(stored, confirmed)) throw new UnlockException(STATE_CONFLICT);
            if ("UNLOCKED".equals(confirmed.status())) return complete(Outcome.RECONCILED_UNLOCKED, confirmed);
            if (!"LOCKED".equals(confirmed.status())) throw new UnlockException(STATE_CONFLICT);
            throw new UnlockException(switch (failure.reason()) {
                case STATE_CONFLICT -> STATE_CONFLICT;
                case DEPENDENCY_FAILURE -> DEPENDENCY_FAILURE;
                default -> OUTCOME_UNKNOWN;
            });
        }
        String actual = new java.time.format.DateTimeFormatterBuilder().appendInstant(9).toFormatter().format(now);
        return complete(Outcome.UNLOCKED, new StoredUnlockCapsule(stored.capsuleId(), stored.senderId(),
                stored.recipientId(), stored.title(), stored.createdAt(), stored.unlockDateTime(), "UNLOCKED", actual, false));
    }

    private Result complete(Outcome outcome, StoredUnlockCapsule snapshot) {
        if (publisher == null || Boolean.TRUE.equals(snapshot.notificationPublished())) return unlocked(outcome, snapshot);
        publisher.publish(UnlockNotificationEvent.from(snapshot));
        try {
            repository.confirmNotificationPublished(snapshot);
        } catch (CapsuleStorageException failure) {
            StoredUnlockCapsule confirmed;
            try {
                confirmed = repository.findUnlockById(snapshot.capsuleId()).orElse(null);
                if (confirmed == null) throw new PublicationException(PublicationException.Reason.CONFIRMATION_CONFLICT);
                validate(confirmed, snapshot.capsuleId(), clock.instant());
            } catch (CapsuleStorageException | UnlockException readFailure) {
                throw new PublicationException(PublicationException.Reason.CONFIRMATION_UNKNOWN);
            }
            if (!sameMetadata(snapshot, confirmed) || !"UNLOCKED".equals(confirmed.status())
                    || !Objects.equals(snapshot.unlockedAt(), confirmed.unlockedAt()))
                throw new PublicationException(PublicationException.Reason.CONFIRMATION_CONFLICT);
            if (!Boolean.TRUE.equals(confirmed.notificationPublished()))
                throw new PublicationException(failure.reason() == CapsuleStorageException.Reason.STATE_CONFLICT
                        ? PublicationException.Reason.CONFIRMATION_CONFLICT : PublicationException.Reason.CONFIRMATION_UNKNOWN);
        }
        return new Result(outcome, instant(snapshot.unlockedAt()), true);
    }

    private StoredUnlockCapsule read(String id, boolean reconciliation) {
        try { return repository.findUnlockById(id).orElse(null); }
        catch (CapsuleStorageException failure) {
            throw new UnlockException(failure.reason() == CapsuleStorageException.Reason.INVALID_RECORD
                    ? INVALID_RECORD : reconciliation ? OUTCOME_UNKNOWN : DEPENDENCY_FAILURE);
        }
    }
    private static boolean sameMetadata(StoredUnlockCapsule a, StoredUnlockCapsule b) {
        return Objects.equals(a.createdAt(), b.createdAt()) && Objects.equals(a.unlockDateTime(), b.unlockDateTime())
                && Objects.equals(a.senderId(), b.senderId()) && Objects.equals(a.recipientId(), b.recipientId())
                && Objects.equals(a.title(), b.title());
    }
    private static void validate(StoredUnlockCapsule s, String id, Instant now) {
        if (!id.equals(s.capsuleId()) || !user(s.senderId()) || !user(s.recipientId())
                || s.title() == null || s.title().isBlank() || s.title().length() > 200
                || !("PENDING".equals(s.status()) || "LOCKED".equals(s.status()) || "UNLOCKED".equals(s.status())))
            throw new UnlockException(INVALID_RECORD);
        Instant created = instant(s.createdAt()), scheduled = instant(s.unlockDateTime());
        if (created.isAfter(scheduled) || created.isAfter(now)) throw new UnlockException(INVALID_RECORD);
        if ("UNLOCKED".equals(s.status())) {
            Instant actual = instant(s.unlockedAt());
            if (actual.isBefore(scheduled) || actual.isAfter(now) || s.notificationPublished() == null)
                throw new UnlockException(INVALID_RECORD);
        } else if (s.unlockedAt() != null || s.notificationPublished() != null) {
            throw new UnlockException(INVALID_RECORD);
        }
    }
    private static boolean user(String value) { return "user1".equals(value) || "user2".equals(value); }
    private static Instant instant(String value) {
        try {
            if (value == null) throw new UnlockException(INVALID_RECORD);
            Instant parsed = Instant.parse(value);
            checkRange(parsed);
            return parsed;
        } catch (DateTimeException ignored) { throw new UnlockException(INVALID_RECORD); }
    }
    private static void checkRange(Instant value) {
        if (value.isBefore(Instant.parse("0000-01-01T00:00:00Z"))
                || value.isAfter(Instant.parse("9999-12-31T23:59:59.999999999Z"))) throw new UnlockException(INVALID_RECORD);
    }
    private static Result result(Outcome outcome) { return new Result(outcome, null, null); }
    private static Result unlocked(Outcome outcome, StoredUnlockCapsule s) {
        return new Result(outcome, instant(s.unlockedAt()), s.notificationPublished());
    }
}
