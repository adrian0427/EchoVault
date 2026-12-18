# Sprint 4 Batch 2: CI implementation and verification

Tasks #79–#85, inspected while open. This records local implementation, not successful
GitHub-hosted execution. No workflow, intentional failing test, branch or PR was published
in this batch. No AWS resources were accessed. Local results are not GitHub PR checks.

## Baseline and scope

`feat/sprint-4-backend` is at `a0ead1d332349eb502bbe204d1ec63cba0bb278d`, the merged
Sprint 3 PR #95 baseline. Fetch found no newer main commits or newer merged teammate PRs.
Batch 1 recovery source/tests/docs and the SAM Description correction are present but
**uncommitted**, contrary to the anticipated committed baseline. They were fingerprinted
before Batch 2 and preserved byte-for-byte; this batch does not commit them or omit them
from local verification. Both batches need review and appropriate commits before publishing.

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

| Job | Configuration and checks | Success artifact |
|---|---|---|
| Backend verification | Temurin Java 21; Maven cache keyed by backend/pom.xml; `mvn --batch-mode --no-transfer-progress clean verify`; assert nonempty shaded JAR, six Lambda handlers and recovery command; print bytes/SHA-256 | `echovault-backend`, exact backend/target/echovault-backend.jar |
| Frontend verification | Node 24.15.0; npm cache keyed by frontend/package-lock.json; npm ci, test:run, lint, build; require nonempty dist/index.html | `echovault-frontend`, frontend/dist/ contents |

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

| Task | Local status | Remaining hosted evidence |
|---|---|---|
| #79 | PR/push/manual workflow implemented; YAML/configuration inspected | Actual automatic PR run |
| #80 | Java 21/Maven/JUnit/recovery verification configured and locally run | Passing hosted backend job |
| #81 | Compatible Node, locked install, non-watch tests/lint/build configured and locally run | Passing hosted frontend job |
| #82 | Shaded packaging and runtime-class inspection verified locally | Successful CI-environment packaging |
| #83 | Two seven-day, fail-on-missing output uploads configured | Actual successful upload and downloadable artifacts |
| #84 | Isolated success/failure/removal procedure prepared, not executed | Automatic PR success, downloads, intentional assertion failure and restored passing run |
| #85 | Root README documents prerequisites, commands, checks and artifact downloads | Confirm instructions against first hosted run |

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

| Check | Actual result |
|---|---|
| Maven 3.9.15 / Java 21.0.2 `clean verify` | 919 tests, zero failures/errors/skips, BUILD SUCCESS |
| Temporary npm-cached Node 24.15.0 / npm 10.9.3 | Compatible runtime obtained without changing the system Node or project lockfile |
| `npm ci` | Passed; reported one low-severity advisory; no automatic audit fix applied |
| `npm run test:run` | 51 tests across five files passed |
| `npm run lint` / `npm run build` | Passed; frontend/dist/index.html and generated assets exist |
| Workflow YAML/configuration/shell validation | Parsed, triggers/permissions/jobs/commands/paths asserted, all run blocks pass bash -n |
| Exact workflow JAR verification step | Passed locally: all six handlers and recovery command present |
| Whitespace/relative documentation links | Passed, including new files |
| Batch 1 preservation | All 16 pre-existing changed/new files match their pre-Batch-2 SHA-256 fingerprints |

Current local JAR is **18,450,367 bytes**, SHA-256
`27e2b44cf6e8acf9d7b5bfe9b48a87f2d073e7c582db9b5540b2276fe09df220`.
It was not deployed. This new rebuild’s hash differs from Batch 1 and the deployed Sprint 3
JAR; there is no byte-reproducibility claim. Backend SLF4J NOP, Mockito future-agent and
shaded META-INF overlap warnings remain. Tests/builds were not attached to GitHub checks.
Only README.md, .github/workflows/ci.yml and this document were added/changed by Batch 2.
Action availability was checked against official documentation, but actual hosted action
resolution, Linux runner behavior, cache/artifact services and the #84 experiment remain
unverified until the separately authorized PR procedure runs.
