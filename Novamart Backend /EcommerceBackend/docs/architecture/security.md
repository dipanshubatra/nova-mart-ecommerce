# Security and Identity Architecture

## Trust boundaries

Authentication establishes identity; authorization decides whether that identity may perform a particular action on a resource. The Gateway can reject unauthenticated traffic early but must not be the only authorization layer. The owning service verifies the caller and enforces resource-level rules.

```mermaid
flowchart LR
    Client -->|credentials| Identity[Identity]
    Identity -->|signed short-lived token| Client
    Client --> Gateway[Gateway: token/edge checks]
    Gateway --> Service[Domain service: validate identity and authorize resource]
    Service --> DB[(Service-owned data)]
    Workload[Service workload identity] --> Internal[Internal service/API]
```

## Identity placement

Keep identity as a modular capability while actual ownership and client needs are being established. Extract it when identity lifecycle, multiple clients, security operations, or independent scaling justify a separate boundary. A separate service creates an availability dependency for issuance/refresh and requires clear key rotation and incident ownership.

## Token and authorization requirements

- Validate JWT signature, issuer, audience, expiry, not-before, key ID, and allowed algorithms.
- Keep access tokens short-lived according to user experience and risk requirements.
- Add refresh tokens only with secure storage, rotation, reuse detection, revocation, and logout/session semantics.
- Define role claims for broad capabilities and resource ownership checks for customer carts/orders. Admin access is explicit and auditable.
- Strip untrusted client identity/role headers at the Gateway. Never accept client-provided role headers as authority.
- Services validate tokens or trusted workload identity independently; internal network location alone is not authentication.
- Use least-privilege credentials between workloads, preferably short-lived identities where supported.

## Web and API controls

- Configure CORS for known client origins and required methods/headers.
- Rate-limit login, registration, password reset, checkout, and provider-facing endpoints according to threat and availability needs.
- Validate input at the boundary and enforce domain invariants in the service.
- Use CSRF protections appropriate to the selected browser credential model.
- Return safe error messages; avoid leaking account existence where policy requires protection.
- Verify webhook signatures and replay defenses independently of ordinary user JWT authentication.

## Secrets, data, and supply chain

- Inject provider credentials, database passwords, and signing keys from managed secret storage at runtime.
- Rotate keys and credentials; document emergency revocation procedures.
- Do not log tokens, passwords, payment secrets, full sensitive webhook payloads, or unnecessary personal data.
- Encrypt traffic in transit and protect stored data according to sensitivity and deployment environment.
- Scan dependencies and container images; generate an SBOM; establish a vulnerability triage and patch process.
- Keep privileged administration auditable and separated from routine customer access.

## Security test plan

Test missing/invalid/expired/wrong-audience tokens; forged headers; customer access to another customer's resource; privilege escalation; CORS policy; rate limiting; webhook signature/replay failure; secret redaction; and service-to-service identity. Review authorization at every service boundary, not only Gateway routes.
