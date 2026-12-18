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

The local frontend test suite passed:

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
| Frontend loading and retrieval failures | Passed | 45 local frontend tests |
| Frontend retry behavior | Passed | 45 local frontend tests |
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