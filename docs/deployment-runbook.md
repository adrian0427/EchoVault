# EchoVault development deployment preparation

This runbook prepares `echovault-dev` in `us-east-2`, using profile `echovault`.
**Deployment, artifact uploads, change sets, live smoke tests, and cleanup have not
been authorized or executed at this checkpoint.** Commands below that change AWS
state are proposals for a separately approved deployment or teardown session.

## Verified preparation baseline

- Git baseline: `1b4a340`, on `feat/sprint-1-backend`; Batches 1–4 are committed.
- AWS CLI 2.38.6; SAM CLI 1.174.1 (`/usr/local/bin/sam`); Java 21.0.2; Maven 3.9.15.
- Profile `echovault` defaults to `us-east-2`; STS confirmed an assumed
  `AccountFullAccessRole` session. No credentials were printed.
- Read-only checks found no `echovault-dev` stack, `echovault-capsules-dev` table,
  matching EchoVault Lambda functions/REST APIs/log groups, SAM-managed artifact
  buckets, or `aws-sam-cli-managed-default` stack. This is a point-in-time inventory,
  not a guarantee of global name availability or an inventory of unrelated resources.
- Lambda reported account concurrency **10**, unreserved **10**, and zero functions.
- All 283 tests passed with `mvn clean verify`; both handlers are packaged.
- The final guarded template passed `sam validate --lint` with this profile/region.

The Free plan, $100 starting credit balance, and June 3, 2027 trial end date were
supplied by the project owner; billing state was not independently revalidated.
Observed STS and inventory permissions do not establish deployment permissions.
IAM role creation/pass-role, CloudFormation writes, S3 uploads, API/Lambda/table
creation, and log configuration remain unverified until the approved deployment.

## Safeguards and their limits

The template retains one on-demand DynamoDB table/GSI, two Java 21 functions, and
one regional REST API. No scheduling, queues, provisioned concurrency, VPC/NAT,
paid security service, or authentication infrastructure is introduced.

- API methods use a best-effort throttle of 5 requests/second with burst 10 **per
  method**. This is not an aggregate billing cap or a guarantee against every burst.
- Two stack-managed CloudWatch log groups retain logs for seven days. API body
  tracing is explicitly disabled. Group names are stack-derived and supplied through
  Lambda LoggingConfig. The existing basic execution roles permit writing logs.
- CORS defaults to the exact development origin `http://localhost:5173`.
- `AllowedSourceCidrs` is required and has no default. An IP-conditioned Allow plus
  explicit Deny outside the approved ranges applies to every API method, including
  OPTIONS. There is no public fallback and no `/0` parameter value is allowed.
- The API is dual-stack. Supply approved IPv4 **and** IPv6 ranges for networks that
  use both. Unlisted IPv6 sources are denied; do not fix that by allowing all IPv6.
- Prefer a single IPv4 `/32` and appropriate narrow IPv6 range. Shared NAT ranges
  also authorize other people on that network. VPNs, proxies, and network changes
  can change the source address AWS observes. Have the owner obtain/approve CIDRs;
  this preparation does not discover public addresses automatically.
- `PerFunctionReservedConcurrency=0` means **omit the property**, not reserve zero
  Lambda executions. The observed limit of 10 cannot support positive reservations:
  AWS requires 100 units left unreserved. Leave zero for this account. Only after a
  separate quota review may 1 or 2 be selected for each function. Enabling two
  reservations requires sufficient headroom for both. No quota change was requested.

CORS, IP restrictions, throttling, and concurrency controls are not authenticated
user identity. Anyone on an approved network can select either demo user. Use only
synthetic messages. Keep sessions short and inspect usage after demonstrations.

## Recheck before the approved deployment

These commands are read-only/local:

```sh
git status --short --branch
aws sts get-caller-identity --profile echovault --region us-east-2
aws lambda get-account-settings --profile echovault --region us-east-2
sam validate --lint --template-file infra/template.yaml --profile echovault --region us-east-2
```

Run `mvn clean verify` from `backend/`. The resulting artifact is
`backend/target/echovault-backend.jar`. **`sam build` is not required**: both CodeUri
values point to this prebuilt shaded JAR relative to `infra/template.yaml`.

If browser credentials expire, the owner must run `aws login --profile echovault`
manually, complete browser authentication, and rerun STS. Never paste cached tokens,
create permanent keys, or store credentials in the repository.

Repeat the targeted resource inventory if deployment is delayed. Stop on conflicts
or AccessDenied; do not delete existing resources or infer permissions from the role name.

## Supply approved CIDRs locally

Do not put real addresses in source control or a committed samconfig file. In the
deployment terminal, ask the owner to supply comma-separated, canonical networks:

```sh
printf 'Approved source CIDRs (comma-separated, no spaces): '
IFS= read -r EV_APPROVED_CIDRS
export EV_APPROVED_CIDRS
python3 - <<'PY'
import ipaddress, os
values = os.environ.get('EV_APPROVED_CIDRS', '').split(',')
if not values or any(not value or value != value.strip() or '%' in value for value in values):
    raise SystemExit('Provide explicit, nonempty canonical CIDRs without spaces or zone IDs')
for value in values:
    if '/' not in value:
        raise SystemExit('Every source must include an explicit CIDR prefix')
    try:
        network = ipaddress.ip_network(value, strict=True)
    except ValueError:
        raise SystemExit('Invalid CIDR; review the owner-provided values') from None
    if network.prefixlen == 0:
        raise SystemExit('Unrestricted /0 networks are forbidden')
print('CIDR syntax validated; owner approval and narrow scope still required.')
PY
```

The template pattern additionally rejects empty and `/0` elements; AWS validates the
actual policy. Local IP syntax checking does not establish that a network is approved.
Do not proceed if validation fails, or broaden ranges to bypass a denied request.

## Proposed deployment — do not execute before explicit approval

From the repository root, with the approved CIDRs still in the terminal environment:

```sh
: "${EV_APPROVED_CIDRS:?Supply and validate approved CIDRs first}"
sam deploy \
  --template-file infra/template.yaml \
  --stack-name echovault-dev \
  --profile echovault \
  --region us-east-2 \
  --capabilities CAPABILITY_IAM \
  --parameter-overrides \
    Environment=dev \
    AllowedFrontendOrigin=http://localhost:5173 \
    "AllowedSourceCidrs=$EV_APPROVED_CIDRS" \
    PerFunctionReservedConcurrency=0 \
  --resolve-s3 \
  --s3-prefix echovault-dev \
  --confirm-changeset \
  --no-fail-on-empty-changeset
```

`CAPABILITY_IAM` acknowledges generated, unnamed Lambda execution roles. No named
IAM resources require `CAPABILITY_NAMED_IAM`. Keep rollback enabled (the default).

`--resolve-s3` can create `aws-sam-cli-managed-default` and its artifact bucket, and
uploads the JAR **before** the application change-set confirmation. Thus confirmation
is not a read-only boundary. The next approval must explicitly cover the SAM bootstrap,
artifact uploads, change-set creation, and deployment. Do not run this command even
with `--no-execute-changeset` at the preparation checkpoint. Do not run `sam package`
either, because it uploads artifacts.

An already approved, region-compatible artifact bucket could instead be supplied
with `--s3-bucket`; do not combine it with `--resolve-s3`. None was found during inspection.
Do not enable public bucket access. Inspect the displayed change set before answering
the confirmation prompt: expect only the application resources listed below. A denied
operation or unsupported Free-plan service is a blocker; do not upgrade the account or
add keys as a workaround without separate owner authorization.

Expected application resources: table and GSI, two functions, two execution roles,
Lambda invocation permissions, one REST API with GET/POST and generated OPTIONS,
API deployment/stage, and two log groups. The bootstrap bucket/stack is separate.
No table/index schema or replacement change was introduced in this checkpoint.

## Post-deployment inspection and smoke tests — not executed yet

Inspect stack status and outputs:

```sh
aws cloudformation describe-stacks --stack-name echovault-dev --profile echovault --region us-east-2
aws cloudformation describe-stack-resources --stack-name echovault-dev --profile echovault --region us-east-2
aws cloudformation describe-stack-events --stack-name echovault-dev --profile echovault --region us-east-2
```

Use `CapsuleCreationEndpoint` for both methods. Set `EV_API_URL` to that output.
After explicit live-test authorization, from an approved network:

```sh
python3 scripts/smoke-test.py --api-url "$EV_API_URL" --expect-empty
```

Use `--expect-empty` **only for a verified fresh recipient dataset**. On reruns, omit
it; existing records are valid and must not be deleted just to obtain an empty array.
The script defaults to profile `echovault`, region `us-east-2`, stack `echovault-dev`,
and the development origin. It creates exactly one synthetic capsule and prints its
ID for later conditional cleanup. It does not delete data or blindly retry POST.

Checks performed by the proposed script:

1. GET user2 returns 200 and an array; asserts `[]` only with `--expect-empty`.
2. POST user1 → user2 returns 201, UUID, PENDING, and exact creation response fields.
3. Strongly consistent operator CLI GetItem checks all eight stored String attributes,
   including private synthetic contents, creation time, and normalized unlock time.
   Item values are captured internally, not printed. This uses operator permissions,
   not the listing Lambda role.
4. Up to 30 recipient listing attempts, with bounded pauses, allow for GSI propagation.
   It checks inclusion for user2, exclusion for user1, metadata fields, ordering, and status.
5. All checked API responses exclude the unique full synthetic private message.
6. Invalid/past timestamps, missing/invalid demo identity, malformed JSON, and unsupported
   content types return 400/415 and the documented codes.
7. OPTIONS supports both GET and POST, the configured origin, Content-Type, and X-Demo-User.
   Actual success/application error responses also have CORS and no-store headers.
8. Three log checks with ingestion pauses search both custom groups for the unique
   private message without printing matching messages. Zero results establish only
   absence during that observation window, not proof against future logging changes.

From a genuinely **unapproved** source network, separately run the GET-only check:

```sh
python3 scripts/smoke-test.py --api-url "$EV_API_URL" --expect-denied
```

Expect 403 with no capsule created. Do not simulate the source with X-Forwarded-For:
the policy checks AWS's `aws:SourceIp`. If a second network is unavailable, mark this
check pending. Also verify a browser on approved IPv4/IPv6 networks and confirm that
an unlisted address family/network is blocked. Origin header checks alone are not a
browser integration test or an IP-policy enforcement test.

If an operation fails or POST has an uncertain result, retain the run marker/ID, inspect
the stack and logs, and stop before retrying or changing access ranges. Throttles and
the concurrency quota can legitimately produce 429/5xx under load; this is not a load test.

## Logs, credits, and manual owner checks

Read-only log inspection after deployment:

```sh
aws logs tail /echovault/echovault-dev/create --since 10m --profile echovault --region us-east-2
aws logs tail /echovault/echovault-dev/list --since 10m --profile echovault --region us-east-2
```

Do not enable request-body tracing or paste capsule records into logs. Review normal
logs as well as the sentinel search; ingestion delay can hide recent events.

The owner should check Billing and Cost Management / Free Tier and Credits before
and after each demonstration: remaining credits, expiry, service usage, and Free-plan
restrictions. Billing information is delayed; do not treat it as a real-time cutoff.
Review available free usage/credit alerts; do not create paid monitoring services here.
Sources: [AWS Free Tier tracking](https://docs.aws.amazon.com/awsaccountbilling/latest/aboutv2/tracking-free-tier-usage.html),
[reserved concurrency constraints](https://docs.aws.amazon.com/lambda/latest/dg/configuration-concurrency.html).

Cost sources include API requests (including preflight/denied requests where applicable),
Lambda invocations/duration, on-demand table/GSI reads/writes/storage, CloudWatch
ingestion/storage, and S3 artifact storage/requests. No exact cost or guaranteed credit
coverage is claimed. Rate/IP controls reduce exposure; they are not spending limits.

Manual owner checks remain: verify the reported Free plan/credits/expiry, billing-contact
alerts, account/root MFA, recovery access, and per-person temporary team access. Do not
share browser sessions, root credentials, or access keys. The role name alone does not
prove deploy/pass-role permissions. No billing plan, MFA, IAM user, or team setting was changed.

## Test-data cleanup and final teardown — proposals only

First record the exact synthetic capsule ID printed by the smoke script. Verify it
with a projected GetItem showing only ID/title before deleting. Never scan/delete all
recipient data or infer that every `PENDING` record is test data.

For a separately approved deletion, set `EV_CAPSULE_ID` and `EV_TEST_TITLE` to the exact
run's ID and `ev-smoke-...` title, then construct safe CLI JSON arguments:

```sh
: "${EV_CAPSULE_ID:?Use the smoke test's exact ID}"
: "${EV_TEST_TITLE:?Use the matching synthetic run title}"
export EV_CAPSULE_ID EV_TEST_TITLE
EV_DELETE_KEY=$(python3 -c 'import json,os; print(json.dumps({"capsuleId":{"S":os.environ["EV_CAPSULE_ID"]}}))')
EV_DELETE_VALUES=$(python3 -c 'import json,os; print(json.dumps({":title":{"S":os.environ["EV_TEST_TITLE"]}}))')
aws dynamodb delete-item \
  --table-name echovault-capsules-dev \
  --key "$EV_DELETE_KEY" \
  --condition-expression '#title = :title' \
  --expression-attribute-names '{"#title":"title"}' \
  --expression-attribute-values "$EV_DELETE_VALUES" \
  --profile echovault --region us-east-2
```

This permanently removes that record; the condition prevents deleting an unrelated ID
with a different title. GSI removal is eventually consistent. Do not execute now.

Before final stack deletion, inspect resources, outputs, and any data that must be
preserved. If separately approved after the presentation:

```sh
sam delete --stack-name echovault-dev --profile echovault --region us-east-2
```

Keep interactive confirmation enabled. The development table has default Delete
semantics: **all remaining capsules and the GSI are permanently deleted** with it.
Both custom log groups explicitly use Delete policies and are removed with the stack,
even if seven days have not elapsed. Functions, execution roles, permissions, API,
stage, and deployment are also removed. Do not assume a failed/rolled-back deployment
cleaned up every resource; inspect stack events/resources before retrying.

SAM may offer to remove artifacts; inspect its prompt/output. The shared
`aws-sam-cli-managed-default` stack/bucket is separate and can remain after application
deletion. Inspect bucket contents/versions and other stacks' usage before separately
approving prefix/object or bootstrap cleanup. Never empty a shared bucket indiscriminately.
No automatic backup/PITR is configured. Do not delete a table to resolve a deployment
conflict; stop and review ownership instead.

## Approval gate

Preparation is complete only after reviewing the actual validation report and supplying
approved CIDRs. A subsequent explicit approval must cover bootstrap/artifact writes,
change-set creation, reviewed deployment, and separately authorized live smoke tests.
No deployment action follows automatically from this document or local validation.
