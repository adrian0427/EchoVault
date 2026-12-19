# EchoVault Architecture and UML Diagrams

## 1. System architecture

EchoVault uses a serverless architecture. The React frontend sends HTTP requests to Amazon API Gateway, which routes requests to Java 21 AWS Lambda functions. DynamoDB stores capsule and notification records. EventBridge Scheduler handles scheduled capsule unlocking, while Amazon SQS delivers unlock events to the notification processor.

```mermaid
flowchart TB
    User["User"]
    Frontend["React + TypeScript Frontend"]

    subgraph AWS["AWS Cloud"]
        API["Amazon API Gateway"]

        subgraph APIHandlers["API Lambda Functions"]
            Create["CreateCapsuleFunction"]
            List["ListCapsulesFunction"]
            Detail["CapsuleDetailFunction"]
            Notifications["ListNotificationsFunction"]
        end

        subgraph Storage["DynamoDB"]
            Capsules[("Capsules Table")]
            NotificationTable[("Notifications Table")]
        end

        Scheduler["EventBridge Scheduler"]
        Unlock["UnlockCapsuleFunction"]

        Queue["SQS Unlock Events Queue"]
        DLQ["SQS Dead-Letter Queue"]
        Consumer["NotificationFunction"]

        Logs["CloudWatch Logs"]
    end

    User --> Frontend
    Frontend -->|"HTTP requests"| API

    API -->|"POST /api/capsules"| Create
    API -->|"GET /api/capsules"| List
    API -->|"GET /api/capsules/{capsuleId}"| Detail
    API -->|"GET /api/notifications"| Notifications

    Create -->|"Create and update capsule"| Capsules
    Create -->|"Create scheduled unlock"| Scheduler

    List -->|"Query recipient index"| Capsules
    Detail -->|"Read authorized capsule"| Capsules
    Notifications -->|"Query recipient notifications"| NotificationTable

    Scheduler -->|"Invoke at unlock time"| Unlock
    Unlock -->|"Update capsule status"| Capsules
    Unlock -->|"Send unlock event"| Queue

    Queue -->|"Trigger"| Consumer
    Queue -->|"Retry exhaustion"| DLQ
    Consumer -->|"Persist notification"| NotificationTable

    Create -.-> Logs
    List -.-> Logs
    Detail -.-> Logs
    Notifications -.-> Logs
    Unlock -.-> Logs
    Consumer -.-> Logs
```

## 2. Capsule creation and scheduling sequence

When a sender creates a capsule, the frontend sends a POST request to the API. The creation Lambda persists the capsule and creates an EventBridge Scheduler schedule. After successful scheduling and status confirmation, the API returns the created capsule.

```mermaid
sequenceDiagram
    actor Sender
    participant UI as React Frontend
    participant API as API Gateway
    participant Create as CreateCapsuleFunction
    participant DB as Capsules Table
    participant Scheduler as EventBridge Scheduler

    Sender->>UI: Enter capsule details
    UI->>API: POST /api/capsules
    Note over UI,API: Includes X-Demo-User and JSON body

    API->>Create: Invoke creation handler
    Create->>DB: Put capsule record (PENDING)
    DB-->>Create: Persistence confirmed

    Create->>Scheduler: Create scheduled unlock
    Scheduler-->>Create: Schedule created

    Create->>DB: Confirm status transition to LOCKED
    DB-->>Create: Update confirmed

    Create-->>API: Creation result
    API-->>UI: HTTP 201 Created
    UI-->>Sender: Display creation result
```

If scheduling or status confirmation fails after initial persistence, the application uses its recovery and diagnostic behavior rather than assuming that creation completed normally. The frontend does not automatically retry an uncertain creation request.

## 3. Scheduled unlocking and notification publication

EventBridge Scheduler invokes the unlock Lambda when a capsule reaches its scheduled unlock time. The Lambda conditionally changes the capsule to `UNLOCKED`, records `unlockedAt`, and initializes `notificationPublished` to `false`.

After confirming the unlock, the Lambda publishes a versioned event to the SQS unlock-events queue. Once SQS accepts the event, the producer conditionally marks notification publication as confirmed.

```mermaid
sequenceDiagram
    participant Scheduler as EventBridge Scheduler
    participant Unlock as UnlockCapsuleFunction
    participant DB as Capsules Table
    participant SQS as Unlock Events Queue

    Scheduler->>Unlock: Invoke scheduled unlock
    Unlock->>DB: Read capsule
    DB-->>Unlock: Capsule record

    Unlock->>DB: Conditional update to UNLOCKED
    Note over Unlock,DB: Set unlockedAt and notificationPublished=false
    DB-->>Unlock: Update confirmed

    Unlock->>SQS: Send CAPSULE_UNLOCKED event
    Note over Unlock,SQS: Event contains metadata, not private message
    SQS-->>Unlock: Message accepted

    Unlock->>DB: Conditionally set notificationPublished=true
    DB-->>Unlock: Publication confirmed
```

The `notificationPublished` flag confirms producer-side publication, not successful notification processing or delivery to a user. If publication is unconfirmed, the capsule can remain unlocked with the flag set to `false`, allowing the operator recovery workflow to investigate and retry publication.

