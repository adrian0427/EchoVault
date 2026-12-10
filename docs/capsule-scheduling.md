# Capsule scheduling: Sprint 2 Batch 4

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

**Batch 4 production construction is scheduled locally, not deployed.**
`ProductionConfiguration` now requires all scheduling configuration and composes the
real adapter. There is no unscheduled fallback. Listing uses a metadata-only service
that cannot create capsules and never constructs Scheduler. `legacyUnscheduled` is
retained for explicit Sprint 1 regression tests only. At the Batch 3 checkpoint it was
still used in production construction; that historical behavior is now superseded.
The live API remains the previously deployed PENDING implementation until Batch 5.

**The temporary target only records invocation. It does not unlock. One-time schedules
auto-delete after completion; Sprint 2 demonstration capsules remain LOCKED and will
not automatically receive a later Sprint 3 invocation. Use synthetic capsules only.**

The adapter constructor takes `SchedulerClient`, `Clock`, group name, target Lambda
ARN, and Scheduler execution-role ARN. It never creates a client, reads environment
variables, or closes the injected client. Group names are 1–64 AWS-safe characters;
full Lambda ARNs are limited to 256 characters and role ARNs to 1,600. Invalid
configuration raises a value-free `IllegalArgumentException`. These are local syntax
checks, not proof of target existence or IAM permission. Batch 4 now supplies the client bounds and environment-backed wiring described below.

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
SDK client may internally retry those API calls. Production wiring now bounds SDK attempts and call/attempt timeouts separately,
allowing for lead-time erosion inside an SDK retry. See [SDK retry configuration](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/retry-strategy.html).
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
SDK retry/timeouts are bounded by the Batch 4 production configuration.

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

Batch 4 baseline at `42e6616` on `feat/sprint-2-backend` was clean and passed
**453 tests**. Final December 9, 2026 (Pacific) `mvn clean verify` passed **488 tests**,
zero failures/errors/skips, with `BUILD SUCCESS`: **35 additional cases** (8 configuration
cases and 27 invocation-handler cases). The existing 10 configuration cases were
adapted for required Scheduler dependencies and metadata-only composition; existing
validation/listing assertions remain. All other baseline suites are unchanged.
Real client builders use dummy local credentials without sending requests; services,
clocks, and handler logging are mocked where appropriate. Existing unchecked-test,
Mockito self-attachment, SLF4J NOP, and Shade overlap warning categories remain;
no new category was observed.

The shaded `backend/target/echovault-backend.jar` is **17,266,727 bytes**, SHA-256:

```text
592db0029d287b66edf05863e80f7e31987a173adbe4e3f760f16b8d7f7adc35
```

JAR inspection confirmed CreateCapsuleHandler, ListCapsulesHandler,
UnlockCapsuleHandler, EventBridgeScheduleService, SchedulerClient, and Scheduler
request model classes. Local `sam validate --lint --template-file infra/template.yaml
--region us-east-2` passed without live AWS access. The offline Python smoke-tool test
passed both legacy and scheduled subcases, including delayed LOCKED GSI projection.
No smoke tool was executed against AWS or the deployed API. Frontend and POM are
unchanged. Historical verification records above remain checkpoint-specific.

- **Batch 2 (implemented locally):** AWS adapter under SDK BOM 2.33.9, fixed-clock
  tests, mocked Scheduler calls, and real SDK serialization intercepted before network
  transmission with dummy credentials. No live service or credentials are required.
- **Batch 3 (implemented locally):** Scheduled service path, shared lead-time policy,
  conditional status update/reconciliation, safe HTTP failures and diagnostics.
  Production construction at that checkpoint remained on the explicit legacy factory.
- **Batch 4 (implemented locally):** Scheduled production wiring, bounded SDK settings,
  SAM group/roles/target, invocation-only handler, and explicit scheduled smoke mode.
  No resources deployed; no scheduled invocation verified in AWS.
- **Batch 5:** Separately authorized deployment and live scheduling/invocation checks.

AWS service behavior was reviewed against the official links above on December 8,
2026. These documentation checks do not establish project IAM, Free-plan access,
quotas, or live execution. Adapter behavior was tested locally only; no live AWS
resources were accessed or modified.

