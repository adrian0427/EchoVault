# Unlock notification producer contract and integration

Sprint 3 Batch 3, Story **#5**, Tasks **#66**, **#67**, **#70**. Developer B owns
**#33**, **#34**, **#35**, **#36**, **#38**. Duplicate/recovery follow-up belongs to
Stories **#6** and **#90**. This document describes local producer implementation,
not deployed notification behavior or end-to-end AWS verification.

## Integration inspection and availability

On December 16, 2026 Pacific, GitHub branch inspection (all returned pages) found
feat/sprint-1-backend, feat/sprint-2-backend, feat/sprint-3-backend,
fix/frontend-live-integration, main, sprint-1-briggs and sprint-2-briggs. PR inspection
found #86–#89 and #91, with no published Sprint 3 notification implementation PR.
The checked-out repository has no notification consumer or queue resources.

The published [sprint-2-briggs backend tree](https://api.github.com/repos/adrian0427/EchoVault/git/trees/2ccd02bd1c9757d7a88e038088c0542e4429d9bb?recursive=1)
was inspected recursively (not truncated): it contains earlier capsule API/storage code,
not a notification implementation. Its [SAM template](https://github.com/adrian0427/EchoVault/blob/sprint-2-briggs/infra/template.yaml)
contains earlier API/table resources, no queue, DLQ, consumer or notification table.
Issue [#34](https://github.com/adrian0427/EchoVault/issues/34) and tasks #33/#35/#36/#38
are closed, but issue state is not implementation/test evidence. No actual conflicting
contract was discovered; the consumer contract and deduplication remain unverified.
Raw git remote access failed DNS resolution in the execution sandbox; GitHub connector
reads supplied branch/PR/source evidence. No merge or remote branch modification occurred.

No queue ARN/URL, SAM logical identifiers, visibility/redrive settings, notification
key design, consumer error handling or deterministic notification persistence can yet
be independently verified. Producer tests proceed with the agreed contract; production
queue/IAM integration is explicitly deferred to Batch 4.

## Exact version 1 contract

All nine fields are required; no private message, raw item, credentials or exceptions:

```json
{
  "schemaVersion": 1,
  "eventId": "capsule-unlocked:550e8400-e29b-41d4-a716-446655440000",
  "eventType": "CAPSULE_UNLOCKED",
  "capsuleId": "550e8400-e29b-41d4-a716-446655440000",
  "recipientId": "user2",
  "senderId": "user1",
  "title": "Graduation Letter",
  "unlockDateTime": "2026-12-17T18:00:00Z",
  "unlockedAt": "2026-12-17T18:00:30Z"
}
```

This is a synthetic fixture, not a live capsule or message. schemaVersion is integer 1;
eventType is exactly CAPSULE_UNLOCKED. capsuleId is a canonical lowercase UUID and
eventId is exactly `capsule-unlocked:{capsuleId}`, never a random or SQS-generated ID.
Sender/recipient are the existing user1/user2 identities. Title uses existing nonblank,
maximum-200-Java-character validation. Timestamps are parsed Instants serialized as UTC
ISO-8601 strings ending Z, normalizing equivalent stored representations without changing
their instant. Scheduled time must not exceed actual time. Stored creation time must
precede the schedule. Service validation also checks actual time against its observation.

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
Developer B must enforce deterministic conditional notification persistence and safe retries;
that behavior has not been independently verified here.

| Failure window | Durable capsule state | Consequence |
|---|---|---|
| Before confirmed unlock | Original state; no event | No notification send |
| Unlock confirmed, before send | UNLOCKED, original actual time, false | A later explicit invocation can retry |
| Send rejected/unknown | UNLOCKED and unchanged publication state | Fail processing; acceptance may be uncertain; concurrent true is never reset |
| Send accepted, confirmation fails/crash | UNLOCKED; flag may remain false or be ambiguously true | Reconcile once; a later retry can duplicate the same event ID |
| Publication confirmed true | UNLOCKED, original actual time, true | Consumer persistence/delivery still unconfirmed by producer |

No error reverts UNLOCKED to LOCKED/PENDING. The original metadata plus actual time and
false flag retain the information needed for a later same-identity retry. There is no
atomic DynamoDB/SQS transaction, outbox, producer lease or exactly-once guarantee. The
consumer's DLQ cannot recover a producer failure that never reached SQS. Stories #6/#90
must define bounded operator recovery, replay and unresolved publication handling later;
no recovery scans, operator, endpoint or redrive procedure is implemented in Batch 3.

## Production wiring status and budget

**Not activated and not deployable as an integrated notification system.** The current
SAM template is unchanged. `ProductionConfiguration.unlockService()` still composes the
explicit two-argument Batch 2 state-only service. No missing queue setting silently
falls back from a publishing configuration to that mode. The separately testable
`createPublishingUnlockService` requires CAPSULE_TABLE_NAME and UNLOCK_EVENTS_QUEUE_URL,
validates both before constructing clients, and composes the real adapters. The SQS
builder is prepared but not constructed by the active default target. A Batch 4 change
must explicitly activate and lazily cache this composition after queue/IAM review.

Queue URLs must identify an HTTPS standard queue with a 12-digit account/path and no
credentials, query, fragment or FIFO suffix. Actual URL/account/region must be reviewed
against the intended queue, not merely accepted because syntax is valid. No actual queue
identifier is invented or hardcoded in application code or SAM.

Batch 4 must supply the actual queue URL reference and exact ARN permission for
`sqs:SendMessage` only. No ReceiveMessage/DeleteMessage/PurgeQueue/wildcard SQS access
belongs on Unlock. Preserve its existing exact-table GetItem/UpdateItem and basic logging.
The active Batch 2 timeout remains 20 seconds. The integrated worst nominal sequence is
GetItem + unlock UpdateItem + optional unlock GetItem + SendMessage + confirmation
UpdateItem + optional confirmation GetItem = **6 calls × 3 seconds = 18 seconds**.
Before activating, propose **30 seconds**, leaving 12 seconds for cold initialization,
providers, serialization and logging; validate actual latency later. These are bounded SDK
call assumptions, not a hard guarantee for all initialization/runtime overhead.

Async Lambda retries remain 0 / event age 300; no change is justified without agreed
failure/recovery behavior and deployment review. Scheduler delivery retries remain
separate. Enabling retries would not make publication exactly once. Failures can remain
unrecovered after schedule deletion; no automatic replay is promised. Regional IPv4 API,
CIDRs/explicit deny, CORS, throttling, routes, table/GSI, Scheduler group/role/target,
automatic deletion and seven-day logging are unchanged. No new queue/DLQ/table/consumer
resources or permissions are created in Batch 3.

## Teammate / Batch 4 integration checklist

- [ ] Publish Developer B's actual implementation branch/PR; inspect #33/#34/#35/#36/#38 code and tests.
- [ ] Confirm all nine fields, types, UTC handling, deterministic event ID and unsupported-version policy; stop on conflicts.
- [ ] Identify actual standard queue and DLQ logical IDs, URL/ARN references, policies, retention, redrive/visibility settings and consumer partial-batch retry behavior.
- [ ] Inspect notification-table key structure and atomic deduplication under concurrent delivery; run consumer tests before claiming it verified.
- [ ] Wire reviewed UNLOCK_EVENTS_QUEUE_URL and exact-queue sqs:SendMessage, retaining exact-table DynamoDB permissions and no competing resources.
- [ ] Activate lazy cached publishing composition, review 30-second timeout proposal and async retry/recovery decisions; inspect transformed dependencies/change set.
- [ ] Verify build, artifact, SAM lint, parameter preservation and replacements before requesting separate deployment authorization.
- [ ] After separate authorization, verify live scheduling → unlock → SQS acceptance → consumer persistence → authorized frontend access as distinct evidence stages.
- [ ] Record duplicate/failure evidence and Story #90 recovery limitations without claiming exactly-once publication or automatic recovery.

The existing seven-field detail response and private-message authorization are unchanged.
Publication failures do not conceal a successfully unlocked capsule from its authorized
recipient. Listings remain metadata-only. Historical Sprint 2 invocation-only evidence
and local Batch 1/2 verification records remain checkpoint records, not current live
notification evidence. See [Batch 3 local verification](sprint-3-batch-3-verification.md).
