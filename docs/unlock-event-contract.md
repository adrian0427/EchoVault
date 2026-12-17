# EchoVault Unlock Event Contract

## Purpose

This document defines the JSON event published by the Unlock Lambda to the `echovault-unlock-events-dev` SQS queue and consumed by the Notification Lambda.

Both developers must follow this contract to ensure reliable integration.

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

All fields are required.

## Event Rules

1. The Unlock Lambda publishes an event only after successfully transitioning a capsule from `LOCKED` to `UNLOCKED`.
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