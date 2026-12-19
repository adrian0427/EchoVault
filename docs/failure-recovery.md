# Sprint 4 notification failure recovery

## Live recovery verified — December 19, 2026 UTC (Batch 4B); discovery fixed (Batch 4D)

The Sprint 4 artifact is deployed and the operator recovery path was verified live against a
deliberately constructed synthetic durable state (`UNLOCKED` / `notificationPublished=false`).
Targeted recovery (`--capsule-id ... --execute --confirm RETRY_PUBLICATIONS`) returned
`PUBLICATION_CONFIRMED`: the capsule stayed UNLOCKED (no state transition), `notificationPublished`
became true, original `unlockedAt`/metadata were preserved, the consumer persisted exactly one
notification `capsule-unlocked:{capsuleId}` for the recipient without the private message, and a
repeat run returned `ALREADY_PUBLISHED` with no duplicate. This is recovery from a constructed
recoverable state, **not** a genuine live service outage.

**Discovery defect (fixed in Batch 4D, committed `fa3a7b4` in Batch 4E):** default report-only
discovery (no `--start-after`) previously sent an empty DynamoDB `exclusiveStartKey` on its first
page and failed live with `The provided starting key is invalid` — the same serialization issue
already fixed in the recipient listing query. The fix applies the same first-page-omission pattern
to the recovery discovery loop, with presence- and serialization-level regression tests. Batch 4E
then showed positive default-scan detection of a fresh UNLOCKED/false fixture, targeted recovery
to `PUBLICATION_CONFIRMED`, `ALREADY_PUBLISHED` idempotency, and cleaned up both synthetic fixtures.
Full evidence: [Sprint 4 live verification](sprint-4-verification.md). Batch 4I then verified live
DLQ retry-exhaustion: one synthetic malformed event was rejected three times by the consumer and
redriven to the DLQ under `maxReceiveCount=3`, inspected, and cleaned up, with no notification or
capsule side effects (a controlled synthetic rejection, not an AWS outage). The Batch 1 design,
mocked-test coverage and plans below are retained. The deployed Lambda artifact is unchanged; the
corrected operator JAR is not deployed and is not required to be (operator-only change).

## Sprint 4 Batch 1: notification failure recovery (design and local tests)

Story #6 covers duplicate prevention; Story #90 covers recovery from failed operations.
Tasks #72–#78 are assessed separately below. This is local implementation and offline
verification, not new live AWS evidence. [Sprint 3 verification](sprint-3-verification.md)
retains the two natural lifecycles, controlled duplicate Unlock/SQS tests, authoritative
original timestamps, recipient isolation and Briggs’s independent browser verification.

## Durable state and minimal architecture

An eligible producer-recovery record is `status=UNLOCKED` and the Boolean
`notificationPublished=false`. False means publication is unconfirmed; it does not prove
that SQS has no copy. Original immutable metadata and `unlockedAt` reconstruct the same
nine-field event with identity `capsule-unlocked:{capsuleId}` and no private message.

The operator command `edu.echovault.recovery.NotificationRecoveryCommand` runs locally
from the shaded backend JAR. It reuses `UnlockService`, the existing DynamoDB repository,
SQS publisher and conditional publication confirmation. It creates no AWS resources,
public endpoint, worker, table or index. Application Lambda roles receive no Scan permission.
The new `recoverPublication` service entry point strongly reads/validates state and can
only retry an already UNLOCKED capsule. It never calls the actual unlock mutation. Missing,
PENDING, LOCKED and confirmed-publication records are skipped; malformed records fail safely.
The scheduled handler continues to use the existing normal unlock workflow.

The recipient GSI cannot efficiently find unconfirmed publication across recipients. For
this small development dataset, discovery uses a bounded, paginated base-table Scan with
an UNLOCKED/false filter and a capsuleId-only projection. Every candidate then receives a
strong message-free GetItem and full service validation. Even execute mode re-reads before
publication. Scan filtering/projection does not reduce the read capacity consumed; Limit
counts evaluated items, so empty filtered pages still require continuation. Strong Scan is
not a point-in-time snapshot. Concurrent changes can be missed; later bounded passes may
be needed. For production scale, use an indexed/outbox design after measuring requirements.

