# Unlock notification producer contract and integration

## Current implementation and live verification

The notification producer and consumer are integrated into the deployed EchoVault application. When a capsule is successfully unlocked, the producer publishes a version 1 unlock event to Amazon SQS. The consumer validates the event and stores a recipient notification in DynamoDB.

The producer uses a deterministic event ID, `capsule-unlocked:{capsuleId}`, and tracks publication confirmation using the capsule's `notificationPublished` attribute.

Sprint 4 live verification covered two separate recovery scenarios:

- **Producer recovery (Batch 4E):** A synthetic capsule was placed in the durable state `UNLOCKED` / `notificationPublished=false`. The operator recovery command published the event, the consumer persisted one notification for the recipient, and a repeated recovery returned `ALREADY_PUBLISHED` without creating a duplicate.
- **Consumer DLQ handling (Batch 4I):** One synthetic malformed event was rejected three times and redriven to the configured dead-letter queue. The exact message was inspected and cleaned up. No capsule or notification side effects occurred.

The tests used constructed synthetic states and events. No genuine AWS service outage or corrected-event replay is claimed. The corrected recovery discovery scan was verified in Batch 4E after the empty-start-key defect was fixed in Batch 4D.

See the [Sprint 4 live verification record](sprint-4-verification.md) and [failure recovery documentation](failure-recovery.md) for procedures, evidence, and limitations.

## Version 1 event contract

