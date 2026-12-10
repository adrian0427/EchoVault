# Capsule scheduling: Sprint 2 Batch 3

## Implemented checkpoint

Batch 1 (#49 and part of #61) supplied the AWS-independent `ScheduleService`,
`ScheduleRequest`, and `ScheduleException`. Batch 2 (#51 and additional #61 coverage)
implements `edu.echovault.scheduling.aws.EventBridgeScheduleService` behind that boundary.
The Scheduler SDK module uses the existing **2.33.9** BOM. Mapping, rounding, error
classification, and reconciliation are implemented and locally tested; scheduling
has not been deployed or verified in AWS, and no live schedules were accessed or created.

Batch 3 (#53, #60, #61) implements scheduled creation and conditional status
confirmation locally. The scheduled `CapsuleService(repository, validator, clock,
scheduler)` path returns `LOCKED` only after scheduling and storage confirmation.
`SchedulingEligibility` supplies the shared two-minute original-time rule for the
initial service check and the adapter's fresh final check. The creation validator's
existing field/format rules are unchanged.

**Production remains explicitly legacy and undeployed:** `ProductionConfiguration`
uses `CapsuleService.legacyUnscheduled(...)` for both creation and listing. Its
creation path still returns `PENDING` and uses Sprint 1 time validation. The former
public three-argument constructor was replaced with that named factory; passing null
to the scheduled constructor fails immediately. There is no no-op scheduler or
fallback from failed scheduling to unscheduled success. Batch 4 must replace creation
composition with the real adapter and required IAM/configuration before deployment.
No Batch 3 code was deployed. Frontend, SAM, metadata behavior, IPv4-only API, and
shared Sprint 3 contracts are preserved.

The adapter constructor takes `SchedulerClient`, `Clock`, group name, target Lambda
ARN, and Scheduler execution-role ARN. It never creates a client, reads environment
variables, or closes the injected client. Group names are 1–64 AWS-safe characters;
full Lambda ARNs are limited to 256 characters and role ARNs to 1,600. Invalid
configuration raises a value-free `IllegalArgumentException`. These are local syntax
checks, not proof of target existence or IAM permission. Batch 4 will configure the
client's retries/timeouts and environment-backed production wiring.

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
limits. The adapter uses an injected `Clock` for eligibility and reports unsupported dates
or insufficient lead time explicitly, without changing the model.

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
server failure must not be treated as proof of absence. The adapter owns classification
and performs the single-read reconciliation described below; it never silently converts a failure into success.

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

## Implemented Batch 2 EventBridge configuration

| Setting | Mapping |
|---|---|
| Cardinality | One schedule per capsule |
| Name | `echovault-{capsuleId}` (46 characters with a canonical UUID) |
| Group | Constructor-supplied group; expected deployment value `echovault-dev` |
| Expression | One-time `at(yyyy-MM-dd'T'HH:mm:ss)`; explicitly evaluate in `UTC` |
| State / window | `ENABLED`; `FlexibleTimeWindow.Mode=OFF` |
| Completion action | `ActionAfterCompletion=DELETE` |
| Target | Unlock Lambda ARN and Scheduler execution-role ARN supplied by deployment configuration |
| Target input | Versioned identifier-only JSON above |
| Delivery retries | `MaximumRetryAttempts=3`, `MaximumEventAgeInSeconds=300` |

These fields and name/token constraints are defined by
[CreateSchedule](https://docs.aws.amazon.com/scheduler/latest/APIReference/API_CreateSchedule.html).
Deleting completed one-time schedules avoids retaining them against the schedule quota;
see [automatic deletion](https://docs.aws.amazon.com/scheduler/latest/UserGuide/managing-schedule-delete.html).
Target ARN, input, and execution-role permissions are described in
[templated targets](https://docs.aws.amazon.com/scheduler/latest/UserGuide/managing-targets-templated.html).
Later IAM must scope invocation to the configured target rather than copying wildcard
examples. No deployed role or IAM policy is configured in this batch.

The target-delivery settings above are distinct from SDK API-call retries and Lambda
execution retries. The adapter adds no API retry loop, sleeps, or polling. It calls
CreateSchedule at most once and GetSchedule at most once per invocation; the injected
SDK client may internally retry those API calls. Future production wiring must bound
SDK attempts and call/attempt timeouts separately, allowing for lead-time erosion
inside an SDK retry. See [SDK retry configuration](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/retry-strategy.html).
The project remains pinned to 2.33.9; do not assume current documentation's newer SDK
defaults apply to this version. Scheduler delivery retries do not guarantee successful
Unlock Lambda business logic.

## Implemented timestamp rounding and registration eligibility

AWS documents minute-level target invocation precision; flexible-window OFF does not
provide second-exact execution. See
[schedule types](https://docs.aws.amazon.com/scheduler/latest/UserGuide/schedule-types.html).

The adapter ceilings only the effective schedule time to a UTC minute, using an
explicit UTC formatter. An exact minute stays unchanged; any seconds or nanoseconds
round upward. Original `ScheduleRequest` and stored timestamps are never rewritten.
For example, `18:00:00Z` stays `18:00:00`; `18:00:01Z` and `18:00:00.000000001Z` become
`18:01:00`. Midnight, month, and year rollovers are handled. Effective years outside
0001–9999 are rejected locally as a conservative four-digit civil-date policy; AWS
can still reject other service constraints.

Before a new create, the **original requested Instant** must be at least 120 seconds
after a fresh clock reading following request construction. Exactly 120 seconds is
accepted; 119.999999999 seconds is not, even if rounding would make the effective
minute later. This finalizes and supersedes Batch 1's effective-time proposal. It is
a project margin, not an AWS requirement or a guarantee that registration finishes
in time. Batch 3 now checks the shared policy before persistence; the adapter
checks again before registration. A near-term request is never silently postponed.

An ineligible request first gets one reconciliation read. An equivalent existing
schedule confirms success regardless of elapsed lead time. If it is absent and its
effective schedule time is still future, the adapter returns `INVALID_REQUEST` without
creating it. At or after the effective time, absence yields `OUTCOME_UNKNOWN`, since
automatic deletion could explain it. Recovery must use authoritative stored state and
other evidence; never recreate an overdue schedule blindly.

## Deterministic identification and bounded reconciliation

Names are `echovault-{capsuleId}`. The client token is 64 lowercase hexadecimal
characters: SHA-256 over a versioned, length-prefixed canonical sequence of name,
group, effective expression, timezone, window, state, completion action, target ARN,
role ARN, generated payload, retry count, and event age. The clock is excluded.
Equivalent effective configuration has the same token, including original instants
that round to the same minute. Changed invocation configuration changes the token.
AWS documents name/token constraints and idempotency in
[CreateSchedule](https://docs.aws.amazon.com/scheduler/latest/APIReference/API_CreateSchedule.html).

A successful create returns normally. A conflict, SDK/client timeout, 5xx, or another
ambiguous outcome triggers exactly one GetSchedule for the deterministic name and
group. Equivalence checks name, group, expression, timezone, enabled state, window,
completion action, and all target settings. Payloads are compared as parsed JSON,
independent of whitespace/property order; duplicate keys and trailing JSON are rejected.
Extra fields, a changed schema version, recipient data, or private content do not match.
No incompatible schedule is updated, overwritten, or deleted. See
[GetSchedule](https://docs.aws.amazon.com/scheduler/latest/APIReference/API_GetSchedule.html).

| Evidence | Result |
|---|---|
| Equivalent existing schedule | Normal success |
| Incompatible existing schedule | `CONFLICT` |
| ResourceNotFound after conflict/ambiguous create | `OUTCOME_UNKNOWN`, not proof of non-creation |
| Reconciliation denied, throttled, or otherwise failed | `OUTCOME_UNKNOWN` |
| Null request or unsupported effective timestamp | `INVALID_REQUEST` before SDK calls |
| AWS validation rejection on an attempt without reported earlier retries | `INVALID_REQUEST` |
| Missing group, access denial (403), throttling, quota rejection without reported earlier retries | `DEPENDENCY_FAILURE` |
| Final rejection after multiple reported SDK attempts | Reconcile; an earlier attempt may have succeeded |
| Unclassified SDK/service failure | Reconcile conservatively |

On read failure, diagnostics identify that failure; on absent/incompatible reads after
create failure, they identify the create failure. Batch 1's fixed messages and safe
exception/root-cause class metadata are preserved. Raw service bodies, error messages,
parser exceptions, credentials, and exception chains are never exposed. There is no
adapter logger or adapter HTTP mapping. Batch 3 supplies workflow-specific responses
and diagnostics below. Process-restart recovery and configuration-version storage
remain for later batches. Auto-deletion is not evidence that unlocking succeeded.

## Scheduled creation and non-atomic failures (implemented locally)

The scheduled path validates input and initial eligibility, generates one UUID,
saves `PENDING`, calls the scheduler with only the ID and original Instant, and then
calls `repository.markScheduled(id)`. It returns the unchanged five-field response
with `LOCKED` only when both scheduling and status persistence are confirmed. No
application-level retry, new UUID on failure, compensating deletion, or migration of
old records is performed.

| Failure window | Implemented behavior |
|---|---|
| Initial validation/lead failure | HTTP 400 `VALIDATION_ERROR`; neither repository nor scheduler is called |
| Initial storage failure | Existing `STORAGE_UNAVAILABLE`/`INTERNAL_ERROR` handling; scheduler is not called. An ambiguous write does not prove the item is absent. |
| Persisted PENDING; scheduler rejects/fails, including eligibility lost while saving | HTTP 503 `SCHEDULING_FAILED`; retain PENDING and do not update status |
| Persisted PENDING; schedule outcome uncertain | HTTP 503 `SCHEDULING_OUTCOME_UNKNOWN`; retain record and original identity; do not claim no schedule exists |
| Schedule confirmed; LOCKED persistence cannot be confirmed | HTTP 503 `SCHEDULING_INCOMPLETE`; keep record and schedule; no false HTTP 201 |
| Schedule and LOCKED status confirmed | HTTP 201 with the same five fields and `LOCKED` |

Post-persistence failures use `CapsuleCreationException`, with category-owned messages
explaining that a capsule may already have been saved and users should check records
before creating another. The reason distinctions match the proposed API codes without
deviation. Initial insufficient lead time implies no persistence; a later adapter
`INVALID_REQUEST` is instead a post-save scheduling failure, never an ordinary 400.
An unexpected scheduler runtime failure is conservatively unknown. Neither case
triggers another POST or scheduling attempt.

### Conditional status confirmation

`markScheduled` uses one UpdateItem keyed by `capsuleId`, with:

```text
SET #status = :locked
attribute_exists(#id) AND #status = :pending
```

Aliases map to `status` and `capsuleId`; values are `LOCKED` and `PENDING`. Only status
is updated. There is no full-record overwrite, creation of a missing item, or downgrade
from UNLOCKED. Timestamp serialization, unrelated attributes, and recipient GSI schema
are unchanged. See [UpdateItem](https://docs.aws.amazon.com/amazondynamodb/latest/APIReference/API_UpdateItem.html).

An SDK update failure (including a conditional failure after a lost successful
response) triggers at most one strongly consistent GetItem projecting only
`capsuleId,status`. Including the key distinguishes missing items from malformed
items that lack status. No private content is fetched for reconciliation. See
[GetItem](https://docs.aws.amazon.com/amazondynamodb/latest/APIReference/API_GetItem.html).

| Status read | Result |
|---|---|
| LOCKED and matching key | Confirm success, including after an ambiguous update |
| No item | `CapsuleStorageException.NOT_FOUND` |
| UNLOCKED | `STATE_CONFLICT`; never downgrade |
| PENDING after conditional rejection | `STATE_CONFLICT` |
| PENDING after ambiguous update | `OUTCOME_UNKNOWN`; a still-in-flight update may commit later |
| Missing/invalid status or mismatching key | `INVALID_RECORD` |
| Read dependency failure | `OUTCOME_UNKNOWN` with sanitized SDK metadata |

All unresolved status results become `SCHEDULING_INCOMPLETE` at the creation boundary,
recording that scheduling was confirmed but storage was not. A conditional failure
alone is never success. There is no second UpdateItem or custom polling loop; injected
SDK retry/timeouts still need bounded production configuration in Batch 4.

### Sanitized diagnostics and manual recovery

Initial persistence failures retain the existing `storage_failure` / `PutItem`
diagnostics. Post-save workflow failures log `capsule_creation_incomplete` using the
Lambda Context logger: validated capsule UUID, stage (`SCHEDULING` or
`STATUS_CONFIRMATION`), code, scheduling/storage category, safe exception class names,
initial-persistence/schedule/status confirmation flags, and a safe Lambda request ID.
Raw exceptions, request bodies, private messages, title, sender/recipient, credentials,
and authorization headers are not logged. Logging failure cannot replace the safe HTTP
response. The public response remains `{code,message}`; operators use the logged UUID
for reconciliation.

Manual recovery is a future, separately authorized operator procedure, not an action
performed in Batch 3:

1. Correlate the Lambda request and logged capsule UUID. Do not resubmit the creation
   POST as repair: it creates another ID. Confirm the environment and configured
   schedule group/target/role before any repair.
2. Read that capsule from the base table strongly consistently, projecting only
   `capsuleId,status,unlockDateTime` and other strictly needed metadata. Avoid fetching
   or logging the private message. Never scan or delete unrelated capsules.
3. Inspect `echovault-{capsuleId}` in the configured group through Scheduler GetSchedule.
   Compare complete effective configuration and identifier-only payload, not just the
   name. A missing schedule after its effective time may have auto-deleted; it does
   not prove either non-creation or successful unlocking.
4. For a confirmed equivalent future schedule and authoritative PENDING record,
   a controlled invocation of the conditional `markScheduled` operation can finish
   status confirmation after explicit repair authorization. Re-read/stop on any
   mismatch or ambiguity. LOCKED needs no downgrade; UNLOCKED must never be reset.
5. Missing/incompatible schedules, malformed records, elapsed scheduled time, or
   insufficient new-registration lead time require an owner-reviewed repair plan.
   Reuse the same capsule ID and deterministic schedule identity; do not overwrite a
   conflicting schedule or blindly recreate an overdue one. No repair command or
   automated recovery worker is implemented here.

An invocation can arrive before the status update succeeds. The future Unlock Lambda
must refuse unconfirmed PENDING capsules and validate stored time before conditional
LOCKED-to-UNLOCKED. Lead time reduces this race but does not remove it. Durable recovery
of exhausted/early invocations remains unresolved for later batches; accepting PENDING
as unlockable is not a solution.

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
publisher, or notification infrastructure is introduced in Batch 1 or Batch 2.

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

Batch 2 baseline `mvn clean verify` passed **320 tests**. Final verification passed
**385 tests** (320 preserved + 65 new), with zero failures, errors, or skips and
`BUILD SUCCESS`. The shaded JAR is **17,253,624 bytes** and contains the adapter,
`SchedulerClient`, and Scheduler request classes. The dependency tree resolves all
AWS SDK modules to **2.33.9**, with no version conflicts. The same baseline warnings
remain (unchecked existing test operations, Mockito self-attachment, SLF4J NOP, and
Shade resource overlaps); no new warning category was observed.

New coverage includes mapping/privacy, deterministic tokens and configuration changes,
minute/boundary/rollover behavior, original-time lead eligibility, historical recovery,
semantic JSON, each equivalence field, confirmed rejections, ambiguous failures,
bounded read behavior, safe diagnostics, and actual SDK request serialization stopped
before transmission. No credentials or live AWS services were used. Future verification
must establish IAM permissions, quotas, target existence, client timeout settings, and
real delivery behavior separately.

Batch 3 baseline `mvn clean verify` passed **385 tests**. Final verification passed
**453 tests**, zero failures/errors/skips, and `BUILD SUCCESS`. All 385 baseline
cases remain: 62 new cases in five new suites plus six additional enum-derived
storage-error cases in existing HTTP suites. Existing test assertions were retained;
five regression suites now use the explicitly named legacy factory rather than the
removed three-argument constructor. New scheduled-path tests assert LOCKED behavior
independently. The shaded artifact is **17,262,270 bytes**; existing unchecked-test,
Mockito, SLF4J NOP, and Shade resource-overlap warnings remain, with no new category.

New coverage includes exact initial lead boundaries, workflow ordering and original
precision, storage/scheduling/unknown failures, elapsed eligibility after save, lost
update-response reconciliation, unchanged UNLOCKED states, minimal strong projections,
SDK serialization intercepted before network transmission, safe HTTP errors/CORS,
recovery diagnostics, and privacy/logging failure behavior. All tests are local and
use fixed/mock clocks, mocked services, or dummy-credential clients stopped before
transmission. No live resources were accessed, and no smoke script was run.

- **Batch 2 (implemented locally):** AWS adapter under SDK BOM 2.33.9, fixed-clock
  tests, mocked Scheduler calls, and real SDK serialization intercepted before network
  transmission with dummy credentials. No live service or credentials are required.
- **Batch 3 (implemented locally):** Scheduled service path, shared lead-time policy,
  conditional status update/reconciliation, safe HTTP failures and diagnostics.
  Production remains on the explicit legacy factory until Batch 4.
- **Batch 4:** SAM resources, least-privilege IAM, and temporary Unlock Lambda;
  separately define asynchronous failure handling without taking over notification work.
- **Batch 5:** Separately authorized deployment and live scheduling/invocation checks.

AWS service behavior was reviewed against the official links above on December 8,
2026. These documentation checks do not establish project IAM, Free-plan access,
quotas, or live execution. Adapter behavior was tested locally only; no live AWS
resources were accessed or modified.

## Batch 4 permissions and Batch 5 smoke-test changes

No IAM or infrastructure changes are included in Batch 3. The future creation role
needs existing `dynamodb:PutItem`, `dynamodb:UpdateItem`, and narrowly scoped
`dynamodb:GetItem` on the exact capsule table, plus Scheduler `CreateSchedule` and
`GetSchedule` permissions scoped to the project's schedule group/names. Grant
`iam:PassRole` only for the designated Scheduler execution role, restricted to
`scheduler.amazonaws.com`. That execution role must trust Scheduler and invoke only
the designated Unlock Lambda. Batch 4 must configure the group/target/role, client
retry/timeouts, and scheduled production constructor. Preserve API source restrictions,
CORS, and the IPv4-only configuration. None of those permissions were exercised here.

`scripts/smoke-test.py` was inspected, not changed or executed. After scheduled
production deployment, Batch 5 must update the response assertion (line 96), stored
status expectation (line 109), and recipient-list assertion (line 126) from PENDING
to LOCKED, while preserving exact field/privacy checks and old PENDING-list support.
Its existing one-day timestamp has sufficient initial lead; add separately authorized
boundary checks and deterministic schedule/configuration verification. Account for GSI
propagation and minute rounding without changing the stored timestamp. Test incomplete
outcomes without blindly retrying POST. Live schedule invocation/unlocking checks must
respect the temporary target's capabilities; full unlocking and notifications are Sprint 3.
