# Sprint 3 Verification

## 1. Scope and provenance

This document records verification evidence for EchoVault's Sprint 3 user journey and related failure handling.

The verification covers:

- Capsule creation and persistence.
- Locked capsule access restrictions.
- Scheduled capsule unlocking.
- Unlock event publishing and notification processing.
- Notification retrieval.
- Authorized message retrieval after unlocking.
- Isolation between demo accounts.
- Duplicate unlock and notification event handling.
- Frontend loading, error, and retry behavior.
- Automated testing and production build verification.

Evidence comes from two sources:

1. Backend live AWS verification performed by Adrian during Sprint 3 Batch 5C.
2. Frontend automated testing and build verification performed locally.
3. Briggs’s independent deployed-API browser walkthrough, preserved from merged PR #94.

Briggs authored the original report in PR #93; this closeout preserves that report and
PR #94’s eight browser scenarios, and supplements them with Adrian’s saved Batch 5C evidence.

Live AWS verification used deployed infrastructure in `us-east-2`. The deployed backend Lambda functions were reported to match commit `99fd949`.

Historical automated test results are identified separately from tests run during this verification. No raw API responses, private message contents, full database records, or raw logs are included.

## 2. Automated verification

### Backend

The backend verification report records 872 previously passing automated tests at the reviewed source baseline.

These historical results include coverage for:

- Capsule creation and validation.
- Conditional capsule state transitions.
- Recipient authorization.
- Unlock processing.
- Notification publishing and persistence.
- Duplicate event handling.
- Failure handling and recovery-related behavior.

These tests were not rerun as part of the Batch 5C live AWS verification.

### Frontend

Briggs separately reported the following frontend baseline in PR #93. These 45 tests
are not the current combined total. The additional failure-handling tests are not present
in the fetched published frontend snapshots; do not infer their integration from this report:

| Test file | Tests passed |
|---|---:|
| `src/api/capsuleApi.test.ts` | 21 |
| `src/components/Notifications.test.tsx` | 5 |
| `src/components/ReceivedCapsules.test.tsx` | 5 |
| `src/App.test.tsx` | 14 |
| **Total** | **45** |

The frontend tests cover:

- API behavior and error handling.
- Received capsule loading and retrieval failures.
- Notification loading and refresh failures.
- Error messages and retry behavior.
- Preserving existing notifications when a refresh fails.
- Application-level integration of retrieval failures and retries.

The production build also completed successfully using:

```bash
npm run build
```

This runs TypeScript project compilation and the Vite production build.

## 3. Capsule creation and persistence

**Expected result**

- A valid capsule creation request should succeed.
- The capsule should be persisted with a `LOCKED` status.
- The response should identify the capsule and its scheduled unlock time.
- Private message contents should not be exposed in the creation response.

**Actual result**

Adrian verified capsule creation against deployed AWS infrastructure.

The primary synthetic capsule:

- Was successfully created through the API.
- Returned HTTP 201.
- Was persisted in DynamoDB with `LOCKED` status.
- Retained its requested recipient, title, and unlock time.
- Did not expose the private message in the creation response.

Additional invalid creation requests were rejected with validation errors. No successful creation was reported for those invalid requests.

## 4. Locked capsule access

**Expected result**

- The intended recipient should see capsule metadata before unlocking.
- The recipient must not retrieve the private message while the capsule is locked.
- Other demo accounts must not access the capsule.

**Actual result**

Live API verification confirmed:

| Scenario | Expected result | Actual result |
|---|---|---|
| Recipient views received capsules | Capsule metadata visible | Passed |
| Recipient opens locked capsule | Access denied | HTTP 403 |
| Sender attempts recipient-only detail access | Not found | HTTP 404 |
| Other demo account attempts access | Not found | HTTP 404 |
| Notification list before unlocking | No premature notification | Passed |

The capsule remained locked before its scheduled unlock. Private message contents were not included in list responses or error responses.

