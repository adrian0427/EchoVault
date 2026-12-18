# Sprint 3 Batch 2 local verification and review evidence

Story **#5 — Automatically Unlock Scheduled Time Capsules**; Tasks **#63**, **#64**,
**#65**, **#70**. Verified locally December 16, 2026 Pacific. This is implementation
and offline evidence, not an AWS deployment or end-to-end execution report.

## Repository and baseline

Started on `feat/sprint-3-backend`, clean, at `f152810` (Batch 1 API documentation),
following `042a950` (Batch 1 recipient-authorized detail implementation). Baseline
`mvn clean verify` in `backend/` passed **607 tests**, zero failures/errors/skips.
No branch/history changes, staging, commits or pushes were performed in Batch 2.

## Components and changed files

Paths below are relative to repository root.

| File | Change and responsibility |
|---|---|
| `backend/src/main/java/edu/echovault/service/UnlockService.java` (new) | Clock-injected domain workflow, eligibility, explicit outcomes, bounded reconciliation |
| `backend/src/main/java/edu/echovault/service/UnlockException.java` (new) | Fixed, cause-free failure categories |
| `backend/src/main/java/edu/echovault/storage/StoredUnlockCapsule.java` (new) | Message-free untrusted snapshot, raw timestamps and optional Boolean publication state; redacted toString |
| `backend/src/main/java/edu/echovault/storage/CapsuleRepository.java` | Dedicated strong unlock read and conditional update boundaries |
| `backend/src/main/java/edu/echovault/storage/dynamodb/DynamoDbCapsuleRepository.java` | Minimal base-table projection, atomic update, sanitized SDK failure mapping |
| `backend/src/main/java/edu/echovault/api/UnlockCapsuleHandler.java` | Existing strict scheduled event parser now calls real service and emits safe outcomes/failures |
| `backend/src/main/java/edu/echovault/config/ProductionConfiguration.java` | Lazy unlock service using shared bounded DynamoDB client, table-only configuration |
| `infra/template.yaml` | Existing Unlock target: table environment, GetItem/UpdateItem IAM, timeout 20 seconds |
| `backend/src/test/java/edu/echovault/service/UnlockServiceTest.java` (new) | 62 workflow, validation, failure, duplicate and concurrency cases |
| `backend/src/test/java/edu/echovault/storage/dynamodb/UnlockRepositoryTest.java` (new) | 26 projection/update/privacy and detail/list compatibility cases |
| `backend/src/test/java/edu/echovault/storage/dynamodb/UnlockSerializationTest.java` (new) | 2 real SDK serialization cases, intercepted before transmission |
| `backend/src/test/java/edu/echovault/api/UnlockCapsuleHandlerTest.java` | Existing 27 cases retained/adapted; 9 additional result/failure/lazy wiring cases |
| `backend/src/test/java/edu/echovault/config/ProductionConfigurationTest.java` | Existing 22 cases retained; 4 additional required-table/real-service composition cases |
| `docs/capsule-scheduling.md` | Workflow, expressions, outcomes, reconciliation, timing/IAM, publication boundary; historical evidence preserved |
| `docs/capsule-api.md` | Unlock-to-detail compatibility; unchanged seven-field detail contract and private listing boundary |
| `docs/deployment-runbook.md` | Local/deployed distinction, future deployment review and live verification requirements |
| `docs/sprint-3-batch-2-verification.md` (new) | This professor-facing acceptance/evidence record |

## Workflow and acceptance evidence

