package edu.echovault.scheduling.aws;

import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import edu.echovault.scheduling.ScheduleException;
import edu.echovault.scheduling.ScheduleRequest;
import edu.echovault.scheduling.ScheduleService;
import edu.echovault.scheduling.SchedulingEligibility;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.scheduler.SchedulerClient;
import software.amazon.awssdk.services.scheduler.model.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Objects;

import static edu.echovault.scheduling.ScheduleException.Reason.*;

/** One create and at most one reconciliation read per call; owns neither client nor lifecycle. */
public final class EventBridgeScheduleService implements ScheduleService {
    private static final ObjectMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private static final DateTimeFormatter EXPRESSION_TIME =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss", java.util.Locale.ROOT)
                    .withZone(ZoneOffset.UTC);
    private final SchedulerClient client;
    private final Clock clock;
    private final String groupName;
    private final String targetArn;
    private final String roleArn;

    public EventBridgeScheduleService(SchedulerClient client, Clock clock, String groupName,
                                      String targetArn, String roleArn) {
        this.client = Objects.requireNonNull(client, "client is required");
        this.clock = Objects.requireNonNull(clock, "clock is required");
        validateConfiguration(groupName, targetArn, roleArn);
        this.groupName = groupName;
        this.targetArn = targetArn;
        this.roleArn = roleArn;
    }

    /** Allows production composition to reject bad configuration before building clients. */
    public static void validateConfiguration(String groupName, String targetArn, String roleArn) {
        requireFormat(groupName, 64, "[0-9a-zA-Z_.-]+", "groupName");
        requireFormat(targetArn, 256,
                "arn:aws[a-z-]*:lambda:[a-z0-9-]+:[0-9]{12}:function:[a-zA-Z0-9_.-]{1,64}(:[a-zA-Z0-9_$.-]+)?",
                "targetArn");
        requireFormat(roleArn, 1600,
                "arn:aws[a-z-]*:iam::[0-9]{12}:role/[a-zA-Z0-9_+=,.@/-]+", "roleArn");
    }

    @Override
    public void schedule(ScheduleRequest request) {
        if (request == null) throw new ScheduleException(INVALID_REQUEST);
        CreateScheduleRequest desired = desiredSchedule(request);
        Instant now = clock.instant();
        boolean eligible = SchedulingEligibility.isEligible(request.unlockDateTime(), now);
        if (!eligible) {
            // An old/near-term retry can still confirm an already registered schedule.
            reconcile(desired, null, effectiveTime(request).isAfter(now) ? INVALID_REQUEST : OUTCOME_UNKNOWN);
            return;
        }
        try {
            client.createSchedule(desired);
        } catch (SdkException failure) {
            var reason = confirmedRejection(failure);
            if (reason != null) throw new ScheduleException(reason, failure);
            reconcile(desired, failure, OUTCOME_UNKNOWN);
        }
    }

