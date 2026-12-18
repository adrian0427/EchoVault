# Capsule scheduling: Sprint 2 history and verified Sprint 3

## Verified Sprint 3 status — December 18, 2026 Pacific

Sprint 3 application commit `99fd949388ebf1cd8479b4ed411081394eeb7737` was deployed
and passed Batch 5C: natural scheduled unlocking, SQS publication and consumption,
recipient-only detail retrieval, both controlled duplicates, and self-addressed creation.
Briggs independently verified eight browser scenarios in merged PR #94. See the
[consolidated verification record](sprint-3-verification.md) for provenance, UTC timelines,
current combined tests and limitations. The owner’s infrastructure-only allowlist update
preserved existing CIDRs and added one IPv4 /32; it changed neither application code nor
API contracts. Regional IPv4 and the explicit deny remain in place.

Sections below retain earlier Sprint 2 and local Sprint 3 checkpoints. Their deployment,
invocation-only and pending-verification statements describe those checkpoints and are
superseded by this status for current behavior. Failed-publication discovery/recovery and
actual DLQ exhaustion/replay remain Sprint 4 work; successful duplicates do not prove recovery.
Demo-user headers are classroom identity selectors, not production authentication.

## Historical implementation and verification checkpoints

## Combined Sprint 3 Batch 4 local integration

Both developers' merged histories are incorporated; the existing scheduled Unlock target
now activates the lazy publishing composition with the actual standard UnlockEventsQueue.
It retains strict two-field scheduled input, confirmed conditional unlocking and original
actual time, then publishes the [authoritative nine-field event](unlock-event-contract.md)
and conditionally marks acceptance. B's parser/service/conditional notification repository
are exercised through the real producer serialization path, including self-addressed
capsules and duplicate publication. See [combined evidence](sprint-3-integration-verification.md).

Producer timeout is now 30 seconds (18-second nominal SDK sequence plus headroom).
Consumer uses the same bounded DynamoDB settings, one record per batch, 20-second timeout
and existing 120-second visibility/partial batch reporting. No queue/table/consumer is
duplicated. Historical sections below describe earlier checkpoints; their deferred queue
activation descriptions are superseded locally. No combined AWS deployment is claimed.

## Sprint 3 Batch 3 producer path — local, production wiring deferred

Story #5 / Tasks #66, #67, #70 now add the immutable nine-field SQS event, injected
publisher, standard-queue adapter and conditional publication confirmation. See the
[shared notification contract and teammate checklist](unlock-notifications.md) and
[local evidence](sprint-3-batch-3-verification.md). An acknowledged/reconciled unlock
can publish, then mark notificationPublished=true; pending duplicates reuse the original
actual time/event ID. Concurrent sends and standard-queue redelivery remain possible.
SQS acceptance does not prove consumer persistence or delivery.

Developer B's published queue/consumer could not be verified. The publishing composition
is tested but **not activated**: the current SAM/default target retains Batch 2 state-only
behavior. Queue URL/ARN references, exact SendMessage IAM, lazy publishing activation and
a proposed 30-second timeout are deferred to Batch 4. No infrastructure changes occur in
Batch 3. The sections below preserve the Batch 2 and deployed Sprint 2 checkpoints;
their absence-of-SQS descriptions apply to those checkpoints. Recovery remains #6/#90 work.

## Sprint 3 Batch 2 — locally implemented, not deployed

Story **#5**, Tasks **#63**, **#64**, **#65**, and **#70** implement real scheduled
unlocking in the existing `UnlockCapsuleHandler`. Batch 1 detail retrieval and Batch 2
unlocking are local code/template changes only. The deployed Sprint 2 target still logs
invocation without unlocking. The Sprint 2 sections below describe historical checkpoints;
this section supersedes their temporary-target limitations for local code only.
See [Batch 2 acceptance evidence](sprint-3-batch-2-verification.md).

### Workflow, timestamps, and persisted state

The event remains exactly `{ "schemaVersion": 1, "capsuleId": "canonical-lowercase-UUID" }`.
The handler rejects unknown/missing fields, duplicate keys, trailing JSON, non-integer or
unsupported versions, malformed IDs/JSON, and inputs exceeding 4,096 bytes before lazy
production initialization. Sender, recipient, status and times cannot come from the event.

