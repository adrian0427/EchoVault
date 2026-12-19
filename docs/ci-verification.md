# Sprint 4 CI implementation and hosted verification

## Current status — Batch 3, December 18, 2026 Pacific

Actual GitHub-hosted PR verification passed for [Sprint 4 PR #96](https://github.com/adrian0427/EchoVault/pull/96),
including downloaded/inspected artifacts. An isolated intentional JUnit failure was detected,
removal restored passing CI, and draft probe PR #97 was closed without merging. The dedicated
probe branch/worktree were removed. Tasks #79–#85 are ready for reviewed closure; no issue was
closed. PR #96 was open when this evidence was collected and has since merged to `main`
(`df8a519`), with a successful post-merge main CI run
[50414278024](https://github.com/adrian0427/EchoVault/actions/runs/50414278024). Full run IDs,
immutable source commits, hashes and limitations appear in the Batch 3 evidence section below.

## Historical Batch 2 implementation record

Tasks #79–#85, inspected while open. This records local implementation, not successful
GitHub-hosted execution. No workflow, intentional failing test, branch or PR was published
in this batch. No AWS resources were accessed. Local results are not GitHub PR checks.

## Baseline and scope

This section records the Batch 1/Batch 2 working state as it was when those batches ran, then
notes its subsequent resolution. At that time `feat/sprint-4-backend` was at
`a0ead1d332349eb502bbe204d1ec63cba0bb278d`, the merged Sprint 3 PR #95 baseline, and the
Batch 1 recovery source/tests/docs plus the SAM Description correction were still
**uncommitted** in the working tree, contrary to the anticipated committed baseline. They were
fingerprinted before Batch 2 and preserved byte-for-byte; those batches did not commit or omit
them from local verification.

**Current status (resolved):** that work has since been committed and merged. Recovery landed
as `c0af39e` and CI as `8da85a4`, both merged to `main` through
[PR #96](https://github.com/adrian0427/EchoVault/pull/96) (merge commit
`df8a519ed39e881e138bbf8ac7dcbb4ec4a8f61f`). The "uncommitted" description above is historical
and no longer reflects the tree. Continuation work proceeds on
`feat/sprint-4-final-verification`, branched from that merged `main`.

Briggs’s published `sprint-4-frontend-briggs` remains at `3641af9`; its README/architecture
changes are not on main. Its frontend snapshot contains no additional failure-test changes
relative to main. The reported 45-test baseline is not added to this branch’s test total.
No unrelated branch was merged. Root README previously contained only the project title;
CI instructions were added without importing or rewriting Briggs’s separate README work.
Preserve these CI sections when that work is subsequently reviewed and integrated.

## Workflow responsibilities

[`.github/workflows/ci.yml`](../.github/workflows/ci.yml) runs for PR opened, reopened,
synchronize and ready_for_review events, pushes to main, and workflow_dispatch. There are
no path filters, concurrency cancellation, pull_request_target, AWS credentials, repository
secrets, deployment or failure-suppression steps. Jobs are independent and can run in
parallel on ubuntu-latest, each with a 15-minute timeout. Permissions are contents:read;
checkout does not persist its token. Standard checkout/setup/cache actions use the ordinary
GitHub runner token; no custom credentials are required.

| Job                   | Configuration and checks                                                                                                                                                                                 | Success artifact                                                |
| --------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------------- |
| Backend verification  | Temurin Java 21; Maven cache keyed by backend/pom.xml; `mvn --batch-mode --no-transfer-progress clean verify`; assert nonempty shaded JAR, six Lambda handlers and recovery command; print bytes/SHA-256 | `echovault-backend`, exact backend/target/echovault-backend.jar |
| Frontend verification | Node 24.15.0; npm cache keyed by frontend/package-lock.json; npm ci, test:run, lint, build; require nonempty dist/index.html                                                                             | `echovault-frontend`, frontend/dist/ contents                   |

Both upload steps use if-no-files-found:error and seven-day retention, and execute only
after their own preceding checks pass. A backend failure does not suppress independent
frontend verification. No env files, node_modules, Maven caches or source trees are uploaded.
Optional test-report artifacts were omitted to keep uploads limited to distributable builds.

Versions were checked against official action documentation:
[checkout v7](https://github.com/actions/checkout),
[setup-java v6](https://github.com/actions/setup-java),
[setup-node v7](https://github.com/actions/setup-node), and
[upload-artifact v7](https://github.com/actions/upload-artifact).
Node 24.15.0 satisfies the actual locked jsdom 31.0.1 range
`^22.22.2 || ^24.15.0 || >=26.0.0`, as well as locked Vite, Vitest and ESLint requirements.
The POM specifies Java 21 and Maven Shade’s finalName `echovault-backend`.
No project/dependency versions were changed.

## Local validation

Local commands match the workflow; frontend tests stub environment/fetch and do not require
a personal `.env.local` or live API. Results and local artifact provenance are recorded after
validation below. Rebuilt JAR bytes need not equal any deployed artifact. No build here
constitutes a deployment. Actionlint was not available and was not installed; YAML parsing,
configuration assertions and shell syntax checks do not substitute for GitHub’s runner or
complete actionlint/expression validation.

## Separately approved Task #84 verification procedure

Prerequisites: review and commit both batches, then explicitly authorize pushing/opening
PRs and the intentional failure experiment. These commands are **proposed only**. GitHub
CLI is not installed in the current execution environment; use it from an authenticated
maintainer terminal or perform the equivalent UI steps. Repository Actions must be enabled.
No AWS credentials, production defect, failed test on the feature branch, force push or
workflow bypass is needed.

First publish the passing feature branch and create its reviewed draft PR targeting main:

```bash
# Run only after review/commits, with no uncommitted files remaining.
test -z "$(git status --porcelain)"
git push -u origin feat/sprint-4-backend
# Prepare a reviewed Sprint 4 PR body file before this command.
gh pr create --draft --base main --head feat/sprint-4-backend \
  --title 'Sprint 4: bounded recovery and automated verification' \
  --body-file /private/tmp/echovault-sprint-4-pr.md
```

Inspect the new PR’s Checks tab and its automatic pull_request run; record URL, event,
commit, both passing job conclusions and upload artifact IDs. Manual workflow_dispatch
alone does not satisfy the PR-trigger criterion. It becomes available through the Actions
UI once the workflow is on the default branch; it is not needed for this initial PR check.

Use a separate worktree and draft PR for the intentionally failing test. Keep the original
feature worktree clean and passing. A harmless documentation probe creates the initial PR
diff so the baseline run can pass before the failure is introduced:

```bash
git worktree add -b verify/ci-failure /private/tmp/echovault-ci-verification feat/sprint-4-backend
cd /private/tmp/echovault-ci-verification
printf '%s\n' '# Temporary CI verification probe' > docs/ci-verification-probe.md
git add docs/ci-verification-probe.md
git commit -m 'test(ci): prepare isolated PR verification probe' -m 'Refs #84'
git push -u origin verify/ci-failure
gh pr create --draft --base feat/sprint-4-backend --head verify/ci-failure \
  --title 'test(ci): isolated success and failure verification' \
  --body 'Refs #84. Temporary CI evidence only; do not merge.'
CI_PROBE_PR=$(gh pr view --json number --jq '.number')
gh pr checks "$CI_PROBE_PR" --watch
```

Wait for the PR run to be registered before watching checks; do not treat a scheduling
race/no-checks response as success. Select the matching **pull_request** run by URL/commit,
not an unrelated push or older run. Record its run ID, then download both actual artifacts:

```bash
CI_PASS_RUN='<reviewed-successful-PR-run-ID>'
gh run view "$CI_PASS_RUN"
gh run download "$CI_PASS_RUN" --name echovault-backend \
  --dir /private/tmp/echovault-ci-artifacts/backend
gh run download "$CI_PASS_RUN" --name echovault-frontend \
  --dir /private/tmp/echovault-ci-artifacts/frontend
test -s /private/tmp/echovault-ci-artifacts/backend/echovault-backend.jar
test -s /private/tmp/echovault-ci-artifacts/frontend/index.html
shasum -a 256 /private/tmp/echovault-ci-artifacts/backend/echovault-backend.jar
```

Compare the downloaded JAR hash with that exact run’s backend provenance output, not a
previous deployed/local JAR. Preserve download evidence before seven-day expiry.

Only in this temporary worktree/branch, add one JUnit assertion that must fail:

```bash
cat > backend/src/test/java/edu/echovault/CiFailureProbeTest.java <<'JAVA'
package edu.echovault;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.fail;

class CiFailureProbeTest {
    @Test void intentionalCiFailure() {
        fail("Intentional CI verification probe for Task #84");
    }
}
JAVA
git add backend/src/test/java/edu/echovault/CiFailureProbeTest.java
git commit -m 'test(ci): verify intentional JUnit failure detection' -m 'Refs #84; temporary probe, do not merge'
git push origin verify/ci-failure
# Expected nonzero exit: backend check must fail; inspect it rather than suppressing it.
gh pr checks "$CI_PROBE_PR" --watch
```

Expected evidence: a new automatic synchronize PR run tied to the failing commit; Maven
reports CiFailureProbeTest.intentionalCiFailure, backend job is failure, backend artifact
upload is skipped, and independent frontend verification still passes. Save the failed run
URL/log excerpt. A skipped, canceled or infrastructure-error run is not failure-detection proof.

Remove the test, verify another automatic passing run, then close this probe PR without merging:

```bash
git rm backend/src/test/java/edu/echovault/CiFailureProbeTest.java
git commit -m 'test(ci): remove temporary failure probe' -m 'Refs #84'
git push origin verify/ci-failure
gh pr checks "$CI_PROBE_PR" --watch
gh pr close "$CI_PROBE_PR"
# Return to the original feature worktree; verify no probe file entered it.
cd /Users/ajtooheem/EchoVault
test "$(git branch --show-current)" = feat/sprint-4-backend
test -z "$(git status --porcelain)"
test ! -e backend/src/test/java/edu/echovault/CiFailureProbeTest.java
```

Retain the closed probe PR/branch and run links as evidence; do not merge it. The original
feature branch is never given the failing test. Downloaded artifacts and an actual
assertion-triggered failed job are required before recommending #83/#84 closure.

## Task assessment and proposed Sprint 4 PR addition

| Task | Local status                                                                           | Remaining hosted evidence                                                               |
| ---- | -------------------------------------------------------------------------------------- | --------------------------------------------------------------------------------------- |
| #79  | PR/push/manual workflow implemented; YAML/configuration inspected                      | Actual automatic PR run                                                                 |
| #80  | Java 21/Maven/JUnit/recovery verification configured and locally run                   | Passing hosted backend job                                                              |
| #81  | Compatible Node, locked install, non-watch tests/lint/build configured and locally run | Passing hosted frontend job                                                             |
| #82  | Shaded packaging and runtime-class inspection verified locally                         | Successful CI-environment packaging                                                     |
| #83  | Two seven-day, fail-on-missing output uploads configured                               | Actual successful upload and downloadable artifacts                                     |
| #84  | Isolated success/failure/removal procedure prepared, not executed                      | Automatic PR success, downloads, intentional assertion failure and restored passing run |
| #85  | Root README documents prerequisites, commands, checks and artifact downloads           | Confirm instructions against first hosted run                                           |

All seven tasks remain open; no local result is called a fully satisfied hosted criterion.
Batch 1 producer recovery and actual DLQ exhaustion/replay also remain separate live-test
work. No new recovery/application/infra changes were made by Batch 2.

Proposed PR addition:

> Refs #79–#85. Add independent Java 21 backend and Node 24.15.0 frontend CI jobs on PRs,
> main pushes and manual dispatch, with read-only permissions and no AWS/deployment access.
> Verify shaded handlers/recovery packaging, run JUnit/Vitest/lint/build, and upload the
> backend JAR/frontend dist with seven-day retention. Document local setup, artifact retrieval
> and isolated deliberate-failure verification. Local checks passed as recorded below;
> actual hosted PR checks/downloads and Task #84’s failure experiment remain pending approval.

## Completed local results — December 18, 2026 Pacific

| Check                                          | Actual result                                                                          |
| ---------------------------------------------- | -------------------------------------------------------------------------------------- |
| Maven 3.9.15 / Java 21.0.2 `clean verify`      | 919 tests, zero failures/errors/skips, BUILD SUCCESS                                   |
| Temporary npm-cached Node 24.15.0 / npm 10.9.3 | Compatible runtime obtained without changing the system Node or project lockfile       |
| `npm ci`                                       | Passed; reported one low-severity advisory; no automatic audit fix applied             |
| `npm run test:run`                             | 51 tests across five files passed                                                      |
| `npm run lint` / `npm run build`               | Passed; frontend/dist/index.html and generated assets exist                            |
| Workflow YAML/configuration/shell validation   | Parsed, triggers/permissions/jobs/commands/paths asserted, all run blocks pass bash -n |
| Exact workflow JAR verification step           | Passed locally: all six handlers and recovery command present                          |
| Whitespace/relative documentation links        | Passed, including new files                                                            |
| Batch 1 preservation                           | All 16 pre-existing changed/new files match their pre-Batch-2 SHA-256 fingerprints     |

Current local JAR is **18,450,367 bytes**, SHA-256
`27e2b44cf6e8acf9d7b5bfe9b48a87f2d073e7c582db9b5540b2276fe09df220`.
It was not deployed. This new rebuild’s hash differs from Batch 1 and the deployed Sprint 3
JAR; there is no byte-reproducibility claim. Backend SLF4J NOP, Mockito future-agent and
shaded META-INF overlap warnings remain. Tests/builds were not attached to GitHub checks.
Only README.md, .github/workflows/ci.yml and this document were added/changed by Batch 2.
Action availability was checked against official documentation, but actual hosted action
resolution, Linux runner behavior, cache/artifact services and the #84 experiment remain
unverified until the separately authorized PR procedure runs.

## Batch 3 actual GitHub-hosted evidence

Verification date: December 18, 2026 Pacific. All timestamps below are UTC. When this evidence
was collected, the starting working tree was clean on `feat/sprint-4-backend`, with HEAD and
published branch both `8da85a493efd4d419fe5d92a228488af8bc2a98a`. Recovery commit `c0af39e` and
CI commit `8da85a4` were committed and pushed; the earlier uncommitted-baseline note is
historical. At collection time [PR #96](https://github.com/adrian0427/EchoVault/pull/96) was
open against `main`; it has since merged as `df8a519ed39e881e138bbf8ac7dcbb4ec4a8f61f`. Neither
`main` nor the feature branch was modified during the intentional failure experiment. This
evidence document was edited afterward and left uncommitted at the time; it is committed in the
present batch on `feat/sprint-4-final-verification`.

### Automatic PR success, intentional failure and restored success

| Run                                                                             | Immutable source commit                    | Event / PR                      | Backend                                                                 | Frontend                                                |
| ------------------------------------------------------------------------------- | ------------------------------------------ | ------------------------------- | ----------------------------------------------------------------------- | ------------------------------------------------------- |
| [50413772087](https://github.com/adrian0427/EchoVault/actions/runs/50413772087) | `8da85a493efd4d419fe5d92a228488af8bc2a98a` | pull_request / #96              | Success: 919 tests, zero failures/errors/skips                          | Success: 51 tests, five files; lint/build passed        |
| [50414084979](https://github.com/adrian0427/EchoVault/actions/runs/50414084979) | `c7cc97f4e7f272e273cc5fe73697ff58e50b916c` | pull_request / draft #97        | Expected failure: 920 tests, one intentional failure, zero errors/skips | Independent success: 51 tests; lint/build/upload passed |
| [50414215603](https://github.com/adrian0427/EchoVault/actions/runs/50414215603) | `c8f52225ce406ec127ea8336901330c610ed4395` | pull_request / draft #97 update | Restored success: 919 tests, zero failures/errors/skips                 | Restored success: 51 tests; lint/build/upload passed    |

Success run started `2026-12-18T23:53:01Z`, completed by `2026-12-18T23:53:43Z`.
Failure run started `2026-12-18T23:55:27Z`, completed by `2026-12-18T23:56:00Z`.
Restored run started `2026-12-18T23:56:30Z`, completed by `2026-12-18T23:57:06Z`.
Run metadata confirms event, head_sha, branch, conclusion and PR association; the run’s
immutable head_sha is used rather than a PR association’s potentially updated current head.
Polling was bounded to at most 20 observations per pending run with ten-second pauses;
all runs completed within that bound without reruns, cancellations or corrective pushes.

Initial hosted job IDs: backend `155546478957`, frontend `155546478577`. All setup,
Maven/Vitest, lint, build, output inspection and upload steps succeeded. Maven Shade produced
the expected JAR and the hosted runtime-class assertion passed. These are actual Linux
GitHub-runner results, distinct from Batch 2’s local results.

### Actual artifact downloads and inspection

Artifacts from successful feature run 50413772087 were downloaded into the private temporary
evidence directory and inspected. They were available and not expired at download time.
Both ZIP hashes match the artifact API’s reported digests. Retention is seven days, supported
by upload logs and the actual creation/expiry metadata; availability is not permanent.

| Artifact           | ID          |  ZIP bytes | Created UTC          | Expires UTC          |
| ------------------ | ----------- | ---------: | -------------------- | -------------------- |
| echovault-backend  | 17278113663 | 16,313,638 | 2026-12-18T23:53:30Z | 2026-12-25T23:53:28Z |
| echovault-frontend | 17279210296 |     79,846 | 2026-12-18T23:53:38Z | 2026-12-25T23:53:37Z |

Backend ZIP SHA-256:
`63f724d877380e5e4f8d90548cb38b5acbc43559b22f5115d9c61fd6cdfc8fa0`.
It contains exactly `echovault-backend.jar`, **18,450,367 bytes**, SHA-256
`a465b42bd09d723cbdc25c75f961dd6bde3985164edd45dd64d824d7bea2793f`.
The downloaded JAR hash matches that exact hosted run’s provenance output. Inspection
confirmed CreateCapsuleHandler, ListCapsulesHandler, GetCapsuleDetailHandler,
UnlockCapsuleHandler, ListNotificationsHandler, NotificationSqsHandler and
NotificationRecoveryCommand. The archive/JAR sizes and digests are separate measurements.

Frontend ZIP SHA-256:
`933c987e22eb804457982180b0d55c4106979a432d91ad3dd7c3b4469165261c`.
Downloaded files are `index.html`, `assets/index-CDKeCN_A.js`,
`assets/index-mGxkQhIr.css`, `favicon.svg` and `icons.svg`. Nonempty entry point and JS/CSS
assets were verified. Extracted index.html SHA-256:
`0b82cc7665863772e1310e6d3fe29f29c7b139ec3356e50ceac39f71cf1d0533`.
No environment files, credentials, node_modules, caches or private capsule records were
included in either artifact. Nothing was deployed.

The earlier local JAR hash was
`27e2b44cf6e8acf9d7b5bfe9b48a87f2d073e7c582db9b5540b2276fe09df220`.
The restored hosted run independently printed
`cdc2fcabf8a1181c48d892a0443e22cfa4ffdaee4de96484a4c1bbd13b6d133c`.
These differing rebuild hashes are not failures or evidence of different deployed code;
no byte-reproducibility or new AWS deployment is claimed.

### Intentional failure cause and isolation

Local and published `ci/failure-verification` were checked absent before creation. A separate
worktree was created from the exact passing feature commit. The only probe source addition
was `backend/src/test/java/edu/echovault/CiFailureProbeTest.java`; it asserts a deterministic
failure with no AWS access or application defect. The authorized temporary draft
[PR #97](https://github.com/adrian0427/EchoVault/pull/97) targeted feat/sprint-4-backend.
The already-passing feature PR supplied the success baseline, so no documentation-only
probe commit was needed before adding the assertion.

Selected hosted log excerpts, with timestamp prefixes omitted:

```text
[INFO] Running edu.echovault.CiFailureProbeTest
[ERROR] Tests run: 1, Failures: 1, Errors: 0, Skipped: 0 ... CiFailureProbeTest
org.opentest4j.AssertionFailedError: Intentional CI verification probe for Task #84
[ERROR] Tests run: 920, Failures: 1, Errors: 0, Skipped: 0
[INFO] BUILD FAILURE
Process completed with exit code 1.
```

Backend job `155547535320` failed specifically at Test and package backend; runner setup
succeeded, and JAR verification/backend artifact upload were skipped. Frontend job
`155547534928` independently passed. This was an actual assertion-triggered check failure,
not a setup, dependency, timeout or infrastructure failure. No failure was bypassed.

A follow-up commit removed the probe. Restored jobs `155547987900` (backend) and
`155547988274` (frontend) passed, including both uploads. Before cleanup, the restored
probe’s entire file tree was verified identical to the original feature branch.
PR #97 was closed at `2026-12-18T23:57:23Z`, draft=true, merged=false. Only after preserving
run metadata, sanitized log excerpts and artifact verification was its remote branch deleted,
its clean temporary worktree removed and its local branch deleted. No intentional test was
merged; no probe file exists in the feature branch. Its HEAD and published tip remain
`8da85a493efd4d419fe5d92a228488af8bc2a98a`.

The connector’s draft-PR creation failed HTTP 403 Resource not accessible by integration.
The authorized operation succeeded through the existing Git credential helper and GitHub
API fallback. Credentials remained private; no authentication configuration was changed.
This access limitation did not prevent the actual PR run or cleanup. The main Sprint 4 PR
was not edited or merged.

### Updated acceptance assessment

Current issue requirements were read from GitHub; all remained open during this batch.
These are recommendations, not issue-status changes.

| Task | Actual acceptance evidence                                                                                               | Recommendation                        |
| ---- | ------------------------------------------------------------------------------------------------------------------------ | ------------------------------------- |
| #79  | Automatic pull_request runs for opening and updating PRs; configured reopened/push/manual triggers                       | Satisfied; ready for reviewed closure |
| #80  | Java 21 Maven/JUnit hosted success with 919 tests including recovery tests; real assertion failure propagated            | Satisfied; ready for reviewed closure |
| #81  | Hosted locked dependency install, 51 non-watch tests, lint and React production build succeeded                          | Satisfied; ready for reviewed closure |
| #82  | Hosted Maven Shade packaging, nonempty JAR, runtime classes and matching downloaded JAR provenance                       | Satisfied; ready for reviewed closure |
| #83  | Both actual uploads succeeded and downloadable archives were independently inspected/hashed                              | Satisfied; ready for reviewed closure |
| #84  | PR success, intentional JUnit failure, independent frontend success, removal/restored success and unmerged probe cleanup | Satisfied; ready for reviewed closure |
| #85  | README commands/checks/artifact instructions match the successful hosted workflow and verified downloads                 | Satisfied; ready for reviewed closure |

When this evidence was collected, manual dispatch, main-push and reopened event execution had
not been separately exercised. The subsequent merge of PR #96 triggered the push-to-`main`
run [50414278024](https://github.com/adrian0427/EchoVault/actions/runs/50414278024), which
succeeded; manual dispatch and reopened-event execution remain unexercised. This does not
extend the observed evidence beyond actual PR open/update and the one main-push run. Workflow
artifacts expire after seven days. No new local rebuild was needed for this evidence-only
batch. Recovery/DLQ live verification, any unpublished Briggs frontend tests, and final
teammate approval remain separate Sprint 4 work. CI success does not prove recovery from
actual AWS service failures or authorize deployment.

Proposed Sprint 4 PR update (prepared only, not posted):

> Refs #79–#85. Actual [PR #96 CI](https://github.com/adrian0427/EchoVault/actions/runs/50413772087)
> passed 919 backend and 51 frontend tests, lint/build, packaging/class inspection and both
> artifact uploads. Both downloaded artifacts were inspected; the JAR hash matches that run.
> Isolated draft [PR #97](https://github.com/adrian0427/EchoVault/pull/97) demonstrated a real
> [intentional assertion failure](https://github.com/adrian0427/EchoVault/actions/runs/50414084979)
> while frontend stayed green. Removing the probe
> [restored both jobs](https://github.com/adrian0427/EchoVault/actions/runs/50414215603).
> The probe PR was closed without merging and its branch/worktree removed. Recommend
> reviewed closure of #79–#85; live producer recovery/DLQ verification remains outstanding.