Defaults are five pages, 25 evaluated items per page and ten candidate records. Hard maxima
are 20 pages, 100 evaluated items per page and 50 candidates. The page Limit is also capped
to the remaining candidate budget, avoiding partial-page skips. Candidate IDs are deduplicated.
Output reports `truncated` and a validated `nextStartAfter` cursor; a bounded/truncated pass
never establishes that the whole table has no missing publications. Malformed discovery or
an unavailable scan fails before any retry. Candidate failures return nonzero while allowing
other bounded candidates to be reported. Save failed IDs for explicit review/retry; advancing
the scan cursor is not evidence that those failures were resolved.

SDK calls have a five-second total/three-second attempt timeout and one attempt per call;
there is no automatic publication loop. Authentication uses the selected AWS CLI profile’s
`configure export-credentials --format process` response captured privately in memory,
with a ten-second subprocess bound. This supports the owner’s existing login-session cache
without printing credentials or changing authentication configuration. Credentials are not
refreshed mid-run; expiry fails the operation safely. Never enable wire/debug logging or
publish raw credential output. AWS CLI, Java 21 and a valid renewed profile are prerequisites.

## Detection and retry commands — future approval required

These commands are examples for a separately authorized live recovery batch. They were not
executed in Batch 1. Verify account/region and obtain the exact resources from the reviewed
stack; do not infer resource names or change CIDRs. Use a reviewed local JAR, not an old
deployed artifact that lacks the operator class.

```bash
aws sts get-caller-identity --profile echovault --region us-east-2

RECOVERY_TABLE=$(aws cloudformation describe-stacks \
  --stack-name echovault-dev --profile echovault --region us-east-2 \
  --query "Stacks[0].Outputs[?OutputKey=='CapsuleTableName'].OutputValue | [0]" --output text)
RECOVERY_QUEUE_URL=$(aws cloudformation describe-stacks \
  --stack-name echovault-dev --profile echovault --region us-east-2 \
  --query "Stacks[0].Outputs[?OutputKey=='UnlockEventsQueueUrl'].OutputValue | [0]" --output text)

# Report-only discovery: no SQS send or DynamoDB mutation.
java -cp backend/target/echovault-backend.jar \
  edu.echovault.recovery.NotificationRecoveryCommand \
  --table "$RECOVERY_TABLE" --profile echovault --region us-east-2 \
  --max-pages 5 --page-size 25 --max-candidates 10

# If truncated, continue a separately reviewed bounded pass using the reported UUID.
java -cp backend/target/echovault-backend.jar \
  edu.echovault.recovery.NotificationRecoveryCommand \
  --table "$RECOVERY_TABLE" --profile echovault --region us-east-2 \
  --start-after '<reported-nextStartAfter-UUID>' \
  --max-pages 5 --page-size 25 --max-candidates 10

# After reviewing discovery and explicitly authorizing ONE selected retry:
java -cp backend/target/echovault-backend.jar \
  edu.echovault.recovery.NotificationRecoveryCommand \
  --table "$RECOVERY_TABLE" --queue-url "$RECOVERY_QUEUE_URL" \
  --profile echovault --region us-east-2 \
  --capsule-id '<reviewed-eligible-capsule-UUID>' \
  --execute --confirm RETRY_PUBLICATIONS
```

Without `--capsule-id`, confirmed execute mode processes only the bounded discovered set.
Do not use that mode until every affected ID/scope has been reviewed. Default report-only
mode never constructs an SQS client. The operator principal needs exact-table Scan/GetItem
for discovery, exact-table UpdateItem and exact-queue SendMessage for execution. Use separate
read-only operator credentials where appropriate. CLI access is authenticated operator access,
not a new public API; no permissions are granted by this implementation. Do not broaden the
application roles or automatically install an operator policy. Operator UpdateItem permissions
are powerful; use only the reviewed command and reviewed synthetic candidates.

`PUBLICATION_CONFIRMED` means the existing publisher obtained SQS acceptance and conditional
flag marking was acknowledged or strongly reconciled. It does **not** establish notification
consumption, notification persistence, UI delivery or exactly-once publication. Output explicitly
marks consumption `NOT_CHECKED`. Independently verify the deterministic notification key with
a strong message-free notification-table projection and authorized notification API, and correlate
consumer logs. Do not use the flag or approximate queue counts as the sole delivery evidence.

