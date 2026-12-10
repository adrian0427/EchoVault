package edu.echovault.scheduling.aws;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.echovault.scheduling.ScheduleException;
import edu.echovault.scheduling.ScheduleRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.MethodSource;
import software.amazon.awssdk.awscore.exception.AwsErrorDetails;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.scheduler.SchedulerClient;
import software.amazon.awssdk.services.scheduler.model.*;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.TimeZone;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static edu.echovault.scheduling.ScheduleException.Reason.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EventBridgeScheduleServiceTest {
    private static final String ID = "550e8400-e29b-41d4-a716-446655440000";
    private static final String GROUP = "echovault-dev";
    private static final String TARGET = "arn:aws:lambda:us-east-2:123456789012:function:unlock";
    private static final String ROLE = "arn:aws:iam::123456789012:role/scheduler-unlock";
    private static final String SECRET = "PRIVATE_MESSAGE_SENTINEL credentials=secret response-body=secret";
    private static final Instant NOW = Instant.parse("2027-01-15T17:00:00Z");
    private static final Instant UNLOCK = Instant.parse("2027-01-15T18:00:00Z");
    private final SchedulerClient client = mock(SchedulerClient.class);
    private final EventBridgeScheduleService service = adapter(Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void mapsCompleteRequestAndOnlyIdentifierPayload() throws Exception {
        CreateScheduleRequest mapped = captureCreate(UNLOCK);
        assertEquals("echovault-" + ID, mapped.name());
        assertEquals(GROUP, mapped.groupName());
        assertEquals("at(2027-01-15T18:00:00)", mapped.scheduleExpression());
        assertEquals("UTC", mapped.scheduleExpressionTimezone());
        assertEquals(FlexibleTimeWindowMode.OFF, mapped.flexibleTimeWindow().mode());
        assertNull(mapped.flexibleTimeWindow().maximumWindowInMinutes());
        assertEquals(ScheduleState.ENABLED, mapped.state());
        assertEquals(ActionAfterCompletion.DELETE, mapped.actionAfterCompletion());
        assertEquals(TARGET, mapped.target().arn());
        assertEquals(ROLE, mapped.target().roleArn());
        assertEquals(3, mapped.target().retryPolicy().maximumRetryAttempts());
        assertEquals(300, mapped.target().retryPolicy().maximumEventAgeInSeconds());
        var payload = new ObjectMapper().readTree(mapped.target().input());
        assertEquals(2, payload.size());
        assertTrue(payload.get("schemaVersion").isInt());
        assertEquals(1, payload.get("schemaVersion").intValue());
        assertEquals(ID, payload.get("capsuleId").textValue());
        assertTrue(mapped.clientToken().matches("[a-zA-Z0-9_-]{64}"));
        verifyNoMoreInteractions(client);
    }

    @ParameterizedTest
    @CsvSource({
            "2027-01-15T18:00:00Z,at(2027-01-15T18:00:00)",
            "2027-01-15T18:00:01Z,at(2027-01-15T18:01:00)",
            "2027-01-15T18:00:00.000000001Z,at(2027-01-15T18:01:00)",
            "2027-01-15T23:59:59Z,at(2027-01-16T00:00:00)",
            "2027-01-31T23:59:59.123456789Z,at(2027-02-01T00:00:00)",
            "2027-12-31T23:59:59Z,at(2028-01-01T00:00:00)"})
    void roundsUpWithoutChangingOriginalInstant(String original, String expression) {
        Instant unlock = Instant.parse(original);
        assertEquals(expression, captureCreate(unlock).scheduleExpression());
        assertEquals(original, unlock.toString());
    }

    @Test
    void derivesStableTokenFromEffectiveIdentityAndConfiguration() {
        var first = captureCreate(UNLOCK.plusNanos(1));
        clearInvocations(client);
        assertEquals(first.clientToken(), captureCreate(UNLOCK.plusSeconds(1)).clientToken());
        clearInvocations(client);
        assertNotEquals(first.clientToken(), captureCreate(UNLOCK.plusSeconds(61)).clientToken());
        clearInvocations(client);
        var different = new EventBridgeScheduleService(client, Clock.fixed(NOW, ZoneOffset.UTC),
                "echovault-other", TARGET, ROLE);
        different.schedule(request(UNLOCK.plusNanos(1)));
        var capture = org.mockito.ArgumentCaptor.forClass(CreateScheduleRequest.class);
        verify(client).createSchedule(capture.capture());
        assertNotEquals(first.clientToken(), capture.getValue().clientToken());
        clearInvocations(client);
        adapter(Clock.fixed(NOW.plusSeconds(20), ZoneOffset.UTC)).schedule(request(UNLOCK.plusNanos(1)));
        verify(client).createSchedule(argThat((CreateScheduleRequest value) -> value.clientToken().equals(first.clientToken())));
    }

    @ParameterizedTest
    @ValueSource(strings = {"target", "role"})
    void tokenChangesWhenInvocationConfigurationChanges(String setting) {
        var expected = captureCreate(UNLOCK);
        clearInvocations(client);
        new EventBridgeScheduleService(client, Clock.fixed(NOW, ZoneOffset.UTC), GROUP,
                setting.equals("target") ? TARGET + ":demo" : TARGET,
                setting.equals("role") ? ROLE + "-other" : ROLE).schedule(request(UNLOCK));
        verify(client).createSchedule(argThat((CreateScheduleRequest value) ->
                !value.clientToken().equals(expected.clientToken())));
    }

    @Test
    void usesUtcDespiteClockZoneAndDefaultTimezone() {
        TimeZone previous = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland"));
            adapter(Clock.fixed(NOW, ZoneId.of("America/Los_Angeles"))).schedule(request(UNLOCK));
            verify(client).createSchedule(argThat((CreateScheduleRequest value) ->
                    value.scheduleExpression().equals("at(2027-01-15T18:00:00)")));
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {120, 121, 180})
    void acceptsAtLeastTwoMinutesUsingOriginalTimestamp(long seconds) {
        captureCreate(NOW.plusSeconds(seconds));
        verifyNoMoreInteractions(client);
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 60, 119})
    void rejectsNearTermAbsentRequestWithoutRoundingItIntoEligibility(long seconds) {
        when(client.getSchedule(any(GetScheduleRequest.class))).thenThrow(notFound());
        assertReason(INVALID_REQUEST, () -> service.schedule(request(NOW.plusSeconds(seconds))));
        verify(client).getSchedule(GetScheduleRequest.builder().name("echovault-" + ID).groupName(GROUP).build());
        verifyNoMoreInteractions(client);
    }

    @Test
    void rejectsOneNanosecondBelowLeadBoundaryBeforeCreate() {
        when(client.getSchedule(any(GetScheduleRequest.class))).thenThrow(notFound());
        assertReason(INVALID_REQUEST, () -> service.schedule(request(NOW.plusSeconds(120).minusNanos(1))));
        verify(client, never()).createSchedule(any(CreateScheduleRequest.class));
    }

    @Test
    void nullRequestAndUnsupportedTimestampAreRejectedWithoutSdkCalls() {
        assertReason(INVALID_REQUEST, () -> service.schedule(null));
        assertReason(INVALID_REQUEST, () -> service.schedule(request(Instant.MAX)));
        assertReason(INVALID_REQUEST, () -> service.schedule(request(Instant.parse("9999-12-31T23:59:59Z"))));
        verifyNoInteractions(client);
    }

    @Test
    void advancesClockBeforeRegistrationRatherThanUsingConstructionTime() {
        Clock advancing = mock(Clock.class);
        when(advancing.instant()).thenReturn(UNLOCK.minusSeconds(119));
        when(client.getSchedule(any(GetScheduleRequest.class))).thenThrow(notFound());
        assertReason(INVALID_REQUEST, () -> adapter(advancing).schedule(request(UNLOCK)));
        verify(client, never()).createSchedule(any(CreateScheduleRequest.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2027-01-15T17:01:00Z", "2000-01-01T00:00:00Z"})
    void reconcilesNearTermOrHistoricalEquivalentWithoutCreating(String time) {
        Instant unlock = Instant.parse(time);
        var earlier = adapter(Clock.fixed(unlock.minusSeconds(300), ZoneOffset.UTC));
        earlier.schedule(request(unlock));
        var capture = org.mockito.ArgumentCaptor.forClass(CreateScheduleRequest.class);
        verify(client).createSchedule(capture.capture());
        clearInvocations(client);
        when(client.getSchedule(any(GetScheduleRequest.class))).thenReturn(existing(capture.getValue()));
        service.schedule(request(unlock));
        verify(client).getSchedule(any(GetScheduleRequest.class));
        verifyNoMoreInteractions(client);
    }

    @Test
    void missingHistoricalScheduleCouldHaveBeenAutomaticallyDeleted() {
        when(client.getSchedule(any(GetScheduleRequest.class))).thenThrow(notFound());
        assertReason(OUTCOME_UNKNOWN, () -> service.schedule(request(Instant.parse("2000-01-01T00:00:00Z"))));
        verify(client).getSchedule(any(GetScheduleRequest.class));
        verifyNoMoreInteractions(client);
    }

    @ParameterizedTest
    @MethodSource("ambiguousFailures")
    void conflictOrAmbiguousFailureCanConfirmEquivalentSchedule(SdkException failure) {
        var expected = captureCreate(UNLOCK);
        clearInvocations(client);
        when(client.createSchedule(any(CreateScheduleRequest.class))).thenThrow(failure);
        when(client.getSchedule(any(GetScheduleRequest.class))).thenReturn(existing(expected));
        service.schedule(request(UNLOCK));
        verify(client).createSchedule(expected);
        verify(client).getSchedule(GetScheduleRequest.builder().name(expected.name()).groupName(GROUP).build());
        verifyNoMoreInteractions(client);
    }

    @ParameterizedTest
    @MethodSource("incompatibleConfigurations")
    void incompatibleExistingConfigurationIsConflict(UnaryOperator<GetScheduleResponse.Builder> change) {
        var expected = captureCreate(UNLOCK);
        clearInvocations(client);
        when(client.createSchedule(any(CreateScheduleRequest.class))).thenThrow(ConflictException.builder().message(SECRET).build());
        when(client.getSchedule(any(GetScheduleRequest.class))).thenReturn(change.apply(existing(expected).toBuilder()).build());
        assertReason(CONFLICT, () -> service.schedule(request(UNLOCK)));
        verify(client).createSchedule(expected);
        verify(client).getSchedule(any(GetScheduleRequest.class));
        verifyNoMoreInteractions(client);
    }

    @Test
    void comparesPayloadSemantically() {
        var expected = captureCreate(UNLOCK);
        clearInvocations(client);
        when(client.createSchedule(any(CreateScheduleRequest.class))).thenThrow(ConflictException.builder().build());
        when(client.getSchedule(any(GetScheduleRequest.class))).thenReturn(existing(expected).toBuilder()
                .target(expected.target().toBuilder().input("{ \"capsuleId\" : \"" + ID + "\", \"schemaVersion\" : 1 }").build()).build());
        service.schedule(request(UNLOCK));
    }

    @ParameterizedTest
    @MethodSource("ambiguousFailures")
    void absentReconciliationRemainsUnknownAndBounded(SdkException failure) {
        when(client.createSchedule(any(CreateScheduleRequest.class))).thenThrow(failure);
        when(client.getSchedule(any(GetScheduleRequest.class))).thenThrow(notFound());
        assertReason(OUTCOME_UNKNOWN, () -> service.schedule(request(UNLOCK)));
        verify(client).createSchedule(any(CreateScheduleRequest.class));
        verify(client).getSchedule(any(GetScheduleRequest.class));
        verifyNoMoreInteractions(client);
    }

    @Test
    void failedReconciliationRemainsUnknownAndDoesNotLeakMessages() {
        when(client.createSchedule(any(CreateScheduleRequest.class))).thenThrow(SdkClientException.create(SECRET));
        when(client.getSchedule(any(GetScheduleRequest.class))).thenThrow(denied());
        var failure = assertReason(OUTCOME_UNKNOWN, () -> service.schedule(request(UNLOCK)));
        assertEquals(SchedulerException.class.getName(), failure.exceptionClass());
        assertNull(failure.getCause());
        var output = new StringWriter();
        failure.printStackTrace(new PrintWriter(output));
        assertFalse(output.toString().contains(SECRET));
        verify(client).createSchedule(any(CreateScheduleRequest.class));
        verify(client).getSchedule(any(GetScheduleRequest.class));
        verifyNoMoreInteractions(client);
    }

    @ParameterizedTest
    @MethodSource("confirmedFailures")
    void mapsConfirmedRejectionsWithoutCreatingFalseSuccess(SdkException source) {
        when(client.createSchedule(any(CreateScheduleRequest.class))).thenThrow(source);
        var reason = source instanceof ValidationException ? INVALID_REQUEST : DEPENDENCY_FAILURE;
        var failure = assertReason(reason, () -> service.schedule(request(UNLOCK)));
        assertFalse(failure.toString().contains(SECRET));
        assertNull(failure.getCause());
        verify(client).createSchedule(any(CreateScheduleRequest.class));
        verifyNoMoreInteractions(client);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "bad/group", "bad\nname", "abcdefghijklmnopqrstuvwxyzabcdefghijklmnopqrstuvwxyzabcdefghijklm"})
    void rejectsInvalidGroupLocally(String group) {
        assertThrows(IllegalArgumentException.class, () -> new EventBridgeScheduleService(client,
                Clock.fixed(NOW, ZoneOffset.UTC), group, TARGET, ROLE));
        verifyNoInteractions(client);
    }

    @Test
    void validatesConstructorDependenciesAndArnShapeWithoutEchoingValues() {
        assertThrows(NullPointerException.class, () -> new EventBridgeScheduleService(null, Clock.fixed(NOW, ZoneOffset.UTC), GROUP, TARGET, ROLE));
        assertThrows(NullPointerException.class, () -> new EventBridgeScheduleService(client, null, GROUP, TARGET, ROLE));
        for (String bad : new String[]{null, "", SECRET, "arn:aws:lambda:us-east-2:123:function:unlock", TARGET + ":" + "x".repeat(256)}) {
            assertThrows(IllegalArgumentException.class, () -> new EventBridgeScheduleService(client, Clock.fixed(NOW, ZoneOffset.UTC), GROUP, bad, ROLE));
        }
        for (String bad : new String[]{null, "", SECRET, "arn:aws:iam::123456789012:user/not-role", ROLE + "x".repeat(1600)}) {
            assertThrows(IllegalArgumentException.class, () -> new EventBridgeScheduleService(client, Clock.fixed(NOW, ZoneOffset.UTC), GROUP, TARGET, bad));
        }
        assertDoesNotThrow(() -> new EventBridgeScheduleService(client, Clock.fixed(NOW, ZoneOffset.UTC), "a".repeat(64), TARGET + ":demo", ROLE));
        verifyNoInteractions(client);
    }

    private static Stream<SdkException> ambiguousFailures() {
        return Stream.of(ConflictException.builder().message(SECRET).build(),
                InternalServerException.builder().message(SECRET).statusCode(500).build(),
                SdkClientException.create(SECRET, new SocketTimeoutException(SECRET)),
                SchedulerException.builder().statusCode(502).message(SECRET).build(),
                retriedRejection());
    }

    private static Stream<SdkException> confirmedFailures() {
        return Stream.of(ValidationException.builder().message(SECRET).build(), notFound(), denied(),
                ThrottlingException.builder().message(SECRET).statusCode(429).build(),
                ServiceQuotaExceededException.builder().message(SECRET).build());
    }

    private static Stream<UnaryOperator<GetScheduleResponse.Builder>> incompatibleConfigurations() {
        var target = Target.builder().arn(TARGET).roleArn(ROLE)
                .input("{\"schemaVersion\":1,\"capsuleId\":\"" + ID + "\"}")
                .retryPolicy(RetryPolicy.builder().maximumRetryAttempts(3).maximumEventAgeInSeconds(300).build()).build();
        return Stream.of(b -> b.name("different"), b -> b.groupName("other"),
                b -> b.scheduleExpression("at(2027-01-15T18:01:00)"), b -> b.scheduleExpressionTimezone("Europe/Paris"),
                b -> b.state(ScheduleState.DISABLED), b -> b.actionAfterCompletion(ActionAfterCompletion.NONE),
                b -> b.flexibleTimeWindow(FlexibleTimeWindow.builder().mode(FlexibleTimeWindowMode.FLEXIBLE).maximumWindowInMinutes(5).build()),
                b -> b.target(target.toBuilder().arn(TARGET + ":different").build()),
                b -> b.target(target.toBuilder().roleArn(ROLE + "-other").build()),
                b -> b.target(target.toBuilder().input("{\"schemaVersion\":2,\"capsuleId\":\"" + ID + "\"}").build()),
                b -> b.target(target.toBuilder().input("{\"schemaVersion\":1,\"capsuleId\":\"other\"}").build()),
                b -> b.target(target.toBuilder().input("{\"schemaVersion\":1,\"capsuleId\":\"" + ID + "\",\"message\":\"" + SECRET + "\"}").build()),
                b -> b.target(target.toBuilder().input("{\"schemaVersion\":1,\"schemaVersion\":1}").build()),
                b -> b.target(target.toBuilder().input("{} {}").build()),
                b -> b.target(target.toBuilder().retryPolicy(RetryPolicy.builder().maximumRetryAttempts(4).maximumEventAgeInSeconds(300).build()).build()),
                b -> b.target(target.toBuilder().retryPolicy(RetryPolicy.builder().maximumRetryAttempts(3).maximumEventAgeInSeconds(301).build()).build()),
                b -> b.target((Target) null));
    }

    private EventBridgeScheduleService adapter(Clock clock) {
        return new EventBridgeScheduleService(client, clock, GROUP, TARGET, ROLE);
    }

    private CreateScheduleRequest captureCreate(Instant unlock) {
        service.schedule(request(unlock));
        var capture = org.mockito.ArgumentCaptor.forClass(CreateScheduleRequest.class);
        verify(client).createSchedule(capture.capture());
        return capture.getValue();
    }

    private static ScheduleRequest request(Instant unlock) { return new ScheduleRequest(ID, unlock); }

    private static GetScheduleResponse existing(CreateScheduleRequest request) {
        return GetScheduleResponse.builder().name(request.name()).groupName(request.groupName())
                .scheduleExpression(request.scheduleExpression()).scheduleExpressionTimezone(request.scheduleExpressionTimezone())
                .state(request.state()).flexibleTimeWindow(request.flexibleTimeWindow())
                .actionAfterCompletion(request.actionAfterCompletion()).target(request.target()).build();
    }

    private static ResourceNotFoundException notFound() { return ResourceNotFoundException.builder().message(SECRET).build(); }

    private static SchedulerException denied() {
        var builder = SchedulerException.builder().statusCode(403).message(SECRET);
        builder.awsErrorDetails(AwsErrorDetails.builder().errorCode("AccessDeniedException").errorMessage(SECRET).build());
        return (SchedulerException) builder.build();
    }

    private static SdkException retriedRejection() {
        var builder = ThrottlingException.builder().message(SECRET).statusCode(429);
        builder.numAttempts(2);
        return builder.build();
    }

    private static ScheduleException assertReason(ScheduleException.Reason reason, Runnable work) {
        var failure = assertThrows(ScheduleException.class, work::run);
        assertEquals(reason, failure.reason());
        return failure;
    }
}
