# Backend implementation status

The executable backend uses Java 25 and Spring Boot 4.1.1. Requirements and designs under `docs` describe the larger intended system, not deployed functionality.

## Current access foundation

- Browser sign-in, CSRF bootstrap, context options/selection, context recovery, cookie rotation and logout use the existing database-backed session service.
- `GET /api/v1/access/me` is a supplemental current-user read, returning `userId`, `displayName`, `authorizedBranches`, `permissions`, `fieldCapabilities` and `authorizationEpoch`. Identity and business scope come only from the verified `__Host-pos-session` cookie; request selectors and tenant headers confer no authority.
- The Spring Security bridge is installed only for this GET route. It rechecks user status, session expiry/rotation, current business epoch and selected branch membership. Effective permissions come from existing live, scoped role grants. Authentication is request-local and is not saved to an HTTP session.
- Missing/invalid sessions return `401 SESSION_EXPIRED`; a verified session without a selected business returns `409 CONTEXT_SELECTION_REQUIRED`; removed selected branch membership returns `403 FORBIDDEN`; unavailable authorization storage returns `503 AUTHORIZATION_UNAVAILABLE`. These errors use the shared problem envelope and `Cache-Control: no-store`.
- Reads do not extend session expiry, set cookies or return CSRF/credential/session secrets. The application service also requires authenticated method access. Unmapped routes remain denied; unsafe browser routes retain their existing CSRF/Origin checks.
- `fieldCapabilities` is deliberately empty: no domain field-policy handlers are installed. This response guides the UI but never substitutes for server-side object/action/field authorization.

## Verification

Use a Java 25 JDK for Maven, including the test JVM:

```powershell
mvn '-pl' 'backend' 'test'
```

The integration suite uses Spring Boot, MockMvc and the current H2 schema. It covers browser-session flows, the current-access response, live grant changes, epoch invalidation, disabled users, removed branch membership, rotated/expired cookies, request authentication isolation and service-level denial. These tests do not prove PostgreSQL constraints, locking, deployment HTTPS or production readiness.

## Next boundaries

The domain `AccessPolicy.require` decision contract, installed permission/field registry, PostgreSQL/Flyway deployment, administration/audit, MFA/step-up, abuse limits and durable operation recovery remain to be implemented. The [frontend access slice](../frontend/README.md) now consumes the supplemental endpoint as a read-only summary after workspace selection; it adds no administration or domain screens. No financial, stock, settings or payroll permission is implied by authentication.