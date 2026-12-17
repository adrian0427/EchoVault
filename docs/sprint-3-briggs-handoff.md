# Sprint 3 combined integration handoff for Briggs

PR #92 (`bb570d87e51c7d3ecc29571ebda267716db54ea0`) and PR #91 are merged into main.
A normal local merge incorporated both into feat/sprint-3-backend at `d3cbf4d`.
Corrections below are uncommitted and unpushed, ready for review; no AWS deployment occurred.

Changes to your implementation and the shared integration:

- **CapsuleUnlockedEventValidator:** require canonical lowercase UUID, title <=200 Java
  characters, UTC years 0000–9999 and scheduled <= actual. Remove the sender!=recipient
  restriction because the existing creation API supports self-addressed capsules.
- **NotificationEventParser:** disable floating-point-to-integer schema coercion and
  require every constructor field to be present/non-null. Keep unknown-field, duplicate-key,
  trailing-token and scalar-to-string protections. This aligns your parser with A's exact
  nine-field producer contract; no schema fields were added or renamed.
- **CapsuleUnlockedEvent:** redact the entire toString so invalid/untrusted values cannot
  appear in diagnostics. The DTO fields and notification processing flow remain unchanged.
- **NotificationConfiguration:** reuse A's bounded DynamoDB builder (3-second API call,
  1-second attempt, two attempts total) instead of unbounded defaults.
- **NotificationFunction SAM event:** reduce sequential batch size 10→1 so the existing
  20-second consumer timeout safely accommodates the nominal one-call 3-second storage
  budget. Preserve ReportBatchItemFailures, 120-second visibility, redrive count 3,
  queue/DLQ retention/encryption, consumer role and seven-day logs.
- **NotificationServiceTest and NotificationSqsHandlerTest:** replace capsule-1 fixtures
  with canonical UUIDs; retain every original test/assertion scenario. Production
  NotificationService, NotificationSqsHandler, DynamoDbNotificationRepository and
  notification-table keys/deduplication logic are unchanged.
- **ApiResponses:** remove the incidental duplicate NotificationStorageException import.
  Keep your JavaTimeModule serializer and notification HTTP response/error behavior.
- **App.tsx:** restore clearing title/message/recipient/unlock time, validation errors and
  prior creation results on account changes; retain all your notification/detail/list state
  clearing. Add generation checks to listing/polling/detail responses, alongside your effect
  cleanup, so a user1→user2→user1 sequence cannot resurrect an old response. Polling,
  navigation, loading, error and retry UI are preserved without redesign.
- **capsuleTypes.ts:** restore CapsuleCreateResponse.status to CapsuleStatus, allowing
  PENDING/LOCKED/UNLOCKED. Scheduled creation normally returns LOCKED. No backend change
  was made to accommodate the narrower frontend type.
- **App.regression.test.tsx (new):** restore 11 removed distinct regression cases and add
  six privacy cases. Your App.test.tsx and all other existing frontend tests remain
  unchanged; shared required-field/past-date/account-list scenarios remain covered there.
- **Producer activation:** A's default ProductionConfiguration now lazily caches the real
  publishing service/SQS client. SAM supplies UNLOCK_EVENTS_QUEUE_URL via Ref UnlockEventsQueue
  and grants only sqs:SendMessage on GetAtt [UnlockEventsQueue, Arn], retaining exact-table
  DynamoDB permissions. Unlock timeout is 30 seconds; async retries remain zero/300 seconds.
  No second queue, DLQ, consumer, table or API was created.
- **Tests and docs:** new NotificationContractValidationTest (41 cases) and
  ProducerConsumerIntegrationTest (2 cases) exercise actual producer serialization/parser/
  service/conditional storage, ordinary and self-addressed events, confirmation failure,
  same-ID retry and one simulated persisted notification. unlock-event-contract.md is the
  authoritative schema; unlock-notifications.md links to it for producer semantics.
  API, scheduling and runbook docs now distinguish combined local code from live Sprint 2.

Combined verification: **872 backend tests**, **51 frontend tests**, lint, production build,
SAM lint and whitespace checks pass. See [full evidence](sprint-3-integration-verification.md)
for artifact/hash, resource preservation, all changed paths and environment warnings.

Important limits: SDK clients and transport were mocked; this is not live SQS/DynamoDB
or browser evidence. SQS sends can duplicate; conditional notification persistence uses
(recipientId,eventId), and producer publication true means acceptance, not UI delivery.
The consumer DLQ cannot recover a producer failure before send. Stories #6/#90 retain
future recovery/replay responsibilities. Do not deploy, push, close issues or create
resources based only on this handoff; review the combined result first.
