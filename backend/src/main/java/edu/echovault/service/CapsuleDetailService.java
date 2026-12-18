package edu.echovault.service;

import edu.echovault.api.dto.CapsuleDetailResponse;
import edu.echovault.model.CapsuleStatus;
import edu.echovault.storage.CapsuleRepository;
import edu.echovault.storage.CapsuleStorageException;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Objects;
import static edu.echovault.service.CapsuleDetailException.Reason.*;

/** Read-only authorization boundary. No message response is constructed before every check passes. */
public final class CapsuleDetailService {
    private final CapsuleRepository repository;
    private final Clock clock;
    private static final Instant MIN = Instant.parse("0000-01-01T00:00:00Z");
    private static final Instant MAX = Instant.parse("9999-12-31T23:59:59.999999999Z");

    public CapsuleDetailService(CapsuleRepository repository, Clock clock) {
        this.repository = Objects.requireNonNull(repository);
        this.clock = Objects.requireNonNull(clock);
    }

    public CapsuleDetailResponse findDetail(String capsuleId, String requester) {
        if (!demoUser(requester)) throw new CapsuleDetailException(INVALID_DEMO_USER);
        validateCapsuleId(capsuleId);
        var stored = repository.findDetailById(capsuleId).orElseThrow(() -> new CapsuleDetailException(CAPSULE_NOT_FOUND));
        // Ownership precedes status, time, content and optional-metadata interpretation.
        if (!requester.equals(stored.recipientId())) throw new CapsuleDetailException(CAPSULE_NOT_FOUND);
        if (!capsuleId.equals(stored.capsuleId())) throw invalidRecord();
        CapsuleStatus status;
        try { status = CapsuleStatus.valueOf(stored.status()); }
        catch (IllegalArgumentException | NullPointerException ignored) { throw invalidRecord(); }
        if (status != CapsuleStatus.UNLOCKED) throw new CapsuleDetailException(CAPSULE_LOCKED);
        Instant scheduled = instant(stored.unlockDateTime());
        Instant now = clock.instant();
        if (scheduled.isAfter(now)) throw new CapsuleDetailException(CAPSULE_LOCKED);
        Instant unlocked = instant(stored.unlockedAt());
        Instant created = instant(stored.createdAt());
        if (unlocked.isBefore(scheduled) || unlocked.isAfter(now) || created.isAfter(scheduled)
                || created.isAfter(unlocked) || !demoUser(stored.senderId())
                || !content(stored.title(), 200) || !content(stored.message(), 10_000)) throw invalidRecord();
        return new CapsuleDetailResponse(capsuleId, stored.title(), stored.message(), stored.senderId(),
                scheduled.toString(), unlocked.toString(), status);
    }

    /** Domain validation can run before lazy production construction as well as at the service boundary. */
    public static void validateCapsuleId(String capsuleId) {
        if (capsuleId == null || !capsuleId.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            throw new CapsuleDetailException(INVALID_CAPSULE_ID);
        }
    }

    private static boolean demoUser(String user) { return "user1".equals(user) || "user2".equals(user); }
    private static boolean content(String value, int max) { return value != null && !value.isBlank() && value.length() <= max; }
    private static Instant instant(String value) {
        if (value == null) throw invalidRecord();
        try {
            Instant parsed = Instant.parse(value);
            if (parsed.isBefore(MIN) || parsed.isAfter(MAX)) throw invalidRecord();
            return parsed;
        } catch (DateTimeException ignored) { throw invalidRecord(); }
    }
    private static CapsuleStorageException invalidRecord() {
        return new CapsuleStorageException(CapsuleStorageException.Reason.INVALID_RECORD,
                "Stored capsule is incomplete or inconsistent.");
    }
}