## 5. Scheduled unlocking

**Expected result**

- A valid capsule should receive a scheduled EventBridge invocation.
- The Unlock Lambda should transition the capsule from `LOCKED` to `UNLOCKED`.
- The original capsule information and scheduled unlock time should remain unchanged.
- Completed schedules should be automatically deleted.

**Actual result**

Adrian verified the natural EventBridge scheduled invocation using deployed AWS infrastructure.

The verification confirmed:

- The schedule targeted the deployed Unlock Lambda.
- The scheduled invocation occurred naturally, without a manual invocation beforehand.
- The Lambda successfully transitioned the capsule to `UNLOCKED`.
- The persisted unlock timestamp reflected the actual transition.
- The original capsule metadata and message contents remained unchanged.
- The completed EventBridge schedule was automatically removed.

The self-addressed capsule scenario was also successfully verified.

## 6. Notification delivery and persistence

**Expected result**

- A successful unlock should publish an unlock event to SQS.
- The Notification Lambda should process the event.
- A notification should be persisted for the intended recipient.
- The notification should not contain the private capsule message.
- The recipient should be able to retrieve the notification.

**Actual result**

Live AWS verification confirmed:

- The Unlock Lambda published the unlock event.
- SQS delivered the event to the Notification Lambda.
- The Notification Lambda successfully processed the event.
- A notification was persisted in DynamoDB.
- The notification contained the expected capsule and recipient metadata.
- The recipient successfully retrieved the notification through the API.
- The notification did not expose the private message contents.

The deployed SQS event source mapping was enabled and configured for partial batch failure reporting.

## 7. Message retrieval after unlocking

**Expected result**

- The intended recipient should retrieve the private message after unlocking.
- The returned capsule should have `UNLOCKED` status.
- Other demo accounts should remain unauthorized.

**Actual result**

Live API verification confirmed:

- The recipient received HTTP 200 when retrieving the unlocked capsule.
- The response contained the expected capsule details and original private message.
- The capsule status was `UNLOCKED`.
- The sender's and other demo account's unauthorized detail requests returned HTTP 404.
- Other accounts did not see the capsule in their received capsule or notification lists.

This verified the backend authorization and retrieval path after unlocking.

## 8. Account switching and frontend behavior

**Expected result**

- Switching demo accounts should not expose another account's private capsule information.
- Loading, error, and retry states should be handled by the interface.
- Existing notifications should remain visible if a refresh fails.
- The intended recipient should be able to open the message after its scheduled unlock.

**Actual result**

The backend live verification confirmed recipient isolation across both demo accounts.

Adrian also reported limited headless Chrome checks, including application loading, clearing a private draft after account switching, and successful repeated notification polling.

The local frontend test suite verified retrieval failures, loading states, error messages, retries, and notification refresh failures.

### Independent browser walkthrough — December 18, 2026

A complete independent browser walkthrough was performed using the local Vite frontend connected to the deployed AWS development API in `us-east-2`. The configured API endpoint was `https://rlg90380r7.execute-api.us-east-2.amazonaws.com/dev`.

The walkthrough used two demo accounts and a capsule scheduled to unlock at 1:54 PM Pacific.

| Scenario | Expected result | Actual result |
|---|---|---|
| Application loading | Application loads successfully | Passed |
| Capsule creation as User 1 | Capsule created with `LOCKED` status and correct recipient and unlock time | Passed |
| Received capsule as User 2 | Recipient can see the locked capsule | Passed |
| Locked message access | Private message remains inaccessible | Passed; clicking the locked capsule did not open it |
| Scheduled unlocking | Capsule becomes `UNLOCKED` after its scheduled time | Passed; status changed naturally |
| Notification delivery | User 2 sees an unlock notification | Passed |
| Unlocked message retrieval | User 2 can open the capsule and read the original message | Passed |
| Account switching and privacy | User 1 cannot see or access User 2's received capsule or notification | Passed |