`UnlockService` injects `CapsuleRepository` and `Clock`. A strongly consistent GetItem
on the base table projects exactly capsuleId, senderId, recipientId, title, createdAt,
unlockDateTime, status, unlockedAt, and notificationPublished. It never requests message,
uses the GSI, or scans. Required text/type checks precede domain validation: matching ID,
demo users user1/user2, nonblank title of at most 200 Java characters, a known status,
parseable four-digit-year timestamps, and createdAt <= scheduled and createdAt <= now.
The message remains untouched and is validated separately when authorized detail is read.

One server instant captured before the initial read determines eligibility and the actual
write timestamp. Only LOCKED records with scheduled <= that instant may transition;
the exact boundary is accepted. PENDING remains ineligible before and after its schedule.
Future LOCKED records return EARLY. Historical PENDING/LOCKED records need no new
attributes. Existing unlock/publication attributes on those statuses are inconsistent.

The dedicated UpdateItem writes all three attributes atomically:

```text
SET #status = :unlocked, #actual = :actual, #published = :false
```

`:unlocked` is the String UNLOCKED; `:actual` is the captured server Instant formatted
as UTC with nine fractional digits; `:false` is DynamoDB BOOL false. The condition is:

```text
attribute_exists(#id) AND #status = :locked AND attribute_not_exists(#actual)
AND attribute_not_exists(#published) AND #created = :created AND #scheduled = :scheduled
AND #sender = :sender AND #recipient = :recipient AND #title = :title
```

Aliases refer to capsuleId, status, unlockedAt, notificationPublished, createdAt,
unlockDateTime, senderId, recipientId and title respectively. Snapshot values retain
original stored text, including timestamp formatting. Eligibility compares parsed Instants,
never timestamp strings; exact equality conditions protect against a stale read. The update
never modifies message or original metadata, creates a missing item, unlocks PENDING,
overwrites unlockedAt, or resets publication on an existing UNLOCKED record.

### Outcomes, duplicates, and failures

| Outcome | Meaning |
|---|---|
| UNLOCKED | UpdateItem returned successfully; this invocation confirmed the first transition |
| ALREADY_UNLOCKED | Initial strong read found a valid UNLOCKED record; no write |
| RECONCILED_UNLOCKED | A failed/uncertain update was followed by a valid, compatible UNLOCKED strong read; no attribution of the first transition |
| MISSING | No item on initial read; no write |
| EARLY | Valid LOCKED record is not yet due; no write |
| INELIGIBLE | Valid PENDING record; no write |

Results expose persisted unlockedAt and Boolean notificationPublished only when unlocked.
`transitionConfirmed` means this invocation received confirmation of its own update,
not that a reconciled record is still locked. Existing UNLOCKED records must contain
valid actual time and an explicit Boolean publication state. Neither missing actual time
nor missing publication state is fabricated. Validation enforces
createdAt <= scheduled <= unlockedAt <= observation time.

Every SDK update failure, including conditional conflicts and ambiguous transport/server
failures, gets at most one additional strongly consistent read of the same projection.
Even a final SDK rejection may follow an earlier ambiguous internal retry. A compatible
UNLOCKED result is recognized without rewriting its time/publication state; changed
immutable metadata, missing records, and valid incompatible states fail STATE_CONFLICT.
A still-LOCKED conditional conflict fails STATE_CONFLICT; a still-LOCKED ambiguous update
fails OUTCOME_UNKNOWN. A failed reconciliation dependency read also fails OUTCOME_UNKNOWN.
Invalid projected state fails INVALID_RECORD; initial read dependency failure fails
DEPENDENCY_FAILURE. The service also preserves confirmed dependency-failure categories
from repository implementations. There is no mutation retry or unbounded read loop.

A fresh clock observation after a reconciliation read validates a competing invocation's
possibly later actual timestamp. It never changes the original eligibility/write instant
or authorizes a second mutation. Clock skew or invalid temporal order is rejected.

Structured logs include only validated capsule ID, outcome/category, stage, optional safe
Lambda request ID, and transition confirmation. Fixed exceptions retain no raw cause.
Private message, raw event/record and SDK error text never enter diagnostics. Meaningful
failures throw to Lambda; they are not converted to successful results. A logging/output
failure after a committed write cannot roll it back and must not trigger blind replay.

### Production budget and Batch 3 boundary

