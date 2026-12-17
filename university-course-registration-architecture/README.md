# University Course Registration System — Distributed Architecture

A GitHub-ready architecture design for a university course-registration platform. The design separates presentation, application services, and data; defines service communication and state ownership; and addresses security, scalability, availability, consistency, caching, and failure recovery.

> **Project scope:** This repository is the architecture/design deliverable for the assignment. It contains documentation and diagrams, not a runnable registration application or production deployment manifests.

## Architecture at a glance

![System architecture](diagrams/system-architecture.svg)

The platform uses a distributed three-tier architecture:

1. **Presentation:** student, instructor, and administrator web/mobile clients.
2. **Application:** API gateway and independently deployable domain services.
3. **Data:** service-owned relational databases, Redis for non-authoritative cache/session data, and a message broker for asynchronous work.

The Registration Service and its relational database are authoritative for enrollment and seat allocation. A cached seat count is never used to approve a registration.

## Repository contents

```text
.
├── README.md
├── .gitignore
├── docs/
│   ├── ARCHITECTURE.md       # Full design, requirements, trade-offs
│   ├── SECURITY.md           # Trust boundaries and security controls
│   └── REGISTRATION-FLOW.md  # Registration request and failure sequence
└── diagrams/
    ├── system-architecture.svg
    ├── system-architecture.png
    ├── system-architecture.mmd
    ├── system-architecture.dot
    └── registration-sequence.mmd
```

## Main design decisions

- HTTPS REST from clients to the API Gateway; REST or gRPC with TLS/mTLS between services.
- OAuth 2.0 / OpenID Connect for authentication and role/attribute checks for authorization.
- Stateless service instances behind load balancers; no sticky sessions required.
- PostgreSQL (or another ACID relational database) for enrollment transactions.
- Redis only for short-lived sessions and read-through caching—not as the source of truth for seats.
- Transactional outbox plus a message broker for reliable asynchronous notifications.
- Strong consistency for enrollment and capacity; eventual consistency is acceptable for notifications, search projections, and analytics.

## Read the design

Start with [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md), then review [`docs/SECURITY.md`](docs/SECURITY.md) and [`docs/REGISTRATION-FLOW.md`](docs/REGISTRATION-FLOW.md).

## GitHub

The diagrams use Mermaid and Graphviz source files. GitHub renders Mermaid blocks in Markdown. The SVG and PNG exports are included for previews and documents.
