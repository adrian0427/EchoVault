# Unlock notification producer contract and integration

## Sprint 4 live recovery verified — December 19, 2026 UTC (Batch 4B)

The Sprint 4 artifact is deployed. Live operator recovery from a constructed durable state
(`UNLOCKED` / `notificationPublished=false`) published the reconstructed nine-field
`capsule-unlocked:{capsuleId}` event, the consumer persisted exactly one notification for the
recipient, and a repeat recovery returned `ALREADY_PUBLISHED` with no duplicate. The producer
contract and deterministic identity are unchanged. See
[Sprint 4 live verification](sprint-4-verification.md). The default discovery scan's empty-start-key
defect was fixed in Batch 4D; live DLQ exhaustion remains pending Briggs coordination.
Earlier "not deployed / unverified" statements below are historical.

## Sprint 4 Batch 1 local recovery — not deployed

[Failure recovery](failure-recovery.md) documents the new bounded, report-only-by-default
operator discovery/retry command, UNLOCKED-only recovery entry point, safe diagnostics,
local verification and the separately approved live recovery/DLQ plan. It reuses existing
conditional persistence and deterministic events; no application Scan permissions or AWS
resources were added. Earlier missing-recovery statements below describe historical
checkpoints. Actual live failed-publication recovery and DLQ replay remain unverified.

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

Sprint 3 Batch 3, Story **#5**, Tasks **#66**, **#67**, **#70**. Developer B owns
**#33**, **#34**, **#35**, **#36**, **#38**. Duplicate/recovery follow-up belongs to
Stories **#6** and **#90**. This document describes local producer implementation,
not deployed notification behavior or end-to-end AWS verification.

## Historical combined local integration (December 17, 2026 Pacific)

PR #91 and Developer B PR #92 are merged into main and incorporated by a normal local
merge into feat/sprint-3-backend. The producer, actual consumer parser/service, conditional
notification storage, notification API and frontend are now present together. See
[combined verification](sprint-3-integration-verification.md) and the
[Briggs handoff](sprint-3-briggs-handoff.md).

Historical December 16 inspection found no published Sprint 3 implementation; that
limitation was accurate at the Batch 3 checkpoint and is superseded by PR #92. The
unchanged Batch 3 verification record preserves that historical evidence. Consumer
validation is now aligned, including self-addressed capsules; actual serializer-to-parser
and duplicate-persistence tests pass locally. No combined live AWS evidence is claimed.

## Exact version 1 contract

