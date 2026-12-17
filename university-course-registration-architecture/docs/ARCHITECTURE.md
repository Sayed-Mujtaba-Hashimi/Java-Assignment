# System Architecture and Design

## 1. Goals and assumptions

The system supports students searching a course catalog, checking eligibility, registering for and dropping sections, and viewing schedules. Instructors view assigned sections and administrators manage courses, section capacity, academic rules, and registration windows.

The design assumes that registration traffic is highly bursty: many students may submit requests at the same opening time. Enrollment correctness is more important than accepting every request during a database or network failure. The system must never show a successful registration unless the authoritative transaction has committed.

### Quality goals

- Scale read-heavy catalog traffic and write-heavy registration traffic independently.
- Prevent over-enrollment and duplicate enrollment under concurrent requests.
- Keep user-facing services available during individual instance failures.
- Protect student records and enforce role-based access.
- Recover confirmed business data after infrastructure failures.

A **99.9% monthly availability target** may be used as an initial service objective, subject to the university's budget, support model, and formal SLO agreement. Recovery Point Objective (RPO) and Recovery Time Objective (RTO) must be agreed with university stakeholders; they are not assumed by this design.

## 2. Complete logical architecture

The following diagram shows the main runtime components and trust boundaries. The equivalent editable Mermaid source and Graphviz source are in `diagrams/`.

![Complete system architecture](../diagrams/system-architecture.svg)

```mermaid
flowchart TB
  subgraph CLIENTS[Presentation layer]
    ST[Students]
    IN[Instructors]
    AD[Administrators]
    WEB[Responsive web / mobile clients]
    ST --> WEB
    IN --> WEB
    AD --> WEB
  end

  subgraph EDGE[Edge and identity boundary]
    CDN[CDN: static assets]
    WAF[WAF / DDoS protection]
    ELB[External load balancer]
    GW[API Gateway: routing, rate limits, token checks]
    IDP[Identity Provider: OIDC / OAuth 2.0]
    WEB --> CDN
    WEB --> WAF --> ELB --> GW
    WEB -. sign-in / token .-> IDP
    GW -. token/JWKS validation .-> IDP
  end

  subgraph APP[Private application network]
    ILB[Internal service load balancer / discovery]
    GW --> ILB
    PROFILE[Student Profile Service]
    CATALOG[Course Catalog Service]
    REG[Course Registration Service]
    ADMIN[Administration Service]
    NOTIFY[Notification Service]
    ILB --> PROFILE
    ILB --> CATALOG
    ILB --> REG
    ILB --> ADMIN
    REG -->|eligibility / course checks| PROFILE
    REG -->|prerequisite / section checks| CATALOG
  end

  subgraph DATA[Private data network]
    SDB[(Student DB)]
    CDB[(Course Catalog DB)]
    RDB[(Registration DB)]
    ADB[(Administration DB)]
    REDIS[(Redis: cache / short-lived sessions)]
    PUBLISHER[Outbox Publisher / background worker]
    BROKER[[Message broker]]
    PROFILE --> SDB
    CATALOG --> CDB
    REG --> RDB
    ADMIN --> ADB
    PROFILE <--> REDIS
    CATALOG <--> REDIS
    GW -. optional server-side session .-> REDIS
    RDB -->|committed outbox rows| PUBLISHER --> BROKER --> NOTIFY
  end

  subgraph EXT[External providers]
    EMAIL[University email provider]
    SMS[SMS gateway]
    NOTIFY --> EMAIL
    NOTIFY --> SMS
  end

  subgraph OPS[Operations plane]
    OBS[Central logs, metrics, traces]
    ALERT[Dashboards and alerting]
    EDGELOG[Edge / gateway telemetry]
    APPLOG[Service telemetry]
    DATALOG[Database / broker telemetry]
    EDGELOG --> OBS
    APPLOG --> OBS
    DATALOG --> OBS
    OBS --> ALERT
  end
```

### Request path

1. A client obtains static assets from the CDN and sends API requests over HTTPS.
2. WAF and the external load balancer protect and distribute internet traffic.
3. The API Gateway validates the access token, applies rate limits, and routes the request.
4. The internal load balancer/service discovery routes the call to a healthy service instance.
5. The service enforces business rules and accesses only its owned database.
6. For successful registration, the Registration Service commits enrollment and an outbox event in one database transaction.
7. An outbox publisher forwards the event to the broker; the Notification Service sends email/SMS asynchronously.

