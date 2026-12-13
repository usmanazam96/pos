# AI code standards and engineering practices

[Product design](README.md) · [Backend architecture](design/architecture.md) · [Frontend architecture](design/frontend/architecture.md) · [API contracts](design/contracts/README.md)

## Purpose and authority

This document is the working agreement for AI coding assistants and human reviewers implementing this repository. Apply it to source code, tests, migrations, configuration and technical documentation. It does not authorize implementation of every designed feature.

Use this precedence when instructions conflict:

1. The current task and explicit maintainer decisions.
2. Security, legal, financial, stock-safety and data-integrity invariants.
3. Approved shared architecture and API contracts.
4. Feature requirements and matching backend/frontend designs.
5. This document and established local code style.

Stop and request clarification rather than guessing a legal rule, tax behavior, provider contract, destructive migration, permission boundary or financial/stock ownership decision.

## Before changing code

- Follow the approved [core-first roadmap](core-first-roadmap.md): implement core owner/backend operations with enough UI to exercise them, then optional enhancements, then polish. One substantial posting milestone is preferable to artificial counts of small screen features. Preserve the current batch and run mandatory posting/isolation/migration checks before claiming backend milestone completion.

- Inspect the affected requirements, backend design, frontend design and shared contracts. Do not infer behavior from a screen or table name alone.
- Confirm the repository's actual state in source and implementation-status.md. The installed backend targets Java 25/Spring Boot 4.1.1 with PostgreSQL/Flyway and the frontend uses React/TypeScript; substantial catalog/pricing foundations exist, while operational inventory/checkout and production acceptance remain unfinished. Never infer runtime acceptance from a dependency or design document.
- Identify the owning module and its public interface. Extend the owner instead of creating a second stock balance, customer/supplier ledger, payment record, settings store or authorization system.
- Search for existing implementations, tests, migrations and conventions before adding new abstractions. Prefer a small coherent change over speculative infrastructure or broad refactoring.
- State assumptions in durable documentation or tests when they affect behavior. Never claim that designed, mocked or documented functionality is implemented or verified.

## General coding rules

- Write clear, cohesive code with one reason to change. Prefer composition, explicit domain types and dependency injection over global mutable state, service locators or hidden side effects.
- Use meaningful domain names. Avoid unexplained abbreviations, generic `Utils`, boolean parameters with unclear meaning and duplicate constants.
- Validate input at system boundaries and enforce business invariants in the owning application/domain service. Client validation improves usability but is never authoritative.
- Represent expected business failures with stable error codes and the shared problem envelope. Do not expose stack traces, SQL details, secrets or sensitive records.
- Handle nullability and optional states explicitly. Do not use empty strings, zero values or exceptions as undocumented state markers.
- Keep methods and modules focused; remove dead code introduced by the change. Do not add premature extension points, fallback behavior or compatibility layers without a concrete requirement.
- Comments explain intent, constraints and non-obvious trade-offs, not syntax. Public contracts and important domain rules require documentation; routine code should be self-explanatory.
- Use structured, redacted logging with correlation identifiers. Never log credentials, tokens, national IDs, bank details, raw request bodies, customer/salary data, card data or full cart contents.

## Backend standards

- Follow the modular-monolith boundaries in `design/architecture.md`. Code depends on another module through an application interface or event contract, never by editing its tables directly.
- Use Spring Boot-managed compatible dependencies and constructor injection. Avoid field injection and unmanaged version overrides unless an approved compatibility decision requires them.
- Use Spring Security with deny-by-default request and method/domain authorization. Derive tenant and allowed branches from verified identity; never trust a client-supplied tenant identifier. Enforce object, field, export and background-job permissions on the server.
- Keep controllers thin: parse the transport request, invoke one use case and map the documented response/error. Business rules and transaction boundaries belong to application services.
- Use records or immutable DTOs where suitable. Keep persistence entities out of public API responses and do not bind request payloads directly to entities.
- Use `BigDecimal` for money, quantity, tax, rate and conversion arithmetic. Apply documented scale and rounding explicitly; never use binary floating point for financial or unit calculations.
- Use `Instant` for absolute time, IANA `ZoneId` for business zones and `LocalDate` for date-only concepts such as expiry. Persist the applied timezone/business date where historical interpretation matters.
- Draft edits use optimistic concurrency (`version`/`If-Match`). Posted financial and stock facts are immutable and corrected through linked reversal or adjustment records.
- Retriable commands use the documented operation identity and idempotency contract. A timeout or missing callback is an unknown outcome to reconcile, not permission to issue a new key.
- Keep sale/stock/reservation/receivable and receipt/stock/payable changes atomic through owner interfaces. External provider calls must not occur while database locks are held; use transactional outbox/inbox and reconciliation where specified.
- Paginate and bound collection reads. Avoid N+1 queries, full-table loading and unindexed tenant/branch lookups. Search uses PostgreSQL indexed exact matching and `pg_trgm` as designed.

## Database and migration standards

- Manage schema changes with ordered Flyway migrations. Never edit an already-released migration; add a forward migration.
- Every tenant-owned table carries and constrains `tenant_id`; branch-owned records also carry `branch_id`. Include tenant/scope columns in relevant unique constraints, foreign keys and indexes.
- Use UUID identifiers, explicit numeric precision and database constraints for invariants that must survive every code path. Store timestamps consistently and avoid database-local timezone assumptions.
- Migrations must be safe for existing data: separate additive schema, backfill and constraint-enforcement steps when necessary. Large rewrites require a measured rollout and rollback/recovery plan.
- Do not hard-delete posted transactions, audit evidence, lot provenance or regulated records. Retention and anonymization must follow approved policy and preserve referential/audit integrity.
- Test migrations against PostgreSQL, not only an in-memory substitute. Never use production data or secrets in fixtures.

