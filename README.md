# EchoVault

EchoVault is a serverless time-capsule application. Users create capsules for recipients, schedule them to unlock, and receive notifications when they are ready to open. The application uses a React frontend, Java 21 AWS Lambda functions, API Gateway, DynamoDB, EventBridge Scheduler, and SQS.

The project is developed by Adrian (Developer A) and Briggs (Developer B). The `X-Demo-User` header selects one of two classroom demo accounts; it is not production authentication.

## Architecture overview

The browser communicates with backend endpoints through Amazon API Gateway. Lambda functions handle capsule creation, recipient listing, capsule retrieval, and notification listing. DynamoDB stores capsule and notification data. EventBridge Scheduler triggers capsule unlocking, and Amazon SQS delivers unlock events to the notification processor.

See [Architecture and UML diagrams](docs/architecture.md) for the system architecture and interaction sequences.

## Technology stack

- **Frontend:** React, TypeScript, Vite, Vitest
- **Backend:** Java 21, Maven, AWS Lambda
- **API:** Amazon API Gateway
- **Storage:** Amazon DynamoDB
- **Scheduling:** Amazon EventBridge Scheduler
- **Messaging:** Amazon SQS, including a dead-letter queue (DLQ)
- **CI:** GitHub Actions

## Team Members and Responsibilities

**Adrian (Developer A)**
- Implemented backend capsule creation, persistence, metadata retrieval, and recipient authorization.
- Developed scheduled capsule unlocking and integrated EventBridge Scheduler with the unlocking workflow.
- Integrated unlock-event publishing with the SQS notification pipeline and completed AWS infrastructure configuration.
- Implemented notification recovery functionality, CI automation, and live AWS verification.

**Briggs (Developer B)**
- Established the React, TypeScript, and Tailwind frontend and implemented the capsule creation interface, validation, and frontend tests.
- Implemented the received-capsule interface, backend API integration, demo-user switching, and capsule detail views.
- Implemented Java notification-processing logic, including SQS event validation, duplicate handling, notification persistence, and the notification retrieval API.
- Developed the notification interface and periodic notification refresh.
- Created event-contract, architecture, and verification documentation and performed independent browser verification.

Both developers contributed to integration, testing, and project documentation.

## Accomplishments and Implemented Stories

EchoVault was developed across four sprints, with two primary user stories per sprint.

- **Sprint 1 — Project foundation:** Established the frontend and backend projects, AWS infrastructure foundations, database resources, development workflow, and CI pipeline.
- **Sprint 2 — Capsule management:** Implemented capsule creation, persistence, API endpoints, and frontend functionality for creating and viewing received capsules.
- **Sprint 3 — Scheduled unlocking:** Implemented secure capsule retrieval, state validation, EventBridge scheduling, and the Lambda-based unlocking workflow.
- **Sprint 4 — Notifications and reliability:** Implemented notification persistence and retrieval, SQS-based notification processing, the notification interface, recovery functionality, and dead-letter queue handling.

The final verification recorded 926 passing backend tests and 51 passing frontend tests, with frontend linting and production builds successful.

## Known Limitations

- The `X-Demo-User` header provides classroom demonstration identity selection, not production authentication.
- The API Gateway source-IP allowlist restricts network access but does not replace user authentication.
- The application is configured for a classroom demonstration and is not intended to handle sensitive personal information.
- Live API access requires the deployed AWS environment and an approved network source.

## Local setup

### Prerequisites

- Node.js 24.15.0 and npm
- Java 21 and Maven
- Git

AWS credentials are not required to install dependencies or run the automated frontend and backend tests. Live API access requires an approved network source and the deployed API configuration.

### Frontend

From the repository root:

```bash
cd frontend
npm ci
cp .env.example .env.local
```

Set the API base URL in `frontend/.env.local`:

```dotenv
VITE_API_BASE_URL=https://rlg90380r7.execute-api.us-east-2.amazonaws.com/dev
```

Start the development server:

```bash
npm run dev
```

Open **http://localhost:5173** in your browser. The deployed API's CORS configuration expects this exact development origin. If port 5173 is occupied, stop the other server before starting Vite again. Restart Vite after changing environment variables.

The `.env.local` file is ignored by Git. Vite environment variables are public frontend configuration; never put AWS credentials or other secrets in them.

### Backend

The backend is built with Java 21 and Maven. From the repository root:

```bash
cd backend
mvn --batch-mode --no-transfer-progress clean verify
```

This runs the backend tests and packages the shaded deployment JAR at:

`backend/target/echovault-backend.jar`

Packaging does not deploy the application to AWS.

## AWS services and configuration

The AWS resources are defined in the [AWS SAM template](infra/template.yaml).

| AWS service/resource | Responsibility |
|---|---|
| API Gateway | Exposes the HTTP API and applies the configured source-IP allowlist and throttling. |
| AWS Lambda | Runs the Java handlers for capsule operations, unlocking, and notification processing. |
| DynamoDB — Capsules table | Stores capsule data and supports recipient listing through a secondary index. |
| DynamoDB — Notifications table | Stores recipient-specific unlock notifications. |
| EventBridge Scheduler | Invokes the unlock Lambda when a capsule reaches its scheduled unlock time. |
| SQS unlock-events queue | Carries unlock events from the unlock process to the notification processor. |
| SQS dead-letter queue | Holds messages that exhaust the configured processing retries. |
| CloudWatch Logs | Stores Lambda execution logs with configured retention. |

The SAM template configures Java 21 Lambda functions, environment-specific resource names, least-privilege IAM permissions, and the API routes. The unlock-events queue uses a visibility timeout and redrive policy; messages that reach the configured receive limit are moved to the DLQ.

The API is configured for the classroom demonstration. Its `X-Demo-User` header selects `user1` or `user2`; it does not authenticate a real person. The API Gateway source-IP allowlist is an additional network restriction, not a replacement for production authentication. Use synthetic demonstration content rather than sensitive information.

See the [deployment runbook](docs/deployment-runbook.md) for deployment configuration and operational procedures, and the [unlock notification contract](docs/unlock-event-contract.md) for the SQS event format.

## API endpoints

The deployed development API base URL is:

`https://rlg90380r7.execute-api.us-east-2.amazonaws.com/dev`

All four endpoints require the `X-Demo-User` header with either `user1` or `user2`.

| Method and route | Description |
|---|---|
| `POST /api/capsules` | Creates a capsule for a recipient and schedules its unlock. |
| `GET /api/capsules` | Lists capsule metadata for the selected recipient. |
| `GET /api/capsules/{capsuleId}` | Retrieves an unlocked capsule for its authorized recipient. |
| `GET /api/notifications` | Lists notifications belonging to the selected recipient. |

The capsule detail endpoint does not disclose the private message to another account or while the capsule is locked. The recipient listing returns metadata rather than private message contents. Notification messages contain a readiness notice, not the capsule's private message.

For request headers, JSON fields, response formats, status codes, and error behavior, see the [Capsule API reference](docs/capsule-api.md).

## Testing and verification

### Backend tests

From `backend/`:

```bash
mvn --batch-mode --no-transfer-progress clean verify
```

### Frontend tests and production build

From `frontend/`:

```bash
npm ci
npm run test:run
npm run lint
npm run build
```

`npm run test:run` runs Vitest once without watch mode. Frontend tests mock API requests; they do not contact AWS or create live capsules. The production frontend output is written to `frontend/dist/`.

The documented Sprint 4 verification recorded 926 backend tests passing and 51 frontend tests passing, with frontend lint and production build successful. These are recorded verification results, not a claim that every check has been rerun for this documentation change.

### Continuous integration

[GitHub Actions CI](.github/workflows/ci.yml) runs separate backend and frontend verification jobs. The workflow runs tests and the frontend lint/build checks, verifies required outputs, and uploads build artifacts after successful checks. It does not deploy the application or require AWS credentials.

See the [CI verification record](docs/ci-verification.md) for hosted-run evidence and the [Sprint 4 verification record](docs/sprint-4-verification.md) for live testing, recovery, and DLQ evidence.

## Project documentation

- [Architecture and UML diagrams](docs/architecture.md)
- [Capsule API reference](docs/capsule-api.md)
- [Scheduling documentation](docs/capsule-scheduling.md)
- [Unlock event contract](docs/unlock-event-contract.md)
- [Unlock notification workflow](docs/unlock-notifications.md)
- [Failure recovery](docs/failure-recovery.md)
- [Deployment runbook](docs/deployment-runbook.md)
- [CI verification](docs/ci-verification.md)
- [Sprint 3 verification](docs/sprint-3-verification.md)
- [Sprint 4 verification](docs/sprint-4-verification.md)
