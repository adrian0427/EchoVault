# EchoVault capsule API

Sprint 2 scheduled creation and recipient metadata listing are deployed in AWS
`us-east-2` at source commit `676dd19`. Successful creation returns HTTP 201 with
`LOCKED` after schedule and conditional persistence confirmation. The temporary target
logs invocation only; actual unlocking remains Sprint 3 work. See the durable
[Sprint 2 verification record](sprint-2-verification.md) and
[deployment runbook](deployment-runbook.md).

## Current Sprint 2 verification

Batch 5B deployed the reviewed change set with `UPDATE_COMPLETE`, retained the original
API/table/GSI identities, and verified all three Lambda code hashes and scoped IAM.
Batch 5C created one synthetic capsule, observed the matching scheduled invocation,
confirmed automatic schedule deletion and final LOCKED state. GET and GET/POST OPTIONS
returned HTTP 200. The verified backend build passed **488 tests**, zero failures,
errors or skips; this documentation closeout did not rerun tests or access AWS.
Browser scheduled creation and Developer B's network access remain unverified.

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
Listing preserves the stored status even when the unlock time has passed. No automatic
unlocking or status transitions are implemented.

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

## Deployment configuration and verified status

`infra/template.yaml` is an AWS SAM template. Its CodeUri points to the prebuilt shaded
JAR for all three functions, relative to the template. Run Maven verification before any later packaging or
deployment. No SAM source build is required for this prebuilt-artifact configuration.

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

Individual message retrieval, unlocking, SQS, and notifications remain outside this
implementation. Scheduling and PENDING-to-LOCKED confirmation are deployed and
live-verified; see [Sprint 2 evidence](sprint-2-verification.md). The retained test
capsules are identified in the runbook; cleanup requires separate authorization.