    private CreateScheduleRequest desiredSchedule(ScheduleRequest request) {
        String expression = "at(" + EXPRESSION_TIME.format(effectiveTime(request)) + ")";
        String input = JSON.createObjectNode().put("schemaVersion", 1)
                .put("capsuleId", request.capsuleId()).toString();
        var desired = CreateScheduleRequest.builder()
                .name("echovault-" + request.capsuleId()).groupName(groupName)
                .scheduleExpression(expression).scheduleExpressionTimezone("UTC")
                .flexibleTimeWindow(FlexibleTimeWindow.builder().mode(FlexibleTimeWindowMode.OFF).build())
                .state(ScheduleState.ENABLED).actionAfterCompletion(ActionAfterCompletion.DELETE)
                .target(Target.builder().arn(targetArn).roleArn(roleArn).input(input)
                        .retryPolicy(RetryPolicy.builder().maximumRetryAttempts(3)
                                .maximumEventAgeInSeconds(300).build()).build())
                .build();
        // Length-prefixed canonical fields avoid ambiguous delimiters; configuration order is fixed.
        String[] fields = {"echovault-schedule-v1", desired.name(), desired.groupName(),
                desired.scheduleExpression(), desired.scheduleExpressionTimezone(),
                desired.flexibleTimeWindow().modeAsString(), desired.stateAsString(),
                desired.actionAfterCompletionAsString(), desired.target().arn(), desired.target().roleArn(),
                desired.target().input(), desired.target().retryPolicy().maximumRetryAttempts().toString(),
                desired.target().retryPolicy().maximumEventAgeInSeconds().toString()};
        var canonical = new StringBuilder();
        for (String field : fields) canonical.append(field.length()).append(':').append(field);
        try {
            String token = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.toString().getBytes(StandardCharsets.UTF_8)));
            return desired.toBuilder().clientToken(token).build();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime");
        }
    }

    private static Instant effectiveTime(ScheduleRequest request) {
        try {
            Instant original = request.unlockDateTime();
            Instant minute = original.truncatedTo(ChronoUnit.MINUTES);
            Instant effective = original.equals(minute) ? minute : minute.plusSeconds(60);
            int year = effective.atOffset(ZoneOffset.UTC).getYear();
            // Conservative four-digit civil-date support; model values remain unrestricted.
            if (year < 1 || year > 9999) throw new ScheduleException(INVALID_REQUEST);
            return effective;
        } catch (DateTimeException | ArithmeticException failure) {
            throw new ScheduleException(INVALID_REQUEST, failure);
        }
    }

    private void reconcile(CreateScheduleRequest desired, SdkException createFailure,
                           ScheduleException.Reason absentReason) {
        final GetScheduleResponse existing;
        try {
            existing = client.getSchedule(GetScheduleRequest.builder()
                    .name(desired.name()).groupName(groupName).build());
        } catch (ResourceNotFoundException failure) {
            // After a create attempt, absence cannot establish non-creation. After expiry,
            // automatic deletion also makes absence inconclusive even without a new create.
            throw new ScheduleException(absentReason, createFailure == null ? failure : createFailure);
        } catch (SdkException failure) {
            throw new ScheduleException(OUTCOME_UNKNOWN, failure);
        }
        if (existing == null) throw new ScheduleException(OUTCOME_UNKNOWN, createFailure);
        if (!equivalent(desired, existing)) throw new ScheduleException(CONFLICT, createFailure);
    }

    private static boolean equivalent(CreateScheduleRequest desired, GetScheduleResponse existing) {
        Target target = existing.target();
        if (target == null || !sameJson(desired.target().input(), target.input())) return false;
        return Objects.equals(desired.name(), existing.name())
                && Objects.equals(desired.groupName(), existing.groupName())
                && Objects.equals(desired.scheduleExpression(), existing.scheduleExpression())
                && Objects.equals(desired.scheduleExpressionTimezone(), existing.scheduleExpressionTimezone())
                && desired.state() == existing.state()
                && desired.actionAfterCompletion() == existing.actionAfterCompletion()
                && Objects.equals(desired.flexibleTimeWindow(), existing.flexibleTimeWindow())
                // Compare all target settings, replacing only the already semantically checked JSON.
                && desired.target().equals(target.toBuilder().input(desired.target().input()).build());
    }

    private static boolean sameJson(String expected, String actual) {
        if (actual == null) return false;
        try {
            return JSON.readTree(expected).equals(JSON.readTree(actual));
        } catch (java.io.IOException failure) {
            // Parser errors contain the supplied payload; never retain or expose them.
            return false;
        }
    }

    private static ScheduleException.Reason confirmedRejection(SdkException failure) {
        // SDK retries could hide an earlier ambiguous attempt behind a final 4xx.
        if (failure.numAttempts() != null && failure.numAttempts() > 1) return null;
        if (failure instanceof ConflictException) return null;
        if (failure instanceof ValidationException) return INVALID_REQUEST;
        if (failure instanceof ResourceNotFoundException || failure instanceof ThrottlingException
                || failure instanceof ServiceQuotaExceededException) return DEPENDENCY_FAILURE;
        if (failure instanceof SchedulerException service && service.statusCode() == 403) {
            return DEPENDENCY_FAILURE;
        }
        // Timeouts, SDK client failures, 5xx, and unclassified outcomes require a read.
        return null;
    }

    private static String requireFormat(String value, int maxLength, String pattern, String field) {
        if (value == null || value.isEmpty() || value.length() > maxLength || !value.matches(pattern)) {
            throw new IllegalArgumentException(field + " has invalid format or length");
        }
        return value;
    }
}
