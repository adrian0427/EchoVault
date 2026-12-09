# Capsule scheduling: Sprint 2 Batch 1

## Implemented checkpoint

Batch 1 addresses #49 and part of #61 under #4 (EV-02). The scheduling foundation
is local Java code and deterministic JUnit tests only. `edu.echovault.scheduling`
contains `ScheduleService`, `ScheduleRequest`, and `ScheduleException`. No adapter,
SDK dependency, production wiring, database transition, or AWS resource was added.
Scheduling has not been deployed or verified in AWS. Existing creation still persists
and returns `PENDING`; GET still returns recipient metadata without private messages.
The merged Batch 0 Chrome verification and deployed IPv4-only API remain unchanged.

## Boundary and input contract

`ScheduleService.schedule(ScheduleRequest)` returns `void`. Normal return means the
implementation confirmed a schedule with the expected configuration exists, including
an equivalent existing schedule on a repeated call. It does not mean invocation,
unlocking, or a database update occurred. An incompatible schedule is a conflict,
never successful deduplication. The interface has no AWS, Lambda, HTTP, or persistence
dependencies and receives no private content. There are no list/update/delete operations.

`ScheduleRequest` is an immutable record containing only `String capsuleId` and
`Instant unlockDateTime`. Structural validation throws value-free
`IllegalArgumentException` for missing/invalid identifiers or a null timestamp.
Identifiers must have the canonical lowercase 8-4-4-4-12 hexadecimal UUID shape,
matching generated capsule IDs without permitting shortened groups, trimming, or case
conversion. The shape does not restrict UUID version; current generation uses v4.
The original `Instant`, including nanoseconds, is preserved. Historical instants are
valid model values. The constructor does not consult a clock or enforce AWS date
limits. Later workflow/adapter eligibility checks must use an injected `Clock`, with
unsupported dates or insufficient lead time reported explicitly.

## Failure semantics and safe diagnostics

`ScheduleException` is an unchecked boundary failure with four `Reason` values:

| Reason | Meaning and future action |
|---|---|
| `INVALID_REQUEST` | Null/ineligible boundary request or unsupported scheduling parameters; correct the request/policy before attempting a new schedule |
| `DEPENDENCY_FAILURE` | Confirmed dependency rejection/failure to satisfy the contract; retry only after classification, checking earlier attempts as needed |
| `CONFLICT` | Existing schedule is incompatible; stop and reconcile configuration, do not overwrite it automatically |
| `OUTCOME_UNKNOWN` | Creation may have succeeded; reconcile before deciding whether a retry is safe |

Normal return alone represents confirmed success. A confirmed failed attempt does
not establish that no earlier schedule exists. A timeout, lost response, or uncertain
server failure must not be treated as proof of absence. The future adapter owns this
classification; Batch 1 implements neither retries nor reconciliation.

Messages are fixed by category. The optional throwable constructor extracts only
`exceptionClass` and `rootCauseClass`, handling cyclic cause chains. It retains no
raw cause, suppressed exceptions, exception messages, AWS response bodies, credentials,
or capsule data. No caller-supplied public error message or HTTP mapping is introduced.
Future adapter diagnostics may add reviewed, allowlisted service metadata if needed;
do not attach raw SDK exceptions or reuse private request data for logging.

## Scheduled invocation event (future Unlock Lambda)

```json
{
  "schemaVersion": 1,
  "capsuleId": "550e8400-e29b-41d4-a716-446655440000"
}
```

`schemaVersion` is the integer `1`. No title, message, sender, recipient, or timestamp
is carried. This event identifies the authoritative stored capsule; it is not proof
of eligibility or authorization to unlock. The future Unlock Lambda must retrieve
the capsule from DynamoDB, validate stored status and the original unlock timestamp,
and apply an idempotent conditional transition. No Java event DTO is needed yet.
This invocation payload is separate from the Sprint 3 SQS notification event below.

## Proposed Batch 2 EventBridge configuration

| Setting | Proposal |
|---|---|
| Cardinality | One schedule per capsule |
| Name | `echovault-{capsuleId}` (46 characters with a canonical UUID) |
| Group | `echovault-{environment}` |
| Expression | One-time `at(yyyy-MM-dd'T'HH:mm:ss)`; explicitly evaluate in `UTC` |
| State / window | `ENABLED`; `FlexibleTimeWindow.Mode=OFF` |
| Completion action | `ActionAfterCompletion=DELETE` |
| Target | Unlock Lambda ARN and Scheduler execution-role ARN supplied by deployment configuration |
| Target input | Versioned identifier-only JSON above |
| Delivery retries | Explicitly bounded attempts and event age; finalize values in Batch 2 |

