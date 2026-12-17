# Sprint 3 Batch 3 local implementation and acceptance evidence

Story **#5**, Tasks **#66**, **#67**, **#70**. Related future recovery/deduplication
Stories **#6**, **#90**; Developer B integration Tasks **#33–#36**, **#38**.
Verified December 16, 2026 Pacific. No live AWS execution or notification delivery is claimed.

## 1. Repository baseline

Started clean on `feat/sprint-3-backend` at `6f39c1f`, following committed Batch 2
implementation `5cb6b21`. Baseline `mvn clean verify` from `backend/` passed **710 tests**,
zero failures, errors or skips. No merge, branch/history change, staging, commit or push.

## 2. Developer B inspection

[Integration inspection details and source links](unlock-notifications.md#integration-inspection-and-availability)
record all available branch pages, PR search, closed task inspection and the recursive
published sprint-2-briggs backend tree/template. No published Sprint 3 notification
implementation was found. #33/#34/#35/#36/#38 are closed; their descriptions establish
intended ownership, not working-code evidence. Queue/DLQ logical identifiers, consumer,
notification table keys, atomic deduplication and retry/partial-batch behavior remain
unverified. No contract conflict was discovered or resolved by silently changing a schema.
No teammate code was merged or modified. Raw git DNS failed; connector reads succeeded.

## 3–4. Files and component responsibilities

All paths below are repository-relative. Existing 710-test source files remain unchanged.

| Created file | Responsibility |
|---|---|
| `backend/src/main/java/edu/echovault/notification/UnlockNotificationEvent.java` | Immutable validated nine-field contract; deterministic identity and redacted toString |
| `backend/src/main/java/edu/echovault/notification/UnlockEventPublisher.java` | AWS-independent queue-acceptance boundary |
| `backend/src/main/java/edu/echovault/notification/PublicationException.java` | Fixed cause-free publication/confirmation failure categories |
| `backend/src/main/java/edu/echovault/notification/aws/SqsUnlockEventPublisher.java` | Standard SQS SendMessage adapter, exact JSON, configured URL, bounded SDK failure classification |
| `backend/src/test/java/edu/echovault/notification/UnlockNotificationEventTest.java` | 15 contract/metadata/privacy cases |
| `backend/src/test/java/edu/echovault/notification/aws/SqsUnlockEventPublisherTest.java` | 19 acceptance/configuration/rejection/ambiguity cases |
| `backend/src/test/java/edu/echovault/notification/aws/SqsPublicationSerializationTest.java` | 1 actual SDK marshalling case, stopped before network |
| `backend/src/test/java/edu/echovault/service/UnlockPublicationTest.java` | 26 integration/ordering/duplicate/concurrency/failure cases |
| `backend/src/test/java/edu/echovault/storage/dynamodb/PublicationConfirmationTest.java` | 3 exact update/condition/sanitization cases |
| `backend/src/test/java/edu/echovault/storage/dynamodb/PublicationConfirmationSerializationTest.java` | 1 actual confirmation SDK marshalling case, stopped before network |
| `backend/src/test/java/edu/echovault/config/PublishingConfigurationTest.java` | 7 configuration/real-adapter composition/SDK bounds cases |
| `backend/src/test/java/edu/echovault/api/PublicationFailureLoggingTest.java` | 5 safe publication failure category/logging cases |
| `docs/unlock-notifications.md` | Exact shared event, teammate responsibilities/checklist, failure windows and deferred production integration |
| `docs/sprint-3-batch-3-verification.md` | This local report and professor-facing evidence |

| Modified file | Responsibility |
|---|---|
| `backend/pom.xml` | Add SQS module under unchanged 2.33.9 AWS SDK BOM |
| `backend/src/main/java/edu/echovault/service/UnlockService.java` | Explicit injected publish/confirm path after confirmed unlocking; Batch 2 state-only constructor retained |
| `backend/src/main/java/edu/echovault/storage/CapsuleRepository.java` | Dedicated publication confirmation boundary |
| `backend/src/main/java/edu/echovault/storage/dynamodb/DynamoDbCapsuleRepository.java` | Conditional flag-only UpdateItem against complete authoritative snapshot |
| `backend/src/main/java/edu/echovault/config/ProductionConfiguration.java` | Prepared publishing composition and bounded SQS builder; active default composition unchanged |
| `backend/src/main/java/edu/echovault/api/UnlockCapsuleHandler.java` | Sanitized explicit publication-stage failure logging and Lambda errors |
| `docs/capsule-api.md` | Unchanged detail/list contracts and publication independence |
| `docs/capsule-scheduling.md` | Current injected producer path versus historical state-only/deployed behavior |
| `docs/deployment-runbook.md` | Deferred queue wiring, timeout/retry review and separate live evidence requirements |

`infra/template.yaml`, frontend files, existing tests, Batch 2 evidence and historical
Sprint 2 evidence are unchanged. No competing queues, tables or consumers were created.

## 5–6. Event contract and adapter

The [exact synthetic nine-field JSON](unlock-notifications.md#exact-version-1-contract)
contains integer schemaVersion=1, deterministic eventId=`capsule-unlocked:{capsuleId}`,
eventType=CAPSULE_UNLOCKED, canonical lowercase capsuleId, recipientId, senderId, title,
unlockDateTime and original persisted unlockedAt. Demo identities and required metadata
are validated. UTC strings are normalized from stored Instants; retries never substitute
new event identity or actual time. No private message, full item or diagnostic content
is represented. Scheduler's original two-field input remains unchanged.

The SQS adapter sends only this JSON body to the configured standard queue; it uses no
FIFO group/deduplication fields or custom retry loop. Normal return requires an acceptance
receipt, not consumer processing. Confirmed nonretryable one-attempt 4xx rejection is
DEPENDENCY_FAILURE; timeout/transport/server/retry uncertainty is OUTCOME_UNKNOWN.
Invalid events fail INVALID_EVENT. Exceptions carry no raw SDK cause/message or body.

## 7–10. Workflow, conditional confirmation and recovery

Confirmed first update or strong unlock reconciliation precedes publication. Existing
UNLOCKED/false retries use original persisted actual time without another transition;
UNLOCKED/true skips send and update. Missing/PENDING/early/invalid/unconfirmed states do
not publish. Publication and confirmation failure never revert the unlocked state.

The [exact conditional confirmation](unlock-notifications.md#conditional-confirmation-and-bounded-reconciliation)
sets only `notificationPublished=true`. Conditions require item existence, UNLOCKED,
original actual time, false publication and matching sender/recipient/title/created/schedule
snapshot. No status, time, message or immutable metadata is changed. Any unsuccessful
confirmation permits one strong read of the existing message-free projection; compatible
UNLOCKED/true confirms success, incompatible state fails CONFIRMATION_CONFLICT, and
unresolved dependency/update outcome fails CONFIRMATION_UNKNOWN. No blind second mutation.

Concurrent false readers may both send; tests prove identical deterministic event contents,
not exactly-once sending. The Boolean is not a distributed lock. Developer B owns consumer
deduplication, which is not verified here. A send-accepted/mark-failed window preserves
UNLOCKED, original actual time and unconfirmed flag where the mark did not commit; a later
same-identity invocation can resend. Ambiguous marks may already have committed and are
reconciled once. Consumer persistence and frontend delivery are distinct from acceptance.
No outbox, recovery scans/operator/replay endpoint, DLQ redrive or Story #90 tooling exists.

## 11–12. Configuration, IAM and deferred wiring

The prepared three-dependency composition requires CAPSULE_TABLE_NAME and
UNLOCK_EVENTS_QUEUE_URL, validated before clients initialize. Its SQS builder shares
3-second call / 1-second attempt / 2-total-attempt settings. The active default Lambda
still uses the explicit Batch 2 state-only service: publishing is **not activated** and
this batch is **not deployable as an integrated notification system**. There is no silent
publishing-mode fallback on missing configuration.

Batch 4 must inspect actual queue resources, use their URL/ARN references, grant exact-queue
`sqs:SendMessage` only, activate lazy cached publishing composition and review timeout.
No SQS IAM/resource/environment changes are made now. Existing exact-table GetItem/UpdateItem
and all other infrastructure safeguards remain identical. Six possible SDK calls total
18 seconds nominally; **30 seconds is proposed before activation**, leaving 12 seconds
headroom, with cold/provider latency still requiring live measurement. Current Batch 2
SAM timeout remains 20 seconds. Async retries remain 0/event age 300, with recovery
limitations explicit rather than claiming retries or schedule deletion ensure delivery.

## 13–15. Final automated and artifact verification

Final `mvn clean verify` from `backend/`: **787 tests = 710 baseline + 77 new**;
**zero failures, errors or skips**, BUILD SUCCESS. All 32 baseline suites retain exactly
their original counts; their source files are unchanged. Eight new suites account for
all 77 additional cases, as listed above. Tests use fixed clocks, mocks and bounded
concurrency synchronization; no sleeps, real credentials, deployed resources or live AWS
calls. SDK serialization uses dummy local credentials and intercepts before transmission.

Shaded artifact `backend/target/echovault-backend.jar`:

- Size: **18,280,467 bytes**.
- SHA-256: `0c059004e4205446765a5d34054454b9193cabf3d871c46f0d919f87a0c4f6cb`.
- ZIP inspection confirms UnlockNotificationEvent, UnlockEventPublisher,
  PublicationException, SqsUnlockEventPublisher, SDK SqsClient, UnlockCapsuleHandler,
  GetCapsuleDetailHandler, CreateCapsuleHandler and ListCapsulesHandler.
- SQS classes being packaged does not activate production notification wiring.

```sh
(cd backend && mvn clean verify)
SAM_CLI_TELEMETRY=0 sam validate --lint --template-file infra/template.yaml --region us-east-2
git diff --check
```

SAM lint passed, exit 0. It also emitted the existing nonfatal sandbox denial writing
its global metadata cache outside the repository; no authentication/global configuration
was changed. Maven's existing nonfatal SLF4J, Mockito attach and shading warnings remain.
Git diff whitespace validation and separate new-file checks passed. Tracked/untracked
changes were reviewed for intended scope; nothing was staged. No private message appears
in the event schema/body or publication diagnostics. Existing listing/detail/privacy
regressions passed unchanged.

## 16–17. Documentation and independently verifiable acceptance

[Teammate integration checklist](unlock-notifications.md#teammate--batch-4-integration-checklist)
covers actual branch/contract inspection, queue/DLQ configuration, consumer keys and
conditional deduplication, exact IAM, activation/budget, reviewed deployment and separately
authorized end-to-end evidence. API, scheduling and deployment docs now identify current
local paths, pending integration and retained historical results explicitly.

| Acceptance / task | Rerunnable evidence | What it does not establish |
|---|---|---|
| #66 deterministic exact event | UnlockNotificationEventTest; exact nine keys, stable ID, original actual time, invalid metadata | Consumer schema compatibility without published code |
| #67 standard-queue acceptance | SqsUnlockEventPublisherTest / SqsPublicationSerializationTest | Live queue acceptance or downstream persistence |
| #67 conditional state/publication sequence | UnlockPublicationTest.unlockAcknowledgementPrecedesSendAndConfirmation; PublicationConfirmationTest exact expressions | Live DynamoDB/SQS end-to-end behavior |
| #67 duplicates/concurrent identity | pendingPublicationRetryRetainsPersistedActualAndNeverRepeatsTransition; concurrentSendsHaveIdenticalEventsAndDoNotRepeatUnlock | A distributed publication lock or verified consumer deduplication |
| #67 failure safety/recoverable state | publicationOrConfirmationFailureRetainsDurableUnlockedState; retryAfterUnknownSendPreservesEventIdentityAndOriginalTime; confirmation reconciliation cases | Automatic durable recovery under #90 |
| #70 regression/privacy | All 710 original cases unchanged + 77 new; PublicationFailureLoggingTest; contract lacks message | Live browser delivery or project authentication |

Focused verification from `backend/`:

```sh
mvn -Dtest=UnlockNotificationEventTest,SqsUnlockEventPublisherTest,SqsPublicationSerializationTest,UnlockPublicationTest,PublicationConfirmationTest,PublicationConfirmationSerializationTest,PublishingConfigurationTest,PublicationFailureLoggingTest test
```

## 18–19. Suggested commits and Batch 4 readiness

Suggested coherent implementation commit (not executed):

```text
feat(notifications): publish deterministic unlock events and confirm acceptance (#5, #66, #67, #70)
```

Include Maven, all production sources and new test suites together. Optional separate
documentation commit (not executed):

```text
docs(notifications): define shared contract and deferred integration evidence (#5, #66, #67, #70)
```

Ready for Batch 4 integration review with the explicit dependency on Developer B's published
queue/consumer implementation. Not ready for integrated deployment until references/IAM,
active composition, timeout and consumer contract/deduplication have been reviewed. No
AWS access, deployment, Lambda invocation, teammate code modification, merge, GitHub task
change, staging, commit or push occurred. Stop for review.
