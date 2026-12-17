# EchoVault Unlock Event Contract

## Purpose

This document defines the JSON event published by the Unlock Lambda to the `echovault-unlock-events-dev` SQS queue and consumed by the Notification Lambda.

This is the authoritative version 1 schema for both developers (Story #5, Tasks #33–38,
#66, #67, #70, #71). The [producer workflow](unlock-notifications.md) and
[combined verification](sprint-3-integration-verification.md) reference this contract.
Producer and consumer are integrated locally; no combined deployment or live execution
is claimed.

## Event Payload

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

## Required Fields

| Field | Type | Description |
|---|---|---|
| `schemaVersion` | Integer | Event schema version. Currently `1`. |
| `eventId` | String | Deterministic event identifier: `capsule-unlocked:` followed by the capsule ID. |
| `eventType` | String | Event type. Currently `CAPSULE_UNLOCKED`. |
| `capsuleId` | String | ID of the unlocked capsule. |
| `recipientId` | String | Demo user receiving the capsule (`user1` or `user2`). |
| `senderId` | String | Demo user who created the capsule (`user1` or `user2`). |
| `title` | String | Capsule title. |
| `unlockDateTime` | String | Scheduled unlock timestamp in ISO 8601 UTC format. |
| `unlockedAt` | String | Actual unlock timestamp in ISO 8601 UTC format. |

Exactly these nine fields are required and non-null. Unknown fields (including a private
message), duplicate keys and trailing JSON are rejected. schemaVersion must be an actual
integer 1, with no string/Boolean/floating-point coercion. All other fields are strings.
capsuleId must match the canonical lowercase UUID shape; eventId must match it exactly.
Sender and recipient are user1 or user2; **self-addressed capsules are supported**.
Title is nonblank and at most 200 Java characters. Both timestamps end Z, parse as UTC
Instants in years 0000–9999, and satisfy unlockDateTime <= unlockedAt. The producer
normalizes stored Instants to UTC strings without changing their value.

## Event Rules

1. Publish only after a confirmed UNLOCKED state (acknowledged conditional transition,
   compatible strong reconciliation, or an already-unlocked pending-publication retry).
2. `unlockedAt` contains the actual unlock timestamp recorded by the Unlock Lambda.
3. Both timestamps must use ISO 8601 UTC format, such as `2027-06-15T18:00:02Z`.
4. `eventId` must equal `capsule-unlocked:` followed by `capsuleId`.
5. Retries must reuse the same `eventId` for the same capsule unlock.
6. The event must never contain the private capsule message or other private capsule contents.

## Notification Lambda Behavior

When processing a valid event, the Notification Lambda:

- Uses `eventId` as the notification's `notificationId`.
- Copies `recipientId`, `capsuleId`, `senderId`, `title`, `eventType`, `unlockDateTime`, and `unlockedAt` into the notification record.
- Generates the notification message: `Your time capsule is ready to open.`
- Sets `createdAt` to the time the notification is persisted.
- Uses a conditional DynamoDB write to prevent duplicate notifications.
- Treats an existing notification with the same ID as a successfully processed duplicate.
- Returns other persistence failures as failed SQS batch items so SQS can retry them.

## SQS Configuration

| Setting | Value |
|---|---|
| Main queue | `echovault-unlock-events-dev` |
| Dead-letter queue | `echovault-unlock-events-dlq-dev` |
| Maximum receive count | `3` |
| Main queue retention | `4 days` |
| DLQ retention | `14 days` |
| Visibility timeout | `120 seconds` |

## Example Testing

Integration and unit tests should verify:

- Events contain all required fields with the correct names and data types.
- The Notification Lambda correctly parses valid events.
- Missing or invalid fields are handled appropriately.
- Notifications are persisted with the expected attributes.
- Duplicate events do not create duplicate notifications.
- Failed persistence operations allow SQS retries.
## Integrated local configuration

`UnlockEventsQueue` (standard) and `UnlockEventsDeadLetterQueue` are Developer B's
existing resources. Unlock receives UNLOCK_EVENTS_QUEUE_URL via Ref and exact-queue
sqs:SendMessage via GetAtt ARN. `NotificationFunction` uses that same queue, one record
per invocation, and ReportBatchItemFailures; its execution role retains only the existing
queue-consumption and exact notification-table write permissions. NotificationsTable has
partition key recipientId and sort key notificationId=eventId. Conditional PutItem prevents
repeated delivery from creating another record for that recipient/event key. Duplicate
processing retains the original record and createdAt; new records use the consumer clock.

Queue visibility/retention/redrive remain 120 seconds / 4 days / maxReceiveCount 3;
DLQ retention remains 14 days, and both queues retain managed encryption. Each consumer
DynamoDB call is bounded to 3 seconds with 1-second attempts/two total attempts. Reducing
batch size from 10 to 1 retains its 20-second timeout and the 120-second visibility window;
it trades throughput for bounded per-invocation work in this classroom account. No
reserved concurrency is added. Producer timeout is 30 seconds for six possible bounded
calls (18 seconds) and runtime headroom. Async producer retries remain 0/300 seconds.

SQS acceptance is not notification persistence or recipient delivery. The producer's
publication Boolean is not a distributed lock; same-ID duplicate sends remain possible.
Consumers must retain conditional deduplication. Producer send/mark failure windows and
recovery limitations remain documented under Stories #6/#90; no recovery operator or
live-resource action is introduced here.