## Frontend standards

- Use strict TypeScript and the boundaries in `design/frontend/architecture.md`: feature-owned pages/hooks, shared primitives and generated/typed transport contracts. Do not import another feature's internal store.
- TanStack Query owns server state; component/form state remains local. Do not build a client-side stock, price, balance or permission authority.
- Use decimal strings at API/form boundaries and a reviewed decimal library only for advisory display calculations. Server-calculated totals always win.
- Use React Hook Form and Zod for immediate validation while preserving backend field errors. Disable automatic mutation retries; recover uncertain commands through the operation contract.
- Browser authentication uses the documented same-origin secure `HttpOnly` cookie and CSRF flow. Never store access/refresh tokens or sensitive business payloads in browser persistent storage, URLs or analytics.
- Route and component guards improve usability only. The UI must handle `401`, `403`, `409`, `412`, validation and unknown-operation states without exposing restricted fields or stale cross-branch data.
- Meet the WCAG 2.2 AA design target: semantic controls, keyboard and touch operation, visible focus, labels, error association and text/icon cues in addition to color.
- Design for English and Urdu from the start. Support RTL layout while keeping SKUs, barcodes, phone numbers and decimal values directionally stable. No user-facing text should be hard-coded outside localization resources.
- Keep POS entry fast and bounded: lazy-load non-counter modules, debounce/cancel search, paginate tables and never preload the full catalog as a search strategy.

## Security, privacy and compliance

- Apply least privilege and the `design/features/user-access/permission-matrix.md` registry. There is no wildcard administrator, direct user allow/deny override or implicit Settings-to-finance/payroll access.
- Prevent mass assignment by allowlisting writable fields per command. Re-authorize reads, downloads, exports, approvals and asynchronous execution at use time.
- Protect secrets through approved secret storage; never commit secrets, private keys, real credentials or production data. Encrypt sensitive identity, banking and regulated evidence as designed.
- Sanitize rendered/imported content and use parameterized queries. Apply CSRF, Origin, CSP and secure-header controls defined by the architecture.
- Expired, recalled, quarantined and legally blocked products fail closed. No role, oversell option, feature flag or AI recommendation may bypass safety or regulatory gates.
- FBR, payroll, tax, narcotics/regulated-item and provider behavior must be implemented only from verified current requirements and qualified approval. Do not fabricate endpoints, rates, classifications or compliance claims.
- AI/analytics outputs are advisory, permission-filtered and explainable. They cannot directly post sales, stock, prices, payments, tax or payroll changes.

## Testing and verification

- Every bug fix needs a regression test that fails before the fix when practical. New domain behavior needs tests for the normal path, permission denial, validation and material edge/concurrency cases.
- Use unit tests for pure rules, PostgreSQL integration tests for repositories/constraints/transactions, contract tests for APIs/events/providers and end-to-end tests for critical user journeys.
- Critical concurrency tests include duplicate command delivery, stale versions, competing stock updates, payment-response loss and cross-tenant/branch access. Verify immutable reversals and outbox/inbox deduplication.
- Frontend tests cover behavior and accessibility with Vitest/React Testing Library/MSW; use Playwright for keyboard, RTL, session/recovery and cross-feature flows against a real test backend where required.
- Prefer deterministic tests: fixed clocks, explicit zones/locales, controlled UUIDs and seeded randomness. Do not use arbitrary sleeps or network-dependent tests in the default suite.
- Never weaken, skip or delete a valid failing test to make a build pass. Fix the implementation or document a genuine external blocker.
- Run the narrowest meaningful checks first, then the affected module suite. Report exact commands and results; distinguish automated results from manual inspection and tests not run.

## Documentation and API changes

- Update requirements, backend/frontend designs, API schemas, examples and permission mappings when behavior or a public contract changes. Keep relative links valid.
- API changes are additive and backward-compatible during rollout unless an approved version/migration plan says otherwise. Do not silently rename fields, reuse identifiers with new meaning or infer write DTOs from read models.
- Keep OpenAPI and implementation synchronized before generating clients. Examples must use fictitious, non-sensitive data and must not promise unsupported hardware/provider behavior.
- Record significant architectural decisions and rejected alternatives in the relevant design document. Avoid duplicating authoritative rules across many files; link to the owner.

## AI change workflow and completion checklist

1. Understand the request and inspect only the relevant ownership/design/code/test surfaces.
2. Define the smallest complete change and its verification strategy; ask before making ambiguous high-risk decisions.
3. Add or update tests proportionate to risk, including a reproducer for non-trivial defects.
4. Implement without unrelated formatting, dependency upgrades or broad cleanup.
5. Review the diff for scope, tenant isolation, authorization, decimal/time handling, transaction/idempotency behavior, privacy and backward compatibility.
6. Run meaningful checks and resolve failures without bypassing them.
7. Update affected documentation/contracts and report what changed, what was verified and any remaining limitation.

Before completion, confirm:

- The owning module remains authoritative and no duplicate ledger/state store was introduced.
- Tenant, branch, permission and sensitive-field boundaries are enforced server-side.
- Money, quantity, dates, concurrency, retries and unknown outcomes use the approved contracts.
- Tests cover the changed behavior and important failure cases, or the reason for omission is explicit.
- No secrets, sensitive data, generated artifacts, temporary files or unrelated edits were added.
- Documentation describes actual status accurately: designed, implemented, tested or still gated.