## 4. SQS notification processing and dead-letter handling

The notification Lambda receives unlock events from SQS. It validates the event and writes a notification to DynamoDB using the deterministic event ID as the notification ID. Conditional writes make duplicate event processing idempotent.

Messages that fail processing are reported as batch item failures. SQS retries them according to the queue configuration and moves messages to the dead-letter queue after the configured maximum receive count.

```mermaid
sequenceDiagram
    participant SQS as Unlock Events Queue
    participant Consumer as NotificationFunction
    participant DB as Notifications Table
    participant DLQ as Dead-Letter Queue

    SQS->>Consumer: Deliver unlock event
    Consumer->>Consumer: Parse and validate event

    alt Valid event
        Consumer->>DB: Conditional PutItem
        alt New notification
            DB-->>Consumer: Write succeeds
            Consumer-->>SQS: Acknowledge successful processing
        else Duplicate notification ID
            DB-->>Consumer: Conditional duplicate detected
            Consumer-->>SQS: Treat duplicate as success
        end
    else Invalid event or persistence failure
        Consumer-->>SQS: Report batch item failure
        SQS->>SQS: Retry message
        opt Receive count reaches configured limit
            SQS->>DLQ: Redrive message
        end
    end
```

The queue is configured with a maximum receive count of three and a 120-second visibility timeout. The dead-letter queue retains messages for up to 14 days. The main queue retains messages for up to four days.

The notification consumer uses `ReportBatchItemFailures` and processes one message per invocation. A duplicate notification is treated as successfully processed, preventing repeated delivery from creating additional notification records.

## 5. Recipient access and notification retrieval

Recipients use the frontend to view their capsule metadata and notifications. The recipient listing queries the capsule table's recipient index and does not expose private message contents. The capsule detail endpoint performs a strongly consistent read and checks recipient authorization and unlock status before returning the message.

The frontend refreshes notifications every 10 seconds while the notifications view is active.

```mermaid
sequenceDiagram
    actor Recipient
    participant UI as React Frontend
    participant API as API Gateway
    participant List as ListCapsulesFunction
    participant Detail as CapsuleDetailFunction
    participant Notifications as ListNotificationsFunction
    participant DB as DynamoDB

    Recipient->>UI: Open received capsules
    UI->>API: GET /api/capsules
    API->>List: Invoke list handler
    List->>DB: Query recipientId-index
    DB-->>List: Capsule metadata
    List-->>API: Recipient capsule list
    API-->>UI: Capsule metadata

    Recipient->>UI: Open an unlocked capsule
    UI->>API: GET /api/capsules/{capsuleId}
    API->>Detail: Invoke detail handler
    Detail->>DB: Strongly consistent GetItem
    DB-->>Detail: Capsule record

    alt Recipient authorized and capsule unlocked
        Detail-->>API: Capsule details including message
        API-->>UI: HTTP 200
        UI-->>Recipient: Display private message
    else Capsule locked or recipient unauthorized
        Detail-->>API: Access error
        API-->>UI: HTTP error response
    end

    loop Every 10 seconds while notifications view is active
        UI->>API: GET /api/notifications
        API->>Notifications: Invoke notification handler
        Notifications->>DB: Query recipient notifications
        DB-->>Notifications: Recipient notifications
        Notifications-->>API: Notification list
        API-->>UI: Notification list
    end
```

## 6. Data and security boundaries

### Capsule data

The Capsules DynamoDB table uses `capsuleId` as its primary key. Its `recipientId-index` supports recipient-specific listing using `recipientId` and `unlockDateTime`.

The listing endpoint returns capsule metadata. Private message contents are returned only by the capsule detail endpoint after recipient authorization and unlock-status checks.

### Notification data

The Notifications DynamoDB table uses `recipientId` as its partition key and `notificationId` as its sort key. The notification consumer uses the deterministic event ID `capsule-unlocked:{capsuleId}` as the notification ID to make processing idempotent.

Notifications contain capsule metadata and a readiness message. They do not contain the private capsule message.

### Authentication and network restrictions

The classroom application uses the `X-Demo-User` header to select either `user1` or `user2`. This is a demonstration account selector, not production authentication. API Gateway also applies a configured source-IP allowlist and request throttling.

CORS controls browser-origin access; it is not an authentication mechanism. A production system would require a real identity and authorization solution.

### AWS permissions and logging

The SAM template defines Lambda execution roles with permissions scoped to the resources each function needs. For example, the notification consumer can receive and delete messages from the unlock-events queue and write to the Notifications table.

CloudWatch Logs captures Lambda execution diagnostics. Log groups have a configured seven-day retention period.

## 7. Related documentation

- [Capsule API reference](capsule-api.md)
- [Capsule scheduling](capsule-scheduling.md)
- [Unlock event contract](unlock-event-contract.md)
- [Unlock notification workflow](unlock-notifications.md)
- [Failure recovery](failure-recovery.md)
- [Deployment runbook](deployment-runbook.md)
- [Sprint 4 verification](sprint-4-verification.md)