These fields and name/token constraints are defined by
[CreateSchedule](https://docs.aws.amazon.com/scheduler/latest/APIReference/API_CreateSchedule.html).
Deleting completed one-time schedules avoids retaining them against the schedule quota;
see [automatic deletion](https://docs.aws.amazon.com/scheduler/latest/UserGuide/managing-schedule-delete.html).
Target ARN, input, and execution-role permissions are described in
[templated targets](https://docs.aws.amazon.com/scheduler/latest/UserGuide/managing-targets-templated.html).
Later IAM must scope invocation to the configured target rather than copying wildcard
examples. No role, ARN, or policy is configured in this batch.

Batch 2 must separately bound API-call retries/timeouts and target-delivery retries.
AWS permits delivery event age 60–86,400 seconds and 0–185 retry attempts; these
are service limits, not chosen project defaults. See
[RetryPolicy](https://docs.aws.amazon.com/scheduler/latest/APIReference/API_RetryPolicy.html).

## Proposed timestamp rounding and lead time

AWS documents 60-second invocation precision, including with the flexible window
disabled; a minute-aligned schedule can invoke within that minute. Do not promise
second-exact execution. The one-time expression has no fractional-second component.
See [schedule types](https://docs.aws.amazon.com/scheduler/latest/UserGuide/schedule-types.html).

Our proposed safety policy, to be finalized and tested in Batch 2:

1. Preserve the exact requested unlock timestamp in DynamoDB and `ScheduleRequest`.
2. Compute the effective schedule time as the ceiling of that timestamp to a UTC
   minute. Keep an already exact minute unchanged. Never round downward or merely
   truncate fractional seconds. Only the effective expression is rounded.
3. For a new schedule, require the effective time to be at least **120 seconds** after
   a fresh injected-clock reading immediately before registration. This is a project
   safety margin, not an AWS minimum or a guarantee that registration finishes in time.
4. If time spent validating, persisting, or retrying exhausts that margin, fail
   explicitly rather than send a past/too-close schedule or silently move its time.
   Existing creation validation remains unchanged in Batch 1. Batch 3 must define
   the caller/recovery behavior for a valid creation that is too close to schedule.
5. Reconcile an equivalent existing schedule before applying new-registration lead
   checks on a retry. Do not reject confirmed existing success merely because time
   has advanced. Expired/auto-deleted schedules require separate recovery evidence.

Examples: `12:34:00Z` stays `12:34:00Z`; `12:34:00.000000001Z` and
`12:34:59.999999999Z` both become `12:35:00Z`. With registration time `12:33:30Z`,
that `12:35:00Z` new schedule fails the proposed two-minute lead check. The original
unlock timestamp is never rewritten. Rounding may add less than one minute, followed
by the invocation precision window and possible delivery delays; there is no hard
upper latency guarantee. The Unlock Lambda must still check stored time independently.

## Determinism, retries, and reconciliation (planned)

The deterministic name prevents a new random schedule per attempt. Supply a stable
client token, such as a 64-character SHA-256 hex digest of a versioned canonical
description of environment, capsule ID, requested timestamp, and expected configuration.
Identical retries must reuse the same token and effective expression, not incorporate
the current clock. Token idempotency is described in
[CreateSchedule](https://docs.aws.amazon.com/scheduler/latest/APIReference/API_CreateSchedule.html).

A name conflict alone is not success. Read the named schedule in the expected group
and compare expression, UTC timezone, enabled state, window, completion action, target,
role, payload, and retry policy against the expected configuration before confirming
success. [GetSchedule](https://docs.aws.amazon.com/scheduler/latest/APIReference/API_GetSchedule.html)
exposes the schedule configuration. This read is an adapter implementation detail,
not an additional operation on `ScheduleService`.

After ambiguous failure, a missing read is not enough to claim the schedule never
existed: an in-flight operation or completed schedule deletion may explain absence.
Use bounded reconciliation and leave the result unknown if evidence is insufficient.
Persist/reconstruct stable configuration in later batches so recovery after a process
restart or deployment can compare the same intended schedule. Do not blindly recreate
an overdue schedule or assume automatic deletion means successful unlocking.

## Planned lifecycle and non-atomic failures

The eventual creation workflow is validate → persist `PENDING` → confirm scheduling
→ conditionally change `PENDING` to `LOCKED` → return `LOCKED`. Only later unlocking
changes `LOCKED` to `UNLOCKED` after the stored time. Scheduler and DynamoDB do not
form one transaction. Batch 1 does not wire this workflow into `CapsuleService`.

| Failure window | Proposed later handling (not implemented) |
|---|---|
| Persistence succeeds; schedule creation fails | Keep the stored capsule `PENDING`; report failure without claiming it is scheduled. Retain its identity for repair and avoid treating a blind client POST retry as recovery, since it creates another capsule. Batch 3 must settle the HTTP/error and recovery contract. |
| Schedule may exist; response is lost | Classify `OUTCOME_UNKNOWN`; reconcile the deterministic name/configuration, reuse the stable token only in bounded safe retries, and leave `PENDING` until scheduling is confirmed. |
| Schedule confirmed; status transition fails or its response is lost | Re-read authoritative storage and reconcile both systems. Retry only a conditional transition for this capsule/configuration; do not overwrite a changed status or delete a possibly live schedule blindly. Do not return `LOCKED` before confirming the stored transition. |
| Invocation arrives before `LOCKED` or before stored unlock time | Re-read storage and refuse premature unlocking/notification. Provide bounded retry plus durable reconciliation for this race; returning success while discarding the event could lose the only invocation. Lead time reduces but cannot eliminate the race. |

Scheduler invokes Lambda asynchronously. Acceptance by Lambda is not proof of
successful handler execution; see
[Lambda service invocation modes](https://docs.aws.amazon.com/lambda/latest/dg/lambda-services.html).
Do not rely on Scheduler delivery retries to detect a function's status-check failure.
Later batches must separately configure Lambda asynchronous retries/failure capture
and recovery for exhausted attempts; Lambda can deliver duplicates. See
[asynchronous error handling](https://docs.aws.amazon.com/lambda/latest/dg/invocation-async-error-handling.html).
No retry worker, failure queue, or recovery mechanism is implemented here.

## Sprint 3 compatibility

Developer A owns the eventual Unlock Lambda, timestamp validation, conditional
unlocking, SQS unlock-event publication, individual retrieval, and recipient/content
authorization. Developer B owns the notification queue/DLQ, Notification Lambda,
notification table and idempotent persistence, notifications API/frontend, and the
unlocked capsule detail view. Batch 4's temporary target must not imply these Sprint 3
behaviors are implemented.

The proposed SQS event, published only after a successful unlock, is distinct from
the Scheduler input:

```json
{
  "schemaVersion": 1,
  "eventId": "capsule-unlocked:550e8400-e29b-41d4-a716-446655440000",
  "eventType": "CAPSULE_UNLOCKED",
  "capsuleId": "550e8400-e29b-41d4-a716-446655440000",
  "recipientId": "user2",
  "senderId": "user1",
  "title": "Graduation Letter",
  "unlockDateTime": "2027-06-15T18:00:00Z",
  "unlockedAt": "2027-06-15T18:00:02Z"
}
```

`eventId` is deterministic: `capsule-unlocked:{capsuleId}`. No private message is
included. Future `unlockedAt` and `notificationPublished` stored attributes may support
publication recovery and idempotency; neither those attributes nor any SQS DTO,
publisher, or notification infrastructure is introduced in Batch 1.

## Verification and remaining batches

Before changes, `mvn clean verify` passed all **293** backend tests with zero failures,
errors, or skips at `c2fe9b1`. New tests cover structural rejection without submitted
values, exact nanosecond preservation, historical timestamps, the identifier-only
contract, all failure categories, unknown outcomes, and sanitized/cyclic diagnostics.
Tests use no credentials, AWS service calls, real-time sleeping, or external services.
Run `mvn clean verify` from `backend/` to execute all existing and new tests and build
the shaded deployment artifact; building it does not deploy it.

Final Batch 1 `mvn clean verify` passed **320 tests** (293 existing + 27 new), with
zero failures, errors, or skips and `BUILD SUCCESS`. The shaded JAR is **16,581,852
bytes**. Existing warnings remain: unchecked operations in `DynamoDbMetadataQueryTest`,
Mockito self-attachment, SLF4J's NOP fallback, and overlapping Shade resources. No new
warnings were observed. Frontend, POM, existing runtime code, and infrastructure were
unchanged; no live AWS resources were accessed or modified.

- **Batch 2:** AWS Scheduler adapter under SDK BOM 2.33.9; configuration validation,
  request mapping, rounding/lead-time tests with fixed clocks, stable naming/tokens,
  equivalence reconciliation, error classification, and bounded retry decisions.
- **Batch 3:** Creation integration, conditional status transitions, error reporting,
  and recovery policy for the non-atomic windows above.
- **Batch 4:** SAM resources, least-privilege IAM, and temporary Unlock Lambda;
  separately define asynchronous failure handling without taking over notification work.
- **Batch 5:** Separately authorized deployment and live scheduling/invocation checks.

AWS service behavior was reviewed against the official links above on December 8,
2026. These documentation checks do not establish project IAM, Free-plan access,
quotas, adapter behavior, or live execution. None was exercised against live resources.