## 3. Architecture layers and components

### 3.1 Presentation layer

| Component | Responsibilities |
|---|---|
| Student web/mobile client | Search sections, view availability, register/drop, view timetable and history |
| Instructor client | View assigned sections and class rosters, subject to permissions |
| Administrator client | Maintain catalog, sections, capacity, registration windows, and policy settings |

The clients contain presentation logic only. They do not connect directly to databases and are not trusted to enforce eligibility or capacity rules. Every protected operation is re-authorized by the backend.

### 3.2 Application/service layer

| Component | Responsibilities and ownership |
|---|---|
| API Gateway | Public API entry point; token validation, routing, request-size limits, rate limiting, correlation IDs |
| Student Profile Service | Student profile, program, academic standing, and registration holds |
| Course Catalog Service | Courses, sections, prerequisites, timetable metadata, and published catalog information |
| Course Registration Service | Enrollment/drop commands, eligibility orchestration, seat allocation, waitlist policy if enabled, registration history |
| Administration Service | Registration periods, administrative policies, and authorized catalog administration workflows |
| Notification Service | Consumes domain events and delivers email/SMS; does not decide whether enrollment succeeded |
| Identity Provider (IdP) | Credential verification, OIDC login, MFA policy, token issuance and refresh-token lifecycle |

Service instances are stateless where practical and can be replicated horizontally. Each service owns its data and exposes APIs/events rather than allowing another service to update its tables.

### 3.3 Data and messaging layer

| Component | Data / purpose | Authority |
|---|---|---|
| Student database | Student profile, program, academic standing, holds | Student Profile Service |
| Catalog database | Course and section definitions, prerequisites, published timetable | Course Catalog Service |
| Registration database | Enrollment records, seat counters/allocations, idempotency records, outbox | Course Registration Service |
| Administration database | Registration windows and administrative configuration | Administration Service |
| Redis | Short-lived session records and cache for read-mostly catalog/profile data | Not authoritative for business records |
| Message broker | Durable event delivery to asynchronous consumers | Transport only; event source remains the owning service DB |

PostgreSQL is a suitable default for the transactional databases because the enrollment workflow requires ACID transactions, unique constraints, and concurrency control. A managed relational database may be used instead. Separate databases or separately managed schemas can be adopted according to operational capacity, but data ownership boundaries must remain explicit.

## 4. Communication styles and protocols

| From → To | Style / protocol | Reason |
|---|---|---|
| Browser/mobile → edge/API Gateway | Synchronous HTTPS REST/JSON | Widely supported public API |
| Client ↔ IdP | OIDC Authorization Code with PKCE over HTTPS | Standard interactive authentication flow |
| Gateway → service | Synchronous REST/JSON or gRPC over TLS | Request/response operations |
| Service → service | Synchronous REST/gRPC over TLS, preferably mTLS internally | Immediate eligibility/catalog validation where required |
| Service → owned database | SQL over TLS using connection pooling | Durable transactional persistence |
| Outbox publisher → broker | Asynchronous Kafka protocol or AMQP (e.g., RabbitMQ) | Decouples notifications and other background work |
| Broker → consumer | Asynchronous event delivery | Retries and independent consumer scaling |

Use explicit API versions and timeouts. Internal synchronous calls should have bounded deadlines, small retry budgets, and circuit breakers. Do not automatically retry non-idempotent commands unless an idempotency key is present.

### Example registration API

`POST /api/v1/registrations`

Request headers:

```http
Authorization: Bearer <access-token>
Idempotency-Key: <client-generated-unique-key>
Content-Type: application/json
```

Request body:

```json
{
  "sectionId": "SEC-2041"
}
```

A successful response is returned only after the Registration Service commits the transaction:

```json
{
  "registrationId": "REG-90031",
  "studentId": "STU-10027",
  "sectionId": "SEC-2041",
  "status": "ENROLLED"
}
```

Possible business responses include `409 SECTION_FULL`, `409 ALREADY_ENROLLED`, `422 PREREQUISITE_NOT_MET`, and `403 REGISTRATION_NOT_ALLOWED`. Avoid returning internal database errors or sensitive student details.

## 5. Session state and business state

These are deliberately separated.

### Session and authentication state