## Failure outcomes and protections

| Failure window                              | State / action                                                                                         |
| ------------------------------------------- | ------------------------------------------------------------------------------------------------------ |
| Strong read unavailable                     | Explicit failure, never interpreted as missing or eligible                                             |
| Malformed record/time or non-UNLOCKED state | No send, transition or confirmation update                                                             |
| SQS definite rejection                      | Original UNLOCKED/false remains recoverable; report dependency failure                                 |
| SQS timeout/ambiguous acceptance            | Do not claim acceptance or blindly repeat; preserve identity and inspect before reviewed retry         |
| Send accepted, confirmation unresolved      | Existing bounded strong reconciliation; false/unknown remains unconfirmed                              |
| Concurrent confirmation already true        | Existing exact-snapshot reconciliation can confirm true without resetting it                           |
| Publication true at re-read                 | Skip send; never reset the flag or original unlockedAt                                                 |
| Consumer failure after acceptance           | Existing SQS partial batch failures preserve retries; producer recovery is not a consumer redrive tool |

Confirmation changes only `notificationPublished` to true against the original UNLOCKED
snapshot, actual time and immutable metadata. No path sets a true flag false, changes the
original schedule/actual time, or fetches private capsule contents. Concurrent operators may
both send before confirmation; the exact deterministic consumer key and conditional PutItem
prevent duplicate persisted notifications. SQS remains at-least-once; no atomic DynamoDB/SQS
transaction or exactly-once producer publication is claimed.

Existing publication failures have fixed categories; new consumer diagnostics add validated
capsule/event IDs only after strict event parsing, stage/category, timestamp, sanitized request
and SQS IDs, and RETRY_PENDING. Invalid events log no unvalidated capsule data. Raw bodies,
titles, records, SDK messages and credentials are excluded. Unlock diagnostics add timestamp
and deterministic event identity for publication failures. Diagnostic failures now preserve
both successful workflow results and original publication failures; they cannot remove a
consumer partial batch failure. This intentionally supersedes the older logger-required
handler tests; invalid input is still rejected before workflow initialization.

## Consumer DLQ inspection and replay — plan only

Current template: standard SSE source queue, 120s visibility, four-day retention,
maxReceiveCount three, redrive to the SSE DLQ with 14-day retention. Consumer timeout is
20s, batch size one, and ReportBatchItemFailures is enabled. Invalid JSON/schema and storage
failures both return the affected SQS message ID as a partial batch failure. Duplicates are
acknowledged successfully. No semantics were changed merely to manufacture a DLQ test.

A consumer DLQ cannot recover an event never accepted by SQS. Investigate true publication
with missing notification through consumer retries/DLQ, rather than resetting the producer flag.

For a separately approved test batch coordinated with Briggs:

1. Confirm stack/resources, mapping Enabled and source/DLQ baseline. Agree on a quiet bounded
   window; keep the consumer, IAM and tables unchanged. Secure local evidence with `umask 077`.
2. Send exactly one tagged, deliberately invalid event (for example only schemaVersion and
   a unique verificationMarker). Record its SQS MessageId. Strict parsing rejects it without
   any notification write. Do not create a capsule or send a second copy on uncertain acceptance.
3. Observe at most ten minutes, up to 40 read-only polls 15 seconds apart. Correlate its
   consumer request/message IDs and partial failures, source redrive policy and DLQ routing.
   Stop unverified on timeout; do not change visibility/IAM or disable the shared consumer.
4. Inspect at most one DLQ message at a time into a private local file (never print raw bodies).
   Record its original marker, receive count and receipt handle privately. If it is unrelated,
   restore its visibility promptly and stop; do not delete, copy or redrive unrelated messages.
5. Unchanged poison is not successful recovery. Preserve/quarantine the invalid test event.
   For a corrected replay, separately approve one valid nine-field event reconstructed only
   from a reviewed, strongly read UNLOCKED synthetic capsule and original event ID/times.
   For a genuine transient failure with an already valid event, first verify the dependency
   is healthy and review that exact event before a single resend to the source queue.
6. Verify actual consumption and the strong deterministic notification key. If the key already
   exists, verify its full original record/createdAt is unchanged: this proves idempotent replay,
   not recovery of a previously missing notification. A valid failed event whose notification
   was missing needs separate before/after evidence to claim restored delivery.