The authoritative nine-field JSON payload and validation rules are maintained in [unlock-event-contract.md](unlock-event-contract.md#event-payload). This document describes the producer workflow and failure handling rather than defining a separate payload schema.

The event contains:

- `schemaVersion`: integer `1`
- `eventId`: deterministic `capsule-unlocked:{capsuleId}` value
- `eventType`: `CAPSULE_UNLOCKED`
- `capsuleId`
- `recipientId`
- `senderId`
- `title`
- `unlockDateTime`
- `unlockedAt`

The event does not contain the private capsule message. The consumer rejects malformed payloads, missing required fields, unexpected fields, and invalid values.

The consumer uses `eventId` as the notification ID. Conditional DynamoDB persistence makes repeated delivery of the same event idempotent. A duplicate does not create another notification or replace the original creation timestamp.

Self-addressed capsules are supported.

The Scheduler invocation remains a separate two-field event:

```json
{
  "schemaVersion": 1,
  "capsuleId": "550e8400-e29b-41d4-a716-446655440000"
}
```

Changes to the notification event require explicit producer/consumer agreement and version handling.

## Producer workflow and SQS semantics

The production unlock service performs the following steps:

1. Strongly reads the capsule using a message-free projection.
2. Validates that the capsule is eligible to unlock.
3. Conditionally changes its status to `UNLOCKED` and records the actual `unlockedAt` time with `notificationPublished=false`.
4. Constructs the agreed nine-field event from the confirmed capsule state.
5. Publishes the event to the configured standard SQS queue.
6. After SQS accepts the message, conditionally marks `notificationPublished=true`.

The producer does not send an event for a missing, pending, early, invalid, or unconfirmed unlock.

An already unlocked capsule retains its original actual unlock time. A repeated publication attempt uses the same deterministic event identity and original timestamp.

The SQS adapter sends the event JSON as the message body to the configured queue URL. It does not use FIFO group or deduplication fields, message attributes, or a custom retry loop.

A nonblank SQS message ID is required as an acceptance receipt. That receipt confirms queue acceptance, not consumer processing or recipient delivery.

The SQS module uses the existing AWS SDK BOM version `2.33.9`. The configured client uses bounded call and attempt timeouts. Publication errors are categorized as follows:

- `DEPENDENCY_FAILURE`: a definitive nonretryable single-attempt rejection, excluding HTTP 408 and 429.
- `OUTCOME_UNKNOWN`: a timeout, transport or retryable/server failure, missing acceptance receipt, or final rejection after multiple SDK attempts.
- `INVALID_EVENT`: invalid event data.

An unknown outcome means an earlier attempt may have been accepted. Fixed publication exceptions do not retain raw SDK messages or causes. Logs do not include event bodies or private capsule messages.

## Conditional confirmation and reconciliation

After SQS accepts an event, the producer conditionally changes only the `notificationPublished` attribute:

```text
SET #published = :true
```

The update requires the capsule to exist and match the confirmed snapshot, including its status, actual unlock time, publication flag, creation time, scheduled unlock time, sender, recipient, and title.

This prevents an outdated or incompatible snapshot from marking publication as confirmed. Existing `true` values are never overwritten.

If the confirmation update fails or its outcome is ambiguous, the producer performs at most one strongly consistent reconciliation read. It does not send another event or attempt a second confirmation update during that invocation.

A compatible `UNLOCKED` snapshot with `notificationPublished=true` confirms publication. Missing or incompatible state produces a confirmation conflict. An unresolved false value after an ambiguous update or failed reconciliation produces an unknown confirmation result.

Unresolved publication is never reported as confirmed.

## Duplicate publication and recovery boundaries

The `notificationPublished` flag has a specific meaning:

- `false` means publication is unconfirmed. It does not prove that no message exists.
- `true` means at least one SQS send was accepted and publication marking was confirmed. It does not prove consumer processing, notification persistence, frontend visibility, or recipient delivery.

The flag is not a distributed lock. Two concurrent invocations that both read `false` may publish the same deterministic event before either marks the capsule as published.

Standard SQS can redeliver messages. The consumer's conditional notification persistence handles duplicate delivery using the deterministic notification ID.

The producer and consumer do not provide exactly-once publication or delivery. There is no atomic DynamoDB/SQS transaction, transactional outbox, or producer lease.

A publication failure does not revert an unlocked capsule to `LOCKED` or `PENDING`. The durable state retains the original unlock time and publication flag so an operator can identify and recover an unconfirmed publication.

The SQS dead-letter queue handles consumer messages that reach the queue and exhaust their receive attempts. It cannot recover a producer failure that never reached SQS.

## Recovery and operational handling

The Sprint 4 recovery tooling provides bounded operator discovery and retry behavior. Discovery is report-only by default. Recovery targets eligible `UNLOCKED` capsules with unconfirmed publication and reuses the existing conditional persistence and deterministic event identity.

The default discovery scan's empty-start-key defect was fixed in Batch 4D. Batch 4E verified positive discovery, successful recovery, and repeat idempotency.

The live producer recovery test used a constructed durable state rather than a genuine AWS service outage. It demonstrated that an eligible unconfirmed publication could be recovered and that a repeated recovery did not create another notification.

The Batch 4I DLQ test separately verified consumer validation failure, retry behavior, redrive after three source-queue attempts, inspection of the synthetic message, and cleanup.

No corrected-event replay was performed. The DLQ test did not demonstrate producer-side recovery, and producer recovery did not demonstrate recovery from a genuine AWS outage.

See [failure-recovery.md](failure-recovery.md) for operator commands, safeguards, and verification details.

## AWS resources and permissions

The notification workflow uses the existing EchoVault infrastructure:

- `UnlockCapsuleFunction` publishes unlock events.
- `UnlockEventsQueue` receives events from the producer.
- `UnlockEventsDeadLetterQueue` receives messages that exhaust consumer retries.
- `NotificationFunction` consumes messages from the source queue.
- `NotificationsTable` stores recipient notifications.

The producer receives the queue URL through `UNLOCK_EVENTS_QUEUE_URL` and has narrowly scoped `sqs:SendMessage` permission for the configured queue.

The consumer uses an SQS event source mapping with batch size one and `ReportBatchItemFailures`. Its permissions are scoped to the queue, notification table, and required logging resources.

The source queue has a 120-second visibility timeout, four-day message retention, and redrive after three receives. The DLQ has 14-day retention. Both queues use managed encryption.

The producer's asynchronous invocation configuration allows zero automatic retries and a maximum event age of 300 seconds. Scheduler delivery retries are separate from producer invocation retries.

No application-wide DynamoDB Scan permission or public recovery endpoint was added for operator recovery.

## Notification privacy and recipient access

Notification records contain capsule metadata and a fixed notification message:

`Your time capsule is ready to open.`

They do not contain the private capsule message.

The notification API returns notifications for the selected recipient. Capsule listings also expose metadata only. Private capsule contents are retrieved through the recipient-authorized capsule detail endpoint after unlocking.

The `X-Demo-User` header selects one of the classroom demo accounts. It is not production authentication. The application is intended for the project demonstration and uses synthetic content.

## Historical implementation and verification checkpoints

The following records describe earlier development stages. They are retained for implementation history and should not be interpreted as the current deployment status.

### Sprint 3 implementation

Sprint 3 combined the producer, consumer parser and service, conditional notification storage, notification API, and frontend integration.

PR #91 and Developer B's PR #92 were merged into the project. The combined implementation is documented in [sprint-3-integration-verification.md](sprint-3-integration-verification.md) and the [Briggs handoff](sprint-3-briggs-handoff.md).

Sprint 3 Batch 5C verified natural scheduled unlocking, SQS publication and consumption, recipient-only detail retrieval, controlled duplicate unlock and SQS delivery, and self-addressed creation. Briggs also independently verified eight browser scenarios in merged PR #94.

See the [Sprint 3 verification record](sprint-3-verification.md) for evidence and limitations.

### Earlier local implementation checkpoints

Earlier Sprint 2 and Sprint 3 checkpoints documented local producer implementation, mocked dependency failures, consumer integration, and local testing before the complete workflow was deployed.

Statements in those historical checkpoints that recovery tooling, DLQ verification, or live notification behavior were pending describe the state at that time. They have been superseded by the Sprint 4 implementation and verification described above.

### Historical local production composition and timeout budget

The production unlock service uses a lazily initialized publishing composition and a shared bounded SQS client. `CAPSULE_TABLE_NAME` and `UNLOCK_EVENTS_QUEUE_URL` are required before SDK client initialization. Missing publishing configuration does not silently fall back to state-only unlocking.

The producer timeout is 30 seconds. The intended sequence of storage, publication, confirmation, and optional reconciliation calls is bounded to leave execution time for runtime overhead. These configured budgets are not a hard guarantee of runtime latency.

The consumer processes one SQS record per invocation to keep sequential storage work bounded. Its event source mapping retains partial batch failure reporting.

### Historical implementation checklist

The following items record the original integration work:

- [x] Align the producer and consumer to the exact nine-field event contract.
- [x] Support self-addressed events and deterministic event identity.
- [x] Test producer serialization through the consumer and conditional notification storage.
- [x] Configure the production publishing composition and narrowly scoped SQS permission.
- [x] Bound consumer SDK calls and use partial batch failure reporting.
- [x] Integrate frontend notification listing and recipient access.
- [x] Verify natural scheduled unlocking and notification delivery.
- [x] Verify producer recovery from a constructed unconfirmed-publication state.
- [x] Verify consumer retry exhaustion and DLQ inspection using a synthetic malformed event.

The historical Batch 3 implementation and verification records remain available for detailed development history. They are not substitutes for the current Sprint 4 live verification record.