# EchoVault capsule API

Sprint 1 creation is implemented and tested with mocked persistence. No AWS deployment
or live endpoint verification has been performed. Recipient listing will be documented
here when the future `GET /api/capsules` implementation is added.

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
  offset. It must be strictly later than the server time, including nanosecond boundaries.
- The normalized UTC year must be between 0000 and 9999, inclusive. An offset that
  crosses these UTC boundaries is rejected even if its local year appears supported.
- Text is preserved as submitted; the frontend currently trims title and message.

The server generates a UUID, resolves the sender exclusively from `X-Demo-User`, and
captures one server time for validation and `createdAt`. Clients cannot provide an ID,
sender, creation timestamp, or status in the body. New capsules always use `PENDING`.

Offsets are normalized to UTC without losing nanoseconds. DynamoDB timestamps use nine
fractional digits for chronological string sorting. Public response timestamps use
`Instant.toString()` and may have a different number of fractional digits while
representing exactly the same instant.

### Success

HTTP **201**, returned only after persistence succeeds:

```json
{
  "id": "4ce37bf6-8eb0-4b4b-a04a-127368b97b66",
  "title": "For the future",
  "recipient": "user2",
  "unlockDateTime": "2099-01-01T12:00:00.123456789Z",
  "status": "PENDING"
}
```

The response contains exactly these five fields. It never includes the private message,
sender ID, creation time, or full stored record. Messages and request bodies are not
logged. Diagnostic model/request output redacts the message. Time passing does not
change `PENDING`; scheduling and unlocking are outside this batch.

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

Replace the placeholder URL only after deployment. Choose a future timestamp:

```sh
curl -i 'https://API_ID.execute-api.REGION.amazonaws.com/dev/api/capsules' \
  -H 'Content-Type: application/json; charset=utf-8' \
  -H 'X-Demo-User: user1' \
  --data '{"title":"Demo capsule","message":"Synthetic message only.","recipient":"user2","unlockDateTime":"2099-01-01T12:00:00Z"}'
```

## Testing and packaging

From `backend/`, with JDK 21 and Maven:

```sh
mvn clean test
mvn clean verify
```

Unit tests use fixed clocks and mocked repositories/SDK clients. They need no AWS
credentials, Docker, or AWS network access. Maven may need network access to download
dependencies. `verify` produces the shaded Lambda artifact:

`backend/target/echovault-backend.jar`

The JAR includes runtime dependencies and merges service-loader resources. The
`original-echovault-backend.jar` file is the unshaded build artifact; do not deploy it.
Java Time JSON support is unnecessary because public timestamp fields are strings.

## Deployment configuration and pending verification

`infra/template.yaml` is an AWS SAM template. Its CodeUri points to the prebuilt shaded
JAR, relative to the template. Run Maven verification before any later packaging or
deployment. No SAM source build is required for this prebuilt-artifact configuration.

- `Environment`: defaults to `dev`; controls table suffix and API stage.
- `AllowedFrontendOrigin`: defaults to `http://localhost:5173`; set the actual origin
  without a trailing slash.
- Lambda runtime: Java 21; handler: `edu.echovault.api.CreateCapsuleHandler::handleRequest`.
- `CAPSULE_TABLE_NAME`: supplied to Lambda from the table reference; required.
- `ALLOWED_FRONTEND_ORIGIN`: supplied from the origin parameter. Direct handler use
  falls back to the local development origin when this variable is absent.
- Credentials and region come from the AWS SDK default provider chains. Lambda uses
  its execution role and AWS-provided region; no credentials belong in source files.
- The creation role permits only DynamoDB `PutItem` on this table, plus basic Lambda
  logging permissions supplied by SAM. It cannot read, query, or scan capsules.

After separate deployment authorization, verify SAM/CloudFormation acceptance, IAM,
live persistence, non-overwriting writes, API routing, browser preflight/CORS on success
and errors, and frontend integration. No deployment or live AWS verification is claimed
by the unit tests or local artifact inspection. Recipient metadata queries, unlocking,
scheduling, SQS, and notifications remain outside this implementation.
