# EchoVault

EchoVault is a serverless time capsule application with recipient-authorized message
retrieval, EventBridge scheduled unlocking, DynamoDB persistence and SQS notifications.
Adrian (Developer A) and Briggs (Developer B) develop the backend and recipient experience.
Demo-user headers support the classroom demonstration; they are not production authentication.

## Local prerequisites

- Java 21 and Maven (the backend POM defines Java 21 and pinned build plugins).
- Node.js 24.15.0 and npm, matching CI. The locked jsdom dependency also supports
  Node ^22.22.2 or >=26; older Node 22 patch releases are insufficient.
- No AWS credentials or personal environment files are needed for automated tests/builds.

## Backend tests and packaging

From the repository root:

```bash
cd backend
mvn --batch-mode --no-transfer-progress clean verify
```

This runs JUnit, including recovery/failure tests, and packages the shaded deployment JAR
at `backend/target/echovault-backend.jar`. For packaging separately, `mvn package` also
runs tests; do not skip tests for verification. Packaging does not deploy the artifact.

## Frontend tests and production build

From the repository root:

```bash
cd frontend
npm ci
npm run test:run
npm run lint
npm run build
```

`test:run` runs Vitest once without watch mode. Tests mock API requests and do not contact
AWS. Vite writes the production output to `frontend/dist/`. See the
[frontend setup guide](frontend/README.md) for running the development UI with `.env.local`;
that live API configuration is separate from offline automated verification.

## GitHub Actions

[CI](.github/workflows/ci.yml) runs on pull requests opened, reopened, updated or marked
ready for review, on pushes to `main`, and through **Actions → CI → Run workflow** once
the workflow is available on the default branch. Separate **Backend verification** and
**Frontend verification** jobs run on GitHub-hosted Ubuntu runners, each with a 15-minute
timeout. They run the commands above, verify required outputs and upload artifacts only
after their respective job’s checks succeed. Maven/npm dependency caches use the backend
POM and frontend lockfile. CI uses read-only repository permissions, no AWS secrets and
no deployment steps.

To diagnose a failure, open the PR’s **Checks** tab → failing job → failing step; read its
Maven/Vitest/lint/build output. A failed check must be fixed, not bypassed. After a successful
run, open **Actions → CI → the run → Artifacts** and download:

| Artifact | Contents | Retention |
|---|---|---|
| `echovault-backend` | Shaded `echovault-backend.jar` | Seven days |
| `echovault-frontend` | Vite `dist/` contents | Seven days |

Downloads are archives to extract locally. No credentials, environment files, dependency
caches or `node_modules` are uploaded. The backend job prints its artifact size and SHA-256;
rebuilding does not imply byte identity with a deployed JAR. Downloading/building is not
authorization to deploy. Hosted execution, artifact downloads and intentional failure
detection require the [CI verification procedure](docs/ci-verification.md); local success
alone does not establish that GitHub checks passed.

## Project documentation

- [Capsule API](docs/capsule-api.md)
- [Scheduling](docs/capsule-scheduling.md) and [notification contract](docs/unlock-event-contract.md)
- [Sprint 3 live verification](docs/sprint-3-verification.md)
- [Failure recovery and Sprint 4 Batch 1](docs/failure-recovery.md)
- [Deployment runbook](docs/deployment-runbook.md)
