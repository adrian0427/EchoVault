# Sprint 4 live verification — deployment, recovery and DLQ (Batch 4B/4C)

Prepared December 18, 2026 Pacific (December 19 UTC); all timestamps below are UTC.
This records the first live AWS verification of the Sprint 4 recovery/diagnostics code after
deploying it to `echovault-dev`. It does **not** supersede historical evidence:
[Sprint 3 live verification](sprint-3-verification.md) retains the two natural scheduled
lifecycles, controlled duplicate Unlock/SQS tests, recipient isolation and Briggs's independent
browser verification; [failure recovery](failure-recovery.md) retains the Batch 1 design and
mocked-dependency test coverage; [CI verification](ci-verification.md) retains the hosted
GitHub Actions evidence and intentional-failure detection.

## Evidence classifications used here

To avoid overstating results, each result is one of:

- **Mocked dependency-failure test** — offline JUnit with a stubbed SDK (Batch 1, not live).
- **Natural live Sprint 3 unlocking** — scheduled EventBridge unlock, historical (commit `99fd949`).
- **Sprint 4 recovery from a constructed durable state** — this batch; a synthetic fixture was
  deliberately placed in `UNLOCKED` / `notificationPublished=false`, not a naturally failed publish.
- **Actual DLQ processing failure** — not executed this batch (see §H).
- **DLQ inspection vs replay** — inspection only is in scope; no replay was performed.

**No genuine live AWS outage occurred or is claimed.** The recovery fixture demonstrates that
the operator command recovers a record already in a recoverable state; it does not prove recovery
from a real SQS/DynamoDB service failure.

## A. Deployment preflight — PASSED

- STS: account `626537716888`, region `us-east-2`, role `AccountFullAccessRole`.
- Working tree clean at `6ccd6d6`; backend/infra byte-identical to merged Sprint 4 `df8a519`.
- Change set `samcli-deploy1797639347/c7c5b0b4-9852-4735-a369-6c16207676f9`:
  `CREATE_COMPLETE` / `AVAILABLE`, 9 Modify, 0 Add, 0 Remove, all Replacement=False,
  exact reviewed parameters (four approved source CIDRs unchanged; values not recorded here).
- Deployed stack unchanged since Batch 4A (`UPDATE_COMPLETE` @ `2026-12-18T01:57:14Z`).
- Local JAR **18,450,367 bytes**, SHA-256
  `27e2b44cf6e8acf9d7b5bfe9b48a87f2d073e7c582db9b5540b2276fe09df220`.
- Uploaded S3 object `echovault-dev/c8ca2ff4b0686f289e9b6855750f0346` was downloaded and hashed
  independently: identical bytes and SHA-256 (multipart ETag `-3` was not relied upon).
- Change-set processed template: corrected top-level Description, 33 resources, all stateful
  resources and the consumer role byte-identical to deployed, all six Lambdas pointing to the
  verified S3 key.

## B. Executed deployment — PASSED

Executed only the approved change set, then waited for completion.

- Change set: now `EXECUTE_COMPLETE`.
- Stack: `UPDATE_COMPLETE`, updated `2026-12-19T00:24:29Z`.
- Stack events: only the six Lambda functions showed `UPDATE_IN_PROGRESS` → `UPDATE_COMPLETE`;
  no failures, no rollback, no replacements. IAM roles and the API resolved to no actual change
  and emitted no resource events.

## C. Post-deployment verification — PARTIAL (one check IP-blocked, not a defect)

- All six Lambdas Active/Successful, Java 21, 512 MB; timeouts unchanged (Create 25s, List 20s,
  Detail 15s, Unlock 30s, ListNotifications 20s, Notification 20s).
- **All six CodeSha256 = `J+K0TPborPnXtb/ptIqH8tBz58WC25tVQLInb+Cd8iA=`, CodeSize 18,450,367**,
  which equals the base64 SHA-256 of the local Sprint 4 JAR. This replaced the Sprint 3 artifact
  (`cDGmG+yIrWfCVinlUdrQa26FFDBjkknmzD3uYv9bzBg=`, 18,435,469 bytes).
- Capsule table + `recipientId-index` GSI ACTIVE; notifications table ACTIVE; scheduler group
  ACTIVE. Both SQS queues preserved: main visibility 120s, redrive maxReceiveCount 3 to the DLQ;
  DLQ retention 14 days. Both queues 0 messages / 0 in-flight.
