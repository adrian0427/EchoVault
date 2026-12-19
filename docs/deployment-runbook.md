# EchoVault development deployment runbook

## Sprint 4 deployed — December 19, 2026 UTC (Batch 4B); operator hotfix (Batch 4D/4E)

The Sprint 4 application artifact is deployed to `echovault-dev`. The reviewed change set
`samcli-deploy1797639347/c7c5b0b4-9852-4735-a369-6c16207676f9` (9 Modify, 0 Add, 0 Remove, all
Replacement=False) was executed and reached `EXECUTE_COMPLETE`; the stack is `UPDATE_COMPLETE`
(updated `2026-12-19T00:24:29Z`). All six Lambdas run CodeSha256
`J+K0TPborPnXtb/ptIqH8tBz58WC25tVQLInb+Cd8iA=` (= base64 SHA-256 of the deployed JAR, 18,450,367
bytes), replacing the Sprint 3 artifact. Only the top-level SAM Description changed at the template
level; all stateful resources, IAM scope, API/stage/CIDRs, CORS and throttling were preserved. The
uploaded S3 artifact was downloaded and hash-verified independently before execution.

A later operator-only recovery discovery hotfix (committed `fa3a7b4`) produced a distinct corrected
operator JAR (18,450,396 bytes, base64 `cfOO6wKIVIeWUxVWVojhjxGa04x8F6DNqAvSpZDx9VM=`). It is **not**
deployed and redeployment is **not required**: the change is confined to the operator CLI and no
Lambda handler references it. See [Sprint 4 live verification](sprint-4-verification.md) for
preflight, provenance, recovery, cleanup and pending items. Earlier "not deployed" statements below
are historical.

## Sprint 4 Batch 1 local recovery — not deployed

[Failure recovery](failure-recovery.md) documents the new bounded, report-only-by-default
operator discovery/retry command, UNLOCKED-only recovery entry point, safe diagnostics,
local verification and the separately approved live recovery/DLQ plan. It reuses existing
conditional persistence and deterministic events; no application Scan permissions or AWS
resources were added. Earlier missing-recovery statements below describe historical
checkpoints. Actual live failed-publication recovery and DLQ replay remain unverified.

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

Sprint 2 scheduled creation is deployed through SAM as `echovault-dev` in
`us-east-2`, using profile `echovault`, at source commit `676dd19`. Batch 5B deployment
and Batch 5C scheduled invocation verification passed on December 9, 2026 Pacific
(December 10 UTC). Historical Sprint 1 and Batch 0 records below remain checkpoint
results. Future deployments, capsule creation and cleanup require separate authorization.

## Historical Sprint 3 Batch 5A consumer IAM correction

The corrected proposal was subsequently executed in Batch 5B. These identifiers and commands
are retained as review history, not instructions to execute the old change set again. Batch
5C verified the deployed application and the later network-only update; see the current
verification record linked above.

Reviewed December 17, 2026 Pacific, starting from clean `feat/sprint-3-backend` at
`5c62a194a6d36f29634e6aefb864aa9cf71fe11d`. Only the consumer role and these deployment /
[integration evidence](sprint-3-integration-verification.md#batch-5a-consumer-iam-correction--december-17-2026-pacific)
documents changed. No application rebuild was needed. Existing 872 backend / 51 frontend
tests, frontend lint/build and six-handler packaging evidence are reused, not new test runs.
SAM lint and git diff --check passed. The reused JAR remains **18,435,469 bytes**, SHA-256
`7031a61bec88ad67c25629e551dad06b6e851430639249e6cc3dee62ff5bcc18`.

STS confirmed account `626537716888` using profile `echovault`, region `us-east-2`.
Current IPv4 GET returned HTTP 200. All four deployed parameters, including the exact
three approved CIDR entries, were preserved; network values are deliberately omitted here.
Environment remains dev, origin http://localhost:5173, reservation parameter 0 (omit
reservations). API remains Regional IPv4 with matching allow and explicit deny conditions.
No network expansion was proposed.

### Rejected proposal — never execute

`arn:aws:cloudformation:us-east-2:626537716888:changeSet/samcli-deploy1797553267/d50488e3-2854-42a4-a097-eeb7d930b533`

The processed consumer role combined an exact-queue inline policy with managed
AWSLambdaSQSQueueExecutionRole, granting ReceiveMessage/DeleteMessage/GetQueueAttributes
on every queue. AWSLambdaBasicExecutionRole also granted account-wide log creation/writes.
The narrower inline Allow did not restrict these additional grants. This proposal remains
unexecuted and was not deleted; deletion needs separate authorization.

### Historical corrected proposal — unexecuted at Batch 5A review

New change-set ARN:

```text
arn:aws:cloudformation:us-east-2:626537716888:changeSet/samcli-deploy1797554164/26c28c63-282a-4a5d-8ef0-86076f781ac7
```

Status **CREATE_COMPLETE**, ExecutionStatus **AVAILABLE**. Created with SAM's explicit
`--no-execute-changeset`, existing artifact bucket/prefix and exact deployed parameters.
All six functions use the same previously verified artifact object; no rebuild occurred.
The source IAM correction remains uncommitted and is included in this proposal; the
starting commit identifies the application baseline, not a commit containing the correction.

Mandatory inspection of the fully transformed template confirmed:

| Consumer permission                               | Rejected effective grants                    | Corrected effective grants                                                |
| ------------------------------------------------- | -------------------------------------------- | ------------------------------------------------------------------------- |
| ReceiveMessage, DeleteMessage, GetQueueAttributes | All SQS queues, plus scoped inline Allow     | UnlockEventsQueue ARN only                                                |
| ChangeMessageVisibility                           | UnlockEventsQueue ARN                        | Removed; existing handler/mapping requires no custom visibility operation |
| PutItem                                           | NotificationsTable ARN                       | Same exact table ARN                                                      |
| CreateLogStream, PutLogEvents                     | All log resources via managed policies       | NotificationLogGroup ARN only                                             |
| CreateLogGroup                                    | All log resources                            | Removed; CloudFormation creates the group                                 |
| Managed policies                                  | BasicExecutionRole and SQSQueueExecutionRole | None                                                                      |

The explicit NotificationFunctionRole keeps the formerly generated logical ID, has no
custom RoleName and trusts only lambda.amazonaws.com through sts:AssumeRole. Function.Role
references its ARN; the function Policies property is removed. LogGroup.GetAtt Arn already
ends in `:*`, verified against live existing groups and the
[AWS return-value reference](https://docs.aws.amazon.com/AWSCloudFormation/latest/TemplateReference/aws-resource-logs-loggroup.html#aws-resource-logs-loggroup-return-values).
Use it directly to cover the managed group and its streams, without an additional suffix.
No consumer aggregate grant allows access to other queues or tables. The three required
SQS mapping permissions remain, as do batch size one and ReportBatchItemFailures.
Producer SendMessage remains exact-queue scoped; other IAM definitions are identical.

There are **33 processed resources**, the same logical IDs as the rejected proposal;
only NotificationFunctionRole's definition differs. The raw SAM template now has 20
resources because the role is explicit. Ref/GetAtt/Sub/DependsOn inspection found no cycle:
role → queue/table/log group, function → role, mapping → function/queue. No queue, table or
log group references the consumer function or role.

### Complete corrected resource-change matrix

This is the full resource-level describe-change-set result, including the two IAM ARN
dependency reevaluations. All modifications have Replacement=False. A dash indicates
replacement is not applicable to an addition/removal.

| Logical resource                                          | CloudFormation type             | Action | Replacement | Assessment                                                      |
| --------------------------------------------------------- | ------------------------------- | ------ | ----------- | --------------------------------------------------------------- |
| CapsuleApiDeploymentc30597cdf8                            | AWS::ApiGateway::Deployment     | Remove | —           | Expected obsolete snapshot; existing physical deployment ric442 |
| CapsuleApiDeploymentcd05d1dfc0                            | AWS::ApiGateway::Deployment     | Add    | —           | Expected new route snapshot                                     |
| CapsuleApiStage                                           | AWS::ApiGateway::Stage          | Modify | False       | Activate new API snapshot in dev                                |
| CapsuleApi                                                | AWS::ApiGateway::RestApi        | Modify | False       | Add detail/notification routes; retain API identity/policy      |
| CapsuleDetailFunctionGetCapsuleDetailPermissionStage      | AWS::Lambda::Permission         | Add    | —           | New detail route invocation                                     |
| CapsuleDetailFunctionRole                                 | AWS::IAM::Role                  | Add    | —           | Exact-table detail reads                                        |
| CapsuleDetailFunction                                     | AWS::Lambda::Function           | Add    | —           | Authorized private detail handler                               |
| CapsuleDetailLogGroup                                     | AWS::Logs::LogGroup             | Add    | —           | Seven-day detail logs                                           |
| CreateCapsuleFunctionRole                                 | AWS::IAM::Role                  | Modify | False       | Scheduler role ARN dependency reevaluation; policy unchanged    |
| CreateCapsuleFunction                                     | AWS::Lambda::Function           | Modify | False       | Combined application artifact                                   |
| ListCapsulesFunction                                      | AWS::Lambda::Function           | Modify | False       | Combined application artifact                                   |
| ListNotificationsFunctionListNotificationsPermissionStage | AWS::Lambda::Permission         | Add    | —           | New notifications route invocation                              |
| ListNotificationsFunctionRole                             | AWS::IAM::Role                  | Add    | —           | Exact-table Query                                               |
| ListNotificationsFunction                                 | AWS::Lambda::Function           | Add    | —           | Recipient notification listing                                  |
| ListNotificationsLogGroup                                 | AWS::Logs::LogGroup             | Add    | —           | Seven-day listing logs                                          |
| NotificationFunctionRole                                  | AWS::IAM::Role                  | Add    | —           | Corrected explicit queue/table/log-group scope                  |
| NotificationFunctionUnlockEvents                          | AWS::Lambda::EventSourceMapping | Add    | —           | Existing declared batch-one SQS integration                     |
| NotificationFunction                                      | AWS::Lambda::Function           | Add    | —           | Existing declared consumer handler                              |
| NotificationLogGroup                                      | AWS::Logs::LogGroup             | Add    | —           | Seven-day consumer logs                                         |
| NotificationsTable                                        | AWS::DynamoDB::Table            | Add    | —           | Recipient/event-key notification persistence                    |
| SchedulerExecutionRole                                    | AWS::IAM::Role                  | Modify | False       | Unlock function ARN dependency reevaluation; policy unchanged   |
| UnlockCapsuleFunctionRole                                 | AWS::IAM::Role                  | Modify | False       | Exact capsule-table access and queue SendMessage                |
| UnlockCapsuleFunction                                     | AWS::Lambda::Function           | Modify | False       | Combined artifact, queue environment and 30-second timeout      |
| UnlockEventsDeadLetterQueue                               | AWS::SQS::Queue                 | Add    | —           | Encrypted 14-day DLQ                                            |
| UnlockEventsQueue                                         | AWS::SQS::Queue                 | Add    | —           | Encrypted four-day queue, visibility 120s, redrive count 3      |

Totals: **16 Add, 8 Modify, 1 Remove**, identical to the rejected proposal's resource matrix.
Only the obsolete stateless API deployment snapshot is removed. No existing table/GSI,
Scheduler group, API, function, stage or role is deleted/replaced. CapsuleTable/GSI have no
proposed changes; this finding does not add deletion protection or retention policies.
The API deployment/stage update activates the new routes; the source network policy itself
is unchanged. No unexpected destructive change or additional application IAM grant remains.

After preparation the live stack was still UPDATE_COMPLETE with its unchanged update
timestamp `2026-12-10T04:37:44.013000+00:00`; all 18 existing physical resource identities
matched the pre-preparation inventory. No new role, table, queue, mapping or Lambda was
applied. The rejected proposal also remained AVAILABLE/unexecuted.

### Historical Batch 5B execution commands

These commands were prepared, **not run**. Before execution, recheck account identity,
change-set availability, stack drift/parameters and continued approval of the exact ARN.
Do not rerun SAM as a substitute for executing the reviewed snapshot.

```bash
aws sts get-caller-identity --profile echovault --region us-east-2

aws cloudformation describe-change-set \
  --stack-name echovault-dev \
  --change-set-name arn:aws:cloudformation:us-east-2:626537716888:changeSet/samcli-deploy1797554164/26c28c63-282a-4a5d-8ef0-86076f781ac7 \
  --query '{Status:Status,ExecutionStatus:ExecutionStatus}' \
  --profile echovault --region us-east-2

aws cloudformation execute-change-set \
  --stack-name echovault-dev \
  --change-set-name arn:aws:cloudformation:us-east-2:626537716888:changeSet/samcli-deploy1797554164/26c28c63-282a-4a5d-8ef0-86076f781ac7 \
  --profile echovault --region us-east-2

aws cloudformation wait stack-update-complete \
  --stack-name echovault-dev --profile echovault --region us-east-2

aws cloudformation describe-stacks \
  --stack-name echovault-dev --query 'Stacks[0].{Status:StackStatus,Outputs:Outputs}' \
  --profile echovault --region us-east-2
```

After an approved execution, check the physical consumer role's attached/inline policies,
new log group/mapping status, code hashes for all six functions, table/GSI identities,
queue attributes, API endpoint/policy/stage and network GET/CORS. These read-only checks
precede separately approved Batch 5C capsule creation, invocation or message sends.

Recommendation: the identified IAM blocker is resolved in the prepared snapshot; proceed
to human review for separate Batch 5B execution authorization. Remaining risks are unmeasured
cold-start/concurrency/consumer latency, live SQS and retry/DLQ behavior, browser/network
limitations, and producer send/mark ambiguity with no automatic recovery before queue
acceptance. Exactly-once publication and automatic replay of retained Sprint 2 capsules
are not promised. Current local evidence is not live Sprint 3 acceptance evidence.
The IAM correction does not implement recovery stories #6/#90.

Suggested commit message (not executed):

```text
fix(infra): scope notification consumer IAM to stack resources (#32, #43)

Refs #5, #39, #70, #71
```

No staging, commit, push, change-set execution, Lambda invocation, capsule creation, SQS
message send, GitHub issue modification or deletion of the rejected change set occurred.

## Historical combined Sprint 3 local readiness — before deployment

PRs #91 and #92 were verified merged; origin/main was merged normally into the local
feat/sprint-3-backend branch. Combined fixes and evidence are in
[sprint-3-integration-verification.md](sprint-3-integration-verification.md), with a
[separate Briggs handoff](sprint-3-briggs-handoff.md). Historical Batch 1–3/deployed Sprint 2
records below remain dated checkpoints; their deferred-integration statements no longer
describe the current local composition.

The default Unlock Lambda now requires CAPSULE_TABLE_NAME and UNLOCK_EVENTS_QUEUE_URL,
lazily reuses DynamoDB/SQS clients, and publishes after a confirmed unlock. Queue URL is
Ref UnlockEventsQueue; producer IAM adds only sqs:SendMessage to GetAtt [UnlockEventsQueue,
Arn], retaining exact-table GetItem/UpdateItem. Unlock timeout is 30 seconds for at most
six 3-second SDK calls plus 12 seconds overhead. NotificationConfiguration shares the
bounded 3-second call/1-second attempt/two-attempt settings. NotificationFunction remains
20 seconds, with batch size reduced from ten to one; visibility remains 120 seconds,
max receive count 3, main retention four days and DLQ retention fourteen days. Partial
batch reporting, consumer IAM, seven-day logs, API/CIDRs/deny/CORS/throttles, table/GSI
and Scheduler infrastructure are preserved.

This work grants no AWS deployment or live test authorization. Before any separately
approved deployment, review the combined shaded artifact, exact preserved stack parameters,
transformed change set/dependencies, resource replacements and IAM. Verify quota/headroom
without assuming historical observations are current. Use the existing stack/profile/region
only after that review, and keep source CIDRs/origin/concurrency parameters unchanged unless
separately approved. Do not reuse the old invocation-only Sprint 2 smoke expectations as
proof of combined Sprint 3 behavior.

After later authorization, collect distinct evidence for scheduling/actual-time eligibility,
conditional unlock, SQS acceptance, consumer persistence/deduplication, recipient notification
retrieval and private-detail/browser authorization. Observe latency, account switching,
privacy-safe diagnostics, partial retry/DLQ behavior and automatic schedule deletion. Verify
physical resource identities and deployed code hashes. No such execution is claimed here.

Producer async retries remain zero/event age 300. Failures before queue acceptance are not
covered by the consumer DLQ; send/mark ambiguity can cause same-ID duplicate publication.
Conditional consumer writes deduplicate persistence, not SQS sends. Stories #6/#90 still own
dedicated recovery/replay; no automatic recovery or retained Sprint 2 capsule replay is promised.

## Local Sprint 3 Batch 3 producer — integration not deployable yet

Story #5 / Tasks #66, #67, #70 implement a testable SQS producer path with conditional
publication marking. See [contract, failure windows and teammate checklist](unlock-notifications.md)
and [local verification](sprint-3-batch-3-verification.md). No live AWS resources were accessed.
Developer B's actual queue/DLQ/consumer/table and deduplication remain unverified.

The SAM template and active default Unlock composition remain Batch 2 state-only.
Do not treat the presence of SQS classes in the JAR as active/deployable queue integration.
Batch 4 must review real queue logical IDs/URL/ARN, add UNLOCK_EVENTS_QUEUE_URL and
exact-queue sqs:SendMessage only, activate lazy publishing composition, and reassess timeout.
The full six-call nominal SDK budget is 18 seconds; 30 seconds is proposed before activation,
with cold-start/provider headroom requiring measurement. Async retries remain 0/300 seconds.
All existing exact-table IAM, API restrictions, routes, Scheduler behavior and logs are preserved.

Future authorized live verification must separately establish queue acceptance, consumer
conditional persistence/deduplication and recipient UI access. Same-ID duplicate sends remain
possible. No dedicated #90 recovery/replay/redrive tooling is implemented or automatic
recovery promised; retained Sprint 2 schedules will not replay. Historical evidence below
is preserved. No deployment or new smoke run is authorized by this documentation.

## Local Sprint 3 Batch 2 checkpoint — not deployed

Story **#5**, Tasks **#63**, **#64**, **#65**, **#70** implement the existing scheduled
target's real unlock service, timestamp validation and conditional updates. Batch 1 detail
retrieval remains local too. See [workflow and timeout calculation](capsule-scheduling.md#sprint-3-batch-2--locally-implemented-not-deployed)
and [local acceptance evidence](sprint-3-batch-2-verification.md). This checkpoint performs
no AWS calls, capsule creation, Lambda invocation, deployment or change-set preparation.
Historical deployment/results below remain unchanged.

Before a separately authorized deployment, verify the reviewed shaded JAR, all local tests
and SAM lint, then inspect a non-executing change set with existing stack parameters/CIDRs.
Expect only the existing Unlock function's application changes, table environment,
20-second timeout and exact-table GetItem/UpdateItem permissions, plus any still-undeployed
Batch 1 detail function/route/log resources. Preserve IPv4 Regional API, deny/allowlist,
CORS, GSI/table identity, Scheduler target/group/role restrictions, automatic schedule
deletion, seven-day logs and unrelated IAM. Review SAM-generated dependencies and all
replacement/deletion behavior before execution; local lint cannot prove a live change set.

After future authorized deployment, independently verify function hash/configuration,
scoped IAM, unchanged API policy and table/GSI, then use separately approved synthetic
content to observe one scheduled transition. Verify original timestamps and message without
printing private content; actual unlockedAt must follow the original schedule, publication
must start false, a repeated invocation must preserve both, and only recipient detail may
return content. Observe structured outcome logs, bounded execution and schedule deletion.
No such live test is authorized or claimed here. The existing Sprint 2 smoke script expects
an invocation-only marker/final LOCKED record and must not be reused unchanged as proof of
Sprint 3 unlock behavior.

Async function retries remain 0/event age 300 seconds. Failed/early/missing processing can
leave records locked after automatic schedule deletion; no durable replay, DLQ, SQS
publication or notification delivery exists in Batch 2. Do not expect retained Sprint 2
capsules to unlock automatically. Developer B network access remains unverified.

## Historical Sprint 2 deployment and runtime verification

Reviewed change set `samcli-deploy1796876783` reached EXECUTE_COMPLETE; stack
UPDATE_COMPLETE. Seven resources were added, five modified, and only the obsolete
API deployment snapshot removed. All other original physical identities, including
API, table/GSI and existing logs, were retained. All three Lambda code hashes matched
the approved artifact. The dedicated Scheduler group and constrained IAM were verified.
Regional IPv4, explicit source-IP Deny, CORS and throttling were retained. One approved
development IPv4 `/32` was added while preserving all existing CIDRs; no addresses are
recorded here. GET and GET/POST OPTIONS returned HTTP 200.

Production creation requires scheduling configuration and has no unscheduled fallback.
Creation/listing/temporary-target timeouts are 25/20/5 seconds. The two-minute original
requested lead is checked before persistence; only the schedule expression is rounded
up to a UTC minute. See [production configuration](capsule-scheduling.md#batch-4-production-configuration-and-timeout-budget)
and [SAM/IAM](capsule-scheduling.md#sam-and-iam-configuration).

Batch 5C created exactly one successful synthetic capsule:
`6aec066e-0431-4640-8e12-fb99677da93b`, user1 → user2, HTTP 201/LOCKED.
Requested `2026-12-10T04:51:36.184784Z`; effective schedule `2026-12-10T04:52:00Z`;
matching invocation marker `2026-12-10T04:52:30.387Z`. GetSchedule subsequently returned
ResourceNotFoundException, and a final strong read remained LOCKED. Recipient metadata,
isolation, historical records, negative validation and bounded privacy checks passed.
The scoped GSI negative-write snapshot cannot prove absolute absence of another
base-table write. See [durable excerpts and acceptance mapping](sprint-2-verification.md).

**The temporary target logs invocation only. Completed schedules auto-delete, leaving
Sprint 2 capsules LOCKED with no automatic Sprint 3 replay. Use synthetic content only.**

The capsule is retained; neither deletion nor another smoke run is authorized by this
documentation update. Browser scheduled creation and Developer B access remain
unverified. Teammate PR approval remains pending.

## Deployment verification summary (historical Sprint 1)

**Sprint 1 backend verification passed:** `echovault-dev` is `UPDATE_COMPLETE` in
`us-east-2`, with two healthy Java 21 Lambda functions and an active DynamoDB table/GSI.
At that checkpoint, automated reports showed **293 passing tests, zero failures/errors/skips**.
Live POST returned HTTP 201 with UUID v4/PENDING and correct eight-attribute persistence;
GET returned HTTP 200 with exact metadata, empty-list behavior, recipient isolation, and
private message exclusion. Validation, HTTP-level CORS preflight, seven-day log retention,
and observed log privacy passed. The empty `ExclusiveStartKey` defect was fixed and
regression tested before redeployment. At Batch 5B, browser integration and
unapproved-network denial were untested; demo users were not authenticated, GSI reads
were eventually consistent, billing/MFA were not independently verified, and one
synthetic capsule remained stored. Later Batch 0 Chrome verification is recorded below.

This summary and the record below can be referenced from the Sprint 1 pull request and
issues #10, #13, #30, #31, #41 and parent stories #1 and #3. No issue closure is implied.

## Verified deployment baseline (historical Sprint 1)

- CloudFormation stack: `echovault-dev`, **UPDATE_COMPLETE**, all 12 application resources
  in successful creation/update states at Batch 5B inspection.
- Tool versions recorded during preparation: AWS CLI 2.38.6, SAM CLI 1.174.1,
  Java 21.0.2, Maven 3.9.15. These are historical observations, not tool requirements.
- Both deployed functions were Active with successful last updates, Java 21 runtime,
  512 MB memory, 20-second timeout, and no VPC attachment.
- Both deployed code hashes matched the local shaded JAR, size **16,577,682 bytes**.
- Existing Surefire reports: **293 tests, all passing**. Tests were not rerun during
  Batch 5B or this documentation cleanup. The guarded template previously passed SAM lint;
  infrastructure was not changed during runtime remediation or Batch 5B.
- DynamoDB table `echovault-capsules-dev` and GSI `recipientId-index`: **ACTIVE**;
  on-demand capacity, table partition key `capsuleId`, GSI partition key `recipientId`
  and sort key `unlockDateTime`, INCLUDE projection `title`, `senderId`, `status`.
- Lambda account concurrency quota: **10**; neither function has reserved concurrency.
- Billing, credits, and MFA settings were not independently verified during Batch 5B.

| Function | Deployed name                                      | Handler                                                 |
| -------- | -------------------------------------------------- | ------------------------------------------------------- |
| Creation | `echovault-dev-CreateCapsuleFunction-xTeglBvKG0PL` | `edu.echovault.api.CreateCapsuleHandler::handleRequest` |
| Listing  | `echovault-dev-ListCapsulesFunction-sBfo28SnXJJq`  | `edu.echovault.api.ListCapsulesHandler::handleRequest`  |

Both use `CAPSULE_TABLE_NAME=echovault-capsules-dev` and
`ALLOWED_FRONTEND_ORIGIN=http://localhost:5173`; listing additionally uses
`RECIPIENT_INDEX_NAME=recipientId-index`.

## Batch 5B live verification record

This historical **Sprint 1 Batch 5B** record is separate from Sprint 2 Batch 5B above.
The prepared `scripts/smoke-test.py` passed during **2026-12-04 05:18:35–05:19:14 UTC**
(December 3 in America/Los_Angeles). It created exactly one synthetic capsule and did
not retry creation or delete data. Values of the private message were never printed.

| Check                                | Verified result                                                                                                                                            |
| ------------------------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Initial user2 GET                    | HTTP 200, `[]`; `--expect-empty` was not used                                                                                                              |
| POST user1 → user2                   | HTTP 201, UUID v4, `PENDING`                                                                                                                               |
| Creation response fields             | Exactly `id`, `title`, `recipient`, `unlockDateTime`, `status`                                                                                             |
| Strongly consistent operator GetItem | All eight String attributes matched: `capsuleId`, `senderId`, `recipientId`, `title`, `message`, `createdAt`, `unlockDateTime`, `status`                   |
| Recipient GET                        | HTTP 200; test capsule appeared on the first post-creation poll                                                                                            |
| Isolation                            | Capsule excluded from user1's listing; `?recipient=user2` could not override the user1 header                                                              |
| Metadata fields                      | Exactly `id`, `title`, `sender`, `unlockDateTime`, `status`; no private message or internal fields                                                         |
| Invalid/past unlock time             | HTTP 400, `VALIDATION_ERROR`                                                                                                                               |
| Missing/invalid demo identity        | HTTP 400, `INVALID_DEMO_USER`                                                                                                                              |
| Malformed JSON                       | HTTP 400, `INVALID_JSON`                                                                                                                                   |
| Unsupported content type             | HTTP 415, `UNSUPPORTED_MEDIA_TYPE`                                                                                                                         |
| GET/POST OPTIONS preflights          | HTTP 200, correct origin, GET/POST/OPTIONS, Content-Type and X-Demo-User                                                                                   |
| Application responses                | Configured CORS origin and `Cache-Control: no-store`; successful GET/POST had JSON Content-Type                                                            |
| CloudWatch privacy                   | Three delayed searches found no private-message matches; normal review of 19 creation and 15 listing events found no private-message or run-marker matches |

GSI propagation remains eventually consistent; first-poll visibility for this record is
not a latency guarantee. Operator GetItem verifies persisted data using operator credentials;
live POST and GET separately demonstrate successful writes/queries under the Lambda roles.
Earlier IAM simulation denial did not predict these successful operations and does not
justify speculative permission changes. Database failures and UUID collisions were not
induced during Batch 5B; those paths are covered by automated tests.

### Resolved pagination defect and diagnostics

The original first-page query explicitly supplied an empty `ExclusiveStartKey` map.
SDK 2.33.9 serialized it as `{}`, which DynamoDB rejected as an invalid starting key;
the application translated the failure to a sanitized HTTP 503. Commit `b1bb9c2` omits
the key on the first page and supplies it only for nonempty continuation keys. After
redeployment, live empty and populated recipient listings succeeded.

The 293-test baseline preserves the original 283 tests and adds two real-SDK serialization
regression tests plus eight storage diagnostic/privacy cases. Serialization is intercepted
before network transmission with dummy credentials. Existing pagination tests cover
continuation keys and empty intermediate pages; active AWS credentials are not needed.

Both handlers now log sanitized structured storage failures using Lambda's built-in logger:
operation, Lambda request ID, exception/root-cause classes, and available AWS error code,
HTTP status, service request ID, retryability, and attempt count. Arbitrary exception
messages, bodies, items, private contents, credentials, and tokens are excluded. Logging
failure cannot replace the safe HTTP response. The SLF4J NOP warning remains independent
of this logger. No storage failure occurred during the successful smoke run, so no live
failure diagnostic was generated. Log searches establish privacy only for the observed window.

### Batch 5B limitations and retained data (historical)

- Browser integration had not been performed at Batch 5B; later Chrome verification
  is recorded in the Batch 0 section below. HTTP-level preflights alone are not browser tests.
- Denial from an unapproved network has not been tested, including separate IPv4/IPv6 paths.
- Demo identities are account selectors, not authenticated users.
- GSI reads are eventually consistent; use bounded GET retries, never blind POST retries.
- Billing, credit balances, and MFA settings were not independently verified during Batch 5B.
- One synthetic capsule remains: `b02f9bc9-96bf-44dc-83b3-3784fe3f9529`, title
  `ev-smoke-d5ddf355762e487696843c92e8e62c00`. Cleanup requires separate authorization.

## Frontend integration handoff

API base URL: `https://rlg90380r7.execute-api.us-east-2.amazonaws.com/dev`

Shared GET/POST endpoint:
`https://rlg90380r7.execute-api.us-east-2.amazonaws.com/dev/api/capsules`

The frontend now implements live POST and GET using `VITE_API_BASE_URL` from
`frontend/.env.local` (copy `frontend/.env.example`). It shares URL normalization,
uses the active demo identity for sender/recipient headers, and keeps the creation
recipient separate. POST sends JSON, handles errors without retries or mock fallback,
and confirms the returned status. All three statuses are supported; listing remains
metadata only. No credentials are included in the frontend.

Run `npm run dev` from `frontend/` and use exactly `http://localhost:5173`. Vite now
fails if port 5173 is occupied instead of moving to a different origin. Restart after
environment changes. See [the API integration observations](capsule-api.md#integration-diagnostic-observations-december-7-2026-americalos_angeles)
for the December 7 read-only checks: IPv4 GET and GET/POST preflights succeeded, while IPv6
GET and GET/POST preflights returned 403 AccessDeniedException with CORS headers present.
At the time of those probes, source policy denial was an inference; live CIDRs could
not be inspected because the AWS profile session expired. No deployed infrastructure
was changed during that verification. The confirmed follow-up and local template
change are recorded below.

The initial frontend implementation and mocked-fetch tests did not establish browser
verification and created no live capsules. Subsequent manual Chrome verification
created the capsule recorded below; no deletion is reported.

## IPv4-only classroom demonstration configuration — deployed

The owner subsequently confirmed that the approved IPv4 address still matches the
current public IPv4 address, while the current IPv6 address rotated away from its
approved `/128` CIDR. IPv4 GET succeeds with HTTP 200; IPv6 GET returns HTTP 403
`AccessDeniedException`. This confirms source IP policy denial as the browser
connectivity cause, rather than missing CORS headers.

For this classroom demonstration, the deployed configuration and local template specify
`EndpointConfiguration.Type: REGIONAL` and `IpAddressType: ipv4`. Using IPv4 avoids
the browser choosing a rotated, unapproved IPv6 source. At the December 7 IPv4-only
change, the restrictive
`AllowedSourceCidrs` policy, including its explicit Deny, was unchanged. Sprint 2
Batch 5B later preserved those CIDRs and added one separately approved IPv4 `/32`.
Existing
IPv6 CIDR entries may remain in the parameter; they do not enable IPv6 connectivity
on an IPv4-only endpoint. IPv4 access still requires an approved source network;
future IPv4 changes require the same narrow approval process.

The owner confirmed deployment of the IPv4-only configuration on December 7, 2026,
Pacific time. Normal terminal GET returned HTTP 200. Historical verification above
describes the earlier dual-stack endpoint. IPv6-only clients require IPv4 connectivity.
No public IP addresses are recorded here, and the source allowlist remains restrictive.

## Batch 0 manual browser verification — December 7, 2026, Pacific time

The owner reported successful manual verification in **Chrome at
http://localhost:5173**, following the IPv4-only deployment:

| Check                                 | Verified result                                                          |
| ------------------------------------- | ------------------------------------------------------------------------ |
| Live GET                              | Existing DynamoDB capsule metadata displayed in the received-capsules UI |
| Live POST                             | Created capsule `1d883ec2-9ff3-4b25-aefd-d990c992bdda`                   |
| Title                                 | `test3`                                                                  |
| Sender / recipient                    | `user2` / `user2`                                                        |
| Creation response status              | `PENDING`                                                                |
| Recipient listing after creation      | Newly created capsule appeared in user2's received-capsules page         |
| Received-list privacy                 | Private message contents were not displayed                              |
| Previous local automated verification | 32 frontend tests passed; lint and production build passed               |

These are owner-reported manual results, not a new automated or live test run during
this documentation update. The capsule above is retained test data; creating more
capsules or deleting this one requires separate authorization. The Batch 5B capsule
record above remains historical evidence and is not replaced by this record.

**Recommend Chrome for development and demonstration.** Safari continued returning
HTTP 403 during CORS preflight, while Chrome successfully created and retrieved
capsules. Safari Private Relay or IP privacy behavior is suspected but has not been
conclusively verified; do not describe that hypothesis as the confirmed cause.
Developer B's network access remains unverified. Chrome success on this tested network
does not establish access from another network or general cross-browser compatibility.
Manual coverage establishes the observed user2 flow and received-list privacy; other
account combinations, stale-response protection, and LOCKED/UNLOCKED rendering remain
supported by automated tests rather than this manual creation test.

## Safeguards and their limits

Current Sprint 2 inspection confirmed one on-demand table/GSI, three Java 21 functions,
one Regional IPv4 REST API and the dedicated Scheduler group/execution role. No queues,
provisioned concurrency, VPC/NAT, paid security service or real authentication was added.

- API methods use a best-effort throttle of 5 requests/second with burst 10 **per
  method**. This is not an aggregate billing cap or a guarantee against every burst.
- Three stack-managed CloudWatch log groups retain logs for seven days. API body
  tracing is explicitly disabled. Group names are stack-derived and supplied through
  Lambda LoggingConfig. The existing basic execution roles permit writing logs.
- CORS defaults to the exact development origin `http://localhost:5173`.
- `AllowedSourceCidrs` is required and has no default. An IP-conditioned Allow plus
  explicit Deny outside the approved ranges applies to every API method, including
  OPTIONS. There is no public fallback and no `/0` parameter value is allowed.
- The deployed API and local template select an IPv4-only Regional API. Historical
  Sprint 1 Batch 5B verification used dual-stack. Preserve existing approved CIDRs during
  future deployments; do not broaden them to bypass denials.
- Prefer a single approved IPv4 `/32` for each demonstration network. Shared NAT ranges
  also authorize other people on that network. VPNs, proxies, and network changes
  can change the source address AWS observes. Have the owner obtain/approve CIDRs;
  this runbook does not discover public addresses automatically.
- `PerFunctionReservedConcurrency=0` means **omit the property**, not reserve zero
  Lambda executions. The observed limit of 10 cannot support positive reservations:
  AWS requires 100 units left unreserved. Leave zero for this account. Only after a
  separate quota review may 1 or 2 be selected for each function. Enabling reservations
  for three
  functions requires sufficient headroom for all three. No quota change was requested.

CORS, IP restrictions, throttling, and concurrency controls are not authenticated
user identity. Anyone on an approved network can select either demo user. Use only
synthetic messages. Keep sessions short and inspect usage after demonstrations.

## Recheck before a future authorized deployment

These commands are read-only/local:

```sh
git status --short --branch
aws sts get-caller-identity --profile echovault --region us-east-2
aws lambda get-account-settings --profile echovault --region us-east-2
sam validate --lint --template-file infra/template.yaml --profile echovault --region us-east-2
```

Run `mvn clean verify` from `backend/`. The resulting artifact is
`backend/target/echovault-backend.jar`. **`sam build` is not required**: all three CodeUri
values point to this prebuilt shaded JAR relative to `infra/template.yaml`.

If browser credentials expire, the owner must run `aws login --profile echovault`
manually, complete browser authentication, and rerun STS. Never paste cached tokens,
create permanent keys, or store credentials in the repository.

Recheck the existing stack and resource inventory before any future deployment. Stop on
unexpected conflicts or AccessDenied; do not delete existing resources or infer permissions
from the role name.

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

## Future redeployment procedure — separate authorization required

For future redeployments, retain the stack's existing parameter values, especially
the complete `AllowedSourceCidrs` list; do not substitute new defaults or CIDRs. The
command below is a future procedure, not authorization to repeat the completed
Sprint 2 deployment. The prebuilt JAR must
match the intended backend baseline.

From the repository root, with the unchanged approved CIDRs still in the terminal environment:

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
is not a read-only boundary. Any future approval must cover artifact uploads, change-set
creation, deployment, and bootstrap creation if needed. Documentation cleanup does not
authorize this command, even with `--no-execute-changeset`, or `sam package`, which also
uploads artifacts.

An already approved, region-compatible artifact bucket could instead be supplied
with `--s3-bucket`; do not combine it with `--resolve-s3`. Recheck the existing deployment's
artifact bucket before selecting an alternative.
Do not enable public bucket access. Inspect the displayed change set before answering
the confirmation prompt: expect only the application resources listed below. A denied
operation or unsupported Free-plan service is a blocker; do not upgrade the account or
add keys as a workaround without separate owner authorization.

Historical deployed application resources: table and GSI, two functions, two execution roles,
Lambda invocation permissions, one REST API with GET/POST and generated OPTIONS,
API deployment/stage, and two log groups. The bootstrap bucket/stack is separate.
No table/index schema or replacement change was introduced during runtime remediation.
The deployed Sprint 2 stack additionally contains the Scheduler group/execution role,
third Lambda and its logging role/log group, and asynchronous invocation configuration.
Do not use the historical Sprint 1 resource count to review a future change set.

## Repeat inspection and smoke-test procedure

Sprint 1 Batch 5B and Sprint 2 Batch 5B/5C results are recorded above. Rerunning the
full smoke script creates another
capsule and requires new authorization; no repeat execution is part of this cleanup.

Inspect stack status and outputs:

```sh
aws cloudformation describe-stacks --stack-name echovault-dev --profile echovault --region us-east-2
aws cloudformation describe-stack-resources --stack-name echovault-dev --profile echovault --region us-east-2
aws cloudformation describe-stack-events --stack-name echovault-dev --profile echovault --region us-east-2
```

Use `CapsuleCreationEndpoint` for both methods:

```sh
EV_API_URL='https://rlg90380r7.execute-api.us-east-2.amazonaws.com/dev/api/capsules'
```

After separate live-test authorization, from an approved network:

```sh
python3 scripts/smoke-test.py --api-url "$EV_API_URL" --creation-mode scheduled --unlock-delay-seconds 300
```

Use `--expect-empty` **only for a verified fresh recipient dataset**. On reruns, omit
it; existing records are valid and must not be deleted just to obtain an empty array.
The script defaults to profile `echovault`, region `us-east-2`, stack `echovault-dev`,
and the development origin. Its legacy default is for historical Sprint 1 verification;
use the explicit scheduled mode above for the current deployment. It creates exactly
one successful synthetic capsule plus negative validation requests and prints its
ID for later conditional cleanup. It does not delete data or blindly retry POST.

Checks performed by scheduled mode (passed during Sprint 2 Batch 5C; the historical
Sprint 1 run above used legacy mode):

1. GET user2 returns 200 and an array; asserts `[]` only with `--expect-empty`.
2. POST user1 → user2 returns 201, canonical UUID, LOCKED and exact creation fields;
   GetSchedule checks deterministic identity, target/role, UTC minute, retries and DELETE.
3. Strongly consistent operator CLI GetItem checks all eight stored String attributes,
   including private synthetic contents, creation time, and normalized unlock time.
   Item values are captured internally, not printed. This uses operator permissions,
   not the listing Lambda role.
4. Up to 30 recipient listing attempts, with bounded pauses, allow for GSI propagation.
   It checks inclusion for user2, exclusion for user1, metadata fields, ordering, and status.
5. All checked API responses exclude the unique full synthetic private message.
6. Invalid/past timestamps, missing/invalid demo identity, malformed JSON, and unsupported
   content types return 400/415 and the documented codes. Scheduled mode also checks
   a near-term timestamp returns 400 VALIDATION_ERROR after a LOCKED success.
7. OPTIONS supports both GET and POST, the configured origin, Content-Type, and X-Demo-User.
   Actual success/application error responses also have CORS and no-store headers.
8. Three log checks with ingestion pauses search all three custom groups for the unique
   private message without printing matching messages. Zero results establish only
   absence during that observation window, not proof against future logging changes.

The smoke script alone does not wait for target execution. Sprint 2 Batch 5C separately
used a bounded read-only observer, matched the CloudWatch capsule/request ID, required
ResourceNotFoundException after execution and strongly read final LOCKED state. Durable
[schedule and invocation excerpts](sprint-2-verification.md#actual-scheduled-invocation)
remain available without the temporary observer files. The observer deadline was ten
minutes after effective time; missing logs or access/auth failures did not count as success.

From a genuinely **unapproved** source network, separately run the GET-only check:

```sh
python3 scripts/smoke-test.py --api-url "$EV_API_URL" --expect-denied
```

Expect 403 with no capsule created. Do not simulate the source with X-Forwarded-For:
the policy checks AWS's `aws:SourceIp`. If a second network is unavailable, mark this
check pending. After the IPv4-only update, verify a browser on the approved IPv4
network and confirm that an unapproved IPv4 network is denied. IPv6 connectivity
is not expected; the earlier IPv6 denial observations are historical results. Origin
header checks alone are not a browser integration test or an IP-policy enforcement test.

If an operation fails or POST has an uncertain result, retain the run marker/ID, inspect
the stack and logs, and stop before retrying or changing access ranges. Throttles and
the concurrency quota can legitimately produce 429/5xx under load; this is not a load test.

## Logs, credits, and manual owner checks

Read-only log inspection after deployment:

```sh
aws logs tail /echovault/echovault-dev/create --since 10m --profile echovault --region us-east-2
aws logs tail /echovault/echovault-dev/list --since 10m --profile echovault --region us-east-2
aws logs tail /echovault/echovault-dev/unlock --since 10m --profile echovault --region us-east-2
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
All three custom log groups explicitly use Delete policies and are removed with the stack,
even if seven days have not elapsed. Functions, execution roles, permissions, API,
stage, deployment and Scheduler group are also removed. Review dynamic schedules
before any separately approved teardown; no teardown is authorized here. Do not assume
a failed/rolled-back deployment
cleaned up every resource; inspect stack events/resources before retrying.

SAM may offer to remove artifacts; inspect its prompt/output. The shared
`aws-sam-cli-managed-default` stack/bucket is separate and can remain after application
deletion. Inspect bucket contents/versions and other stacks' usage before separately
approving prefix/object or bootstrap cleanup. Never empty a shared bucket indiscriminately.
No automatic backup/PITR is configured. Do not delete a table to resolve a deployment
conflict; stop and review ownership instead.

## Future action authorization

Sprint 1 historical verification and Sprint 2 deployment/live scheduling verification
are complete. Future deployment, artifact uploads, change sets, additional capsule
creations, and cleanup require separate
authorization. No AWS action follows automatically from this document or local validation.
Batch 0 Chrome creation and retrieval are verified as reported above. Safari preflight
403 and Developer B's unverified network access remain limitations. No further AWS
actions are authorized by this documentation update.