## Batch 4 production configuration and timeout budget

Creation requires `CAPSULE_TABLE_NAME`, `SCHEDULE_GROUP_NAME`, `UNLOCK_LAMBDA_ARN`, and
`SCHEDULER_ROLE_ARN`. SAM supplies the latter three through Ref/GetAtt. Missing required values or
malformed scheduling values fail before either client is constructed; HTTP returns safe 500
INTERNAL_ERROR, with no save or legacy fallback. Listing needs only its table and
recipient-index settings, and tolerates absent/bad Scheduler settings. Creation and
listing caches are lazy and synchronized; SDK clients are reused for warm invocations.
The legacy factory has no production call site. The metadata-only service rejects
creation before validation or persistence.

| Budget component | Implemented limit |
|---|---|
| Both SDK clients | Explicit StandardRetryStrategy; 2 total attempts (1 retry) per API call |
| Attempt / total API call | 1 second / 3 seconds, including SDK retries/backoff within the call |
| Maximum sequential creation calls | PutItem + CreateSchedule + optional GetSchedule + UpdateItem + optional GetItem = 5 calls |
| Sequential API budget | At most 15 seconds nominally bounded by SDK call timeouts |
| Creation Lambda | 25 seconds, increased from 20 to reserve 10 seconds for initialization/application overhead |
| Listing / temporary target Lambda | Existing 20 seconds / 5 seconds |
| Scheduler target delivery | 3 retries, event age 300 seconds (separate from API retries) |
| Target Lambda asynchronous errors | 0 function-error retries, queue event age 300 seconds |

