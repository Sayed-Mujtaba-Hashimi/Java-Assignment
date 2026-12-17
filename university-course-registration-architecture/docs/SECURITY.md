# Security Boundaries and Controls

## Trust boundaries

| Boundary | What crosses it | Controls |
|---|---|---|
| User device → edge | Browser/mobile requests | HTTPS/TLS, secure cookies, WAF, DDoS mitigation, request-size limits |
| Edge → API Gateway | Public API traffic | TLS, rate limiting, token checks, allowlisted routes, correlation IDs |
| Gateway → application services | Internal API calls | Private networking, service identity, TLS/mTLS, timeouts, authorization |
| Services → databases/broker | Queries and events | Private subnets, least-privilege credentials, TLS, secret rotation, network policy |
| Notification service → email/SMS | External provider API | Scoped API keys, secret vault, egress restrictions, retry/dead-letter handling |

## Authentication

Use OpenID Connect with OAuth 2.0 Authorization Code + PKCE for interactive users. The Identity Provider authenticates credentials and applies MFA policy. The client receives short-lived access tokens; refresh tokens are protected and rotated by the IdP. The API Gateway validates token signature, issuer, audience, expiration, and relevant claims.

Authentication is not authorization. Each service must check the requested resource and operation. For example, the Student must own the registration being dropped; an Instructor must be assigned to the section being viewed; an Administrator must have the relevant administrative permission.

## Authorization model

Use role-based access control with resource/attribute checks:

- `STUDENT`: own profile subset, own schedule, own registrations.
- `INSTRUCTOR`: assigned sections and permitted class-list data.
- `REGISTRAR`: approved registration and catalog administration tasks.
- `ADMIN`: explicitly granted system administration privileges.

Prefer least privilege. Separate privileged administrative accounts from ordinary student/instructor accounts and require stronger authentication for them.

## Data protection

- Encrypt data in transit and at rest.
- Keep databases and brokers on private networks; never expose them to browser/mobile clients.
- Use separate database identities per service and grant only required table/operation privileges.
- Store credentials and API keys in a secrets manager, not source control or environment files committed to Git.
- Use parameterized SQL and validate all input.
- Audit administrative changes and sensitive access without logging passwords, tokens, or unnecessary personal data.
- Apply retention and deletion rules consistent with university policy and applicable law.
- Protect browser cookie flows with `Secure`, `HttpOnly`, and appropriate `SameSite` settings; apply CSRF defenses where cookies authenticate state-changing requests.

## Security acceptance checks

1. Unauthenticated requests cannot reach protected APIs.
2. A valid student token cannot access another student's registration by changing an ID.
3. Instructor permissions are limited to assigned sections.
4. Database endpoints are not publicly reachable.
5. Tokens, passwords, and database credentials do not appear in application logs or Git history.
6. Administrative operations produce auditable records.