- Notification event source mapping Enabled, BatchSize 1, ReportBatchItemFailures.
- Consumer IAM unchanged (exact queue/table/log-group scope, no managed policies).
- API `rlg90380r7`, stage `dev`, deployment **`eu7n7w` unchanged** — correct, because the API
  configuration itself did not change, so no new deployment snapshot was created. Regional IPv4
  retained, throttle burst 10 / rate 5 unchanged, CORS unchanged.
- API resource policy: Allow + explicit Deny, each over the same four approved source-IP entries
  (preserved exactly; values not disclosed).
- **Live API GET/OPTIONS from this workbench returned HTTP 403**, served by the template's
  `DEFAULT_4XX` gateway response (`{"code":"GATEWAY_REQUEST_ERROR",...}`). This is the resource
  policy correctly denying an egress IP outside the approved allowlist, not a deployment fault.
  Behavioral API verification (recipient isolation over HTTP) requires an approved network, as in
  Sprint 3. The allowlist was not modified. Historical recipient records remain stored and were
  not dumped.

## D. Synthetic recovery fixture — PASSED

One unique synthetic capsule was created to construct a recoverable durable state. These are
fixture values, not evidence of an actual scheduled unlock.

| Attribute              | Value                                      |
| ---------------------- | ------------------------------------------ |
| capsuleId              | `bb93564c-3428-4042-8a66-9cd982f50d7f`     |
| senderId / recipientId | user1 / user2                              |
| title                  | `ev-recovery-0595f1f5`                     |
| message                | synthetic placeholder (no private content) |
| status                 | `UNLOCKED`                                 |
| notificationPublished  | `false`                                    |
| createdAt              | `2026-12-18T10:00:00.000000000Z`           |
| unlockDateTime         | `2026-12-18T10:05:00.000000000Z`           |
| unlockedAt             | `2026-12-18T10:05:12.345678901Z`           |

Timestamps use the implementation's 9-digit-nanosecond instant format and satisfy the service's
validation (`createdAt ≤ unlockDateTime ≤ unlockedAt ≤ now`). Both the capsuleId and the
deterministic notification key `capsule-unlocked:bb93564c-...` were strong-read as **absent**
first. The record was created with a conditional `PutItem` (`attribute_not_exists(capsuleId)`),
then reconciled by a strong read (all ten attributes present). No existing capsule was modified
and no existing `notificationPublished` flag was reset.

## E. Report-only discovery — PARTIAL (latent empty-start-key defect found)

The default report-only run failed safely:

```
{"event":"recovery_discovery_failed","category":"DISCOVERY_UNCONFIRMED"}
```

Root cause (diagnosed by reproducing the exact scan): on the first page the command sends
`exclusiveStartKey({})` (an empty map). DynamoDB rejects an explicit empty starting key
(`The provided starting key is invalid`, HTTP 400) — the same SDK serialization behavior that was
previously fixed in the recipient listing query by omitting the key on the first page. The
`NotificationRecoveryCommand` discovery loop always passes the cursor, so the default first-page
scan cannot run against live DynamoDB. The command fails closed (no publish/mutation), which is
the correct safety behavior, but default discovery is currently non-functional live. This was not
caught earlier because the unit tests mock the SDK and do not exercise empty-key serialization.
**This is a real defect in merged Sprint 4 code; it was not fixed in this batch** (no
unauthorized rebuild near the deadline).

Supplying a non-empty cursor avoids the empty-key path. With `--start-after` set to a UUID that
sorts before the fixture, discovery succeeded:

```
{"event":"recovery_discovery","mode":"REPORT_ONLY","pages":1,"candidates":1,"truncated":false}
{"event":"recovery_candidate","capsuleId":"bb93564c-...","outcome":"ELIGIBLE","consumption":"NOT_CHECKED"}
```

A direct consistent Scan confirmed exactly one eligible record (the fixture) out of nine scanned.
The fixture and notification key were strong-read as unchanged after discovery, confirming
report-only mode performs no mutation and constructs no SQS client.

## F. Targeted recovery execution — PASSED (storage + consumption); API delivery check NOT EXECUTED

`--capsule-id` bypasses the scan. Execute-mode output:

```
{"event":"recovery_discovery","mode":"EXECUTE","pages":0,"candidates":1,"truncated":false}
{"event":"recovery_candidate","capsuleId":"bb93564c-...","outcome":"PUBLICATION_CONFIRMED","consumption":"NOT_CHECKED"}
```

Strong read after recovery:

- status remains **UNLOCKED** (recovery has no path to the unlock mutation — no state transition).
- `notificationPublished` → **true** after confirmed SQS acceptance.
- `unlockedAt`, `unlockDateTime`, `createdAt`, sender/recipient and title **unchanged**.

Consumer processing and persistence (strong read of the notifications table):

- Exactly **one** record keyed `recipientId=user2`, `notificationId=capsule-unlocked:bb93564c-...`.
- Deterministic event identity reused; correct recipient (user2).
- Notification metadata matches the authoritative fixture (capsuleId, senderId, title,
  unlockDateTime, unlockedAt); `createdAt` is the notification's own persistence time.
- Message is the generic `"Your time capsule is ready to open."` — the synthetic private capsule
  message is **not** included.
- One consumer invocation (`REPORT RequestId f396d52b-...`, 9057 ms, no error).

The notification **API** check (user2 sees it, user1 does not) could not be exercised: the API
returns 403 to this egress IP by the allowlist. Storage-level isolation was confirmed instead:
the key exists for user2 and is **absent** for user1. Publication confirmation and consumption
were verified separately, as required.

## G. Repeated recovery (idempotency) — PASSED

Re-running the same targeted recovery returned **`ALREADY_PUBLISHED`**; republishing was skipped.
After the repeat: status still UNLOCKED, `notificationPublished` still true, `unlockedAt`
unchanged, the notification `createdAt` identical, and still exactly one record. No duplicate
notification, no flag reset. Live idempotency of recovery is demonstrated without resetting any
published state.

## H. Controlled DLQ verification — NOT EXECUTED (pending Briggs coordination)

Technical preflight passed: main queue 0/0, DLQ 0/0, visibility 120s, maxReceiveCount 3, consumer
mapping Enabled. The strict consumer treats a malformed event as a retryable processing failure
(partial-batch failure), so after three receives it would route to the DLQ.

The send was **not performed**. The procedure requires confirming Briggs is not running
overlapping AWS tests on the shared environment, and that coordination could not be confirmed from
this session. Per the batch instruction, this phase stops before the SQS send and remains pending.
No message was sent. The reviewed single-message procedure is documented in
[failure recovery](failure-recovery.md); when authorized and coordinated, send exactly one uniquely
tagged invalid event, observe redrive to the DLQ with bounded polling (~up to 10 min, allowing for
3 × up-to-120s visibility), inspect one DLQ message privately, and leave it in the DLQ
(inspection only; no replay, no deletion without separate approval).

## I. Operational privacy and diagnostics — PASSED

- One notification-consumer invocation in the window, no ERROR/Exception/timeout line.
- The synthetic private message string was absent from all six project log groups in the bounded
  window (not a universal privacy guarantee).
- No unexpected Lambda failures or timeouts; the consumer stayed within its 20-second budget.
- Recovery publication outcomes came from the operator command's own sanitized JSON output
  (it runs locally, not in Lambda), which never prints raw records, SDK text or credentials.
- Results are qualified by bounded polling, approximate queue depths and log-ingestion timing.

## Story/task acceptance mapping

Recommendations only; no issue was closed.

| Issue                                   | Live evidence this batch                                                                                                                                                              | Assessment                                               |
| --------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------- |
| #6 Duplicate prevention                 | Repeat recovery produced no duplicate notification; conditional PutItem dedupe holds live                                                                                             | Satisfied (with Sprint 3 duplicate evidence)             |
| #72 Idempotent processing               | `ALREADY_PUBLISHED` on repeat; single record, unchanged `createdAt`                                                                                                                   | Satisfied                                                |
| #73 Missing-publication detection/retry | Default-scan discovery fixed (Batch 4D) and committed; Batch 4E showed positive default-scan detection, targeted recovery to PUBLICATION_CONFIRMED, and ALREADY_PUBLISHED idempotency | **Satisfied** (detection + retry)                        |
| #74 Structured logging                  | Sanitized recovery JSON output; consumer clean; no private content in logs                                                                                                            | Satisfied for observed paths                             |
| #75 Duplicate tests                     | Reuses existing automated suites; live repeat complements them                                                                                                                        | Satisfied                                                |
| #76 Mocked DynamoDB/SQS failures        | Unchanged; existing suites                                                                                                                                                            | Satisfied                                                |
| #77 DLQ exhaustion/recovery             | Live (Batch 4I): one synthetic malformed event rejected 3× then redriven to the DLQ; DLQ message inspected and cleaned up; no notification/capsule side effects                       | **Satisfied** (inspection scope)                         |
| #78 Recovery documentation              | This record + runbook/failure-recovery updates                                                                                                                                        | Mostly complete; DLQ live evidence pending               |
| #79–#85 CI                              | Unchanged; hosted-verified in `ci-verification.md`                                                                                                                                    | Ready for reviewed closure                               |
| #90 Failure recovery (story)            | Live recovery from a constructed durable state end to end (4B/4E); discovery fixed (4D); live DLQ retry-exhaustion + inspection (4I)                                                  | **Substantially satisfied** — recommend reviewed closure |