SDK limits are not end-to-end latency guarantees: credential resolution, initialization,
transport cleanup, API Gateway/network time, and listing pagination still need live
measurement. No application-level loop retries creation. A timeout remains ambiguous
and follows existing reconciliation/error semantics. The temporary Lambda's function
errors are not retried; expired/exhausted events are discarded without a new queue or
destination. Throttling/system errors can still be retried by Lambda within event age.
Scheduler acceptance of an asynchronous invocation does not confirm handler success.
See [SDK retries](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/retry-strategy.html)
and [Lambda async configuration](https://docs.aws.amazon.com/lambda/latest/dg/invocation-async-configuring.html).

## Local SAM and IAM configuration (not deployed)

The template adds `CapsuleScheduleGroup` named `echovault-${Environment}`,
`SchedulerExecutionRole`, `UnlockCapsuleFunction`, its log group, and SAM-generated
asynchronous invocation configuration. No static schedules or second API are added.
Existing logical IDs, table/GSI, Regional IPv4 API, allowlist plus explicit deny,
CORS, throttles, and disabled request tracing are preserved. Existing listing resources
are unchanged. All function memory remains 512 MB and log retention seven days.
Reserved concurrency still defaults to omission; the historical quota of 10 has not
been rechecked and does not justify enabling positive reservations.

| Principal / permission | Scope and purpose |
|---|---|
| Creation role: PutItem | Existing exact capsule table; initial PENDING persistence |
| Creation role: UpdateItem / GetItem | Exact same table; conditional status update/minimal strong reconciliation |
| Creation role: CreateSchedule / GetSchedule | `schedule/{dedicated-group}/echovault-*` only; registration and reconciliation |
| Creation role: PassRole | Exact Scheduler role ARN; `iam:PassedToService=scheduler.amazonaws.com` |
| Scheduler execution role: InvokeFunction | Exact temporary Unlock function ARN only |
| Unlock execution role | SAM basic logging only; no DynamoDB, Scheduler, or SQS permissions |

The Scheduler role trusts only `scheduler.amazonaws.com`, with exact SourceAccount
and schedule-group SourceArn conditions. The trust ARN is the **group**, not an
individual schedule or prefix, as required by
[AWS confused-deputy guidance](https://docs.aws.amazon.com/scheduler/latest/UserGuide/cross-service-confused-deputy-prevention.html).
Identity permission ARN formats and PassRole support are documented in
[Scheduler authorization](https://docs.aws.amazon.com/service-authorization/latest/reference/list_scheduler.html).
No UpdateSchedule/DeleteSchedule or wildcard PassRole is granted. No public Lambda
permission, REST event, or function URL is added for the target: the designated role
invokes it through its exact identity permission.

References order group and target/logging role before Scheduler role and then creation
composition. Neither the target nor group depends on the creation function, avoiding
a cycle. No explicit names of existing resources or existing keys are changed; code,
environment, role policies, and creation timeout are intended in-place updates, with
new resources added. Only an authorized CloudFormation change set can confirm actual
replacement effects. Deletion of the stack/group must consider its dynamic schedules;
no cleanup is authorized here.

## Temporary UnlockCapsuleHandler

A RequestStreamHandler validates the actual JSON object: exactly schemaVersion integer
1 and a canonical lowercase UUID capsuleId. Missing/extra fields, duplicate keys,
trailing JSON, malformed inputs, and payloads exceeding 4096 bytes are rejected with
a fixed error and no raw cause. The handler has no database/queue dependency, does
not inspect unlock times or capsule existence, and never changes status. Duplicate
valid deliveries may emit repeated markers; they have no capsule side effects.
Invalid events produce Lambda function errors; runtime logs contain the fixed error,
not input data. Missing/failed logging also fails safely. No durable failure capture
is claimed for this temporary target.

Expected marker (synthetic ID):

```json
{"event":"scheduled_invocation_received","schemaVersion":1,"capsuleId":"550e8400-e29b-41d4-a716-446655440000","phase":"invocation_only","unlockPerformed":false,"lambdaRequestId":"safe-request-id"}
```

Only validated IDs and bounded request identifiers are logged. Success means that
invocation was recorded, **not unlocked**. Auto-deletion of the schedule alone proves
neither invocation nor successful business execution. Sprint 3 must add authoritative
status/time checks and conditional unlocking, with a recovery plan for existing
LOCKED test capsules and invocation-before-LOCKED races; do not treat PENDING as
unlockable to bypass that race. There is no automatic replay when the target's code
is later upgraded.

## Batch 5 verification preparation

`scripts/smoke-test.py` keeps historical `--creation-mode legacy` as the default.
Use explicit `--creation-mode scheduled` only after authorized scheduled deployment.
It expects LOCKED in creation, base-table persistence, and recipient metadata;
preserves original time; verifies the rounded schedule/target/role/input/retries;
checks near-term HTTP 400 only after a successful LOCKED creation; and checks log
privacy. Its bounded GSI loop waits for the LOCKED projection, including an intermediate
PENDING result. There is no automatic POST retry or deletion. An offline unittest
mocks HTTP, AWS subprocesses, wall time, and sleeps for both modes.

After separate deployment/live-test authorization, from approved IPv4 access:

```sh
python3 scripts/smoke-test.py --api-url "$EV_API_URL" --creation-mode scheduled --unlock-delay-seconds 240
```

This creates one synthetic demonstration capsule. Keep its ID, unique title, original
unlock timestamp, and effective UTC schedule time. The default delay remains one day;
240 seconds is intended for an observed invocation test. Do not run scheduled mode
against a legacy deployment or repeat a POST after an uncertain result.

The tool inspects the schedule before invocation and prints group/name/log group.
For separately authorized manual observation using the recorded ID:

```sh
aws scheduler get-schedule --group-name echovault-dev --name "echovault-$EV_CAPSULE_ID" --profile echovault --region us-east-2
aws logs filter-log-events --log-group-name /echovault/echovault-dev/unlock --filter-pattern "\"$EV_CAPSULE_ID\"" --profile echovault --region us-east-2
```

Observe after the effective UTC minute plus delivery/ingestion time; record the matching
marker, Lambda request ID, and observation window. If absent, mark verification pending
and inspect safely rather than create another capsule. Check subsequent automatic
schedule deletion separately. Record that the capsule remains LOCKED; do not claim
unlocking, retrieval, or notifications passed. Verify real permissions, timeouts,
partial failures, CORS/browser access, and quotas in Batch 5. None was tested live here.

## Diagram updates and review evidence

No versioned UML/architecture/sequence diagram artifact was found in this repository.
The architecture diagram should add the production Scheduler client/adapter, dedicated
group, constrained execution role, invocation-only target, and separate metadata-only
path. The sequence diagram should show validation, PENDING save, schedule confirmation,
conditional LOCKED update/reconciliation, and the later invocation marker without a
LOCKED-to-UNLOCKED arrow. This Mermaid sequence models the local implementation and
expected post-deployment interaction; it is not live verification evidence:

```mermaid
sequenceDiagram
    participant API as Creation handler/service
    participant DB as Capsule repository
    participant ES as Scheduler adapter/service
    participant T as Temporary invocation target
    API->>DB: Save PENDING
    API->>ES: Confirm identifier-only schedule
    ES-->>API: Schedule confirmed
    API->>DB: Conditionally markScheduled
    DB-->>API: LOCKED confirmed (bounded reconciliation if needed)
    API-->>API: Return HTTP 201 / LOCKED
    ES-->>T: Later asynchronous invocation (after deployment)
    Note over T: Validate event and log marker only; no status change
```

The user-directed baseline commits are b97378f (#4/#51/#61), 6ff843c
(#4/#53/#60/#61), and 42e6616 (documentation); foundation is 33a80e7. Do not rewrite
history to add missing references. Reference current tasks in the Batch 4 commit/PR,
attach local checks and the future Batch 5 record, and obtain/document teammate review
before merge. No review approval was obtained or asserted during this run. CI/GitHub
Actions remain outside Batch 4.

## Acceptance-criteria traceability (December 9, 2026)

The following assessment uses the issue bodies read from GitHub, not inferred closure
requirements. No issues were modified. `PC` = ProductionConfiguration,
`EB` = EventBridgeScheduleService, `U` = UnlockCapsuleHandler;
`PCT`/`UT` = their configuration/handler tests. Workflow/repository tests are
ScheduledCapsuleServiceTest, ScheduledCreateCapsuleHandlerTest, MarkScheduledTest,
and StatusUpdateSerializationTest. Documentation: the corresponding sections above,
[capsule API](capsule-api.md), and [deployment runbook](deployment-runbook.md).

| Issue | Implemented requirement / source | Automated evidence | Documentation | Remaining live evidence | Status recommendation |
|---|---|---|---|---|---|
| #4 EV-02 | ScheduleService/EB + CapsuleService/repository + PC/SAM/U cover one-time scheduling, identity/time, target, LOCKED, failures and deletion configuration | Foundation, adapter, workflow, repository, PCT/UT suites | This document throughout | Actual deployed invocation and configuration verification | Open; keep open until Batch 5 |
| #49 interface | AWS-independent ScheduleService/Request/Exception | ScheduleRequestTest, ScheduleExceptionTest; mocked-service workflow tests | Boundary/input/failure sections | None for the interface task | Open; technical criteria met, ready for reviewed closure |
| #51 adapter | EB maps one-time schedule, capsule ID and target | EventBridgeScheduleServiceTest, ScheduleSerializationTest | Adapter mapping/reconciliation sections | Runtime integration tracked by #4/#62 | Already closed; no status change requested |
| #53 creation | CapsuleService confirms scheduling after PENDING save; PC now wires it | ScheduledCapsuleServiceTest, ScheduledCreateCapsuleHandlerTest, PCT | Workflow/production sections; API error contract | Scheduled deployed API success/partial outcomes | Already closed; local production wiring added here |
| #59 IAM/target | SAM group, execution role, restricted permissions, environment and U | SAM lint plus PCT/UT | Local SAM/IAM and target sections; runbook | Issue explicitly requires target configuration verification in AWS | Open; not ready to close |
| #60 status | Repository conditional PENDING-to-LOCKED and failure reconciliation | MarkScheduledTest, serialization and workflow suites | Conditional-status section; API | Real-table transition evidence in Batch 5 | Already closed; no status change requested |
| #61 unit tests | Mocked scheduling, timestamp, failure, duplicate-input and privacy cases | All scheduling/workflow/configuration/target suites | Verification sections | None for this unit-test task; live evidence belongs to #62 | Open; unit-test criteria met, ready for reviewed closure |
| #62 invocation | Handler/tooling prepared only | Local handler JSON tests do not satisfy live invocation | Batch 5 procedure; runbook | Deploy near-future test and record CloudWatch marker | Open; not ready to close |
