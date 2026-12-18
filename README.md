# EchoVault

EchoVault is a time-locked messaging application. Users can create digital time capsules containing messages for another user. Each capsule becomes available to its recipient only after its scheduled unlock date and time.

## Features

- Create time capsules with a recipient, message, and scheduled unlock date.
- View received capsule metadata without exposing locked message contents.
- Automatically unlock capsules through scheduled backend processing.
- Notify recipients when capsules become available.
- Open capsule contents after they have been unlocked.
- Switch between two demo users to test the sender and recipient experience.

## Architecture

### Frontend
- React
- TypeScript
- Vite
- Tailwind CSS
- Vitest and Testing Library

### Backend
- Java 21
- Maven
- AWS Lambda
- API Gateway
- Amazon DynamoDB
- Amazon EventBridge Scheduler
- Amazon SQS and a dead-letter queue (DLQ)
- CloudWatch

The backend uses scheduled processing to unlock capsules. Once a capsule is successfully unlocked, an event is published for notification processing. The notification consumer stores recipient notifications, while the frontend retrieves capsule contents separately.

See [System Architecture and UML Diagrams](docs/architecture.md) for diagrams and additional details.

## Repository Structure

\`\`\`text
EchoVault/
├── backend/       # Java backend and automated tests
├── docs/          # API, scheduling, deployment, and architecture documentation
├── frontend/      # React application
├── infra/         # AWS SAM infrastructure template
├── scripts/       # Project scripts
└── README.md
\`\`\`

## Getting Started

### Requirements

- Node.js and npm
- Java 21
- Maven

### Frontend

1. Navigate to the frontend:

   \`\`\`bash
   cd frontend
   \`\`\`

2. Install dependencies:

   \`\`\`bash
   npm install
   \`\`\`

3. Create a local `.env` file based on `.env.example`:

   \`\`\`bash
   cp .env.example .env
   \`\`\`

4. Start the development server:

   \`\`\`bash
   npm run dev
   \`\`\`

The frontend uses `VITE_API_BASE_URL` to identify the backend API. The example environment file points to the development API. API access may be restricted by the API Gateway source-IP allowlist.

### Backend

From the repository root:

\`\`\`bash
cd backend
mvn test
mvn package
\`\`\`

The package command builds the backend JAR under `backend/target/`.

## Verification

Run frontend checks from `frontend/`:

\`\`\`bash
npm test -- --run
npm run lint
npm run build
\`\`\`

Run backend tests and packaging from `backend/`:

\`\`\`bash
mvn test
mvn package
\`\`\`

## Demo Users

EchoVault currently supports two demo identities:

- `user1`
- `user2`

The frontend selects the active demo identity, and API requests identify it through the `X-Demo-User` header.

These demo identities support project demonstration and testing; they are not a replacement for production authentication.

## Documentation

- [Capsule API](docs/capsule-api.md)
- [Capsule Scheduling](docs/capsule-scheduling.md)
- [Unlock Event Contract](docs/unlock-event-contract.md)
- [Deployment Runbook](docs/deployment-runbook.md)
- [Sprint 2 Verification](docs/sprint-2-verification.md)
- [Architecture and UML Diagrams](docs/architecture.md)

## Deployment Status

The repository contains AWS infrastructure and deployment documentation, but those files may not fully reflect the latest backend implementation. Confirm the deployed infrastructure and application version with the deployment maintainer before treating the development environment as representative of the latest code.