All eight browser scenarios passed. The scheduled unlock was observed without manually triggering the unlock process.

This walkthrough supplements the automated frontend tests and Adrian's earlier headless browser checks with an independent end-to-end browser verification of the recipient experience.

## 9. Duplicate event handling and idempotency

**Expected result**

- Repeated unlock processing should not create another unlock transition.
- Duplicate notification events should not create duplicate notifications.
- Existing timestamps and notification data should remain unchanged.

**Actual result**

Adrian performed controlled duplicate tests against deployed AWS infrastructure.

The duplicate Unlock Lambda invocation:

- Returned an `ALREADY_UNLOCKED` outcome.
- Did not change the original unlock timestamp.
- Did not create another notification.
- Preserved the existing publication state.

The duplicate SQS event:

- Was accepted by the queue.
- Was processed by the Notification Lambda.
- Did not create or overwrite a second notification.
- Preserved the original notification record.

The implementation uses conditional DynamoDB persistence to prevent duplicate notification records.

These results demonstrate idempotent handling in the tested scenarios. They do not establish exactly-once SQS delivery or exactly-once event publication.

## 10. AWS service failure handling

**Expected result**

- The application should provide useful errors when capsule or notification retrieval fails.
- Users should have a way to retry failed requests.
- Existing notification data should not disappear merely because a refresh fails.
- Backend publication failures should not incorrectly reverse a completed unlock.

**Actual result**

Frontend failure behavior was verified through automated tests:

- Received capsule retrieval failures display an error.
- Users can retry failed capsule retrieval.
- Notification retrieval failures display an error.
- Users can retry notification retrieval.
- Existing notifications remain visible when a background refresh fails.

Backend automated tests historically covered mocked storage and SQS failure scenarios, including unlock write failures, publication failures, and uncertain outcomes.

The live AWS Batch 5C verification did not deliberately inject DynamoDB, EventBridge, or SQS service failures. It verified successful lifecycle behavior and controlled duplicate processing.

A live failed-publication recovery scenario has not yet been demonstrated. Durable detection and operator recovery for an unlock whose notification was not successfully published remain outstanding.

## 11. Dead-letter queue and recovery limitations

The SQS dead-letter queue and redrive configuration were inspected and verified as deployed infrastructure.

However, the verification did not deliberately exhaust message retries, inspect a real failed message in the DLQ, or perform a DLQ replay.

The following work remains outstanding:

- Durable detection of an unlock with an unconfirmed notification publication.
- A bounded operator recovery procedure.
- Live verification of failed-publication recovery.
- Controlled DLQ failure and replay verification.
- Recovery diagnostics and operational documentation.

These limitations are tracked separately under Sprint 4 recovery work, including issue #90.

Duplicate prevention and failure recovery are separate concerns. Passing duplicate-processing tests does not demonstrate that failed notification publication can be recovered.

## 12. Runtime observations

The live verification report recorded successful execution of the primary lifecycle and the optional self-addressed lifecycle.

It also recorded Lambda execution durations, scheduled invocation timing, notification persistence timing, and duplicate-processing observations.

These are observations from individual verification runs, not performance guarantees or formal latency benchmarks.

No end-to-end HTTP performance guarantee is inferred from individual Lambda execution durations.

## 13. Acceptance matrix