- The IdP is authoritative for user identity, credentials, MFA, and refresh-token lifecycle.
- Use short-lived access tokens. Browser applications should avoid storing long-lived secrets in JavaScript-accessible local storage; use a secure BFF/HttpOnly, Secure, SameSite cookie pattern where feasible.
- If the application uses server-side sessions, keep session records in Redis with TTL and secure cookie identifiers. Do not keep session state only in one application instance's memory.
- If signed access tokens are validated locally, application instances need no sticky sessions. Redis may hold revocation/session metadata where immediate logout or centralized session control is required.
- Redis session loss should cause re-authentication or session recovery, not loss of enrollment data.

### Business state

Student, catalog, administration, and registration records live in their owning durable relational databases. The Registration database is the source of truth for enrollment status and seat allocation. A cache entry or event message must never be treated as proof that a registration committed.

### Preventing over-enrollment

The seat claim and enrollment insert must be performed atomically in the Registration database. One implementation is:

1. Begin a database transaction.
2. Claim a seat with a conditional update, such as `UPDATE section_capacity SET enrolled_count = enrolled_count + 1 WHERE section_id = ? AND enrolled_count < capacity`.
3. Require exactly one row to be updated; otherwise return `SECTION_FULL`.
4. Insert the enrollment row, protected by a unique constraint on `(student_id, section_id)`.
5. Insert an `EnrollmentCreated` outbox event and the idempotency result.
6. Commit. If any step fails, roll back the entire transaction.

This makes the database—not a cached counter—the final authority. For systems using a seat-allocation table, row-level locking or an atomic conditional update can provide the same invariant.

## 6. Load balancing, caching, and failure handling

### Load balancing and scaling

- External load balancer distributes traffic across multiple gateway instances.
- Internal service discovery/load balancing distributes requests across healthy service replicas.
- Scale catalog read instances separately from registration write instances.
- Use database connection pools with strict limits; increasing service replicas must not exhaust the database connection budget.
- Add read replicas only for read workloads that tolerate replication lag. Never use a lagging replica to approve a seat claim.

### Caching

Use Redis for catalog descriptions, public timetable data, and other read-heavy content. Apply TTLs and explicit invalidation/versioning when course data changes. Student-specific data must be keyed by identity and protected from cross-user cache leakage.

The interface may display a slightly stale availability estimate, but the Registration Service must check the authoritative database inside the registration transaction. Cache failure should degrade performance, not correctness.

### Failure handling

| Failure | Expected behavior |
|---|---|
| Gateway/service instance fails | Health checks remove it from rotation; another instance handles new requests |
| Downstream service timeout | Bounded timeout, circuit breaker, and clear temporary-unavailable response; do not assume eligibility |
| Registration database unavailable | Fail closed for new enrollment; do not return success without commit |
| Client retries after timeout | Idempotency key returns the original committed result or safely retries an uncommitted request |
| Broker unavailable | Outbox rows remain durable; publisher retries after recovery |
| Notification provider unavailable | Retry with backoff and dead-letter handling; registration remains committed |
| Redis unavailable | Bypass cache where safe; recover sessions through IdP or require re-authentication |
| Read replica lag/failure | Route reads to primary when correctness requires it; remove unhealthy replica |

Use exponential backoff with jitter for retryable operations, bounded retry counts, request deadlines, circuit breakers, dead-letter queues, and operational alerts. Avoid retry storms. Database backups, point-in-time recovery, replication, and tested failover procedures are required for the selected RPO/RTO.

## 7. Security boundaries and authentication

The principal trust boundaries are:

1. **Untrusted client / internet:** web and mobile clients are not trusted to enforce business rules.
2. **Edge boundary:** WAF, DDoS controls, TLS termination, external load balancer, and API Gateway.
3. **Private application boundary:** service identities, authorization checks, network policies, and mTLS for service-to-service traffic.
4. **Private data boundary:** databases and broker are not publicly reachable; services use least-privilege credentials and encrypted connections.
5. **External-provider boundary:** email/SMS APIs use scoped secrets and outbound network controls.

Authentication uses OIDC (OAuth 2.0 Authorization Code + PKCE for interactive clients). The Gateway validates token signature, issuer, audience, expiry, and scopes/claims. Services still perform resource-level authorization—for example, a student can drop only their own enrollment. Roles can include `STUDENT`, `INSTRUCTOR`, `REGISTRAR`, and `ADMIN`; sensitive actions should also check attributes such as assigned section or organizational scope.

Additional controls include MFA for privileged accounts, secure cookies, CSRF protection for cookie-authenticated browser flows, input validation, parameterized SQL, secrets management, encryption at rest, audit logs for administrative changes, dependency patching, and data-retention controls. Never log passwords, access tokens, or unnecessary student personal data.

