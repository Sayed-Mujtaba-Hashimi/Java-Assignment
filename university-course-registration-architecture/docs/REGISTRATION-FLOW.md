# Registration Request Flow

## Successful registration

```mermaid
sequenceDiagram
    autonumber
    actor Student
    participant Client as Web / Mobile Client
    participant Gateway as API Gateway
    participant Reg as Registration Service
    participant Profile as Student Profile Service
    participant Catalog as Course Catalog Service
    participant DB as Registration DB
    participant Outbox as Outbox Publisher
    participant Broker as Message Broker
    participant Notify as Notification Service

    Student->>Client: Select section and Register
    Client->>Gateway: POST /registrations + access token + idempotency key
    Gateway->>Gateway: Validate token / rate limit
    Gateway->>Reg: Forward authorized request
    Reg->>Profile: Check student status and holds
    Profile-->>Reg: Eligibility result
    Reg->>Catalog: Check section and prerequisites
    Catalog-->>Reg: Course validation result
    Reg->>DB: Begin transaction
    Reg->>DB: Conditional seat claim
    Reg->>DB: Insert enrollment + idempotency result + outbox event
    DB-->>Reg: Commit confirmed
    Reg-->>Gateway: 201 ENROLLED
    Gateway-->>Client: Registration confirmation
    Client-->>Student: Show confirmed enrollment
    Outbox->>Broker: Publish EnrollmentCreated
    Broker-->>Notify: Deliver event
    Notify-->>Student: Send email / SMS confirmation
```

## Important correctness rules

- The service returns `ENROLLED` only after the Registration database transaction commits.
- The seat claim, enrollment row, idempotency result, and outbox event are committed atomically.
- A unique constraint on `(student_id, section_id)` prevents duplicate enrollment.
- A conditional seat update or row lock prevents the last seat from being allocated twice.
- Notification delivery is asynchronous. Its failure must not undo a committed registration.
- The idempotency key is scoped to the authenticated student and operation, and stored with the result.

## Failure cases

| Failure point | Result |
|---|---|
| Token invalid | Gateway returns `401`; no business operation runs |
| Eligibility check fails | Registration is rejected; no seat is claimed |
| Section full | Transaction rolls back; client receives `409 SECTION_FULL` |
| Database commits but response is lost | Client retries with same idempotency key and receives the recorded result |
| Database transaction fails before commit | All changes roll back; no success response is sent |
| Broker unavailable after commit | Outbox event remains pending and is published after recovery |
| Email/SMS provider unavailable | Registration remains successful; notification is retried separately |