Lazy `ProductionConfiguration.unlockService()` reuses the bounded DynamoDB client and
requires only CAPSULE_TABLE_NAME; it does not construct Scheduler or require the GSI.
The existing Unlock function changes from 5 to **20 seconds**, retaining 512 MB/Java 21.
Initial GetItem + UpdateItem + optional reconciliation GetItem each have a 3-second SDK
call limit, a 1-second attempt limit, and at most two total attempts: **9 seconds nominal
SDK budget + 11 seconds initialization/application/logging headroom**. Provider/HTTP cold
initialization and runtime scheduling are assumptions, not a hard end-to-end guarantee;
live measurements remain required. IAM adds only exact-table GetItem and UpdateItem to
existing basic logging; no PutItem, Scan, DeleteItem, Query or queue permissions.

Lambda asynchronous retries remain **0**, maximum event age **300 seconds**. Scheduler's
separate delivery retries (3/300 seconds), target/role/group references and automatic
schedule deletion remain unchanged. No CloudFormation reverse dependency is introduced.
A function failure, early invocation, missing record or exhausted delivery can leave a
capsule locked without automatic replay. There is no new DLQ or durable recovery.

The actual persisted unlockedAt satisfies Batch 1 detail retrieval, which still returns
exactly id/title/message/sender/unlockDateTime/unlockedAt/status to the intended recipient.
Listings remain message-free for all statuses. Demo headers are selectors, not real auth.

`notificationPublished=false` establishes **unconfirmed publication**, not delivered
notification. Duplicates distinguish false from true while preserving both. Batch 3 must
publish using the persisted actual timestamp, mark publication only after confirmation,
and handle publish/mark ambiguity with Developer B's consumer contract. No SQS SDK,
queue, event publisher, consumer, notification idempotency, durable replay or Sprint 4
recovery is implemented here. Existing completed Sprint 2 schedules will not replay.

## Implemented checkpoint