| Verification area | Result | Evidence / limitation |
|---|---|---|
| Capsule creation and LOCKED persistence | Passed | Live AWS API and DynamoDB verification |
| Locked capsule access restriction | Passed | Live recipient detail request returned 403 |
| Unauthorized capsule access | Passed | Live API verification returned 404 |
| Scheduled EventBridge invocation | Passed | Natural scheduled invocation verified |
| Conditional LOCKED-to-UNLOCKED transition | Passed | Live DynamoDB state verification |
| Automatic schedule cleanup | Passed | Completed schedule no longer existed |
| SQS unlock event publishing | Passed | Live primary lifecycle |
| Notification Lambda processing | Passed | Live SQS consumer invocation |
| Notification persistence and retrieval | Passed | Live DynamoDB and API verification |
| Authorized unlocked-message retrieval | Passed | Live recipient API request returned 200 |
| Demo account isolation | Passed | Live API verification across both accounts |
| Duplicate unlock processing | Passed | Controlled duplicate invocation |
| Duplicate notification processing | Passed | Controlled duplicate SQS delivery |
| Frontend loading and retrieval failures | Reported separately | Briggs’s 45-test baseline; published combined suite is recorded below |
| Frontend retry behavior | Reported separately | Preserve Briggs’s reported baseline; additional tests pending publication/integration |
| Frontend production build | Passed | `npm run build` |
| Live AWS service-failure injection | Not verified | No deliberate live service failure injection |
| Failed-publication recovery | Not verified | Sprint 4 recovery work remains |
| Actual DLQ exhaustion and replay | Not verified | Configuration inspected; runtime recovery not exercised |
| Full independent browser walkthrough | Passed | 8 manual browser scenarios; local frontend connected to deployed AWS development API |

## 14. Remaining limitations

The following must not be represented as completed verification:

1. Live injection of DynamoDB, EventBridge, or SQS service failures.
2. Live failed-notification-publication recovery.
3. Durable detection and operator recovery of missing notification publication.
4. Actual DLQ exhaustion, inspection, and replay.

The primary AWS lifecycle and controlled duplicate scenarios passed, but those results do not replace the outstanding recovery work.

## 15. Review recommendation

The evidence supports the successful primary capsule lifecycle:

1. Create and persist a locked capsule.
2. Enforce locked-access restrictions.
3. Invoke the Unlock Lambda through EventBridge.
4. Transition the capsule to unlocked.
5. Publish and process the SQS event.
6. Persist and retrieve the recipient notification.
7. Allow the authorized recipient to retrieve the private message.
8. Preserve recipient isolation and prevent duplicate state changes or notifications.

The frontend automated tests and production build also passed.

The remaining recovery and DLQ work should stay open and be tracked separately under Sprint 4. This document does not claim that unverified recovery scenarios have passed.

## 16. Closeout synchronization and current local regression

