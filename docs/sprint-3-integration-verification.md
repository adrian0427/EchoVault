# Sprint 3 combined integration and review corrections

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

Verified locally December 17, 2026 Pacific. Stories **#5, #32, #39**; Tasks **#33–38,
#43, #66–71**. This records combined implementation and offline evidence, not deployment,
live SQS/DynamoDB execution, browser verification or recipient delivery.

## Batch 5A consumer IAM correction — December 17, 2026 Pacific

Starting branch `feat/sprint-3-backend`, commit
`5c62a194a6d36f29634e6aefb864aa9cf71fe11d`, with a clean working tree.
The earlier integration sections below are historical local checkpoints. Batch 5A's
processed-template inspection subsequently found that SAM attached both
AWSLambdaBasicExecutionRole and AWSLambdaSQSQueueExecutionRole to the implicit consumer
role. IAM Allow grants combine: the exact-queue inline policy did not restrict the
managed policy's ReceiveMessage/DeleteMessage/GetQueueAttributes on every queue.
That proposed role was never deployed.

The correction defines explicit `NotificationFunctionRole` (the same logical ID as the
previously generated role, with no custom physical name), assigns its ARN through
NotificationFunction.Role, and removes the function Policies property. Only the Lambda
service principal may assume it. One inline policy grants:

| Actions | Resource |
|---|---|
| sqs:ReceiveMessage, sqs:DeleteMessage, sqs:GetQueueAttributes | GetAtt UnlockEventsQueue.Arn only |
| dynamodb:PutItem | GetAtt NotificationsTable.Arn only |
| logs:CreateLogStream, logs:PutLogEvents | GetAtt NotificationLogGroup.Arn only |