Batch 1 (#49 and part of #61) supplied the AWS-independent `ScheduleService`,
`ScheduleRequest`, and `ScheduleException`. Batch 2 (#51 and additional #61 coverage)
implements `edu.echovault.scheduling.aws.EventBridgeScheduleService` behind that boundary.
The Scheduler SDK module uses the existing **2.33.9** BOM. Mapping, rounding, error
classification, and reconciliation have automated coverage. Batch 5B deployed the
implementation; Batch 5C verified real scheduling, target invocation and automatic
deletion. See the durable [Sprint 2 verification record](sprint-2-verification.md).

Batch 3 (#53, #60, #61) implements scheduled creation and conditional status
confirmation. The scheduled `CapsuleService(repository, validator, clock,
scheduler)` path returns `LOCKED` only after scheduling and storage confirmation.
`SchedulingEligibility` supplies the shared two-minute original-time rule for the
initial service check and the adapter's fresh final check. The creation validator's
existing field/format rules are unchanged.

**Batch 4 production construction is deployed and live-verified through Batch 5.**
`ProductionConfiguration` now requires all scheduling configuration and composes the
real adapter. There is no unscheduled fallback. Listing uses a metadata-only service
that cannot create capsules and never constructs Scheduler. `legacyUnscheduled` is
retained for explicit Sprint 1 regression tests only. At the Batch 3 checkpoint it was
still used in production construction; that historical behavior is now superseded.
Current production returns HTTP 201/LOCKED only after schedule and status confirmation.
The historical Sprint 1 API returned PENDING; those records remain readable.

**The temporary target only records invocation. It does not unlock. One-time schedules
auto-delete after completion; Sprint 2 demonstration capsules remain LOCKED and will
not automatically receive a later Sprint 3 invocation. Use synthetic capsules only.**

The adapter constructor takes `SchedulerClient`, `Clock`, group name, target Lambda
ARN, and Scheduler execution-role ARN. It never creates a client, reads environment
variables, or closes the injected client. Group names are 1–64 AWS-safe characters;
full Lambda ARNs are limited to 256 characters and role ARNs to 1,600. Invalid
configuration raises a value-free `IllegalArgumentException`. These are local syntax
checks, not proof of target existence or IAM permission. The deployed wiring supplies
the client bounds below; Batch 5B IAM inspection and Batch 5C invocation provide the
separate live evidence.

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

## Scheduled invocation event (temporary target and Sprint 3 contract)

```json
{
  "schemaVersion": 1,
  "capsuleId": "550e8400-e29b-41d4-a716-446655440000"
}
```

`schemaVersion` is the integer `1`. No title, message, sender, recipient, or timestamp
is carried. This event identifies the authoritative stored capsule; it is not proof
of eligibility or authorization to unlock. The local Sprint 3 Batch 2 Unlock Lambda
retrieves authoritative state, validates eligibility and conditionally updates it as
described above. The Sprint 2 target logged invocation only; the deployed Sprint 3 target performs the conditional unlock and publication workflow.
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
Batch 2 introduced no IAM resources. Batch 4 added the constrained role and Batch 5B
deployed it; invocation is restricted to the configured target as described below.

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

## Scheduled creation and non-atomic failures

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
before creating another. The reason distinctions match the documented API codes.
Initial insufficient lead time implies no persistence; a later adapter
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
unlocked capsule detail view. Local Sprint 3 Batches 1 and 2 implement retrieval and
unlocking; Batch 4's deployed temporary target does not provide these behaviors.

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
included. Sprint 3 Batch 2 now persists `unlockedAt` and `notificationPublished` locally;
future publication must use that actual timestamp. The earlier Sprint 2 Batch 1/2
checkpoints introduced neither attribute. No SQS DTO, publisher or notification
infrastructure is introduced by the current Sprint 3 Batch 2.

## Historical local verification and completed batches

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
At the Batch 4 checkpoint, no smoke tool was executed against AWS or the deployed
API. Frontend and POM were unchanged. Historical verification records above remain
checkpoint-specific.

- **Batch 2 (implemented locally):** AWS adapter under SDK BOM 2.33.9, fixed-clock
  tests, mocked Scheduler calls, and real SDK serialization intercepted before network
  transmission with dummy credentials. No live service or credentials are required.
- **Batch 3 (implemented locally):** Scheduled service path, shared lead-time policy,
  conditional status update/reconciliation, safe HTTP failures and diagnostics.
  Production construction at that checkpoint remained on the explicit legacy factory.
- **Batch 4 (implemented locally):** Scheduled production wiring, bounded SDK settings,
  SAM group/roles/target, invocation-only handler, and explicit scheduled smoke mode.
  No resources deployed; no scheduled invocation verified in AWS.
- **Batch 5 (completed):** Reviewed change set, successful deployment, and one live
  synthetic schedule/invocation/deletion test. The deployed artifact hash differs
  from the historical Batch 4 build above; see [artifact evidence](sprint-2-verification.md#automated-verification-and-artifact).

AWS service behavior was reviewed against the official links above on December 8,
2026. These documentation checks do not establish project IAM, Free-plan access,
quotas, or live execution. At that historical review, adapter behavior was tested
locally only and no live AWS
resources were accessed or modified. Batch 5 evidence is recorded separately.

## Batch 4 production configuration and timeout budget

This section preserves the deployed Sprint 2 checkpoint. The local Sprint 3 Unlock
function's 20-second budget is documented above; creation/listing settings are unchanged.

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
transport cleanup, API Gateway/network time, and listing pagination are outside the
nominal call budget. Batch 5C supplies one [observed timing sample](sprint-2-verification.md#runtime-measurements),
not a general latency guarantee. No application-level loop retries creation. A timeout remains ambiguous
and follows existing reconciliation/error semantics. The temporary Lambda's function
errors are not retried; expired/exhausted events are discarded without a new queue or
destination. Throttling/system errors can still be retried by Lambda within event age.
Scheduler acceptance of an asynchronous invocation does not confirm handler success.
See [SDK retries](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/retry-strategy.html)
and [Lambda async configuration](https://docs.aws.amazon.com/lambda/latest/dg/invocation-async-configuring.html).

## SAM and IAM configuration

The following table records Sprint 2 deployed IAM. Local Sprint 3 adds the Batch 1
detail function's GetItem-only role and Batch 2 Unlock GetItem/UpdateItem role above.

The template adds `CapsuleScheduleGroup` named `echovault-${Environment}`,
`SchedulerExecutionRole`, `UnlockCapsuleFunction`, its log group, and SAM-generated
asynchronous invocation configuration. No static schedules or second API are added.
Existing logical IDs, table/GSI, Regional IPv4 API, allowlist plus explicit deny,
CORS, throttles, and disabled request tracing are preserved. Batch 5B retained all
existing source CIDRs and added one approved IPv4 `/32`; actual addresses are not
stored here. Listing configuration/permissions are unchanged; its shared code was updated. All function memory remains 512 MB and log retention seven days.
Reserved concurrency remains omitted; Batch 5A rechecked the account quota of 10.
That quota does not justify enabling positive reservations.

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
environment, role policies, and creation timeout were updated in place in Batch 5B.
Seven resources were added and only the obsolete API deployment snapshot was removed;
all other original physical resource identities were preserved. Deletion of the
stack/group must consider its dynamic schedules;
no cleanup is authorized here.

## Temporary UnlockCapsuleHandler

Historical Sprint 2 implementation, replaced in the Sprint 3 deployment. Batch 2 replaces
this behavior as described above; this marker remains historical evidence only.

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
neither invocation nor successful business execution. Sprint 3 Batch 2 locally adds
authoritative status/time checks and conditional unlocking. Recovery remains future
work for existing
LOCKED test capsules and invocation-before-LOCKED races; do not treat PENDING as
unlockable to bypass that race. There is no automatic replay when the target's code
is later upgraded.

## Batch 5 verification and repeat procedure

`scripts/smoke-test.py` keeps historical `--creation-mode legacy` as the default.
Use explicit `--creation-mode scheduled` only after authorized scheduled deployment.
It expects LOCKED in creation, base-table persistence, and recipient metadata;
preserves original time; verifies the rounded schedule/target/role/input/retries;
checks near-term HTTP 400 only after a successful LOCKED creation; and checks log
privacy. Its bounded GSI loop waits for the LOCKED projection, including an intermediate
PENDING result. There is no automatic POST retry or deletion. An offline unittest
mocks HTTP, AWS subprocesses, wall time, and sleeps for both modes.

Batch 5C ran once with a 300-second delay and passed. Repeating it creates another
capsule and requires separate authorization. From approved IPv4 access:

```sh
python3 scripts/smoke-test.py --api-url "$EV_API_URL" --creation-mode scheduled --unlock-delay-seconds 300
```

This creates one synthetic demonstration capsule. Keep its ID, unique title, original
unlock timestamp, and effective UTC schedule time. The default delay remains one day;
300 seconds was used for the observed invocation test. Do not run scheduled mode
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
unlocking, private-message retrieval, or notifications passed. Batch 5 verified real
permissions, quotas, HTTP CORS, and one timeout-budget sample. Live partial-failure
injection, new browser scheduling flows and Developer B access remain unverified.
Actual marker, deletion and final LOCKED evidence are in [the verification record](sprint-2-verification.md#actual-scheduled-invocation).

## Diagram updates and review evidence

No versioned UML/architecture/sequence diagram artifact was found in this repository.
The architecture diagram should add the production Scheduler client/adapter, dedicated
group, constrained execution role, invocation-only target, and separate metadata-only
path. The sequence diagram should show validation, PENDING save, schedule confirmation,
conditional LOCKED update/reconciliation, and the later invocation marker without a
LOCKED-to-UNLOCKED arrow. This Mermaid sequence models the deployed workflow; the separate
[verification excerpts](sprint-2-verification.md#actual-scheduled-invocation) establish
what was actually observed:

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
    ES-->>T: Later asynchronous scheduled invocation
    Note over T: Validate event and log marker only; no status change
```

The user-directed baseline commits are b97378f (#4/#51/#61), 6ff843c
(#4/#53/#60/#61), and 42e6616 (documentation); foundation is 33a80e7. Do not rewrite
history to add missing references. Production commit 676dd19 references #4/#53/#59/#61
and relates #51/#60. Attach the [Batch 5 evidence](sprint-2-verification.md) and obtain
documented teammate review before merge. No teammate PR approval is claimed. CI/GitHub
Actions remain outside this closeout.

## Acceptance-criteria traceability

The [durable task matrix](sprint-2-verification.md#task-traceability) maps #4 and all
seven technical tasks to source, automated tests, documentation and live evidence.
The [nine story criteria](sprint-2-verification.md#story-4-acceptance-criteria) were
checked against the actual GitHub issue body. Technical scheduling acceptance is
satisfied; #4/#59/#62 are ready for reviewed closure. #49/#51/#53/#60/#61 are already
closed. No issue state was changed. Story #4 explicitly permits logging-only execution;
actual unlocking belongs to EV-07, and teammate PR approval remains pending.