## Batch 4D — recovery discovery hotfix and regression verification

The §E defect was corrected with a minimal, operator-only change. Historical §E results above are
unchanged: the original default discovery genuinely failed, and that record stands.

### Original defect and root cause

`NotificationRecoveryCommand` discovery always called `.exclusiveStartKey(cursor)` on its first
Scan, where `cursor` was an explicit empty map. DynamoDB rejects a request that serializes
`"ExclusiveStartKey":{}` with `The provided starting key is invalid` (HTTP 400). Unit tests used
a mocked `DynamoDbClient`, so the empty-map serialization was never exercised. The recipient
listing query (`DynamoDbCapsuleRepository.findMetadataByRecipient`) had already solved the same
problem by omitting the key on the first page.

### Minimal implementation correction

The discovery loop now builds the `ScanRequest.Builder` and sets `exclusiveStartKey` only when the
cursor is non-empty, mirroring the listing pattern:

```java
var request = ScanRequest.builder()...limit(...);
if (!cursor.isEmpty()) request.exclusiveStartKey(cursor);
var page = dynamo.scan(request.build());
```

No other code changed. CLI arguments, `--start-after`, pagination, candidate/page limits,
truncation reporting, report-only non-mutation, targeted recovery, error classifications and
privacy guarantees are all preserved. No IAM, infrastructure, SDK version or unrelated code was
touched.

### Regression tests (new `NotificationRecoveryScanKeyTest`, 7 cases)

1. Default discovery omits the initial exclusive start key (`hasExclusiveStartKey()==false`).
2. `--start-after` supplies the expected non-empty key.
3. A subsequent page uses the previous response's continuation key.
4. An empty continuation key terminates pagination (`"truncated":false`, one page).
5. Report-only discovery calls only `scan` and never `recoverPublication`.
6. A serialization-level test marshals the first-page request and asserts the JSON body contains
   no `ExclusiveStartKey` (not just a mocked successful Scan).
7. A guard test asserting the original defective shape (explicit empty map) does serialize
   `"ExclusiveStartKey":{}`, keeping the regression contract honest.

