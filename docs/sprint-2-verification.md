# Sprint 2 verification: scheduled capsule invocation

## Scope and provenance

Developer A's Sprint 2 work implements [Story #4 — EV-02](https://github.com/adrian0427/EchoVault/issues/4)
through tasks #49, #51, #53, #59, #60, #61 and #62. Production creation now validates
an original requested lead of at least two minutes, persists PENDING, confirms its
one-time schedule, conditionally confirms LOCKED, and returns HTTP 201. The original
instant is preserved in DynamoDB; only the effective schedule rounds upward to a UTC
minute. Response fields and recipient metadata privacy are unchanged.

**The temporary Unlock Lambda logs invocation only. Actual unlocking belongs to
Sprint 3/EV-07. The retained capsule remains LOCKED, and its completed/deleted schedule
will not automatically invoke a future Sprint 3 implementation.**

This is a durable, curated record of the already completed Batch 5A change-set review,
Batch 5B deployment and Batch 5C live verification. This documentation closeout did
not access AWS, rerun the smoke test, rebuild, or change application/infrastructure code.
Earlier results remain in the [API history](capsule-api.md#deployment-verification-summary-historical-sprint-1),
[scheduling checkpoints](capsule-scheduling.md#historical-local-verification-and-completed-batches)
and [runbook](deployment-runbook.md).

The sources read locally were `echovault-batch5a-review.md`,
`echovault-batch5b-report.md`, `echovault-batch5c-report.md` and the sanitized
`echovault-5c-*` observations under `/private/tmp`. The excerpts below preserve actual
selected observations, so this record does not depend on those temporary files surviving.
Complete raw AWS responses, credentials, IPs, account IDs and private messages are
excluded. JSON labeled as an observation is not presented as an original raw AWS or
HTTP response. Comparison flags such as TargetMatchesStack are observer-derived.

## Implementation commits

These hashes/titles were inspected in the actual branch history. Attribution to tasks
is a mapping of delivered work, not a claim that every commit body names every task.

| Commit | Actual title | Traceability |
|---|---|---|
| `33a80e7990ae48b8659355320cab04f4539e30a6` | feat(backend): add capsule scheduling foundation | #4, #49, #61 foundation |
| `b97378fb511070fafded96fdc0a1249ea1a1dcb7` | feat(scheduling): implement EventBridge Scheduler adapter | #4, #51, #61 |
| `6ff843ca611fd645de189bb4e37a4799f3833e84` | feat(capsules): integrate scheduled creation and conditional locking | #4, #53, #60, #61 |
| `42e66166dcc0da6e2d21052a5166f77c2273f3c3` | docs(scheduling): document adapter and creation integration | Historical local workflow/recovery evidence |
| `676dd19ed9f5071b17d140020b943a373551d9b4` | feat(scheduling): wire production scheduling and invocation target | #4, #53, #59, #61; related #51/#60; target used by #62 |

## Automated verification and artifact

The verified source commit was **676dd19ed9f5071b17d140020b943a373551d9b4** on
`feat/sprint-2-backend`, with a clean working tree before the live test.

| Check | Actual evidence |
|---|---|
| Backend `mvn clean verify` | **488 passed**, zero failures/errors/skips; **BUILD SUCCESS** |
| Coverage progression | Batch 4 baseline 453; 35 additional cases (8 configuration, 27 target); earlier suites preserved |
| Offline smoke tool | Legacy and scheduled subcases passed, including delayed LOCKED GSI projection |
| SAM lint | `sam validate --lint --template-file infra/template.yaml --region us-east-2` passed |
| Frontend | **32 previously passing tests**, lint and production build from earlier integration; not rerun for Batch 5 or closeout |
| Shaded deployment JAR | `backend/target/echovault-backend.jar`, **17,266,727 bytes** |

Deployed artifact SHA-256:

```text
bba4359d366365ce3aea17808056ed8c70f458dda0684ecbae514b152c420140
```

All three deployed Lambda CodeSha256 values matched this artifact in Batch 5B.
It contains creation, listing and temporary target handlers, EventBridgeScheduleService,
SchedulerClient and Scheduler request classes. The older Batch 4 build hash remains
historical evidence in the scheduling document; the rebuilt Batch 5A/deployed hash is
recorded here. Existing unchecked-test, Mockito attachment, SLF4J NOP and Shade overlap
warning categories remained; no new category was observed. Tests/build/lint were not
rerun unnecessarily during deployment or this documentation closeout.

## Deployment verification

AWS profile `echovault`, region `us-east-2`, existing stack `echovault-dev`.
Reviewed change set **samcli-deploy1796876783**, unique suffix
`9f8bc9f4-8717-400f-9a5d-18bd64848351`, reached **EXECUTE_COMPLETE**.
The waiter and independent stack inspection confirmed **UPDATE_COMPLETE**, with no
failed deployment resource events. The ARN's account component is intentionally omitted.

Seven resources were added (new API deployment snapshot, Scheduler group/execution
role, Unlock function/logging role/log group/asynchronous configuration); five were
modified (API, stage, creation role/function, listing code); only the obsolete API
deployment snapshot was removed. Every other original physical identity was retained.
The original table's TableId, recipient GSI schema/projection, API endpoint and previous
stack outputs were preserved. No persistent resource was replaced or deleted.

- API remains Regional and IPv4-only, with rate 5/burst 10, body tracing disabled,
  origin `http://localhost:5173`, and consistent IP Allow/explicit Deny conditions.
- All existing CIDRs were retained; exactly one separately approved development IPv4
  `/32` was added. No actual addresses are committed; existing IPv6 entries do not
  enable dual-stack connectivity.
- Table and `recipientId-index` were ACTIVE; billing remains PAY_PER_REQUEST.
- All three functions were Active with successful updates, Java 21, 512 MB, matching
  code hashes and no reserved concurrency. Creation/listing/target timeouts: 25/20/5s.
- Dedicated `echovault-dev` schedule group was ACTIVE, initially empty. Creation
  environment references resolved to the intended group, target and execution role.
- Verified IAM: exact-table PutItem/UpdateItem/GetItem; group/prefix-scoped
  CreateSchedule/GetSchedule; exact-role PassRole restricted to Scheduler; Scheduler
  trust restricted by account and exact group ARN; invocation restricted to the target.
  Unlock execution role has basic logging only, with no database/queue permissions.
- All three log groups retain seven days. Target asynchronous function-error retries
  are 0, event age 300 seconds. SDK retry limits are separate from delivery retries.
- Existing GET and OPTIONS preflights for GET/POST returned **HTTP 200**.

## Actual scheduled invocation

The authorized scheduled-mode smoke script ran **once** on December 10, 2026 UTC,
which corresponds to **December 9 Pacific**. It began at `04:46:35.423412Z`
(`20:46:35.423412-08:00` Pacific); the smoke script finished at `04:47:17.854351Z`.
Observation continued through invocation/deletion and the privacy window below.

| Field | Actual result |
|---|---|
| Synthetic capsule ID | `6aec066e-0431-4640-8e12-fb99677da93b` |
| Sender / recipient | `user1` / `user2` |
| Creation | HTTP **201**, **LOCKED**, canonical UUID, exactly five public fields |
| Requested unlock | `2026-12-10T04:51:36.184784Z` |
| Stored unlock | `2026-12-10T04:51:36.184784000Z` (same instant/precision, padded zeros) |
| Effective schedule | `2026-12-10T04:52:00Z` |
| Invocation marker | `2026-12-10T04:52:30.387Z` |
| Safe Lambda request ID | `7c6b1a2f-f094-49de-99bc-5f59eea86261` |
| Final state | Strongly consistent **LOCKED**; synthetic record retained |

### Creation and persistence excerpts

Selected fields from the successful request entry in
`echovault-5c-smoke-evidence.json` (sanitized observation, not raw HTTP output):

```json
{
  "status": 201,
  "responseFieldNames": [
    "id",
    "recipient",
    "status",
    "title",
    "unlockDateTime"
  ],
  "creation": {
    "id": "6aec066e-0431-4640-8e12-fb99677da93b",
    "title": "ev-smoke-c588fc4588644d91a485c78d6223365d",
    "recipient": "user2",
    "unlockDateTime": "2026-12-10T04:51:36.184784Z",
    "status": "LOCKED"
  },
  "canonicalUuid": true
}
```
Selected fields from the same file's DynamoDB observation. The existing smoke
script internally checked all eight stored strings; private content is omitted here:

```json
{
  "stronglyConsistent": true,
  "record": {
    "capsuleId": "6aec066e-0431-4640-8e12-fb99677da93b",
    "senderId": "user1",
    "recipientId": "user2",
    "title": "ev-smoke-c588fc4588644d91a485c78d6223365d",
    "createdAt": "2026-12-10T04:46:44.235769461Z",
    "unlockDateTime": "2026-12-10T04:51:36.184784000Z",
    "status": "LOCKED"
  }
}
```
### Schedule excerpt

The schedule was inspected before execution. This is the captured sanitized schedule
object from `echovault-5c-smoke-evidence.json`; parsed Input and comparison flags
replace raw target/role ARNs and the AWS wire-format Input string:

```json
{
  "Name": "echovault-6aec066e-0431-4640-8e12-fb99677da93b",
  "GroupName": "echovault-dev",
  "ScheduleExpression": "at(2026-12-10T04:52:00)",
  "ScheduleExpressionTimezone": "UTC",
  "State": "ENABLED",
  "FlexibleTimeWindow": {
    "Mode": "OFF"
  },
  "ActionAfterCompletion": "DELETE",
  "TargetMatchesStack": true,
  "RoleMatchesStack": true,
  "RetryPolicy": {
    "MaximumEventAgeInSeconds": 300,
    "MaximumRetryAttempts": 3
  },
  "InputFieldNames": [
    "capsuleId",
    "schemaVersion"
  ],
  "Input": {
    "schemaVersion": 1,
    "capsuleId": "6aec066e-0431-4640-8e12-fb99677da93b"
  },
  "SchemaVersionIsInteger": true
}
```
The 23.815216-second ceiling adjustment never schedules earlier than the original
requested instant. Minimum requested lead is 120 seconds, inclusive; the original
instant is checked before persistence and again before a new schedule registration.
Flexible-window OFF does not promise exact-second delivery.

### Invocation marker excerpt

The `marker` object below was extracted from the actual matching CloudWatch message
in `echovault-5c-invocation-evidence.json`. Its surrounding event supplied timestamp
`2026-12-10T04:52:30.387Z`; that timestamp is not an invented handler log field:

```json
{
  "event": "scheduled_invocation_received",
  "schemaVersion": 1,
  "capsuleId": "6aec066e-0431-4640-8e12-fb99677da93b",
  "phase": "invocation_only",
  "unlockPerformed": false,
  "lambdaRequestId": "7c6b1a2f-f094-49de-99bc-5f59eea86261"
}
```
The matching marker was 30.387 seconds after the effective minute and **54.202216
seconds after the requested time**, never early. No target Lambda was manually invoked.

### Deletion and final-state excerpts

`echovault-5c-deletion-evidence.json` recorded the following read-only result. This is
an observed-result summary, not a reconstructed CLI error transcript:

```json
{
  "scheduleName": "echovault-6aec066e-0431-4640-8e12-fb99677da93b",
  "group": "echovault-dev",
  "result": "ResourceNotFoundException",
  "observedUtc": "2026-12-10T04:52:42.393278+00:00",
  "manualDeletionPerformed": false
}
```
The observer required matching invocation evidence plus subsequent absence. A final
exact-name GetSchedule independently returned ResourceNotFoundException; authentication,
AccessDenied or throttling were not counted as absence. No schedule was manually deleted.
The reviewed DELETE configuration and matching invocation support automatic completion.

Selected fields from `echovault-5c-final-record.json`, a final strongly consistent
projection that excluded the message:

```json
{
  "consistentRead": true,
  "record": {
    "capsuleId": "6aec066e-0431-4640-8e12-fb99677da93b",
    "recipientId": "user2",
    "senderId": "user1",
    "status": "LOCKED",
    "title": "ev-smoke-c588fc4588644d91a485c78d6223365d",
    "unlockDateTime": "2026-12-10T04:51:36.184784000Z"
  },
  "observedUtc": "2026-12-10T04:52:42.958049+00:00"
}
```
The observer deadline was ten minutes after the effective time, with bounded polls
and per-command timeouts. It completed successfully rather than reaching that deadline.
The script's pre-invocation “scheduled invocation must be verified separately” line
was subsequently satisfied by this separate observation; it was not itself proof.

## Negative validation and privacy

- Near-term request: **HTTP 400 VALIDATION_ERROR**. Invalid/past timestamps also
  returned that code; malformed JSON returned 400 INVALID_JSON; unsupported media
  returned 415 UNSUPPORTED_MEDIA_TYPE; missing/invalid demo headers returned 400
  INVALID_DEMO_USER. No automatic POST retry occurred; exactly one POST succeeded.
- Recipient user2 returned LOCKED on the first bounded GSI poll. User1's received list
  excluded it. Both historical recipient IDs remained present; count changed 2 → 3.
  Metadata contained exactly id/title/sender/unlockDateTime/status, without private content.
- A scoped recipient-index query filtered by the unique synthetic title returned only
  the successful record; an inventory found only its schedule before execution.
  **The eventually consistent GSI snapshot cannot conclusively prove absolute absence
  of another base-table write.** No broad table scan or extra POST was used to investigate.
- All captured API responses excluded the synthetic private contents. Nine initial
  CloudWatch privacy searches and three post-invocation searches across create/list/unlock
  found zero matches. The observed window began `2026-12-10T04:46:35.423Z` and final
  checks ended `2026-12-10T04:52:45.820638Z`. This is bounded evidence, not a perpetual guarantee.

## Runtime measurements

| Single-run measurement | Observed result |
|---|---|
| POST elapsed | **12.237s**, including 0.3s pacing and instrumentation overhead |
| Successful GET elapsed | 0.693s, 0.591s, 0.573s, each including 0.3s pacing |
| Creation Lambda duration / initialization | **11.017s / 0.456s** |
| Temporary target duration / initialization | **1.832s / 0.232s** |
| Requested → effective minute | 23.815216s |
| Effective minute → marker | 30.387s |
| Requested → marker | **54.202216s** |
| First LOCKED metadata poll | First attempt, about 2.966s after POST response |

Client measurements came from the sanitized smoke observation; function timings came
from parsed platform REPORT fields in `echovault-5c-creation-runtime.json` and
`echovault-5c-unlock-runtime.json`. The 25s creation and 5s target limits were adequate
for this run. No unexpected HTTP result, visible timeout/throttling or Lambda execution
error was observed. Internal SDK retry counts were not measured. These observations
are not statistical latency guarantees or evidence of zero GSI propagation delay.

## Story 4 acceptance criteria

The actual [Story #4 issue body](https://github.com/adrian0427/EchoVault/issues/4) and
all seven task bodies were read during closeout. The story explicitly permits an
invocation-logging target and assigns actual unlocking/database transitions to EV-07;
UNLOCKED state and notifications are not claimed as Sprint 2 completion.

| Actual criterion | Implementation / automated evidence | Live evidence |
|---|---|---|
| One-time schedule for a valid capsule | EventBridgeScheduleService; EventBridgeScheduleServiceTest | Captured at() schedule for HTTP201 capsule |
| Correct capsule identifier | Identifier-only ScheduleRequest/input; ScheduleRequestTest and adapter tests | Record, schedule payload and marker share the exact UUID |
| Uses specified unlock timestamp | SchedulingEligibility and adapter rounding; boundary/rollover/precision tests | Original instant retained; documented upward minute conversion, never early |
| Designated Unlock Lambda target | ProductionConfiguration and SAM role/target; configuration tests and lint | Deployed target/role comparison and actual marker |
| Successful PENDING → LOCKED | CapsuleService and conditional repository update; workflow/MarkScheduledTest | HTTP201, strong read and GSI LOCKED; transient PENDING not sampled live |
| Failures do not falsely report success | ScheduleException, partial-creation errors, bounded reconciliation; failure/ambiguity tests | Live negative validation; service failures were not deliberately injected |
| Automatic completed-schedule deletion | Adapter ActionAfterCompletion=DELETE; mapping tests | Matching invocation then ResourceNotFoundException, without manual deletion |
| Automated valid/time/failure tests | Scheduling, workflow, repository, configuration and target suites | 488 passing backend tests; live run complements local tests |
| Deployed schedule invokes Lambda | UnlockCapsuleHandler actual-JSON tests | Timestamped matching CloudWatch marker and request ID |

## Task traceability

Documentation mapping: [API contract](capsule-api.md#scheduled-production-creation-deployed-sprint-2),
[scheduling design](capsule-scheduling.md) and [current runbook](deployment-runbook.md#current-sprint-2-deployment-and-runtime-verification),
plus the live excerpts above. Issue states below are the read-only closeout snapshot;
no GitHub state was changed.

| Issue | Source / automated tests | Documentation and live evidence | Technical acceptance / closure recommendation |
|---|---|---|---|
| [#4 story](https://github.com/adrian0427/EchoVault/issues/4) | Components below; all scheduling suites | Nine criteria above; deployment, creation, invocation/deletion | Satisfied within documented precision contract; open, ready for reviewed closure |
| [#49 interface](https://github.com/adrian0427/EchoVault/issues/49) | [ScheduleService](../backend/src/main/java/edu/echovault/scheduling/ScheduleService.java), Request/Exception; [foundation tests](../backend/src/test/java/edu/echovault/scheduling/ScheduleRequestTest.java), mocked workflow tests | Boundary in scheduling design; abstraction used in deployed composition | Satisfied; already closed |
| [#51 adapter](https://github.com/adrian0427/EchoVault/issues/51) | [EventBridgeScheduleService](../backend/src/main/java/edu/echovault/scheduling/aws/EventBridgeScheduleService.java); [adapter tests](../backend/src/test/java/edu/echovault/scheduling/aws/EventBridgeScheduleServiceTest.java), ScheduleSerializationTest | Schedule mapping/design and captured live configuration/marker | Satisfied; already closed |
| [#53 workflow](https://github.com/adrian0427/EchoVault/issues/53) | [CapsuleService](../backend/src/main/java/edu/echovault/service/CapsuleService.java); [workflow tests](../backend/src/test/java/edu/echovault/service/ScheduledCapsuleServiceTest.java), ScheduledCreateCapsuleHandlerTest | API error contract and live HTTP201/LOCKED | Satisfied; already closed; live failure injection not performed |
| [#59 IAM/target](https://github.com/adrian0427/EchoVault/issues/59) | [SAM](../infra/template.yaml), [ProductionConfiguration](../backend/src/main/java/edu/echovault/config/ProductionConfiguration.java), UnlockCapsuleHandler; [configuration tests](../backend/src/test/java/edu/echovault/config/ProductionConfigurationTest.java), lint | Runbook IAM/deployment and actual target invocation | Satisfied; open, ready for reviewed closure |
| [#60 status](https://github.com/adrian0427/EchoVault/issues/60) | [DynamoDbCapsuleRepository](../backend/src/main/java/edu/echovault/storage/dynamodb/DynamoDbCapsuleRepository.java); [MarkScheduledTest](../backend/src/test/java/edu/echovault/storage/dynamodb/MarkScheduledTest.java), StatusUpdateSerializationTest | Conditional-status design and strong-read/GSI LOCKED | Satisfied; already closed; transient state/failure invariants tested locally |
| [#61 tests](https://github.com/adrian0427/EchoVault/issues/61) | Above suites and [UnlockCapsuleHandlerTest](../backend/src/test/java/edu/echovault/api/UnlockCapsuleHandlerTest.java) | Automated record above: mocked scheduling, timestamps, failures and privacy | Satisfied; already closed |
| [#62 invocation](https://github.com/adrian0427/EchoVault/issues/62) | [UnlockCapsuleHandler](../backend/src/main/java/edu/echovault/api/UnlockCapsuleHandler.java), [smoke script](../scripts/smoke-test.py); target tests | Actual near-future schedule, marker/request ID and deletion excerpts | Satisfied; open, ready for reviewed closure |

## Remaining limitations

- The temporary target does not unlock capsules. This synthetic record remains LOCKED;
  its deleted schedule will not replay automatically for Sprint 3. Durable recovery,
  authoritative conditional unlocking, SQS and notifications remain future work.
- Internal SDK retry counts were not measured, and service-failure injection was not
  performed live. Failure/ambiguity invariants have automated coverage.
- Negative-request base-table noncreation cannot be conclusively established by the
  eventual GSI snapshot. No additional successful capsule was created to investigate.
- Browser scheduled creation has not been manually reverified. Earlier Chrome success
  and the unresolved Safari preflight/privacy hypothesis remain historical findings.
  Developer B network access remains unverified.
- Demo-user headers are not real production authentication; anyone on an approved
  network can select a demo identity. Use synthetic content only.
- Teammate PR approval remains pending. Technical acceptance and task closure readiness
  do not assert Briggs's review or approval. No issue closure or PR action occurred.

## Review recommendation

Accept the Sprint 2 scheduling milestone technically and request teammate review.
Story #4 and tasks #59/#62 are ready for reviewed closure; #49/#51/#53/#60/#61 are
already closed. A reviewed PR may use `Closes #4`; reference the seven tasks without
automatically closing them. Keep the retained synthetic record and do not repeat
creation, recreate schedules or clean up data without separate authorization.