On December 18, `feat/sprint-3-backend` started clean at `99fd949`. Fetched `origin/main`
was `ddbd17c1ffde451757113ff0ae17fb7ffc2d3548`; this branch was ten commits ahead and
four behind. A normal conflict-free merge produced `0ac031c`, preserving both histories
and adding only this document from merged PRs [#93](https://github.com/adrian0427/EchoVault/pull/93)
and [#94](https://github.com/adrian0427/EchoVault/pull/94). Local main was unchanged.
No backend, frontend or infrastructure file changed during synchronization or closeout.

Current combined local verification after the merge:

| Check | Actual result |
|---|---|
| `cd backend && mvn clean verify` | 872 tests; zero failures, errors or skips; BUILD SUCCESS |
| `cd frontend && npm ci` | Passed |
| `npm run test:run` | 51 tests, five files, all passed |
| `npm run lint` / `npm run build` | Both passed |
| `sam validate --lint --template-file infra/template.yaml --region us-east-2` | Valid SAM template |

The first sandboxed frontend attempt could not bind Vite devtools’ local socket; rerunning
with local socket access passed. Neither this environment error nor the rerun changed source.
All source and test files are byte-for-byte unchanged from `99fd949`: the 17 tests in
`App.regression.test.tsx` and both developers’ previously integrated suites are preserved.
Self-addressed validation, draft/detail clearing on account switch, generation guards on
creation/list/detail/poll responses, the PENDING/LOCKED/UNLOCKED status union, and the strict
nine-field producer/consumer contract remain intact.

Briggs’s published `sprint-4-frontend-briggs` tip `3641af9` adds README and architecture
work, but has no newer frontend changes relative to main. Its frontend lacks this branch’s
account/privacy corrections and regression file. PRs #93/#94 are documentation-only.
The reported new failure-handling tests therefore remain pending publication/identification;
do not recreate his work or merge that branch wholesale. Obtain the reviewed frontend delta
and retain the existing privacy guards, status union and regression suite during integration.
The historical 51 and reported 45 are different baselines and must never be added together.

## 17. Deployment provenance and saved infrastructure review

The deployed application source is `99fd949388ebf1cd8479b4ed411081394eeb7737`.
Later verification documentation and the merge above do not represent a new deployment.

| Artifact | Bytes | SHA-256 |
|---|---:|---|
| Approved, deployed Batch 5B artifact | 18,435,469 | `7031a61bec88ad67c25629e551dad06b6e851430639249e6cc3dee62ff5bcc18` |
| Closeout local rebuild, never deployed | 18,435,469 | `32695f0315fc0f6a2420d80629065efb160803fffed1bad10eff1af02189adfd` |

All six deployed Lambda CodeSha256 values matched
`cDGmG+yIrWfCVinlUdrQa26FFDBjkknmzD3uYv9bzBg=` in Batch 5C. Batch 5B independently
downloaded and verified the approved artifact. Maven packaging need not reproduce identical
archive bytes; the new hash is local provenance only, not deployed-code verification.

Saved final inspection at `2026-12-18T19:10:06.355229+00:00` showed stack `echovault-dev`
UPDATE_COMPLETE, all six Lambdas Active/Successful, enabled consumer mapping, ACTIVE capsule
table/recipientId-index, notifications table and Scheduler group. API `rlg90380r7`, stage
`dev`, deployment `eu7n7w` remained Regional and IPv4-only. The owner’s network-only stack
update at `2026-12-18T01:57:14.742000+00:00` preserved three existing CIDRs and added one
IPv4 /32, with matching Allow/explicit Deny lists. Only policy values, API deployment snapshot
and stage reference changed. Application code and API contracts were unchanged. No actual
approved addresses are published here; no AWS access occurred during this closeout.

Consumer IAM uses Lambda-only trust, no managed policies, exact-queue ReceiveMessage,
DeleteMessage/GetQueueAttributes, exact-notifications-table PutItem and exact-log-group
CreateLogStream/PutLogEvents. It has neither CreateLogGroup nor ChangeMessageVisibility.
The log-group GetAtt ARN already ends in `:*` and is used directly. Producer SendMessage
is restricted to the event queue; existing Scheduler target, trust and PassRole safeguards
remain. Tables/GSI and retained physical resources were preserved without replacement.
Standard SSE queue: visibility 120s, retention four days, maxReceiveCount three; SSE DLQ:
14 days. Consumer timeout 20s, batch one, ReportBatchItemFailures; Unlock timeout 30s;
log retention seven days. Empty approximate queue depths and no errors in bounded windows
are observations, not comprehensive delivery or recovery guarantees.

## 18. Saved chronological lifecycle and API observations

Source: Adrian’s complete Batch 5C report, acceptance matrix, review index and supporting
sanitized runtime/HTTP/strong-state summaries. Raw private bodies, full table items and logs
remain outside Git. Times below are UTC; the primary ran December 17 Pacific, the controlled
duplicates and self-addressed case December 18 Pacific.

Primary capsule: `1ea4f130-bd4c-43ee-a7b6-eca274c80206`, user1 → user2.
Self-addressed capsule: `92f28994-05f8-4496-9040-15a2a1052674`, user1 → user1.

| Milestone | Primary UTC | Self-addressed UTC |
|---|---|---|
| Primary creation persisted | 2026-12-18T00:54:03.007917867Z | Not transcribed; HTTP 201 and initial strong LOCKED verified |
| Requested unlock | 2026-12-18T00:58:55.345380Z | 2026-12-18T19:07:04.199847Z |
| Minute-ceiling schedule | 2026-12-18T00:59:00Z | 2026-12-18T19:08:00Z |
| Natural Unlock START | 2026-12-18T00:59:31.587Z | 2026-12-18T19:08:14.623Z |
| Authoritative unlockedAt | 2026-12-18T00:59:38.106694998Z | 2026-12-18T19:08:21.114749869Z |
| Notification createdAt | 2026-12-18T00:59:48.494544951Z | 2026-12-18T19:08:31.694947329Z |
| Lifecycle/deletion checks complete | 2026-12-18T00:59:59.880798+00:00 | 2026-12-18T19:09:02.210515+00:00 |

Both HTTP creations returned 201/LOCKED and exactly id/title/recipient/unlockDateTime/status.
Strong reads confirmed initial LOCKED without premature actual/publication fields and later
UNLOCKED/notificationPublished=true. Original metadata, requested time and private content
were preserved. The source conditional UpdateItem, matching deployed artifact, before/after
strong reads and handler outcome support conditional transition verification; no independent
DynamoDB audit trace or stream was captured.

Each deterministic `echovault-{capsuleId}` schedule had the correct deployed target/role,
only schemaVersion/capsuleId input, UTC ceiling, flexible window OFF, DELETE completion,
three retries and 300s event age. Neither natural unlock was manually triggered. Both
completed schedules returned ResourceNotFoundException; neither was manually deleted.

| API check | Expected and actual |
|---|---|
| Recipient detail before unlock | 403 CAPSULE_LOCKED, no private body |
| Recipient detail after unlock | 200, exact seven fields including original message and unlockedAt |
| Other demo user detail before/after | 404 CAPSULE_NOT_FOUND; no matching received/notification entry |
| Recipient notification after unlock | 200, one matching ten-field record, generic notification text |
| Both users’ capsule/notification lists | Four 200 arrays; five-field capsule metadata, no private contents |
| Missing/invalid demo headers, both list routes | Four 400 INVALID_DEMO_USER |
| Invalid UUID / absent canonical UUID | 400 INVALID_CAPSULE_ID / 404 CAPSULE_NOT_FOUND |
| Malformed / only 30-second-lead creation timestamp | Two 400 VALIDATION_ERROR; no valid POST or retry |

These are twelve baseline/negative checks. Six additional GET/CORS checks passed: two GETs
and four preflights covering capsule GET/POST, notifications GET and detail GET. Expected
origin `http://localhost:5173`, methods GET,POST,OPTIONS and headers Content-Type,X-Demo-User
were observed; API responses used Cache-Control:no-store. No global absence audit of invalid
POST effects was performed; pre-persistence validation and rejection support the stated result.

Independent SQS windows showed one send/receive/delete and one consumer invocation for each
natural lifecycle, with one strongly read persisted notification. Original queue bodies were
not intercepted. The exact nine-field schema is supported by strict source/parser and mocked
serialization integration; persisted production metadata corroborates acceptance. Notification
identity is `capsule-unlocked:{capsuleId}`, with no private capsule message in the event.

Sanitized log/state observations (selected fields, not fabricated full log lines):

| Invocation | Request ID | Outcome / Lambda duration |
|---|---|---|
| Primary natural Unlock | a46b2485-5472-4557-be9a-4591622d285c | UNLOCKED, transitionConfirmed=true; 10379.47ms |
| Primary consumer | 22521c59-6d60-5f0c-a583-7fc7ead0d445 | Completed; 9061.12ms |
| Controlled duplicate Unlock | 09f86ac8-8ab7-41a6-81c9-3c903f5192f1 | ALREADY_UNLOCKED, transitionConfirmed=false; 9672.84ms |
| Controlled duplicate consumer | fe6de091-7f65-5fc4-923c-830efbb35fcf | Completed; 9089.21ms |
| Self natural Unlock | 186b2584-90b1-4185-b048-89e7d344bfe2 | UNLOCKED, transitionConfirmed=true; 10412.59ms |
| Self consumer | 63eeb1d9-b7f9-5a8c-ab82-d246311dbe60 | Completed; 9136.59ms |

Duplicate Unlock was invoked exactly once at `2026-12-18T18:56:48.778802+00:00`.
Nineteen strong observations over two minutes retained original unlockedAt, true publication
flag, full notification and its createdAt, with exactly one matching record; no extra send
was observed in its separate initial window. Duplicate SQS was sent once at
`2026-12-18T18:59:34.674056+00:00`, MessageId `016407e2-864b-4a0f-b293-49c04a3f1e67`.
Its exact nine-field payload reused authoritative original identity/times and no private text.
Nineteen strong observations and the API retained one unchanged notification. Conditional
PutItem `attribute_not_exists(notificationId)` treats a duplicate as successful handling.
Later minute-aligned metrics showed one send/receive/delete/consumer invocation, no errors or
throttles and no observed DLQ sends. Metrics can lag or include teammate activity; scoped
strong state and request timing independently corroborate these results.

Primary creation Lambda took 10128.09ms; its HTTP wall time was not captured. Self creation
HTTP wall time was 10053.32ms. These individual runs are not latency or throughput guarantees.
No synthetic private message was found in the six log groups over the checked primary,
duplicate and self windows; this is bounded privacy evidence. Both synthetic records remain;
no cleanup was authorized. SQS remains at-least-once; exactly-once producer publication is not
guaranteed. An UNLOCKED/notificationPublished=false capsule can be explicitly reprocessed by
the existing retry path without a second transition; durable detection and complete recovery
have not been implemented/verified, and live failed-publication/DLQ replay remain outstanding.

## 19. Acceptance and review recommendations

Current issue bodies and states were inspected during closeout. No issue state was changed.

| Issue | State | Assessment and basis |
|---|---|---|
| #5 | Open | Fully satisfied, ready for reviewed closure: scheduled unlock, UTC guard, duplicates, recipient details, event and tests |
| #63 | Open | Fully satisfied: deployed scheduled handler and natural invocation |
| #64 | Open | Fully satisfied: UTC validation, early/invalid automated cases and live time ordering |
| #65 | Open | Fully satisfied: conditional transition plus preserved live duplicate state |
| #66 | Open | Fully satisfied: exact nine-field shared contract and serialization/parser tests |
| #67 | Open | Fully satisfied: publication, error handling and sanitized failure tests; full recovery is separate |
| #68 | Open | Fully satisfied: recipient/time-authorized detail endpoint, 403/200/404 live evidence |
| #69 | Open | Fully satisfied: backend restrictions, privacy and account-isolation tests/API evidence |
| #70 | Open | Fully satisfied: unlocking/access/early/duplicate tests in passing combined suite |
| #71 | Open | Fully satisfied: actual natural scheduled end-to-end lifecycles |
| #32 | Closed | Already closed; persistent notification/duplicates verified, broad failure-loss criterion still qualified by #90 |
| #39 | Closed | Already closed; eight independent browser scenarios now supplement API and automated evidence |
| #6 | Open | Fully satisfied for duplicate-prevention body; Sprint 4 reviewed closeout, no Sprint 3 auto-close |
| #72 | Open | Fully satisfied for existing idempotent processing; retain for Sprint 4 reviewed closeout |
| #73 | Open | Outstanding: durable missing-publication detection and bounded retry operation |
| #74 | Open | Partially satisfied: unlock/publication logs exist; consistent consumer failure diagnostics missing |
| #75 | Open | Fully satisfied: automated duplicates plus live complement; Sprint 4 reviewed closeout |
| #76 | Open | Fully satisfied for stated mocked operation failures/retryability; new recovery mechanism still needs tests |
| #77 | Open | Outstanding: actual exhausted retries, DLQ inspection/reprocessing not demonstrated |
| #78 | Open | Partially satisfied: failure windows documented; complete bounded recovery procedure missing |
| #90 | Open | Partially satisfied: durable false flag, immutable identity and retry path exist; detection/operator/live recovery incomplete |

Recommend closing #5/#63–#71 only after review and integration. Existing Sprint 4 evidence
must be reviewed separately; do not auto-close #6/#72/#75/#76 through this Sprint 3 PR.
The issue #6 title retains old recovery wording, but its actual amended body scopes duplicate
prevention separately from #90. No new implementation of existing idempotency is needed.

## 20. Professor feedback and minimal Sprint 4 integration order

| Feedback | Evidence / remaining gap |
|---|---|
| INVEST and sprint identification | #5 has actor, benefit and testable criteria; #6/#90 explicitly split Sprint 4 idempotency/recovery. Estimates exist; no claim every INVEST property or project-board assignment is verified; inspected milestones are unset |
| Technical tasks and PR references | Matrix above; proposed backend PR references #5/#63–#71, retains Sprint 4 scope |
| Teammate approval | PR #91 Briggs approval wording was a COMMENTED review; Adrian reviewed #92 and approved #93 in a comment. PR #94 preserves Briggs’s independent browser report. Fresh Briggs approval of the final backend PR remains required |
| AWS service integration and duplicates | Two real EventBridge/DynamoDB/SQS/consumer lifecycles and both controlled duplicates, with bounded evidence above |
| Invalid timestamp / dependency failures | Current 872-test suite covers invalid/early times, DynamoDB ambiguity, send/confirmation failures and sanitized logging; no live service-failure injection |
| Recovery | #90 partial; no durable detector/operator or actual DLQ replay evidence |
| README / UML | Current README is a title only; Briggs’s README and Mermaid architecture diagrams are published on unmerged `sprint-4-frontend-briggs`, not integrated or certified as satisfying UML requirements |
| Repository metadata / Actions | Issue milestones unset; broader project metadata not fully audited. No tracked GitHub Actions workflow on current branch; CI execution/artifact evidence remains missing |

1. Review/merge the Sprint 3 backend PR after this closeout; preserve both histories and
   confirm Briggs’s approval. Close only satisfied Sprint 3 items after integration.
2. Obtain Briggs’s reviewed frontend failure-handling delta and integrate it without losing
   App.regression tests, stale-response guards, cleared private drafts or the status union.
   Run the combined suite and report the measured total. Integrate reviewed README/diagrams separately.
3. Review #6/#72/#75/#76 against existing evidence instead of reimplementing duplicate prevention.
4. For #90/#73, prefer a bounded, paginated operator discovery/retry tool using the existing
   authoritative false publication state and unlock workflow. Re-read each candidate, preserve
   original identity/time, skip confirmed publication, bound attempts and record sanitized results.
   Use an automatic worker only if acceptance review requires it; avoid unnecessary new infrastructure.
5. Complete #74 consumer diagnostics and mocked discovery/retry/failure tests; do not log private
   messages, raw events or dependency exceptions containing sensitive data.
6. Coordinate a separately authorized isolated DLQ exhaustion/inspection/replay test with Briggs;
   record bounds and outcomes, preserve unrelated messages, and finish #77/#78 recovery procedures.
7. Implement existing CI tasks #79–#85: PR-triggered Maven/JUnit, npm ci/Vitest/lint/build,
   failure propagation, backend JAR and frontend dist artifact upload, and retrieval instructions.
   Verify actual passing/failing workflow behavior. No Sprint 4 work was implemented here.

Related contracts and historical checkpoints: [API](capsule-api.md),
[scheduling](capsule-scheduling.md), [notifications](unlock-notifications.md),
[event contract](unlock-event-contract.md), [runbook](deployment-runbook.md), and
[combined integration](sprint-3-integration-verification.md).
