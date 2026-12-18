# EchoVault capsule API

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

Sprint 2 scheduled creation and recipient metadata listing are deployed in AWS
`us-east-2` at source commit `676dd19`. Successful creation returns HTTP 201 with
`LOCKED` after schedule and conditional persistence confirmation. The temporary target
logs invocation only; actual unlocking is now implemented locally in Sprint 3 Batch 2,
with deployment and live verification still pending. See the durable
[Sprint 2 verification record](sprint-2-verification.md) and
[deployment runbook](deployment-runbook.md).

## Historical combined Sprint 3 local API and frontend integration

Story #5/#32/#39 and Tasks #33–38/#43/#66–71 are integrated locally following PRs #91
and #92. See [combined evidence](sprint-3-integration-verification.md),
[authoritative event schema](unlock-event-contract.md) and
[producer workflow](unlock-notifications.md). The local default Unlock Lambda now
publishes to the actual UnlockEventsQueue after confirmed unlocking; the last verified
live deployment remains Sprint 2. Later Batch 1–3 sections below preserve historical
checkpoints and are superseded by this section for current local wiring.

`GET /api/notifications` requires the same single valid X-Demo-User selector as other
routes, ignores attempts to override recipient via query parameters, and returns HTTP
200 with an array (empty when none). Each record has exactly ten fields, matching the
frontend Notification type and adapter:

| Field | Meaning |
|---|---|
| recipientId | Selected recipient (user1/user2) |
| notificationId | Deterministic capsule-unlocked:{capsuleId}; also the table sort key |
| capsuleId | Canonical capsule identifier |
| senderId | Original sender; may equal recipient |
| title | Capsule title |
| eventType | CAPSULE_UNLOCKED |
| unlockDateTime | Original scheduled UTC ISO timestamp |
| unlockedAt | Original actual persisted unlock UTC ISO timestamp |
| message | Fixed notification text: Your time capsule is ready to open. **Not the private capsule message.** |
| createdAt | Consumer notification creation timestamp, retained on duplicates |

Notification storage uses recipientId partition key and notificationId sort key; strong
recipient-only queries return newest createdAt first with deterministic ID tie-breaking.
The API reports 400 INVALID_DEMO_USER for missing/invalid/conflicting selectors,
503 STORAGE_UNAVAILABLE for storage dependency failures and safe 500 INTERNAL_ERROR for
other failures. The frontend displays backend message strings (fallback includes HTTP
status), supports retry and polls every ten seconds only while the notifications page is
active. It does not currently retain machine-readable error codes in a specialized error type.

`GET /api/capsules/{capsuleId}` still returns exactly seven fields:
id/title/message/sender/unlockDateTime/unlockedAt/status (UNLOCKED). Only the intended
recipient can receive the original private message; locked records return 403 CAPSULE_LOCKED,
and missing/other-recipient records return 404 CAPSULE_NOT_FOUND. The frontend adapter
rejects non-UNLOCKED success bodies before display. These contracts are covered by the
existing backend/detail tests and B's notification/navigation/loading/error/retry tests.

Creation still returns status PENDING/LOCKED/UNLOCKED in its shared type; active scheduled
creation normally returns LOCKED. No backend contract was narrowed for the frontend.
Account changes clear all private creation draft fields, validation/success/error state,
received metadata, notifications and selected details. Monotonic account generations
protect POST, listing, polling and private-detail responses, including user1→user2→user1
while requests remain pending. Existing effect cleanup and poll cleanup remain intact.
The demo selector is not authenticated identity; this remains a classroom security limitation.

## Historical Sprint 2 verification

Batch 5B deployed the reviewed change set with `UPDATE_COMPLETE`, retained the original
API/table/GSI identities, and verified all three Lambda code hashes and scoped IAM.
Batch 5C created one synthetic capsule, observed the matching scheduled invocation,
confirmed automatic schedule deletion and final LOCKED state. GET and GET/POST OPTIONS
returned HTTP 200. The verified backend build passed **488 tests**, zero failures,
errors or skips; this documentation closeout did not rerun tests or access AWS.
Browser scheduled creation and Developer B's network access remain unverified.

## Sprint 3 Batch 3 notification producer — local integration only

Story #5 / Tasks #66, #67, #70 add the [shared SQS event and producer workflow](unlock-notifications.md).
No public route, seven-field detail response, demo-user authorization or metadata-list
contract changes. An injected publishing service confirms unlock before sending, and
only marks publication after queue acceptance. A send/mark failure never relocks a capsule
or changes its original message/actual unlock time; authorized detail can remain available
while notification publication is unconfirmed. Publication true is not notification delivery.

Developer B queue/consumer integration is unverified and active production wiring remains
Batch 2 state-only pending Batch 4. No live SQS or end-to-end notification behavior is
claimed. Historical Batch 1/2 and deployed Sprint 2 results below remain checkpoint evidence.

## Sprint 3 Batch 2 unlock compatibility — local only