The authoritative nine-field JSON and validation rules are maintained in
[unlock-event-contract.md](unlock-event-contract.md#event-payload). This document describes
producer workflow and failure handling rather than defining a competing payload schema.

`UnlockNotificationEvent` is immutable, validates construction and redacts toString.
`from(StoredUnlockCapsule)` uses the strongly read/conditionally confirmed authoritative
snapshot; it never retrieves message. The exact persisted actual unlock time is reused
for publication retries. The Scheduler input remains the separate two-field event
`{"schemaVersion":1,"capsuleId":"550e8400-e29b-41d4-a716-446655440000"}`.
No notification fields are added to that invocation contract. A breaking event change
requires explicit producer/consumer agreement and version handling, not silent renaming.

## Producer workflow and SQS semantics

The three-argument `UnlockService(repository, clock, publisher)` enables the complete
producer path. Initial strong reads and all reconciliation reads retain the nine-attribute,
message-free Batch 2 projection. The service validates eligibility and conditionally
unlocks first. A successful atomic UpdateItem response confirms the persisted UNLOCKED
snapshot and canonical nine-fractional-digit unlockedAt; a bounded strong reconciliation
may also confirm a compatible unlock without attribution to this invocation. An already
UNLOCKED snapshot uses its original stored actual time. No send occurs for missing,
PENDING, early, invalid or unconfirmed unlocks.

If publication is true, return without a send or write. Otherwise construct the agreed
event, call `UnlockEventPublisher`, and only after queue acceptance conditionally confirm
publication. The SQS adapter sends exactly the event JSON as MessageBody to the configured
standard queue URL. No FIFO group/deduplication fields, message attributes or custom
retry loop are used. A nonblank SendMessage message ID is required as an acceptance
receipt; it is not the deterministic domain event ID or proof of consumer processing.

The SQS module uses the existing AWS SDK BOM **2.33.9**. The prepared SQS builder uses
the existing 3-second call / 1-second attempt / 2-total-attempt settings. A definitive
nonretryable single-attempt 4xx rejection (excluding 408/429) is DEPENDENCY_FAILURE.
Transport/timeouts, retryable/server failures, absent attempt metadata, missing acceptance
receipt, or a final rejection after multiple SDK attempts are OUTCOME_UNKNOWN. Earlier
attempt acceptance cannot be ruled out. Invalid event data is INVALID_EVENT. These fixed
publication exceptions retain no raw SDK messages or causes. Logs never include bodies;
handler failure logs contain validated capsule ID, publication stage/category and optional
safe Lambda request ID. SQS acceptance is not exactly-once publication or delivery.

## Conditional confirmation and bounded reconciliation

`confirmNotificationPublished(snapshot)` changes exactly one attribute:

```text
SET #published = :true
```

`:true`/`:false` are DynamoDB Boolean values. The exact condition is:

```text
attribute_exists(#id) AND #status = :unlocked AND #actual = :actual
AND #published = :false AND #created = :created AND #scheduled = :scheduled
AND #sender = :sender AND #recipient = :recipient AND #title = :title
```

Aliases map to capsuleId, status, unlockedAt, notificationPublished, createdAt,
unlockDateTime, senderId, recipientId and title. Values come from the validated snapshot,
using raw original strings for equality, including unlockedAt. No status, actual/scheduled
time, content or immutable metadata is changed. Existing true is never overwritten.

Any conditional/ambiguous confirmation failure permits at most one strong read, no second
confirmation update or send in that attempt. A valid compatible UNLOCKED snapshot with
matching immutable metadata/actual time and true confirms publication. Missing or
incompatible state fails CONFIRMATION_CONFLICT; still false after a conditional conflict
also fails CONFIRMATION_CONFLICT. Still false after an ambiguous update, dependency read
failure or invalid reconciliation data fails CONFIRMATION_UNKNOWN. Unresolved confirmation
is never reported as confirmed. Fixed exceptions surface processing failure to Lambda.

## Duplicate publication and recovery boundaries

False is durable **publication unconfirmed**, not proof that no message exists. True
means at least one send was accepted and publication marking was confirmed, not notification
persistence, consumer success, frontend visibility or recipient delivery. It is not a lock.
Concurrent false readers can both send identical event IDs/contents before either marks
true. A later invocation normally skips true. Repeated false invocations resend the same
identity and actual time without another status transition. Standard SQS can also redeliver.
Developer B's actual consumer now uses deterministic conditional notification persistence
and partial batch failures. Combined tests verify mocked SDK persistence; Batch 5C additionally
verified one duplicate Unlock invocation and one duplicate SQS delivery without changing
the original timestamp, publication flag, notification contents or notification createdAt.

| Failure window                          | Durable capsule state                                  | Consequence                                                                  |
| --------------------------------------- | ------------------------------------------------------ | ---------------------------------------------------------------------------- |
| Before confirmed unlock                 | Original state; no event                               | No notification send                                                         |
| Unlock confirmed, before send           | UNLOCKED, original actual time, false                  | A later explicit invocation can retry                                        |
| Send rejected/unknown                   | UNLOCKED and unchanged publication state               | Fail processing; acceptance may be uncertain; concurrent true is never reset |
| Send accepted, confirmation fails/crash | UNLOCKED; flag may remain false or be ambiguously true | Reconcile once; a later retry can duplicate the same event ID                |
| Publication confirmed true              | UNLOCKED, original actual time, true                   | Consumer persistence/delivery still unconfirmed by producer                  |

No error reverts UNLOCKED to LOCKED/PENDING. The original metadata plus actual time and
false flag retain the information needed for a later same-identity retry. There is no
atomic DynamoDB/SQS transaction, outbox, producer lease or exactly-once guarantee. The
consumer's DLQ cannot recover a producer failure that never reached SQS. Stories #6/#90
must define bounded operator recovery, replay and unresolved publication handling later;
no recovery scans, operator, endpoint or redrive procedure is implemented in Batch 3.

## Historical local production composition and budget

The default `ProductionConfiguration.unlockService()` now lazily caches the publishing
composition and shared bounded SQS client. CAPSULE_TABLE_NAME and UNLOCK_EVENTS_QUEUE_URL
are required before any SDK client initialization; missing publishing configuration does
not fall back to state-only unlocking. The two-argument service/factory remains available
for explicit Batch 2 regression tests, not the default production target.

UnlockEventsQueue supplies its URL through Ref and its ARN through GetAtt for the sole
producer SQS action sqs:SendMessage. Existing exact CapsuleTable GetItem/UpdateItem and
basic logging remain. No competing queue/DLQ/consumer/table/API is created. Producer timeout
is 30 seconds: GetItem + unlock update + optional reconciliation + SendMessage + confirmation
update + optional reconciliation = six calls at 3 seconds, leaving 12 seconds headroom.
Call/attempt/total-attempt bounds remain 3 seconds / 1 second / 2. This nominal budget
requires later cold-start/provider/latency verification; it is not a hard runtime guarantee.

NotificationConfiguration now shares those bounded DynamoDB settings. NotificationFunction
keeps 20 seconds but processes one record instead of ten, bounding sequential storage to
one 3-second call per invocation plus parsing/runtime overhead. Queue visibility remains
120 seconds (six times consumer timeout), redrive count 3, standard retention 4 days,
DLQ retention 14 days and managed encryption unchanged. ReportBatchItemFailures remains
enabled. Account concurrency is not reserved or increased; a live quota/backlog review
remains required before deployment. Throughput is intentionally conservative for the demo.

Async producer retries remain 0 / maximum event age 300. Scheduler delivery retries are
separate. A producer failure may leave UNLOCKED/false after schedule deletion; no automatic
replay is promised. Stories #6/#90 still own durable recovery/operator behavior. All API
Regional IPv4 restrictions, explicit deny/CIDRs, CORS, throttling, routes, table/GSI,
Scheduler role/group/target and seven-day logs remain intact. No deployment occurred.

## Teammate / deployment checklist

- [x] Incorporate both histories; inspect actual consumer, API, frontend and queue resources.
- [x] Align exact nine-field validation, self-addressed events and deterministic event identity.
- [x] Test actual producer serialization through the consumer and conditional repository, including duplicates and original timestamps.
- [x] Activate lazy publishing composition with actual queue references and exact SendMessage IAM.
- [x] Bound consumer SDK calls and reduce its sequential batch budget; retain partial failure reporting.
- [x] Restore frontend draft privacy, status compatibility and removed regression coverage without dropping B's tests.
- [ ] Review final integrated source, artifact and transformed non-executing deployment change set with existing parameters and resource identities.
- [ ] After separate authorization, verify live scheduling → unlock → queue acceptance → notification persistence → recipient UI; observe latency, errors, duplicate behavior and schedule deletion.
- [ ] Record account quota/headroom and browser/network behavior. No live verification is implied by offline tests.
- [ ] Define dedicated recovery/replay under #6/#90 without claiming exactly-once SQS publication.

The existing seven-field detail response and private-message authorization are unchanged.
Publication failures do not conceal a successfully unlocked capsule from its authorized
recipient. Listings remain metadata-only. Historical Sprint 2 invocation-only evidence
and local Batch 1/2 verification records remain checkpoint records, not current live
notification evidence. See [Batch 3 local verification](sprint-3-batch-3-verification.md).