Demonstrated against the pre-fix code, three of these tests fail (presence-level, serialization-level,
and the second-page test's first-page assertion); the marshalled defective body was
`{"TableName":"capsules-dev","Limit":10,"ExclusiveStartKey":{},...}`. With the fix, all seven pass.

### Test and build results (Batch 4D)

- Backend: `mvn --batch-mode --no-transfer-progress clean verify` →
  **926 tests, 0 failures, 0 errors, 0 skipped, BUILD SUCCESS** (919 baseline + 7 new).
- Frontend (unchanged implementation): `npm ci`, `npm run test:run` → **51 passed (5 files)**,
  `npm run lint` clean, `npm run build` succeeded.

### Corrected artifact provenance

- Source commit `6ccd6d6` with the uncommitted fix + new test in the working tree.
- Build command: `mvn --batch-mode --no-transfer-progress clean verify`.
- Java 21.0.2, Maven 3.9.15.
- `backend/target/echovault-backend.jar`, **18,450,396 bytes**.
- SHA-256 (hex) `bd291e755625645e57c4a4ecce8eb2cbc4fe618394905fab73bdf089d19daec3`.
- SHA-256 (base64) `vSkedVYlZF5XxKTszo6yy8T+YYOUkF+rc73widGdrsM=`.

This corrected artifact is **distinct** from the currently deployed Sprint 4 artifact
(18,450,367 bytes, `J+K0TP...` / `27e2b44c...`). The only differing runtime classes are
`edu/echovault/recovery/NotificationRecoveryCommand*`; the new test class is not packaged.

### Runtime impact and deployment necessity

The fix is confined to `NotificationRecoveryCommand`, an operator-side CLI invoked via `main()`.
No Lambda handler references the `recovery` package, so **no deployed Lambda runtime behavior
changes**. Operators must run recovery from a JAR built from the corrected source, not from the
deployed artifact. **Redeployment is not required for correctness.** A redeploy would only re-sync
the deployed JAR bytes with the final source commit for provenance tidiness, at the cost of an AWS
write and new code hashes on all six functions. No change set was prepared in this batch; the
corrected source is not yet committed. Recommendation: commit the fix first; prepare/deploy a
change set only if final-release byte provenance is desired, as a separately authorized step.

### Live read-only discovery (corrected artifact) — PASSED

Account `626537716888`, stack `UPDATE_COMPLETE`. Report-only mode constructs no SQS client and
performs no mutation.

- Default discovery (no `--start-after`):
  `{"event":"recovery_discovery","mode":"REPORT_ONLY","pages":1,"candidates":0,"truncated":false}`
  — no `DISCOVERY_UNCONFIRMED`, Scan succeeded. `candidates:0` is accurate: the Batch 4B fixture
  is already published, so it is correctly no longer an UNLOCKED/false candidate. An empty
  successful discovery does **not** prove positive candidate detection.
- `--start-after` path: Scan succeeded, 0 eligible candidates (same reason).
- `--capsule-id` report-only: reported the fixture as `ALREADY_PUBLISHED` (no execute, no mutation).
- The Batch 4B fixture remains `UNLOCKED` / `notificationPublished=true` — it was **not** reset.

Positive eligibility detection by the default scan was previously shown in Batch 4B via
`--start-after`; re-demonstrating it now would require a fresh UNLOCKED/false fixture, which is
deferred to a possible Batch 4E and was not created in this batch.

### Updated acceptance for #73 and #90

- **#73 (missing-publication detection/retry):** the operator discovery/retry path is functional
  live in all modes. Batch 4E showed positive default-scan detection of a fresh UNLOCKED/false
  fixture as ELIGIBLE, targeted recovery to `PUBLICATION_CONFIRMED` with one persisted notification,
  and `ALREADY_PUBLISHED` idempotency. Assessment: **satisfied** for detection and retry.
- **#90 (failure recovery):** end-to-end recovery from a constructed durable state (including
  positive discovery) is verified; live DLQ retry-exhaustion and inspection (#77) are now verified
  in Batch 4I. Assessment: **substantially satisfied** — recommend reviewed closure. Remaining
  untested: producer-side recovery of a genuinely failed live publication (vs the constructed
  fixture), and corrected-event DLQ replay (out of scope; inspection was sufficient for #77).

## Batch 4E — positive discovery, recovery, cleanup and release prep

### Hotfix committed and corrected artifact rebuilt

The Batch 4D fix was committed as `fa3a7b4` (source + test only: `NotificationRecoveryCommand.java`
and `NotificationRecoveryScanKeyTest.java`). Rebuilt from committed source:

- Source commit `fa3a7b4`; build `mvn --batch-mode --no-transfer-progress clean verify`; Java
  21.0.2, Maven 3.9.15. **926 tests, 0 failures/errors/skips, BUILD SUCCESS.**
- `backend/target/echovault-backend.jar`, **18,450,396 bytes**, SHA-256 (hex)
  `71f38eeb02885487965315565688e18f119ad38c7c17a0cda80bd2a590f1f553`, base64
  `cfOO6wKIVIeWUxVWVojhjxGa04x8F6DNqAvSpZDx9VM=`.

This base64 hash differs from the Batch 4D build (`vSkedVYlZF5X...`) despite the same source commit
and the same size (18,450,396 bytes). The most likely explanation is non-reproducible JAR/Shade
packaging metadata (embedded build timestamps and zip entry ordering); reproducible builds are not
configured. The extracted archive contents of the two builds were **not** compared byte-for-byte, so
this explanation is not conclusively verified here, and the identical size alone does not establish
identical compiled content. Both builds come from the same committed source (`fa3a7b4`), whose 926
tests pass. No reproducible-build configuration was introduced.

**Artifact distinctions (must remain documented):**

1. **Deployed Lambda artifact:** 18,450,367 bytes, `J+K0TP...` / `27e2b44c...` — unchanged; still
   running on all six functions. It contains the pre-fix discovery code, which Lambda never executes.
2. **Corrected operator CLI artifact:** 18,450,396 bytes, built from `fa3a7b4`. Operators must run
   recovery from this; it is **not** deployed, and no redeployment is required (operator-only change).

### Positive default discovery — PASSED

One fresh synthetic fixture was created (user1→user2, title `ev-recovery-4e-0d0576f8`,
`UNLOCKED`/`notificationPublished=false`, historical 9-nanosecond timestamps, no schedule). Both the
capsuleId and notification key were strong-read absent first; created with conditional `PutItem`.
The Batch 4B fixture was not touched.

Corrected default discovery (no `--start-after`, `--capsule-id` or `--execute`):

```
{"event":"recovery_discovery","mode":"REPORT_ONLY","pages":2,"candidates":1,"truncated":false}
{"event":"recovery_candidate","capsuleId":"0df521e4-...","outcome":"ELIGIBLE","consumption":"NOT_CHECKED"}
```

First-page Scan succeeded; the fixture was discovered **ELIGIBLE**; counts accurate (two pages
exercised the fixed continuation-key path); bounded; fixture unchanged; no notification created; no
SQS published; no unrelated records modified. This is the positive default-scan detection that Batch
4B could only show via `--start-after`.

### Targeted recovery and idempotency (corrected artifact) — PASSED

`--capsule-id 0df521e4-... --execute --confirm RETRY_PUBLICATIONS` → **`PUBLICATION_CONFIRMED`**.
Strong read: status UNLOCKED (no transition), `notificationPublished` true, timestamps/metadata
unchanged. Consumer persisted exactly one notification `capsule-unlocked:0df521e4-...` for user2
(generic message, no private content), absent for user1 (storage-level isolation). Repeat recovery
→ **`ALREADY_PUBLISHED`**, notification `createdAt` unchanged, still one record, no reset.
Publication confirmation, consumer persistence and API delivery remain separate classifications;
API delivery is not claimed (see below).

### DLQ retry-exhaustion (#77) — NOT EXECUTED

Conditionally authorized, but explicit confirmation that Briggs is clear of overlapping AWS tests
was not supplied this batch. Per instruction, marked NOT EXECUTED; no malformed event was sent. The
reviewed single-message procedure remains documented in [failure recovery](failure-recovery.md).

### Live API / CORS (approved network) — NOT EXECUTED

The workbench egress IP remains outside the approved allowlist; `GET /api/capsules` and
`GET /api/notifications` returned HTTP 403 with `{"code":"GATEWAY_REQUEST_ERROR"}` (resource-policy
denial). The allowlist was not modified. HTTP-layer recipient isolation, synthetic-notification
visibility and CORS headers remain pending an approved network. Storage-level isolation
(verified above) is **not** API-level isolation.

### Synthetic fixture cleanup — PASSED

Because approved-network API verification was NOT EXECUTED, no fixture needed retention. Both
fixtures and their notifications were deleted after evidence preservation, using narrowly-scoped
conditional deletes guarded on the synthetic title, recipient and status (so no real record could
match), each reconciled with a strong read:

| Fixture                                           | Notification key                        | Result                                                     |
| ------------------------------------------------- | --------------------------------------- | ---------------------------------------------------------- |
| `bb93564c-3428-4042-8a66-9cd982f50d7f` (Batch 4B) | `capsule-unlocked:bb93564c-...` (user2) | capsule + notification deleted; strong reads return absent |
| `0df521e4-2a82-4d0c-a1e8-5f183e1f712c` (Batch 4E) | `capsule-unlocked:0df521e4-...` (user2) | capsule + notification deleted; strong reads return absent |

Queues were empty (no pending processing) before cleanup. No table scans, batch deletes or
unrelated records. A post-cleanup default discovery returned 0 candidates, confirming a clean state.

### Final regression (Batch 4E)

- Backend `mvn --batch-mode --no-transfer-progress clean verify`: **926 tests, 0 failures, 0 errors,
  0 skipped, BUILD SUCCESS** (built from committed `fa3a7b4`; not re-run after cleanup since no
  source changed).
- Frontend (unmodified): `npm run test:run` **51 passed (5 files)**, `npm run lint` clean,
  `npm run build` succeeded.

## Batch 4H — live API and browser lifecycle acceptance (user-executed)

Batch 4G was skipped: the user returned to an existing approved network, so no allowlist or
infrastructure change was needed. On December 18, 2026 PST the user manually performed live API and
browser verification against deployed `echovault-dev`. The items below are **user-executed live
observations**, not tests run by this agent; the agent independently reconciled the resulting
DynamoDB state by strong read (see §F) and preserved sanitized evidence. Public IPs and unrelated
capsule contents are deliberately excluded.

### Approved-network API observations (user-executed)

Earlier agent-run API attempts from an unapproved network returned HTTP 403 (resource-policy
denial); those results stand and are not reclassified. From the approved network, six requests
between `2026-12-19T01:33:17Z` and `2026-12-19T01:35:05Z` succeeded:

| Request                                    | Result                  |
| ------------------------------------------ | ----------------------- |
| GET /api/capsules (user1)                  | 200, one capsule        |
| GET /api/capsules (user2)                  | 200, seven capsules     |
| GET /api/notifications (user1)             | 200, one notification   |
| GET /api/notifications (user2)             | 200, four notifications |
| OPTIONS /api/capsules (POST preflight)     | 200                     |
| OPTIONS /api/notifications (GET preflight) | 200                     |

Returned capsule IDs did not overlap between identities, and notifications belonged to the
requested recipient — **HTTP-layer listing isolation** (distinct from, and stronger evidence than,
the storage-level isolation the agent verified separately). CORS headers observed:
`Access-Control-Allow-Origin: http://localhost:5173`, `Access-Control-Allow-Headers:
Content-Type,X-Demo-User`, `Access-Control-Allow-Methods: GET,POST,OPTIONS`. GET responses carried
`Cache-Control: no-store` with JSON content. These are demo-identity isolation checks, not
production authentication.

### Browser lifecycle (user-executed) and agent reconciliation

The user created one capsule through the actual frontend (user1→user2, title
`Sprint4-E2E-Final-Verification`, scheduled unlock `2026-12-19T01:45:00Z`), observed it LOCKED
pre-unlock with no exposed message, then observed Demo User 2 open it post-unlock and read the exact
synthetic message, with notification lists switching correctly between identities. This is a
**natural scheduled lifecycle** (EventBridge unlock), not a synthetic recovery simulation.

The agent reconciled the resulting state by strong read (read-only, before cleanup):

- Capsule `df6fa893-70b6-4208-9acd-41e41c48072e`: `UNLOCKED`, `notificationPublished=true`,
  unlockDateTime `2026-12-19T01:45:00Z`, unlockedAt `2026-12-19T01:45:17.250455829Z`.
- Notification `capsule-unlocked:df6fa893-...` for user2: `CAPSULE_UNLOCKED`, sender user1, createdAt
  `2026-12-19T01:45:27.977710977Z`, generic message `Your time capsule is ready to open.`
  (the private capsule message was **not** present in the notification).
- The same notification key was **absent** for user1.
- The capsule's schedule `echovault-df6fa893-...` returned `ResourceNotFoundException`
  (auto-deleted after unlock); queues and DLQ were empty.

Observed single-run timings (not performance guarantees): scheduled→actual unlock ≈ 17.25 s;
actual unlock→notification persistence ≈ 10.73 s; scheduled→notification ≈ 27.98 s.

Not claimed: production-grade authentication; independent pre-unlock detail-API denial for this
capsule; an explicit refresh-based duplicate check.

### Screenshot evidence

The user reports four preserved screenshots on their Mac (approx. 5:43:05, 5:48:51, 5:50:26 and
5:50:37 PM PST) showing the LOCKED pre-unlock view, Demo User 2 opening the capsule, and
per-identity notification lists. These were **not accessible from this workbench** and were not
directly inspected by the agent; they are not committed (raw evidence is kept out of the repo). The
observations are recorded as user-reported and corroborated by the agent's independent strong-read
reconciliation above.

### Historical capsule observation (not modified)

The user2 listing included three older capsules with past unlock timestamps but `PENDING`/`LOCKED`
status (a read-only status query by the agent showed user2 holding, at one point in time, 2 PENDING
/ 1 LOCKED / 4 UNLOCKED). Their provenance is not established; they are likely historical
development fixtures. Recorded as an observation only — **not** a confirmed Sprint 4 regression.
They were not unlocked, retried, deleted or modified.

### Section C fixture cleanup (agent) — PASSED

After reconciliation and evidence preservation, the agent deleted the Section C capsule and its
notification using narrowly-scoped conditional deletes guarded on title, sender, recipient, exact
synthetic message and `UNLOCKED` status; both reconciled to absent by strong read. No pending
processing or active schedule remained. No unrelated records, queues or schedules were touched.

## Batch 4I — live DLQ retry-exhaustion (#77) — PASSED

### Coordination

Briggs confirmed he had not run independent AWS integration tests and that Sprint 4 AWS verification
could proceed without overlap; he is documenting verified results in issue #58 and will open his
own documentation PR later. The user authorized a controlled single-message DLQ test.

### Preflight and baseline

Account `626537716888`, stack `UPDATE_COMPLETE` (unchanged), all six Lambda hashes `J+K0TP...`.
Source queue visibility 120 s, redrive to the intended DLQ with `maxReceiveCount=3`; DLQ retention
14 days; mapping Enabled, batch size 1, `ReportBatchItemFailures`; consumer IAM and the 4+4 CIDR
allowlist unchanged. Four bounded observations (10 s apart) showed both queues at 0 visible / 0
in-flight / 0 delayed — a quiet baseline with no apparent active workload.

### Synthetic malformed event (sanitized)

One event was sent: a JSON object with only `schemaVersion` and a unique synthetic
`verificationMarker` (a `dlq-probe-<uuid>` correlation marker). The deployed strict parser
(`NotificationEventParser`, `FAIL_ON_UNKNOWN_PROPERTIES` + missing required fields) rejects it; this
was confirmed locally against the real parser before sending. The event has no `capsuleId`, so it
cannot match any capsule or produce a valid notification, and it contains no real user content. The
marker UUID was strong-read absent as a capsule and as a `capsule-unlocked:<uuid>` notification for
both recipients before sending.

### Execution and observed retry/redrive

Sent exactly one message (send `2026-12-19T02:03:16.817Z`). Consumer logs show **exactly three**
rejections of that SQS MessageId, each `category: INVALID_EVENT`, `outcome: RETRY_PENDING`, with
distinct Lambda request IDs, at `02:03:20Z`, `02:05:20Z`, `02:07:17Z` (≈120 s apart — the
visibility-timeout retry cadence); three consumer invocations total. No `capsuleId`/`eventId`
appeared in the diagnostics (the event never parsed), so the sanitized failure log carried only the
SQS MessageId. After the third attempt the message was redriven to the DLQ, observed there at
≈`02:09:23Z` (≈6.1 min after send), while the source queue returned to 0/0. Three source-queue
processing attempts followed by redrive are consistent with `maxReceiveCount=3`; the retry count is
backed by the three log entries and three request IDs, not inferred from approximate depths.

### DLQ inspection, integrity and cleanup

A single bounded DLQ receive confirmed the message was our exact synthetic event: MessageId
`7e268556-...`, body matching the synthetic marker and the exact malformed shape. Its DLQ-side
`ApproximateReceiveCount` was 4 (distinct from the three source-queue processing attempts; it
includes this inspection read). No notification was persisted for the marker UUID (both recipients
absent) and no capsule was created — storage integrity preserved. The verified synthetic message was
deleted with its current receipt handle (handle kept private, not committed); no other message was
received, deleted, or redriven, and neither queue was purged. Three post-cleanup observations showed
both queues back to 0/0.

This exercised actual consumer validation failure, the configured `ReportBatchItemFailures` retry
path, `maxReceiveCount=3` redrive, and DLQ inspectability. It is a controlled synthetic
rejection — **not** a genuine AWS service outage, and not a producer-side recovery test (the DLQ
cannot recover an event that was never a valid publication). No malformed message was resent, and no
corrected-event replay was performed or claimed.

## Remaining cleanup and limitations

- **§E defect: FIXED (Batch 4D) and committed (`fa3a7b4`, Batch 4E).** Default discovery runs live
  and detects a positive candidate. The corrected operator JAR is not deployed; redeployment is not
  required for correctness (operator-only change).
- **All synthetic records are cleaned up** (Batch 4B/4E fixtures, the Batch 4H/Section C capsule,
  and the Batch 4I DLQ test message). No agent-created synthetic records remain; both queues are at
  the quiet baseline.
- **DLQ test (#77): DONE (Batch 4I)** — one synthetic malformed event rejected three times and
  redriven to the DLQ, inspected, and cleaned up, with no notification/capsule side effects.
  Remaining out-of-scope: corrected-event replay and producer-side recovery of a genuinely failed
  live publication.
- **Approved-network API / CORS / browser lifecycle: DONE (user-executed, Batch 4H)** — HTTP 200
  listing isolation, CORS headers, and a full natural LOCKED→UNLOCKED browser lifecycle, reconciled
  by agent strong reads. Earlier unapproved-network 403 denials remain accurately recorded.
- Private evidence (fixture IDs, stored items, command output, logs) is retained under
  `/tmp/echovault-s4-4bc/` with `umask 077`; it is not committed. User screenshots remain on the
  user's Mac and are not committed.
- No genuine AWS outage occurred; all failure/recovery evidence is from constructed synthetic state,
  mocked tests, or natural scheduled lifecycle.