Story **#5**, Tasks **#63**, **#64**, **#65**, **#70** now implement actual scheduled
LOCKED-to-UNLOCKED transitions in local code. See the
[unlock workflow](capsule-scheduling.md#sprint-3-batch-2--locally-implemented-not-deployed)
and [acceptance evidence](sprint-3-batch-2-verification.md). No HTTP route or response
contract changes in this batch. The deployed API/target remain the Sprint 2 checkpoint.

Successful unlock atomically stores status=UNLOCKED, the authoritative server unlockedAt
(UTC, nine fractional digits), and notificationPublished=false. Original unlockDateTime,
createdAt, sender, recipient, title and private message are preserved. Exact-boundary
eligibility and conditional snapshot checks prevent premature or stale transitions.
Duplicates preserve actual time and either Boolean publication state. UNLOCKED does not
mean a notification was sent or delivered; publishing is Batch 3 work.

The Batch 1 detail endpoint below remains recipient-authorized with exactly seven fields:
`id`, `title`, `message`, `sender`, `unlockDateTime`, `unlockedAt`, `status`.
Local integration tests exercise real unlock and detail services against the adapter,
verify original content for the recipient, conceal it from the sender, and reject detail
while locked. Detail requires createdAt <= unlockDateTime <= unlockedAt <= serverNow;
missing historical actual times are never fabricated. Existing PENDING and LOCKED records
remain listable; list metadata excludes message for all statuses. The demo header remains
an unauthenticated classroom selector.

The local Unlock function now needs CAPSULE_TABLE_NAME, exact-table GetItem/UpdateItem
plus basic logs, and 20 seconds for a maximum nominal 9-second SDK sequence plus runtime
headroom. The earlier 5-second logging-only target description below is deployed Sprint 2
evidence. Detail's 15-second timeout/GetItem-only permission and all public handlers,
API IPv4 policy, CIDRs and CORS remain unchanged.

## Sprint 3 Batch 1 detail contract — local implementation, not deployed

[Story #5](https://github.com/adrian0427/EchoVault/issues/5),
[Task #68](https://github.com/adrian0427/EchoVault/issues/68),
[Task #69](https://github.com/adrian0427/EchoVault/issues/69) and access-control coverage
toward [Task #70](https://github.com/adrian0427/EchoVault/issues/70).
This contract is ready for Briggs's [Task #43](https://github.com/adrian0427/EchoVault/issues/43)
mock integration. **The route/function/template changes are local only. No Sprint 3
AWS deployment or end-to-end verification has occurred.** Sprint 2 results below
remain historical verified behavior; they do not establish this route exists in AWS.

### Request and recipient authorization

`GET /api/capsules/{capsuleId}` with exactly one valid `X-Demo-User: user1` or `user2`.
The path ID must be a canonical lowercase UUID; no shortened groups, uppercase,
whitespace, query/body ID override or recipient override is accepted. Header names
are case-insensitive; duplicate/conflicting values are rejected. Matching single and
multi-value copies from API Gateway are accepted using the existing demo resolver.
Demo-user selection **is not production authentication**: callers on an approved
network can select either demo user. No new identity mechanism was added.

The service performs a strongly consistent base-table GetItem, never a Scan or GSI
lookup for contents. It checks recorded recipient before inspecting status, timestamps
or content. Missing and other-recipient records have the same 404 response. PENDING
and LOCKED remain inaccessible even after their scheduled time passes. UNLOCKED
with a future scheduled time returns 403. Retrieval never changes status or unlocks.

### Exact detail success response

HTTP **200**, exactly these seven fields. **Synthetic mock fixture**, not an observed
AWS response or the state of a retained Sprint 2 capsule. A fixed fixture server time
of `2026-12-17T18:01:00Z` makes this example eligible:

```json
{
  "id": "550e8400-e29b-41d4-a716-446655440000",
  "title": "Graduation Letter",
  "message": "Congratulations on graduating!",
  "sender": "user1",
  "unlockDateTime": "2026-12-17T18:00:00Z",
  "unlockedAt": "2026-12-17T18:00:30Z",
  "status": "UNLOCKED"
}
```

The immutable `CapsuleDetailResponse` uses public `id`/`sender` names. There is no
recipient, createdAt or internal identifier field. UTC ISO-8601 strings preserve
instant precision. `unlockedAt` is the authoritative stored actual transition time;
it is never derived from current time or the scheduled time. Batch 2 must persist it.

After recipient verification, an eligible UNLOCKED record must have valid createdAt,
unlockDateTime and unlockedAt within the existing four-digit stored timestamp range.
The service requires `createdAt <= unlockDateTime <= unlockedAt <= serverNow`.
The scheduled-time boundary is inclusive. Missing/malformed/contradictory actual
metadata fails safely with 500 and no message. Invalid status/content/sender fields
also fail safely. Locked records need no unlockedAt and return 403 without exposing
other fields. The injected Clock makes these checks deterministic.

An internal `StoredCapsuleDetail` projection retains untrusted optional fields until
ownership is checked. The existing eight-field Capsule model, creation writes and
metadata DTO are unchanged. Historical PENDING/LOCKED records remain representable;
legacy UNLOCKED records without valid actual-unlock metadata cannot open. Listing
still returns only metadata for every status and ignores optional unlock metadata.

### Exact detail error responses

Every application response, including failures, uses the existing CORS headers,
JSON Content-Type and `Cache-Control: no-store`. API Gateway source policy denial
can still return its existing gateway error before Lambda executes.

| HTTP | Code | Fixed message / behavior |
|---|---|---|
| 400 | INVALID_DEMO_USER | `Select exactly one valid demo user using X-Demo-User.` |
| 400 | INVALID_CAPSULE_ID | `capsuleId must be a canonical lowercase UUID.` |
| 403 | CAPSULE_LOCKED | `This capsule is not available to open yet.` |
| 404 | CAPSULE_NOT_FOUND | `Capsule not found.`; identical for missing and another recipient |
| 503 | STORAGE_UNAVAILABLE | `Capsule storage is temporarily unavailable.` |
| 500 | INTERNAL_ERROR | `Could not process request.`; invalid stored data or unexpected failure |

```json
{"code":"CAPSULE_LOCKED","message":"This capsule is not available to open yet."}
```

No error/exception diagnostic includes a private message or raw SDK/parser cause.
Storage diagnostics use the existing allowlisted logger, never the full record.

### Frontend loading and error handling

Briggs can use the seven-field JSON above immediately as a mock fixture and define:

```ts
type CapsuleDetail = {
  id: string
  title: string
  message: string
  sender: 'user1' | 'user2'
  unlockDateTime: string
  unlockedAt: string
  status: 'UNLOCKED'
}
```

Request with the active demo account; retain both HTTP status and structured error
code in the detail client. The existing shared client currently discards error codes,
so detail UI handling needs to preserve them rather than parse error-message text.
Show loading feedback; render private content only from a successful detail response.
A listing status or browser clock must not authorize opening. On 403 show unavailable;
on 404 show not found without distinguishing owner; on 400 prompt corrected identity
or selection; on 503/network failure provide an explicit read-only retry; on 500 show
a safe generic failure. Clear private detail state on account/selection changes and
ignore stale responses. Do not put private messages into received-list metadata,
local storage, URLs, analytics or logs. No frontend files were changed in this batch.

Example for a future approved deployment or local/mock API implementing this route
(**not executed**, and not a claim the current deployed API supports it):

```sh
curl -i --request GET \
  "${EV_API_BASE_URL:?Set the local/mock or separately deployed API base URL}/api/capsules/550e8400-e29b-41d4-a716-446655440000" \
  -H 'X-Demo-User: user2' -H 'Origin: http://localhost:5173'
```

No published Sprint 3 frontend branch was available during inspection; checked-in
creation/listing DTOs do not conflict with this additive contract. #43's issue
requirements align with title/message/sender/unlockDateTime and unavailable feedback.
Briggs's unpublished work could not be inspected; contract confirmation is still needed.

### Local detail infrastructure and acceptance boundary

`CapsuleDetailFunction` uses Java 21, 512 MB, the shared JAR and handler
`edu.echovault.api.GetCapsuleDetailHandler::handleRequest`. It has a 15-second timeout
for one SDK call bounded at 3 seconds, with initialization/application margin; this
is not a live latency guarantee. Lazy production construction requires only
CAPSULE_TABLE_NAME, reuses the bounded DynamoDB client, and never builds Scheduler.

The new function grants exact-table `dynamodb:GetItem` plus SAM basic logging only:
no Scan, Query, PutItem, UpdateItem or wildcard DynamoDB permission. Its dedicated
`/echovault/${AWS::StackName}/detail` log group retains seven days. Its API event uses
the existing REST API and shared SAM CORS configuration, which generates OPTIONS for
the new resource. Existing API/source policy/IPv4/throttles, table/GSI, Scheduler,
existing functions, environment parameters and logs are unchanged. Existing resources
have no source property changes; actual deployment effects require a future reviewed
CloudFormation change set. No cycle is introduced by table/log-group references.

Local verification on December 16, 2026 (Pacific): the approved fast-forward to
`f46aa523b1d4a9f8d0e7e310c113dc6896850cee` preserved all six Sprint 2 commits and
passed the clean **488-test** baseline. Final `mvn clean verify` passed **607 tests**,
zero failures/errors/skips, BUILD SUCCESS. All 488 baseline cases remain; 119 added
cases comprise 65 service, 31 handler, 19 adapter and 4 production-configuration cases.
No existing regression cases were removed or rewritten. Tests use fixed/mock clocks
and mocked SDK/repository dependencies; no AWS credentials, sleeps or live calls.

The final local shaded JAR is **17,277,476 bytes**, contains the new handler/DTO/service,
existing handlers and Jackson/DynamoDB/Scheduler runtime classes, and has SHA-256:

```text
ec1a0197cafaa361b5ae97b0f0fc01086f43b3c34610258f8e25c6836329bebf
```

This is a new, **undeployed** artifact; it does not replace the historical Sprint 2
artifact evidence. SAM lint passed locally with exit 0; the CLI emitted a nonfatal
permission warning while trying to write optional global metadata. Existing unchecked
test, Mockito attachment, SLF4J NOP and Shade overlap warning categories remain.
Local template comparison confirmed every existing resource/parameter/output definition
unchanged, the new exact-table GetItem policy and an acyclic reference graph.
`git diff --check` passed. Frontend, scheduling behavior, notification components and
existing model/creation/listing contracts are unchanged. No AWS access occurred.

#68 and #69 have local implementation and deterministic test evidence; deployed
recipient/time/privacy/CORS checks remain pending. #70 has retrieval/access coverage
only: actual unlocking, early unlock events and duplicate-transition tests await
Batch 2. Story #5 also requires scheduled transitions and notification events, so
it is not complete. No tasks were closed. Do not use historical retained LOCKED
capsules as evidence of a successful detail read or automatically create an UNLOCKED
record to manufacture verification. No AWS access is authorized by this document.

## Deployment verification summary (historical Sprint 1)

Sprint 1 Batch 5B verified CloudFormation stack `echovault-dev` in `UPDATE_COMPLETE`, both Java 21
Lambda functions, and the active `echovault-capsules-dev` table and `recipientId-index` GSI.
Live POST returned HTTP 201 with a UUID v4 and `PENDING`; all eight persisted attributes
matched. GET returned HTTP 200 with the exact metadata fields, recipient isolation,
empty-list behavior, and private message exclusion. Invalid requests and HTTP-level
GET/POST CORS preflights passed. Seven-day log retention was verified; observed logs
contained no synthetic private message. At that checkpoint, automated test reports showed
**293 passing tests, zero failures/errors/skips**; tests were not rerun for this cleanup.

The initial empty `ExclusiveStartKey` serialization defect was corrected and regression
tested before redeployment. At Batch 5B, browser integration and unapproved-network
denial were untested; demo identities are not authenticated users, GSI reads remain eventually
consistent, and billing/MFA settings were not independently verified during Batch 5B.
One synthetic smoke-test capsule was retained at Batch 5B; Batch 0 subsequently created
the separately recorded `test3` capsule. See the
[detailed verification record](deployment-runbook.md#batch-5b-live-verification-record).

## Frontend integration configuration

API base URL: `https://rlg90380r7.execute-api.us-east-2.amazonaws.com/dev`

Both methods use:
`https://rlg90380r7.execute-api.us-east-2.amazonaws.com/dev/api/capsules`

Copy `frontend/.env.example` to ignored `frontend/.env.local`:

```dotenv
VITE_API_BASE_URL=https://rlg90380r7.execute-api.us-east-2.amazonaws.com/dev
```

The frontend now implements both live POST creation and GET metadata listing through
shared base URL handling. It removes trailing slashes and appends `/api/capsules`.
Missing configuration produces an explicit error. POST sends JSON Content-Type and
`X-Demo-User` from the active demo account; GET uses that account as the recipient.
The creation form recipient remains independent. No AWS credentials, cookies, or browser
credential mode are required. Structured backend errors and network failures are shown;
POST is never automatically retried and never falls back to the mock. A network failure
can leave creation outcome uncertain. The mock module remains available for isolated tests.

Creation confirmation accepts `PENDING`, `LOCKED`, and `UNLOCKED`, preserving the existing
five-field response. Current deployed creation returns `LOCKED` after scheduling;
the earlier Sprint 1 deployment returned `PENDING`. Listing renders all
three statuses and retains only metadata, excluding private messages for every status.
Account switching clears prior drafts, data, and feedback; late results cannot overwrite
the new account's state. Already submitted POSTs can still persist for their original sender.

From `frontend/`, run `npm run dev` and open exactly `http://localhost:5173` from an
approved network. Vite fixes port 5173 with `strictPort: true`, failing if occupied.
`http://127.0.0.1:5173` or another port is a different origin. Restart Vite after changing
configuration. Existing `datetime-local` conversion to `toISOString()` is preserved.

### Integration diagnostic observations (December 7, 2026, America/Los_Angeles)

At the initial diagnostic inspection, no local frontend environment file was present. Without `VITE_API_BASE_URL`, listing
stops before fetch. The former mock creation path hid this missing configuration.
The existing account-switch test also lacked an environment stub; tests now supply one.

Read-only HTTP probes to the deployed endpoint with `Origin: http://localhost:5173`:

| Probe | Result |
|---|---|
| IPv4 GET, user1 | HTTP 200, empty list (2-byte body) |
| IPv4 GET, user2 | HTTP 200 (body not printed) |
| IPv4 OPTIONS for GET and POST | HTTP 200; allows exact origin, GET/POST/OPTIONS, Content-Type and X-Demo-User |
| IPv6 GET, user2 | HTTP 403, `AccessDeniedException`; expected CORS headers present |
| IPv6 OPTIONS for GET and POST | HTTP 403, `AccessDeniedException`; expected CORS headers present |

The IPv4 GET responses also include the exact allowed origin, methods, headers, and
`Cache-Control: no-store`. These probes found no missing CORS headers. IPv6 denial is
consistent with the source CIDR policy in `infra/template.yaml`; its rejected preflight
can appear as a browser CORS/network error even with CORS headers present. This is an
inference: live CloudFormation inspection was blocked by the expired `echovault` AWS
login, so deployed CIDR membership was not independently confirmed. Do not remove the
allowlist. At that point, deployed CIDR verification remained pending. The owner
subsequently confirmed the cause and selected the IPv4-only change described below.
No addresses or credentials are committed.

The initial sandbox probes could not resolve DNS; network-enabled probes produced the
results above. A fetch network error alone cannot establish CORS failure. Check local
configuration and exact browser origin first, then DevTools OPTIONS/GET status and headers,
source address family and policy. HTTP 403 indicates access denial; a structured
`STORAGE_UNAVAILABLE` HTTP 503 indicates a backend storage failure. Successful IPv4 GET
shows storage was available on that path during these probes, not a guarantee for all requests.

No browser integration test or live POST was performed during those initial diagnostic
probes. Later owner-reported manual verification is recorded below.

### Confirmed cause and IPv4-only decision — deployed

The owner confirmed that the approved IPv4 address still matched the public IPv4
address, while the IPv6 address rotated away from its approved `/128` CIDR.
The earlier IPv4 HTTP 200 and IPv6 HTTP 403 results therefore reflected source IP
restrictions, not missing CORS headers. These historical results remain unchanged.

For the classroom demonstration, the IPv4-only Regional API configuration
(`IpAddressType: ipv4`) was deployed on December 7, 2026, Pacific time. Normal terminal
GET returned HTTP 200. The existing source allowlist and explicit Deny remain unchanged,
as do CORS and all other API settings. IPv4 avoids selecting an unapproved rotated IPv6
source. No public addresses are hardcoded; clients still require approved IPv4 access.

### Batch 0 Chrome verification and remaining limitations

On **December 7, 2026, Pacific time**, the owner successfully verified Chrome at
**http://localhost:5173**:

- Live GET displayed existing DynamoDB capsule metadata.
- Live POST created capsule `1d883ec2-9ff3-4b25-aefd-d990c992bdda`, title `test3`,
  with sender `user2`, recipient `user2`, and backend status `PENDING`.
- The new capsule appeared in the recipient's received-capsules page, where private
  message contents were not displayed.
- Previous local checks passed: **32 frontend tests**, lint, and production build.
  These checks were not rerun during this documentation update.

**Chrome is recommended for development and demonstration.** Safari continued returning
HTTP 403 during CORS preflight. Private Relay or IP privacy behavior is suspected,
but the Safari cause is not conclusively verified. Developer B's network access remains
unverified; this Chrome result does not establish cross-browser or other-network access.
The manual test verified the user2/PENDING flow; automated tests cover other identities,
stale responses, and LOCKED/UNLOCKED handling. No additional capsules were created in
this documentation update. See the [full verification record](deployment-runbook.md#batch-0-manual-browser-verification--december-7-2026-pacific-time).

## Scheduled production creation (deployed Sprint 2)

The scheduled service path now validates the request and a shared two-minute original
unlock-time lead before persistence, saves PENDING, confirms scheduling, conditionally
marks the existing PENDING record LOCKED, and returns HTTP 201. The five public fields
are unchanged; its successful status is LOCKED. Original timestamp precision is retained;
only the effective Scheduler expression rounds upward to a UTC minute. Exactly two
minutes is accepted. Initial insufficient lead returns 400 VALIDATION_ERROR with no
repository or scheduler calls. Existing request-field validation is preserved.

Batch 5B deployed the Batch 4 production wiring, and Batch 5C verified it live.
`ProductionConfiguration` requires SCHEDULE_GROUP_NAME, UNLOCK_LAMBDA_ARN, and
SCHEDULER_ROLE_ARN and uses the real Scheduler adapter with bounded client settings
and no legacy fallback. Missing/malformed scheduling configuration fails safely before
client construction. Listing requires no Scheduler configuration and cannot create
capsules. The explicit legacy factory remains only for regression tests.

**The Sprint 2 target logs invocation only. It does not unlock capsules; completed
schedules auto-delete, leaving demonstration capsules LOCKED with no automatic
future Sprint 3 replay. Use synthetic content only.**

The following errors apply to scheduled creation. Failure/ambiguous-outcome paths
have automated coverage; live service failures were not deliberately induced:

| HTTP | Code | Meaning |
|---|---|---|
| 400 | `VALIDATION_ERROR` | Original unlock timestamp has less than two minutes of lead at initial validation; nothing is saved |
| 503 | `SCHEDULING_FAILED` | Initial save succeeded, but scheduling failed or lost eligibility after saving; status is not marked LOCKED |
| 503 | `SCHEDULING_OUTCOME_UNKNOWN` | Initial save succeeded, but whether the schedule exists could not be established |
| 503 | `SCHEDULING_INCOMPLETE` | Scheduling was confirmed, but persisted LOCKED status could not be confirmed |

Each post-save error retains the `{code,message}` shape and explains that a capsule
may already have been saved and users should check records before creating another.
No private fields, recipient details, raw AWS errors, or stack traces are exposed.
CORS, JSON Content-Type, and `Cache-Control: no-store` remain unchanged. An initial
storage error retains existing semantics; an uncertain write does not prove absence.
There is no client idempotency key, automatic POST retry, compensating deletion, or
full automated recovery.

Status confirmation uses a status-only conditional update and, after a failed update,
at most one strong read of `capsuleId,status`. Only an observed LOCKED record confirms
success; missing, UNLOCKED, malformed, or unresolved states never produce HTTP 201.
Older PENDING records remain readable through unchanged metadata listing and are not
automatically scheduled. See the [scheduling workflow and manual recovery procedure](capsule-scheduling.md#scheduled-creation-and-non-atomic-failures).

## Create a capsule

`POST /api/capsules`

Required headers:

- `Content-Type: application/json` (media type is case-insensitive; charset parameters are accepted).
- `X-Demo-User: user1` or `X-Demo-User: user2`.

Header names are case-insensitive. Values must select exactly one demo user. Missing,
empty, multiple, comma-separated, or conflicting values are rejected. Matching copies
in API Gateway's single-value and multi-value header maps are accepted.

**The demo header is an account selector, not authentication. Any caller can impersonate
either demo user. CORS does not prevent this. Use synthetic demonstration messages.**

Request:

```json
{
  "title": "For the future",
  "message": "A synthetic demonstration message.",
  "recipient": "user2",
  "unlockDateTime": "2099-01-01T12:00:00.123456789Z"
}
```

Only these four fields are supported. Non-null field values must be JSON strings;
numbers, booleans, arrays, and objects are not coerced into strings. Unknown fields,
duplicate JSON properties, additional trailing JSON, and non-object bodies are rejected.
Base64-encoded bodies are explicitly unsupported and return HTTP 400.

### Validation and server-owned fields

- Title is required, nonblank, and at most 200 UTF-16 code units.
- Message is required, nonblank, and at most 10,000 UTF-16 code units.
- Recipient must be exactly `user1` or `user2`; self-addressed capsules are allowed.
- Unlock time is required and must be a valid ISO-8601 timestamp with `Z` or an explicit
  offset. The original requested time must be at least two minutes after server time;
  exactly two minutes is accepted, including nanosecond boundary handling.
- The normalized UTC year must be between 0000 and 9999, inclusive. An offset that
  crosses these UTC boundaries is rejected even if its local year appears supported.
- Text is preserved as submitted; the frontend currently trims title and message.

The server generates a UUID, resolves the sender exclusively from `X-Demo-User`, and
captures one server time for validation and `createdAt`. Clients cannot provide an ID,
sender, creation timestamp, or status in the body. Initial storage uses `PENDING`;
the deployed response returns `LOCKED` only after scheduling and conditional status
confirmation. Older PENDING records remain readable and are not automatically scheduled.

Offsets are normalized to UTC without losing nanoseconds. DynamoDB timestamps use nine
fractional digits for chronological string sorting. Public response timestamps use
`Instant.toString()` and may have a different number of fractional digits while
representing exactly the same instant.

### Success

Current deployed HTTP **201**, returned only after persistence, scheduling and
conditional LOCKED confirmation. Illustrative response (not a captured live response):

```json
{
  "id": "4ce37bf6-8eb0-4b4b-a04a-127368b97b66",
  "title": "For the future",
  "recipient": "user2",
  "unlockDateTime": "2099-01-01T12:00:00.123456789Z",
  "status": "LOCKED"
}
```

The response contains exactly these five fields. It never includes the private message,
sender ID, creation time, or full stored record. Messages and request bodies are not
logged. Diagnostic model/request output redacts the message. Time passing does not
unlock the record: the temporary target only logs invocation. Historical Sprint 1
creation returned PENDING; its verification results above remain historical evidence.

### Errors

Application errors use this shape:

```json
{"code":"VALIDATION_ERROR","message":"title is required and cannot be blank"}
```

| HTTP | Code | Meaning |
|---|---|---|
| 400 | `INVALID_JSON` | Missing, malformed, incorrectly typed, duplicate, or unsupported JSON fields |
| 400 | `INVALID_DEMO_USER` | Missing, invalid, or ambiguous demo-user header |
| 400 | `VALIDATION_ERROR` | Invalid required fields, recipient, or timestamp |
| 400 | `UNSUPPORTED_ENCODING` | Base64 body is unsupported |
| 415 | `UNSUPPORTED_MEDIA_TYPE` | Content-Type is missing, ambiguous, or not application/json |
| 503 | `STORAGE_UNAVAILABLE` | Storage dependency failed |
| 500 | `INTERNAL_ERROR` | Internal/configuration failure, invalid storage record, or generated UUID collision |

For requests with multiple problems, content type is checked before demo identity,
encoding, JSON parsing, and business validation. Errors contain no submitted values,
private message contents, raw AWS details, or stack traces.

API Gateway-generated failures have `GATEWAY_REQUEST_ERROR` or `GATEWAY_ERROR` codes.
Their HTTP statuses are controlled by API Gateway and may include statuses outside
the application table, such as throttling responses.

All application responses include JSON Content-Type, `Cache-Control: no-store`, and
CORS headers for the configured frontend origin. SAM defines OPTIONS preflight and
CORS on default API Gateway 4xx/5xx responses. No browser credentials are required.

Conditional writes prevent overwriting existing IDs. A generated UUID collision returns
a safe 500 error. There is no client idempotency key: retrying after an uncertain network
outcome can create another capsule. A 503 does not guarantee a write never reached AWS.

### Example

For a separately authorized creation test, choose a future timestamp. This creates
another record; the Sprint 1 and Sprint 2 verification capsules are already retained.

```sh
curl -i 'https://rlg90380r7.execute-api.us-east-2.amazonaws.com/dev/api/capsules' \
  -H 'Content-Type: application/json; charset=utf-8' \
  -H 'X-Demo-User: user1' \
  --data '{"title":"Demo capsule","message":"Synthetic message only.","recipient":"user2","unlockDateTime":"2099-01-01T12:00:00Z"}'
```

## List recipient capsule metadata

`GET /api/capsules`

Required header: `X-Demo-User: user1` or `X-Demo-User: user2`. The same case-insensitive
header-name and ambiguity rules as creation apply. A bodyless GET needs no Content-Type.
The resolved user is the recipient being queried. Query parameters and request bodies
are ignored and cannot override that identity. This remains an impersonable demonstration
selector, not authentication; use synthetic data.

HTTP **200** returns a JSON array with exactly five fields per record:

```json
[
  {
    "id": "capsule-uuid",
    "title": "Graduation Letter",
    "sender": "user1",
    "unlockDateTime": "2099-06-15T18:00:00Z",
    "status": "PENDING"
  }
]
```

When no capsules exist, HTTP **200** returns `[]`, never null. `sender` is the stable
demo-user identifier. Supported stored statuses are `PENDING`, `LOCKED`, and `UNLOCKED`.
Listing returns stored status and does not itself trigger a transition. The deployed
Sprint 3 scheduled Unlock Lambda conditionally updates eligible capsules to UNLOCKED.

The response never includes `message`, `recipientId`, `createdAt`, or other internal
fields, regardless of status. It cannot be used to retrieve an unlocked message's contents.
Timestamps are normalized UTC ISO-8601 strings preserving nanosecond precision, with
the same public formatting as creation responses.

The repository queries the configured recipient GSI with an equality partition-key
condition. It requests only the projected metadata and recipient ID, verifies the
returned recipient before mapping, and never scans, fetches full records, or requests
private messages. Unexpected recipient mismatches or malformed projected data fail
the whole request with a safe 500 response rather than returning partial/foreign data.

Results are ordered by ascending unlock time using the GSI's fixed-width UTC timestamp
sort key. Ordering between identical unlock times is unspecified. All DynamoDB pages,
including empty pages with continuation keys, are consumed before responding. This
demo API returns one complete array; it has no public pagination cursor and is intended
for small datasets. Larger workloads will need bounded API pagination and payload limits.

GSI reads are eventually consistent. A newly created capsule can briefly be absent from
listing even after a successful 201 creation response. Listing does not request strong
consistency or fall back to table scans. During Sprint 1 Batch 5B, the synthetic capsule appeared
on the first post-creation listing poll; this is not a propagation-time guarantee.

Errors reuse the existing two-field JSON error contract and safe messages:

| HTTP | Code | Meaning |
|---|---|---|
| 400 | `INVALID_DEMO_USER` | Missing, invalid, repeated, or ambiguous demo identity |
| 400 | `VALIDATION_ERROR` | Invalid resolved recipient identity |
| 503 | `STORAGE_UNAVAILABLE` | Capsule storage is temporarily unavailable |
| 500 | `INTERNAL_ERROR` | Invalid projected data, missing configuration, or unexpected failure |

```json
{"code":"STORAGE_UNAVAILABLE","message":"Capsule storage is temporarily unavailable."}
```

Both success and error responses include the configured CORS origin and
`Cache-Control: no-store`. CORS supports GET, POST, and OPTIONS, with Content-Type and
X-Demo-User headers. API Gateway errors retain the documented default Gateway codes.

Read-only example requests from an approved network:

```sh
curl -i 'https://rlg90380r7.execute-api.us-east-2.amazonaws.com/dev/api/capsules' \
  -H 'X-Demo-User: user2'

curl -i 'https://rlg90380r7.execute-api.us-east-2.amazonaws.com/dev/api/capsules' \
  -H 'X-Demo-User: user1'
```

## Testing and packaging

From `backend/`, with JDK 21 and Maven:

```sh
mvn clean test
mvn clean verify
```

Tests use fixed clocks, mocked repositories/SDK clients, and real SDK serialization
intercepted before network transmission with dummy credentials. They need no active AWS
credentials, Docker, or AWS network access. Maven may need network access to download
dependencies. `verify` produces the shaded Lambda artifact:

`backend/target/echovault-backend.jar`

The JAR includes runtime dependencies and merges service-loader resources. The
`original-echovault-backend.jar` file is the unshaded build artifact; do not deploy it.
Java Time JSON support is unnecessary because public timestamp fields are strings.

Historical Sprint 1 Surefire reports contained 293 passing tests: the original 283 plus
two SDK serialization regression tests and eight storage diagnostic/privacy cases.
`DynamoDbQuerySerializationTest` verifies omission of the first-page starting key and
shows that an explicitly empty map serializes as `{}`. DynamoDB rejects that empty key;
the repository now supplies `ExclusiveStartKey` only for nonempty continuation keys.
Existing pagination tests cover subsequent pages, including empty intermediate pages.
`StorageFailureLoggingTest` covers both handlers, safe metadata, client/service failures,
and logger failure. These tests do not establish live AWS availability.

## Historical deployment configuration and verification

`infra/template.yaml` is an AWS SAM template. All four local CodeUri entries point to
the shared shaded JAR: three existing Sprint 2 functions plus the undeployed Sprint 3
detail function described above. Run Maven verification before later packaging/deployment.
No SAM source build is required. The following configuration/inspection results describe
the three deployed Sprint 2 functions; the new detail infrastructure remains local.

- Endpoint configuration: Regional, IPv4-only in both the deployed API and local template.
  The historical verification above used a dual-stack endpoint.
- `Environment`: defaults to `dev`; controls table suffix and API stage.
- `AllowedFrontendOrigin`: defaults to `http://localhost:5173`; set the actual origin
  without a trailing slash.
- `AllowedSourceCidrs`: required approved CIDR list, without a public default. Sprint 2
  Batch 5B preserved existing entries and added one separately approved IPv4 `/32`.
  Preserve existing values; IPv6 entries do not enable IPv6 on the IPv4-only endpoint.
  Both actual calls and OPTIONS must originate on an approved network. This restriction
  supplements the demo selector and does not authenticate a user.
- `PerFunctionReservedConcurrency`: defaults to zero, which omits reservation. The
  observed development account quota cannot support positive reservations.
- Lambda runtime: Java 21; handlers:
  `edu.echovault.api.CreateCapsuleHandler::handleRequest` and
  `edu.echovault.api.ListCapsulesHandler::handleRequest`, plus invocation-only
  `edu.echovault.api.UnlockCapsuleHandler::handleRequest` (no public route).
- `CAPSULE_TABLE_NAME`: supplied to Lambda from the table reference; required.
- `RECIPIENT_INDEX_NAME`: supplied to the listing Lambda as `recipientId-index`; required
  only for listing. Missing listing configuration does not block creation wiring.
- `ALLOWED_FRONTEND_ORIGIN`: supplied from the origin parameter. Direct handler use
  falls back to the local development origin when this variable is absent.
- Credentials and region come from the AWS SDK default provider chains. Lambda uses
  its execution role and AWS-provided region; no credentials belong in source files.
- The creation role permits `PutItem`, `UpdateItem`, and `GetItem` on the exact table,
  scoped Scheduler CreateSchedule/GetSchedule, and exact-role PassRole restricted to
  Scheduler. It cannot Query or Scan. The target role has basic logging only; its
  separate Scheduler execution role can invoke only that target. See the
  [SAM/IAM configuration](capsule-scheduling.md#sam-and-iam-configuration).
- The listing role permits only DynamoDB `Query` on this table's exact recipient index
  ARN, plus basic Lambda logging permissions. It cannot PutItem, GetItem, or Scan.
- Both routes share one REST API, origin configuration, and deployment JAR. Outputs
  identify all three Lambda functions; `CapsuleCreationEndpoint` is the URL for both methods.
- All three functions use stack-managed log groups with seven-day retention and
  log-group outputs. Creation/listing/target timeouts are 25/20/5 seconds. API methods
  have best-effort 5 requests/second, burst 10 throttling.

Sprint 1 Batch 5B verified deployed routing, successful Lambda writes and queries, persistence,
recipient filtering, GSI propagation for the test record, and HTTP-level CORS on success,
errors, and preflight. Database failure responses and conditional-write behavior are
covered by automated tests; failures and UUID collisions were not induced in this live run.
Browser integration was pending at Sprint 1 Batch 5B; later Batch 0 Chrome creation and
retrieval passed as reported above. Safari preflight 403 remains unresolved, and
Developer B's network access remains unverified. Billing and MFA settings were not
independently verified during Batch 5B.

Storage failures use Lambda's built-in logger for sanitized structured metadata,
including operation, Lambda request ID, exception/root-cause classes, and available AWS
error/status/request ID and retry metadata. Arbitrary exception messages, request bodies,
items, credentials, and private contents are excluded. Three delayed searches and normal
log review found no synthetic private contents during the Sprint 1 Batch 5B observation window.
No storage failure occurred in that successful run, so no live failure diagnostic was
generated. The remaining SLF4J NOP warning does not disable the built-in diagnostic logger.

Individual message retrieval is locally implemented in Sprint 3 Batch 1 above;
its deployment remains pending. Actual unlocking is locally implemented in Sprint 3
Batch 2 above; SQS and notifications remain future work. Scheduling and PENDING-to-LOCKED confirmation are deployed and
live-verified; see [Sprint 2 evidence](sprint-2-verification.md). The retained test
capsules are identified in the runbook; cleanup requires separate authorization.