7. Delete only the reviewed DLQ test message using its current receipt handle after confirmed
   successful processing and explicit cleanup approval. Preserve evidence before deletion.
   On uncertain send/consumption, stop and inspect; never blindly resend or purge the queue.

Single-message command shapes, with reviewed values only (not executed):

```bash
aws sqs receive-message --queue-url "$RECOVERY_DLQ_URL" \
  --max-number-of-messages 1 --wait-time-seconds 1 --visibility-timeout 60 \
  --message-system-attribute-names All --profile echovault --region us-east-2 \
  > "$RECOVERY_PRIVATE_DLQ_FILE"

# Only after private validation/correction and separate replay approval:
aws sqs send-message --queue-url "$RECOVERY_QUEUE_URL" \
  --message-body "file://$RECOVERY_REVIEWED_EVENT_FILE" \
  --profile echovault --region us-east-2

# Only after verified delivery and separately approved deletion of the selected test message:
aws sqs delete-message --queue-url "$RECOVERY_DLQ_URL" \
  --receipt-handle "$RECOVERY_SELECTED_RECEIPT_HANDLE" \
  --profile echovault --region us-east-2
```

Do not bulk `start-message-move-task` on the shared DLQ: it cannot select only this test.
Replay never mutates an existing capsule or uses private capsule message text. No actual
retry exhaustion, DLQ receive, replay, service-failure injection or cleanup occurred here;
#77 remains outstanding. For producer recovery, first use report-only discovery. If no genuine
eligible synthetic failure exists, stop; do not reset true flags or alter live records to create one.

## Batch 1 verification, review traceability and acceptance

Baseline: clean main at `a0ead1d332349eb502bbe204d1ec63cba0bb278d`, merged Sprint 3 PR #95.
Fetched origin matched this baseline; new local branch `feat/sprint-4-backend` preserves the
full Sprint 3 history. Baseline `mvn clean verify`: 872 tests, zero failures/errors/skips.
Final `mvn clean verify`: **919 tests, zero failures/errors/skips, BUILD SUCCESS**.
The five new test classes add 46 cases, and the existing publication logging suite adds one;
older logger-required expectations were updated to the required best-effort semantics.
SAM lint and `git diff --check` passed; new files were separately checked for whitespace
and documentation links. All six Lambda handlers, operator command/credential bridge,
production composition and DynamoDB/SQS/Scheduler clients are present in the rebuilt JAR.
The packaged operator `--help` path also ran locally without AWS access.

Local JAR: **18,450,367 bytes**, SHA-256
`36f995acd3d6116c8213e22b8fc106ed6675f555e6d755ab7a9f2b3e34b386e4`.
This is a new local build, not the deployed Sprint 3 artifact. Nothing was deployed.
Existing SLF4J NOP-binding, Mockito future agent and shaded META-INF overlap warnings remain;
there were no compilation/test failures in the final run. Frontend/shared event contracts
are unchanged, so frontend suites were not rerun for Batch 1.

Existing coverage reused: UnlockServiceTest (UTC/early/invalid/concurrent transitions),
UnlockPublicationTest (failed/uncertain send, confirmation ambiguity and retained false state),
UnlockRepositoryTest and PublicationConfirmationTest (strong projections/exact conditional
updates), SqsUnlockEventPublisherTest (dependency categorization), ProducerConsumerIntegrationTest
(exact serialization, recovery duplicate and self-addressed events), NotificationServiceTest,
NotificationSqsHandlerTest and DynamoDbNotificationRepositoryTest (conditional dedupe,
storage failures and partial batch retries).

New coverage: PublicationRecoveryTest (read-only eligibility, no unlock on retry, malformed/
changed state, repeat/ambiguous/concurrent confirmation), NotificationRecoveryCommandTest
(bounded/empty-page discovery, dry run, explicit confirmation, service failures, cursor,
sanitization and separate consumption status), RecoverySdkIntegrationTest (real adapters over
mocked AWS responses, ambiguous send followed by retry and flag-only confirmation),
OperatorCredentialsTest (synthetic exported credentials), NotificationFailureDiagnosticTest
and additional publication logger-failure verification. No credentials are needed for tests.