No managed policies or logs:CreateLogGroup are needed: CloudFormation creates the log
group. The existing code/configuration does not require sqs:ChangeMessageVisibility,
so that prior inline grant is removed. The batch-one mapping and ReportBatchItemFailures
remain unchanged. Live existing stack log groups confirmed the ARN suffix `:*`;
[AWS's LogGroup return-value reference](https://docs.aws.amazon.com/AWSCloudFormation/latest/TemplateReference/aws-resource-logs-loggroup.html#aws-resource-logs-loggroup-return-values)
confirms GetAtt Arn already contains it. Use this ARN directly; appending `:log-stream:*`
would produce an incorrect suffix. Its wildcard covers streams only inside this group.
The role depends on the queue, table and managed log group, none of which depends on the
consumer role/function; the function depends on its role and the mapping on the function.

A parsed comparison against HEAD confirms every other resource, parameter and output is
identical. Raw resource count is now 20; the processed role already existed in the rejected
proposal, so no second consumer role or mapping is introduced. Producer exact-queue
SendMessage, queue encryption/visibility/retention/redrive, 20-second consumer and 30-second
unlock timeouts, table/GSI, Scheduler, API routes/Regional IPv4/allowlist/explicit deny,
CORS/throttling and seven-day logs are preserved. No Java or frontend file changed.

SAM lint and git diff --check passed for the correction. The existing application evidence
is reused: 872 backend tests (zero failures/errors/skips), 51 frontend tests, frontend lint
and production build, and all six handlers packaged. These suites were not rerun for an
IAM/documentation-only change. The Batch 5A artifact was rechecked without rebuilding:
18,435,469 bytes; SHA-256
`7031a61bec88ad67c25629e551dad06b6e851430639249e6cc3dee62ff5bcc18`.
The older artifact hash below remains a historical build result.

See the [deployment runbook's corrected Batch 5A review](deployment-runbook.md#sprint-3-batch-5a-consumer-iam-correction)
for the new unexecuted change set, transformed IAM acceptance evidence, complete resource
matrix and Batch 5B command. Deployment and end-to-end Sprint 3 behavior remain unverified.

## Baselines, merge verification and history

| Checkpoint | Commit / result |
|---|---|
| A starting branch | feat/sprint-3-backend, clean and tracking its published branch |
| A Batch 3 tip | `9a6e0bf5272ec1a496c54b36ec1012d0755f24a0` |
| A historical verified result | 787 backend tests |
| B PR #92 tip | `bb570d87e51c7d3ecc29571ebda267716db54ea0` |
| B historical reported result | 530 backend / 34 frontend tests, Maven package and frontend build; independent, not combined totals |
| PR #91 merged | Closed/merged into main; merge `208b6fa1d3e25d48d2bd9248c518cd206e6cc473`, head `f46aa52` |
| PR #92 merged | Closed/merged into main; merge `f78b9fe6194444b8d071de99814da76371cb8f0c` |
| Common ancestor before integration | `f46aa523b1d4a9f8d0e7e310c113dc6896850cee` |
| Unique commits before integration | A: six; origin/main: three |
| Authorized local merge | `d3cbf4d94bc6031626bf5dc2c3e5cb0731e9b17b` |
| Merge parents | A tip `9a6e0bf` and origin/main `f78b9fe` |

PR states/head/merge identities were checked through GitHub; remote references were
fetched. A normal `git merge --no-edit origin/main` completed with the ort strategy,
no textual conflicts. Maven dependencies and SAM resources auto-merged; SQS, Jackson's
JavaTimeModule and all existing definitions remain. Both developers' tips and PR merge
commits are ancestors of HEAD. No squash/rebase/history rewrite or additional PR merge.
Local main remains `c2fe9b1e93d51341146a4fb3ed377777f43fb337`.

Mechanical merge success did not resolve the known semantic regressions. They were
corrected in the working tree; corrective source/tests/docs remain unstaged/uncommitted.
The integration merge itself is the only newly created commit, as explicitly authorized.
No push, GitHub issue change or AWS access occurred.

## Five review findings and resolutions

| Finding | Correction / rationale | Evidence |
|---|---|---|
| Consumer validation did not enforce the producer's complete UUID/title/time/schema contract | Add canonical UUID, 200-Java-character title limit, UTC 0000–9999 range and scheduled<=actual; strict missing/null/type/float handling, preserving duplicate/extra/trailing rejection | 41-case NotificationContractValidationTest; producer-consumer tests |
| Consumer rejected self-addressed capsules | Remove sender!=recipient condition while retaining user1/user2 validation | Direct parser self-addressed case and full producer/consumer self-addressed pipeline |
| Account switching retained private creation drafts | Clear every draft field, validation state and creation result; preserve B's loaded-data/detail clearing and add generation guards to asynchronous GET/poll/detail work | App.regression.test.tsx; existing B tests unchanged |
| Creation response type was incorrectly limited to PENDING | Restore CapsuleCreateResponse.status=CapsuleStatus; keep backend contract unchanged | PENDING/LOCKED/UNLOCKED creation cases and production frontend TypeScript build |
| Earlier frontend regressions were removed | Restore 11 distinct cases and add six account/privacy cases in a separate file; preserve every B test | 51 passing frontend tests; original App.test.tsx/Notifications.test.tsx unchanged after merge |

Required-field, past-date and basic account/list tests already retained by B were not
copied again. B's simple PENDING-success case remains alongside the restored stronger
status/loading/backend-ID cases. No test was removed or weakened to make integration pass.
Only consumer service/handler fixture IDs were updated to canonical UUIDs; all original
cases and expected behaviors remain. CapsuleUnlockedEvent.toString now redacts untrusted
fields. An incidental duplicate NotificationStorageException import in ApiResponses was
removed; JavaTimeModule and existing HTTP semantics remain.

## Producer, consumer and API integration

[unlock-event-contract.md](unlock-event-contract.md) is the authoritative nine-field JSON
schema. [unlock-notifications.md](unlock-notifications.md) documents producer ordering,
confirmation and recovery windows and links to that schema instead of duplicating it.
The two-field Scheduler input and seven-field capsule-detail contract are unchanged.

Default ProductionConfiguration.unlockService now lazily caches the publishing-enabled
service and SQS client. CAPSULE_TABLE_NAME and UNLOCK_EVENTS_QUEUE_URL are validated
before SDK clients initialize; missing publishing configuration fails, without state-only
fallback. The explicit two-argument service/factory remains for Batch 2 regression tests.

ProducerConsumerIntegrationTest uses the actual UnlockService and SqsUnlockEventPublisher
serialization. The resulting JSON passes through actual NotificationEventParser,
NotificationSqsHandler, NotificationService and DynamoDbNotificationRepository with mocked
SDK transport/storage. Ordinary and self-addressed capsules are exercised. The first
send is accepted but publication marking fails; the next invocation repeats exactly the
same event ID/content/original actual time. Conditional simulated persistence stores one
notification under (recipientId,eventId), duplicate delivery is successful, and subsequent
confirmed publication skips sending. No second capsule status transition occurs.

The tests verify authoritative sender/recipient/scheduled/actual timestamps, deterministic
notification ID, constant notification text, recipient isolation and authorized original
private-detail access. The event has nine fields and no message. Producer-consumer
SDK/transport simulation is not live atomicity, SQS delivery, consumer timing or AWS
end-to-end evidence. Existing tests still cover locked-content rejection and unauthorized
404 concealment, listing privacy, creation and scheduling behavior.

GET /api/notifications returns exactly ten fields matching B's frontend types:
recipientId, notificationId, capsuleId, senderId, title, eventType, unlockDateTime,
unlockedAt, message, createdAt. Its message is the fixed notification text, not capsule
contents. UTC Instant serialization is enabled through B's JavaTimeModule. Both notification
and detail requests use X-Demo-User; query parameters do not override ownership. The detail
response remains id/title/message/sender/unlockDateTime/unlockedAt/status. Frontend errors
display backend messages with retry; non-UNLOCKED success bodies cannot reveal a message.

The UI retains B's 10-second notification polling, cleanup when leaving, detail navigation,
loading/errors/retry, and account data clearing. New guards use a monotonic account
generation for POST/GET/polling/detail results, including user1→user2→user1 while work
remains in flight. No redesign or backend API breaking change was introduced.

## Infrastructure, permissions and execution budgets

All **19 merged SAM resources** remain. Actual reused logical IDs:

| Resource | Reference / behavior |
|---|---|
| UnlockEventsQueue | Standard queue; URL from Ref, ARN from GetAtt [UnlockEventsQueue, Arn] |
| UnlockEventsDeadLetterQueue | Existing redrive target, no competing DLQ |
| NotificationFunction | Existing SQS consumer; event key UnlockEvents, ReportBatchItemFailures retained |
| NotificationsTable | recipientId partition key / notificationId sort key |
| ListNotificationsFunction | Existing GET /api/notifications route and exact-table Query role |
| UnlockCapsuleFunction | Existing scheduled target, exact CapsuleTable GetItem/UpdateItem, plus exact-queue SendMessage |

The SAM-generated mapping is derived from NotificationFunction.Events.UnlockEvents; no
second mapping or consumer was created. Producer receives UNLOCK_EVENTS_QUEUE_URL via
Ref UnlockEventsQueue, and only sqs:SendMessage on that queue ARN. No producer ReceiveMessage,
DeleteMessage, PurgeQueue or wildcard SQS permission. Consumer queue/table policies remain
unchanged. API Regional IPv4, source allowlist/explicit deny, CORS, throttling, routes,
CapsuleTable/GSI, Scheduler group/role/target/automatic deletion and seven-day logs are
preserved.

| Budget / setting | Combined configuration and rationale |
|---|---|
| SDK bounds | DynamoDB/Scheduler/SQS: 3-second call, 1-second attempt, two total attempts |
| Unlock worst nominal calls | Initial read + unlock update + optional strong reconciliation + send + confirmation update + optional strong reconciliation = six calls / 18 seconds |
| Unlock timeout | 30 seconds, 12 seconds initialization/application/logging headroom; later live measurement required |
| Notification client | Shares the same bounded DynamoDB builder instead of default unbounded settings |
| Consumer batch / timeout | Reduce batch 10→1, retain 20 seconds; one nominal 3-second storage call per invocation plus parsing/runtime overhead |
| Queue visibility | Existing 120 seconds, six times consumer timeout |
| Queue retries / retention | maxReceiveCount 3, four-day main retention, fourteen-day DLQ retention; managed encryption retained |
| Producer async retries | Existing zero retries / 300-second event age; no automatic durable recovery promised |
| Account concurrency | Existing reservation condition/default retained; no quota increase or live capacity claim |

The batch reduction trades throughput for a conservative bounded sequential budget. A
parsed-template comparison shows only Unlock timeout/environment/policies and Notification
batch size changed relative to the merged baseline. Every other resource/property,
parameter and output is identical. Ref/GetAtt/Sub graph checks found no cycle; SAM lint
also passed. A transformed live change set and physical identities remain unverified.

## Exact combined verification and artifact

The first combined backend run passed **829 tests**. Final `mvn clean verify` passed
**872 tests**, zero failures/errors/skips across **47 suites**: all 829 combined cases
plus 41 validation and two cross-component cases. A's historical 787 and B's historical
530 are not added together because most baseline tests are shared.

Frontend: `npm ci` succeeded; `npm run lint`, `npm run test:run` and `npm run build` passed.
**51 tests in five files**: B's combined 34 plus 17 restored/additional cases. All existing
B notification, polling, detail, loading, error/retry and locked-content tests remain.
No historical test count is presented as a fresh independent-branch run.

Shaded `backend/target/echovault-backend.jar`:

- Size: **18,435,469 bytes**.
- SHA-256: `e130e8f40ce1a005ab1d70bdcdc564dd4b0e106a0a2f91416b1483608edbb2d0`.
- ZIP inspection confirms all six SAM handlers: CreateCapsuleHandler, ListCapsulesHandler,
  GetCapsuleDetailHandler, UnlockCapsuleHandler, ListNotificationsHandler and
  NotificationSqsHandler; producer event/publisher/SQS SDK and consumer parser/service
  classes are included.

SAM lint passed, exit 0. It emitted the existing nonfatal sandbox denial writing its
global metadata cache; no global/authentication configuration was modified. Git whitespace
checks passed for tracked changes and new files. No private message is included in SQS
schema or operational diagnostics. Historical Sprint 2 and Batch 2/3 evidence files remain
unchanged.

Execution-environment notes: the first sandboxed npm install failed on local cache access;
the authorized cache/registry-enabled rerun succeeded. Vite's existing devtools plugin
needed local port access for tests; the authorized rerun passed. Node v22.20.0/npm 10.9.3
emitted dependency engine warnings; npm reported one low-severity audit finding. No
unrequested dependency/lock changes or automatic audit fixes were made. All required
checks passed despite those warnings; a supported Node version should be used for repeat
builds. Maven's existing SLF4J/Mockito/shading warnings remain nonfatal.

## Review status, risks and suggested next steps

No known blocking local correctness defect remains from the five findings. Ready for
source/teammate review and preparation of a separately authorized non-executing deployment
change set, not permission to deploy. Verify actual stack parameters, resource identities,
replacement behavior, IAM, account quotas/headroom, cold starts, consumer latency/backlog,
SQS/DLQ retries, browser integration and network access after separate authorization.
The demo-user selector remains unauthenticated; Safari/network and Developer B access
limitations have no new live verification in this batch.

Exactly-once SQS publication is not claimed. The publication Boolean is not a lock; unknown
send or accepted-send/failed-mark windows may duplicate sends. Conditional consumer storage
deduplicates recipient/event persistence. The consumer DLQ cannot recover producer failure
before send. Producer async retries remain disabled; schedules auto-delete and retained
Sprint 2 capsules do not replay automatically. Stories #6/#90 retain dedicated recovery,
operator/replay and failure remediation work; none is implemented here.

Suggested corrective commit (not executed):

```text
fix(integration): align unlock notifications and restore account privacy (#34, #43, #70, #71)

Refs #5, #32, #39, #33, #35, #36, #37, #38, #66, #67, #68, #69
```

Optional separate documentation commit (not executed):

```text
docs(integration): record combined verification and teammate handoff (#5, #32, #39, #71)
```

[Concise Briggs/agent handoff](sprint-3-briggs-handoff.md) lists every correction to B's
implementation and why. It was created locally, not sent externally. No AWS resources,
GitHub issues or remote branches were modified; no pushes or additional commits beyond
the authorized local merge were performed. Stop for review.

## Full file inventory relative to A's starting tip

The following includes both imported PR #92 files and subsequent local corrections.
A = added relative to A's starting tree, M = modified. This list intentionally includes
merged contributions even when they have no remaining uncommitted diff.

- M: `backend/pom.xml`
- M: `backend/src/main/java/edu/echovault/api/ApiResponses.java`
- M: `backend/src/main/java/edu/echovault/api/JsonSupport.java`
- A: `backend/src/main/java/edu/echovault/api/ListNotificationsHandler.java`
- M: `backend/src/main/java/edu/echovault/api/StorageFailureLogger.java`
- A: `backend/src/main/java/edu/echovault/config/NotificationConfiguration.java`
- M: `backend/src/main/java/edu/echovault/config/ProductionConfiguration.java`
- A: `backend/src/main/java/edu/echovault/model/Notification.java`
- A: `backend/src/main/java/edu/echovault/notification/CapsuleUnlockedEvent.java`
- A: `backend/src/main/java/edu/echovault/notification/CapsuleUnlockedEventValidator.java`
- A: `backend/src/main/java/edu/echovault/notification/NotificationEventParser.java`
- A: `backend/src/main/java/edu/echovault/notification/NotificationService.java`
- A: `backend/src/main/java/edu/echovault/notification/NotificationSqsHandler.java`
- A: `backend/src/main/java/edu/echovault/service/NotificationQueryService.java`
- A: `backend/src/main/java/edu/echovault/storage/NotificationRepository.java`
- A: `backend/src/main/java/edu/echovault/storage/NotificationStorageException.java`
- A: `backend/src/main/java/edu/echovault/storage/dynamodb/DynamoDbNotificationRepository.java`
- A: `backend/src/test/java/edu/echovault/api/ListNotificationsHandlerTest.java`
- A: `backend/src/test/java/edu/echovault/notification/NotificationContractValidationTest.java`
- A: `backend/src/test/java/edu/echovault/notification/NotificationServiceTest.java`
- A: `backend/src/test/java/edu/echovault/notification/NotificationSqsHandlerTest.java`
- A: `backend/src/test/java/edu/echovault/notification/ProducerConsumerIntegrationTest.java`
- A: `backend/src/test/java/edu/echovault/service/NotificationQueryServiceTest.java`
- A: `backend/src/test/java/edu/echovault/storage/dynamodb/DynamoDbNotificationRepositoryTest.java`
- M: `docs/capsule-api.md`
- M: `docs/capsule-scheduling.md`
- M: `docs/deployment-runbook.md`
- A: `docs/sprint-3-briggs-handoff.md`
- A: `docs/sprint-3-integration-verification.md`
- A: `docs/unlock-event-contract.md`
- M: `docs/unlock-notifications.md`
- A: `frontend/src/App.regression.test.tsx`
- M: `frontend/src/App.test.tsx`
- M: `frontend/src/App.tsx`
- M: `frontend/src/api/capsuleApi.ts`
- M: `frontend/src/api/capsuleTypes.ts`
- A: `frontend/src/components/CapsuleDetail.tsx`
- A: `frontend/src/components/Notifications.test.tsx`
- A: `frontend/src/components/Notifications.tsx`
- M: `infra/template.yaml`
