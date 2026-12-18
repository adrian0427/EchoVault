# EchoVault Architecture

This document describes the current application design based on the code. It does not confirm that every component is deployed in AWS.

## 1. System Architecture

```mermaid
flowchart TD
    User["Sender / Recipient"]
    Frontend["React + TypeScript"]
    API["Amazon API Gateway"]
    Create["Create Capsule Lambda"]
    List["List Capsules Lambda"]
    Detail["Get Capsule Detail Lambda"]
    Unlock["Unlock Capsule Lambda"]
    Notifications["List Notifications Lambda"]
    DB[("Amazon DynamoDB")]
    Scheduler["EventBridge Scheduler"]
    SQS["Amazon SQS"]
    DLQ[("Dead-Letter Queue")]
    Notify["Notification Lambda"]
    CloudWatch["Amazon CloudWatch"]

    User --> Frontend
    Frontend --> API
    API --> Create
    API --> List
    API --> Detail
    API --> Notifications
    Create --> DB
    Create --> Scheduler
    Scheduler --> Unlock
    Unlock --> DB
    Unlock --> SQS
    SQS --> Notify
    SQS -. failed messages .-> DLQ
    Notify --> DB
    List --> DB
    Detail --> DB
    Notifications --> DB

    Create -. logs .-> CloudWatch
    List -. logs .-> CloudWatch
    Detail -. logs .-> CloudWatch
    Unlock -. logs .-> CloudWatch
    Notify -. logs .-> CloudWatch
```

## 2. Capsule Creation and Unlock Sequence

This sequence describes the expected lifecycle of a capsule, from creation through scheduled unlocking.

```mermaid
sequenceDiagram
    actor Sender
    participant UI as React Frontend
    participant API as API Gateway
    participant Create as Create Capsule Lambda
    participant DB as DynamoDB
    participant Scheduler as EventBridge Scheduler
    participant Unlock as Unlock Capsule Lambda
    participant SQS as Amazon SQS

    Sender->>UI: Enter recipient, message, and unlock time
    UI->>API: POST /api/capsules
    API->>Create: Invoke handler
    Create->>DB: Save capsule with pending state
    Create->>Scheduler: Create scheduled unlock
    Scheduler-->>Create: Schedule created
    Create->>DB: Confirm locked state
    Create-->>UI: Return creation result
    UI-->>Sender: Display confirmation

    Note over Scheduler,Unlock: At the scheduled unlock time

    Scheduler->>Unlock: Invoke unlock handler
    Unlock->>DB: Conditionally transition capsule to UNLOCKED
    Unlock->>SQS: Publish capsule-unlocked event
    SQS-->>Unlock: Accept event
```

## 3. Notification Sequence

Notifications are processed asynchronously after a capsule is unlocked.

```mermaid
sequenceDiagram
    participant Unlock as Unlock Lambda
    participant SQS as Amazon SQS
    participant Notify as Notification Lambda
    participant DB as DynamoDB
    actor Recipient
    participant UI as React Frontend
    participant API as API Gateway
    participant List as List Notifications Lambda

    Unlock->>SQS: Publish capsule-unlocked event
    SQS->>Notify: Deliver event
    Notify->>Notify: Validate event
    Notify->>DB: Save notification
    Notify-->>SQS: Report successful processing

    Recipient->>UI: Open notifications
    UI->>API: GET /api/notifications
    API->>List: Invoke handler
    List->>DB: Retrieve recipient notifications
    DB-->>List: Return notifications
    List-->>UI: Return notification list
    UI-->>Recipient: Display notifications
```

## 4. Opening an Unlocked Capsule

The notification provides information that a capsule is available. The frontend retrieves capsule details separately rather than placing private message contents in the notification.

```mermaid
sequenceDiagram
    actor Recipient
    participant UI as React Frontend
    participant API as API Gateway
    participant Detail as Capsule Detail Handler
    participant DB as DynamoDB

    Recipient->>UI: Select unlocked capsule
    UI->>API: Request capsule details
    API->>Detail: Invoke handler
    Detail->>DB: Retrieve capsule
    DB-->>Detail: Return capsule data
    Detail-->>UI: Return capsule details
    UI-->>Recipient: Display unlocked message
```

## 5. Capsule State Model

A capsule moves through the following states:

```mermaid
stateDiagram-v2
    [*] --> PENDING: Capsule creation begins
    PENDING --> LOCKED: Scheduling succeeds
    LOCKED --> UNLOCKED: Scheduled unlock succeeds
    UNLOCKED --> [*]
```

The application uses state transitions to prevent a capsule from being unlocked more than once.

## 6. Design Decisions

### Time-based access

Capsules are created with a future unlock time. EventBridge Scheduler invokes the unlock process when the scheduled time arrives.

### Conditional state transitions

The unlock process uses a conditional update to transition a capsule from LOCKED to UNLOCKED. This helps prevent repeated unlock processing from changing the capsule more than once.

### Asynchronous notifications

Amazon SQS separates capsule unlocking from notification processing. This allows notification processing to happen independently of the unlock operation.

### Duplicate event handling

The notification handler validates incoming events and handles duplicate processing so that retries do not create duplicate notifications.

### Dead-letter queue

Messages that cannot be successfully processed can be sent to a dead-letter queue for later investigation.

### Separation of notifications and capsule contents

Notifications contain information about the unlocked capsule, not its private message contents. The recipient retrieves the capsule contents through a separate API request.

### Demo identity

The frontend uses the `X-Demo-User` header to distinguish demo users. This supports project demonstrations but is not a replacement for production authentication and authorization.

## 7. Deployment Notes

These diagrams describe the intended application architecture based on the project code and documentation.

They do not independently verify the deployed AWS environment. The deployed API routes, Lambda functions, event sources, permissions, and infrastructure should be confirmed against the current AWS deployment before treating this document as a deployment record.