See [`SECURITY.md`](SECURITY.md) for the boundary and control summary.

## 8. Scalability, availability, and consistency requirements

### Scalability

- Horizontal scaling of stateless gateway and service replicas.
- Independent scaling of read-heavy catalog endpoints and write-heavy registration commands.
- Redis caching for suitable read-mostly data.
- Broker consumers scale independently for notifications and downstream projections.
- Database indexes, query tuning, connection limits, and carefully selected read replicas.
- Load tests must model peak registration bursts and hot-section contention, not only average traffic.

### Availability and recovery

- Multiple instances across at least two failure domains where infrastructure permits.
- Health/readiness probes and automatic removal of unhealthy instances.
- Database high availability, backups, point-in-time recovery, and rehearsed failover.
- Durable outbox publishing and retryable notification delivery.
- Monitoring, alerting, runbooks, and tested disaster recovery.

A 99.9% availability objective is a starting proposal, not a guarantee. Final targets, RPO, and RTO must be approved and tested.

### Consistency by data type

| Data / operation | Required consistency | Reason |
|---|---|---|
| Seat allocation and enrollment | Strong / transactional within Registration DB | Prevent over-enrollment and duplicate enrollment |
| Registration status returned to student | Read-after-write from authoritative source | Do not show an uncommitted success |
| Student eligibility/holds | Validate against authoritative profile/academic source at command time | Avoid using stale eligibility data |
| Course descriptions and public schedule | Eventual consistency can be acceptable | Small propagation delay is tolerable |
| Search indexes and analytics | Eventual consistency | Derived views can lag source records |
| Email/SMS notifications | Eventual delivery | Delivery is asynchronous and must not control enrollment outcome |

Do not claim global strong consistency across all microservices. The design keeps the critical seat/enrollment invariant inside one transactional database boundary and uses events for downstream propagation.

## 9. Comparison with a simple two-tier architecture

| Concern | Simple two-tier (client + database) | Proposed distributed architecture |
|---|---|---|
| Business logic | Often duplicated or embedded in clients | Centralized in backend services |
| Database access | Clients may connect directly | Only authorized backend services connect |
| Scaling | Client/database bottlenecks; coarse scaling | Scale gateway and services independently |
| Security | Harder to protect database credentials and enforce rules | Centralized identity, gateway controls, service authorization, private data network |
| Registration concurrency | Must still be solved in database, often inconsistently across clients | One Registration Service owns transactional enrollment invariants |
| Caching | Often client-local or limited | Shared distributed cache for suitable reads |
| Failure isolation | Database or application tier can affect the whole system | Replicated services and asynchronous work isolate selected failures |
| Deployment | Client changes may be frequent and coupled | Backend services can be deployed independently, with added operational complexity |
| Operational cost | Lower for small deployments | Higher: observability, deployment, service networking, and on-call skills required |

### Why this design is justified

A two-tier design can be appropriate for a small institution with modest concurrency and a tightly controlled client environment. It is not automatically wrong. However, a university registration platform has sensitive student records, role-specific workflows, high concurrent writes, and short bursts of heavy traffic. The distributed design provides stronger central enforcement, independent scaling, and clearer failure boundaries.

The trade-off is real: distributed systems add network failure modes, deployment complexity, observability requirements, and more infrastructure. The university should begin with a small number of clearly separated services (or a modular monolith deployed behind the same API boundary) and split services further only when scale or team ownership justifies it. The critical requirement is the transactional registration boundary, not the number of microservices.

## 10. Key acceptance checks

Before production, verify at minimum:

- With one seat left and many concurrent students, no more than one enrollment commits.
- Repeating the same request with the same idempotency key does not create duplicate enrollment.
- A failed transaction leaves no seat counter increment or enrollment row behind.
- A broker outage does not lose the outbox event or reverse a committed enrollment.
- A notification outage does not make the registration endpoint report failure after commit.
- Students cannot view or modify another student's private registration data.
- A service instance can be terminated during load without taking the entire application offline.
- Cache loss or stale catalog data cannot overbook a section.
- Backup restore and database failover meet the approved RPO/RTO.

### Transactional outbox implementation note

The outbox is a table in the Registration database, not a separate database. The Outbox Publisher reads committed, unpublished rows and publishes them to the broker. Consumers should be idempotent because broker delivery is generally at-least-once; the publisher marks rows delivered only after successful publication according to the selected broker's acknowledgement model.