The [full workflow and exact DynamoDB expressions](capsule-scheduling.md#sprint-3-batch-2--locally-implemented-not-deployed)
are documented separately. Only a valid, due LOCKED snapshot can write UNLOCKED,
actual server unlockedAt and BOOL notificationPublished=false in one UpdateItem.
The condition protects existence, LOCKED status, absence of prior unlock/publication
attributes and the original immutable metadata. Eligibility uses parsed Instants;
snapshot guards use exact original strings, with no lexical timestamp ordering.
Original title/message/sender/recipient/createdAt/unlockDateTime remain untouched.

UNLOCKED means a confirmed first update; ALREADY_UNLOCKED means no write;
RECONCILED_UNLOCKED confirms compatible persisted state without claiming ownership of
the transition. MISSING, EARLY and INELIGIBLE do not write. INVALID_RECORD,
DEPENDENCY_FAILURE, STATE_CONFLICT and OUTCOME_UNKNOWN fail processing explicitly.
At most one strong reconciliation read follows an unsuccessful update, never a second
mutation. The original eligibility/write instant remains fixed; a fresh reconciliation
observation can validate a later competing unlock timestamp. Pending versus confirmed
publication remains explicit and is preserved on duplicates.

| Requirement / task | Independently rerunnable local evidence | Limit |
|---|---|---|
| #63 real target, strict event and safe diagnostics | `UnlockCapsuleHandlerTest`: `confirmedFirstUnlockIsExplicitAndReturnsPersistedMetadata`, existing invalid-event/privacy cases, service failure categories, lazy initialization | No deployed Lambda execution |
| #64 premature prevention and exact boundary | `UnlockServiceTest`: `earlyDoesNotWrite`, `exactBoundaryAccepted`, `pendingBeforeOrAfterScheduleNeverUnlocks`, malformed/temporal metadata cases | Fixed injected clocks; live clock/latency not measured |
| #65 exactly one transition and duplicates | `concurrentInvocationsHaveOnlyOneConfirmedTransition`, `repeatedEventPerformsOneTransition`, `duplicatesPreserveActualTimestampAndBothPublicationStates` | Deterministic atomic fake repository, not a live DynamoDB race |
| #65 exact conditional DynamoDB construction | `UnlockRepositoryTest.exactAtomicUpdatePreservesAllOtherFieldsAndSnapshotFormats`, `UnlockSerializationTest` | Request assertions and actual SDK marshalling; no live DynamoDB execution |
| #63/#65 service dependency and ambiguous-write handling | `unsuccessfulWriteThenConfirmedUnlockNeverClaimsFirstTransition`, `stillLockedIsFailureNotSuccess`, `failedReconciliationReadHasUnknownOutcomeAndNoSensitiveCause`, incompatible/disappeared/invalid cases | Ambiguities injected; no live fault injection |
| #5 authorized detail and private listing boundary | `UnlockRepositoryTest.realUnlockThenRecipientDetailAndMetadataKeepOriginalContentBoundaries`, unchanged Batch 1 detail service/handler tests | Real services/adapter with mocked SDK; no public HTTP/live browser run |
| #70 regression evidence | All baseline suites and cases remain; final 710 tests, zero failures/errors/skips | Automated local success does not establish AWS end-to-end success |

Run the focused suites from `backend/`:

```sh
mvn -Dtest=UnlockServiceTest,UnlockCapsuleHandlerTest,UnlockRepositoryTest,UnlockSerializationTest,ProductionConfigurationTest test
```

Successful unlock records satisfy createdAt <= scheduled <= actual <= observation time.
Batch 1 still authorizes the recipient before private content/status interpretation and
returns exactly id, title, message, sender, unlockDateTime, unlockedAt, status. Existing
607 baseline cases remain represented. The old handler's two invocation-only success
assertions now assert actual service outcomes instead of the removed temporary marker;
all malformed-event, privacy and logger cases remain. Other baseline test files are
unchanged except the four additive production composition cases.

## Production and infrastructure review

The lazy service needs only CAPSULE_TABLE_NAME; it uses no Scheduler client or GSI.
The existing function retains its target ARN identity, Java 21/512 MB, concurrency
condition, seven-day logs and async configuration (0 retries / 300-second event age).
Its timeout becomes 20 seconds: three possible SDK calls at 3 seconds each plus
11 seconds initialization/application headroom. Each call retains 1-second attempts
and two total SDK attempts. Cold initialization/provider latency remains a deployment
measurement requirement rather than a guaranteed upper bound.

Only exact-table dynamodb:GetItem and dynamodb:UpdateItem are added to basic logging.
No PutItem, DeleteItem, Scan, Query, Scheduler or queue permission is added to Unlock.
A parsed-template comparison against HEAD confirmed only Unlock Timeout, Environment
and Policies changed; every other resource, parameter, output and policy is identical.
The explicit Ref/GetAtt dependency graph is acyclic; SAM lint also passed. API Regional
IPv4, allowlist/explicit deny, CORS, throttling, table/GSI, other handler permissions,
Scheduler role trust/target/group and automatic schedule deletion are preserved.
A future transformed CloudFormation change set must still be reviewed before deployment.

## Final local checks and artifact

`mvn clean verify` from `backend/` passed **710 tests: 607 baseline + 103 new**,
zero failures, errors or skips. All 29 baseline suites retain at least their original
case counts; the three new suites add 62 + 26 + 2 cases, and existing handler/config
suites add 9 + 4. No test sleeps, real credentials or live AWS resources are used.
SDK serialization uses dummy local credentials and aborts before network transmission.

Shaded artifact `backend/target/echovault-backend.jar`:

- Size: **17,288,651 bytes**.
- SHA-256: `980bc7c64b1272dda9954375854c3b931ab9bb66cfcc19db88836ee3a1e5f41c`.
- ZIP inspection confirmed UnlockCapsuleHandler, UnlockService/Outcome/Result,
  UnlockException, StoredUnlockCapsule, DynamoDbCapsuleRepository,
  ProductionConfiguration, GetCapsuleDetailHandler and CapsuleDetailService classes.
- No SQS SDK classes were introduced.

```sh
(cd backend && mvn clean verify)
SAM_CLI_TELEMETRY=0 sam validate --lint --template-file infra/template.yaml --region us-east-2
git diff --check
```

SAM validation returned exit 0 and a valid-template result. It also reported a nonfatal
sandbox denial writing its global metadata cache outside the repository; no global
configuration was modified. Maven emitted existing nonfatal SLF4J, Mockito attach and
shaded-resource overlap warnings. Git whitespace validation passed, including a separate
check of new files. Tracked/untracked changes were reviewed for intended scope; frontend,
private environment files, dependencies, historical Sprint 2 evidence and AWS resources
were not modified.

## Remaining work and review recommendation

This implementation is ready for review and Batch 3 notification integration, not a
claim that all of Story #5 is deployed or complete. No notification is published here.
False means publication unconfirmed; true is preserved if already present, not proof
of delivery. Batch 3 must use persisted actual unlockedAt, confirm publication separately,
coordinate the consumer contract, and classify publish/mark ambiguity. Notification
idempotency and durable Sprint 4 recovery are not implemented.

Deployment-dependent work remains: reviewed change set/IAM/resource preservation,
live scheduling -> conditional unlock -> authorized detail, duplicate/concurrent behavior,
latency/timeout/privacy observation and schedule deletion. Demo user headers are not real
authentication. Dependency failures, early/PENDING invocations and logging/output failure
after a write may require operator review; retries remain disabled and schedules delete,
so no automatic recovery is promised. Retained Sprint 2 LOCKED capsules do not replay.
Developer B's network access and Safari behavior remain unresolved historical limitations.

Suggested coherent implementation commit (not executed):

```text
feat(unlock): conditionally unlock scheduled capsules (#5, #63, #64, #65, #70)
```

Include all backend production/test changes and `infra/template.yaml` together because
handler, repository boundary, service, wiring and IAM form one buildable implementation.
An optional separate documentation commit (not executed):

```text
docs(unlock): record local workflow and acceptance evidence (#5, #63, #64, #65, #70)
```

No deployment, live API creation, Lambda invocation, SQS integration, frontend change,
GitHub task changes, commits, push, merge or history rewrite occurred. Stop for review.