| Issue    | Acceptance assessment                                                                                                         |
| -------- | ----------------------------------------------------------------------------------------------------------------------------- |
| #6 / #72 | Existing satisfied duplicate-prevention criteria; Sprint 3 live duplicate evidence retained, no new duplicate implementation  |
| #75      | Existing satisfied repeated/concurrent unit tests plus retained live duplicate evidence                                       |
| #76      | Existing dependency-failure tests plus new recovery failure/integration coverage satisfy mocked scope                         |
| #73      | Newly implemented durable detection and bounded operator retry; offline tests pass, live operator recovery pending            |
| #74      | Missing consumer diagnostics added; creation/storage/unlock/publication diagnostics reused; logger failures preserve outcomes |
| #78      | Detection, retry, producer/consumer separation and bounded DLQ procedures documented here; operational validation pending     |
| #77      | Outstanding: live exhaustion, inspection and successful corrected/transient replay not executed                               |
| #90      | Local recovery capability implemented/tested; overall live recovery/DLQ acceptance remains partial, do not mark complete      |

Teammate review: [Sprint 3 PR #95](https://github.com/adrian0427/EchoVault/pull/95) is merged.
The owner reports Briggs reviewed authorization, privacy, conditional unlocks, deterministic
events, duplicates, scoped IAM and recovery limitations positively, with two follow-ups:
correct the top-level SAM description and add automated PR checks. GitHub’s inspected formal
review list contains only a bot COMMENTED quota notice; inspected PR comments contain no
Briggs approval. This is a reported positive teammate review, not a verified formal GitHub
APPROVED review. Neither a merge nor the bot comment is teammate approval. Obtain a linked
Briggs review/approval of the eventual Sprint 4 PR; preserve this PR #95 reference in its body.

The top-level SAM Description now describes recipient-authorized API access, EventBridge
unlocking, DynamoDB persistence and SQS notifications. This corrects Briggs’s review finding;
no logical ID, IAM policy, resource configuration, parameter, CIDR or API contract changed.

No tracked GitHub Actions workflows exist in the fetched main/current branch. Local tests
are not attached PR checks. Current #79–#85 remain open and belong to the dedicated CI batch:

| Task | Required CI evidence / current gap                                                                            |
| ---- | ------------------------------------------------------------------------------------------------------------- |
| #79  | PR-open/update workflow `.github/workflows/ci.yml`; absent                                                    |
| #80  | Java/Maven build and JUnit, fail workflow on test errors; local only                                          |
| #81  | Node dependency install, Vitest and React production build; no workflow                                       |
| #82  | Backend JAR packaging verified in CI; only local packaging verified                                           |
| #83  | Upload downloadable backend JAR and frontend dist artifacts; absent                                           |
| #84  | Actual PR-triggered success and deliberate failing-test detection; absent                                     |
| #85  | README instructions for backend/frontend builds/tests and retrieving CI artifacts; CI retrieval still missing |

No workflow is implemented in this recovery batch. Eventual Sprint 4 PR description should
reference #6/#90/#72–#78, acknowledge the PR #95 Description finding, link this verification,
report local test totals and clearly retain #77/live recovery/CI limitations. Do not use a
closing keyword for unfinished #90/#77 or claim formal approval/checks that do not exist.

Suggested eventual PR title: `feat(recovery): add bounded notification publication recovery (#90)`.

Suggested PR summary (expand with subsequent approved batches before opening):

> Sprint 4 Batch 1, refs #6/#90/#72–#78. Add report-only bounded discovery and explicitly
> confirmed UNLOCKED-only publication retry, reusing deterministic events and conditional
> confirmation/deduplication. Add sanitized consumer diagnostics and best-effort unlock
> logging. Correct the top-level SAM Description following Briggs’s reported review of
> [Sprint 3 PR #95](https://github.com/adrian0427/EchoVault/pull/95). No resource/IAM/network
> configuration changes. Baseline 872 and final 919 backend tests passed; SAM lint and
> packaging checks passed. Live producer recovery and DLQ exhaustion/replay remain unverified;
> #90/#77 are not complete. CI tasks #79–#85 are deferred, and local tests are not PR checks.
> Please review and formally approve the final scope; reported positive feedback and merged
> PR #95 do not establish a formal GitHub approval. See this recovery guide for procedures,
> acceptance mapping and limits. No new live AWS evidence is claimed.
