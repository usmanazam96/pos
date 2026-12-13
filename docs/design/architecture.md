# Shared backend architecture and implementation contracts

Implementation sequencing follows the [core-first roadmap](../core-first-roadmap.md): core owner transactions before optional enhancements and polish. The transaction/locking, isolation, evidence and acceptance contracts here remain mandatory throughout; sequencing is not permission to defer correctness.

## Status and technology baseline

Proposed implementation for [all feature designs](README.md): **Java 25 LTS and Spring Boot 4.1.1**, with Boot-managed Spring Framework 7.0.x, Spring MVC, Spring Security, Jakarta Validation, PostgreSQL and Flyway. This is the shared version baseline for every feature. Use JPA for aggregate persistence and explicit SQL for constrained updates, ledger projections and locking where clearer. Use Maven module/package boundaries and architecture tests; do not introduce microservices or a broker merely to separate features.

No Spring Boot dependency, schema or controller is implemented by these documents. PostgreSQL is the design choice subject to deployment approval; database alternatives require equivalent decimal, isolation, constraint and recovery behavior. Start with a single writer database, stateless API instances and leased background workers. Redis/cache is optional and never the authority for stock, credit or permissions.

Accepted product-search baseline: PostgreSQL exact indexed barcode/SKU lookup plus `pg_trgm` GIN matching for names and explicit English/Urdu/Roman Urdu aliases. No separate search engine is required initially. The [product-search contract](features/product-management/search.md) defines security, ranking, pagination, transactional search terms, live inventory/pricing enrichment and benchmark gates for later infrastructure changes.

## Release selection and upgrade policy

Official release information checked on **2026-09-30**. Prefer the newest supported, mutually compatible production stack, not independently selected version numbers or milestone builds.

| Technology | Design selection | Reason and constraints |
| --- | --- | --- |
| Java | 25 LTS, latest vendor security update at implementation | Latest LTS; modern language/runtime benefits with a longer vendor support window. Select and record the JDK distribution, license, exact build and support policy. |
| Newest Java GA | 27, not the initial production baseline | Java 27 is released, but Boot 4.1.1 documents compatibility only through Java 26. Reconsider 27 when the chosen stable Boot release and all required libraries explicitly support it. Java 26 is within the current range but is non-LTS, so it is not our default. |
| Spring Boot | 4.1.1 | Latest stable release verified in the official documentation; exclude 4.2 milestones and 4.1.2 snapshots. Recheck available stable security patches before implementation. |
| Spring Framework | Boot-managed 7.0.x; Boot 4.1.1 requires 7.0.9 or later | Use the exact version resolved by Boot's dependency management, rather than overriding Framework independently. |
| Security, Data JPA, Hibernate, Jackson, validation, observability and test libraries | Compatible Boot-managed versions wherever available | One tested dependency set; separately pin dependencies outside the BOM after compatibility review. Never use Maven `LATEST`, version ranges or snapshots in production. |

The current `pom.xml` remains a Java 21 skeleton. During backend implementation, adopt the selected Boot parent/BOM and Maven plugin, configure `java.version` and compiler `release` to 25, and use matching JDK toolchains in the IDE, CI and runtime images. Pin the Maven wrapper, dependency versions and runtime image digest; record the resolved dependency tree and SBOM. These documents do not install a JDK or upgrade the executable project.

Review security patches regularly and before every release. A patch/minor/JDK upgrade requires migration review, a dependency compatibility check and the verification gates below; do not silently float deployed versions. For Java 27 or a newer supported GA release, explicitly approve the shorter non-LTS upgrade cadence or keep the latest supported LTS. Do not enable Java preview/incubator features in the production core.

## Practical use of the modern stack

| Capability | Where it benefits this product | Implementation guardrail |
| --- | --- | --- |
| Virtual threads with Spring MVC | Concurrent I/O-bound checkout requests, supplier integrations and notification workers without a reactive rewrite | Evaluate `spring.threads.virtual.enabled=true` under load. Bound database connections, worker concurrency and provider requests; virtual threads do not increase database capacity or speed up CPU-heavy forecasting. Keep processes alive where required with `spring.main.keep-alive=true`. |
| Java records, sealed types and pattern matching | Immutable API DTOs, unit/money values, command outcomes and explicit payment states | Keep JPA entities compatible with Hibernate rather than turning every entity into a record. Continue using `BigDecimal`, explicit rounding and validated transitions. |
| Java 25 scoped values and runtime improvements | Optional immutable request metadata; improved virtual-thread behavior and runtime diagnostics | Adopt scoped values only where framework integration is proven. Do not replace Spring Security context handling, assume automatic context propagation, or pass mutable JPA sessions between threads. Profile GC/JFR before tuning or claiming performance gains. |
| Spring HTTP clients and Boot 4.1 SSRF mitigation | Payment, WhatsApp, supplier and fiscal adapters using `RestClient` or HTTP service interfaces | Use configured `InetAddressFilter` plus approved destinations, redirect controls, TLS and timeouts. No arbitrary client-supplied URLs; retries still follow provider idempotency and reconciliation rules. Network calls remain outside stock/financial database locks. |
| Actuator, Micrometer and OpenTelemetry | Measure checkout latency, pool saturation, lock waits, outbox lag and uncertain payments | Secure management endpoints; propagate correlation/trace context without logging national IDs or payment secrets. Boot's async context support does not propagate database transactions or authorize a queued job. |
| Modern Jakarta and Boot 4 ecosystem | Supported persistence, validation, JSON and security foundations | Use `jakarta.*` APIs where applicable and Boot 4-compatible starters. Validate Jackson 3 compatibility in integrations/OpenAPI/Excel libraries; test decimal-string serialization, date handling and the shared error envelope. |
| Module verification and integration testing | Keep all 27 features in a maintainable modular monolith | Use architecture tests; optionally adopt a compatible Spring Modulith release for boundary verification. Testcontainers PostgreSQL tests must prove real locking/isolation, not H2 approximations. |

Keep stock, credit and financial posting synchronous inside one transaction. Neither virtual threads, `@Async`, parallel streams nor future structured-concurrency APIs may split that atomic boundary; background work starts from committed outbox/job records and establishes its own authorized tenant context. Structured concurrency remains excluded while preview. Prefer the conventional JVM deployment initially; evaluate AOT/native images only if measured startup or memory needs justify testing reflection, ORM, reporting, encryption and hardware SDK compatibility.

Before implementing or upgrading this baseline, verify a clean compile/test/package on the pinned JDK, Boot dependency convergence, migrations against PostgreSQL, security/serialization contracts, tenant context isolation across asynchronous work, and checkout/recall/idempotency races. Compare checkout p95/p99 latency, throughput, heap, database pool utilization and lock waits with virtual threads enabled/disabled using realistic pilot load. Run provider/device sandbox tests and backup/restore reconciliation; do not assume a newer runtime proves these contracts.

Official references (revalidate before pinning implementation dependencies):

- [Spring Boot 4.1 system requirements](https://docs.spring.io/spring-boot/4.1/system-requirements.html) and [4.1.1 release announcement](https://spring.io/blog/2026/08/20/spring-boot-4-1-1-available-now).
- [Spring Boot 4.1 release notes](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.1-Release-Notes) and [Spring release highlights](https://spring.io/projects/release-highlights).
- [OpenJDK 27 GA](https://jdk.java.net/27/) and [Oracle Java support roadmap](https://www.oracle.com/java/technologies/java-se-support-roadmap.html); other JDK vendors have their own support and licensing terms.

## Package structure and dependency direction

Suggested application root: `org.example.retail` (a future implementation package, not a rename of existing code).

```text
retail/<module>/api             controllers, transport DTOs, public application interfaces
retail/<module>/application     commands, queries, transaction orchestration
retail/<module>/domain          aggregates, policies, value objects, invariants
retail/<module>/infrastructure  persistence, scheduled jobs, provider adapters
retail/platform                tenant context, audit, idempotency, outbox, clock, encryption
```

Controllers validate transport then call application services. Domain rules do not depend on HTTP or vendor SDKs. Modules call exported application interfaces, never another module's repositories. Same-database composite commands deliberately share the outer transaction; no nested `REQUIRES_NEW` stock/ledger posting. Feature names need not become separate deployables or Maven projects. Read models may join published views, not take write ownership.

Feature-local package prefixes and singular/plural table names are illustrative logical names; resolve them once under the application root and owning schema during implementation, not as duplicate services/tables. Shared ownership, API envelope and lock-order contracts take precedence over abbreviated feature-local sketches.

| Owner | Authoritative records | Consumers |
| --- | --- | --- |
| Catalog | Products, variants, manufacturers, units, conversion/price versions | All trading and import modules |
| Inventory, including batch/availability subdomains | Movements, stock segments, reservations, lot identity/provenance, recalls, MWA costs | POS, purchasing, transfers, planning |
| Procurement/sourcing/planning | Supplier coverage/offers, demand/allocations, plan revisions | Purchasing and replenishment |
| Purchasing | Suppliers, POs, receipt/invoice documents, AP subledger | Inventory, cash, GL, reporting |
| POS | Sales, sale returns, tender attempts, cash sessions | Inventory, customer credit, receipt delivery |
| Customers / credit | Profile/consent/loyalty / AR ledger and allocations respectively | POS, collection, reporting |
| HR / accounting | Employment/time/payroll / GL, periods, reconciliation respectively | Authorized reports and payment orchestration |
| Identity / audit | Access grants/sessions / security and business audit respectively | Every module |

Branch registry exists in Phase 1; transfers are later. POS owns operational cash-session movements, including references from supplier payments, collections, expenses and payroll; full GL does not become a second cash drawer balance. Feature-specific finance APIs must delegate cash movements to this owner.

## Persistence conventions

- UUID immutable entity IDs; every tenant-owned row includes `tenant_id`. Uniqueness for document numbers/SKUs/source keys includes tenant. Branch-specific rows include `branch_id`; FKs include tenant and, for scoped relationships, validated branch membership. A guessed UUID must never cross tenant boundaries.
- Proposed shared tables: `tenants`, `branches`, `command_receipts`, `outbox_events`, `consumer_inbox`, `job_leases`, `audit_events`, `tenant_safety_gates`, `procurement_scopes`. Feature tables are specified in their own designs; conceptual camel-case names map to snake-case SQL names.
- Amounts are `NUMERIC(19,2)` PKR, quantities `NUMERIC(20,6)`, conversion factors/unit prices/intermediate persisted costs `NUMERIC(24,8)`. Java uses `BigDecimal`; reject overflow/excess quantity precision, never silently truncate. JSON decimals are strings. Domain calculations retain sufficient precision until explicit currency rounding.
- Proposed default currency rounding is `HALF_UP` to two places at documented line/tax totals; inclusive/exclusive tax and any statutory alternative are versioned tenant policies. Persist discount/tax allocations and residuals; header total equals stored line totals. Never recalculate historical invoices with today's policy.
- Record UTC instants using `timestamptz`; retain branch IANA timezone, local business date, document date and lot date precision independently. Expiry is a local date, not UTC midnight. Payroll/calendar logic uses an injected clock and explicit timezone.
- Mutable aggregates carry `version`; history and postings are append-only. Corrections reference the original record. Soft deactivation of master data does not remove FKs or historical identity. Attachments are private object references with tenant, checksum, MIME, retention and encryption-key metadata.
- Index tenant/branch/filter columns followed by stable ID; keyset-page ledgers by `(occurred_at,id)`. Unbounded exports become jobs. Index every source reference used for deduplication and every FK used in posting/trace queries.
- Flyway migrations are versioned and reviewed. Expand/backfill/validate/contract for changes with live data; no destructive schema auto-update. Restoration compatibility, legacy mappings and backfill reconciliation form part of release approval.

## HTTP and command contract

All routes use `/api/v1`. The [shared contract catalog](contracts/README.md) defines browser-session/CSRF, durable operation recovery and per-module read/history contracts. Its [OpenAPI baseline](contracts/openapi.yaml) covers session/recovery; expand it with domain schemas and executable contract tests during implementation. Markdown and OpenAPI describe intended contracts, not currently deployed routes.

Browser access uses the [same-origin session adapter](contracts/browser-session.md), not tokens in browser storage. Critical commands register a durable attempt and bind `Operation-Id` plus `Idempotency-Key` according to [operation recovery](contracts/operation-recovery.md); authorized primary-store reads recover response loss. The operation record indexes owner receipts and never replaces source financial/stock ledgers. Shared [read conventions](contracts/read-models.md) cover pagination, masking and freshness; [pilot acceptance](pilot-acceptance.md) defines initial measured workload and recovery gates.

```json
{
  "type": "urn:retail:error:stock-insufficient",
  "status": 409,
  "code": "STOCK_INSUFFICIENT",
  "title": "Stock changed before posting",
  "correlationId": "uuid",
  "fieldErrors": [{"field": "lines[0].quantity", "code": "EXCEEDS_AVAILABLE"}]
}
```

- Use authenticated tenant/user context, never a writable body `tenantId`. Branch IDs are selections checked against grants and referenced records. Server-calculated totals, approval identity and posted timestamps are read-only.
- `POST` create returns `201` with ID/version/state and `Location`; queries return `200`. Async commands return `202` with job/status URL, not a false posting success. Replays return the stored response and original IDs. List responses contain `items`, `nextCursor`, `asOf` and completeness where relevant; bounded default 50/max 200 with allowlisted sort/filter fields.
- Mutable edits and state changes require expected aggregate version, normally `If-Match`; stale edits return `412`. Missing precondition returns `428`. Validation is `422`, malformed transport `400`, unauthenticated `401`, forbidden action `403`, hidden/nonexistent object `404`, invariant conflict `409`, rate limit `429`, required unavailable dependency `503`.
- Posting commands require `Idempotency-Key`. `command_receipts` has unique `(tenant_id,operation,key)`, canonical payload hash including target ID/version, actor/scope metadata, state, result reference and response. Same key/different input is `409 IDEMPOTENCY_CONFLICT`; concurrent same-key request waits boundedly or returns in-progress. Reauthorize before replaying a sensitive response.
- Create receipt and business writes atomically for local commands. For long/external jobs, persist a pending command and resumable workflow first. A transient rolled-back command can retry safely; stable business source unique keys remain after short-lived response-cache retention. Never rely solely on an expiring HTTP key to prevent duplicate money/stock.
- Multi-person approval is a stored decision over an immutable revision/hash with approver identity, scope and reason. Editing approved inputs invalidates approval. Permission to prepare does not imply approval; explicit exceptional operations require policy approval, not a generic admin bypass.

Feature error examples list domain details, not alternative response formats: wrap them in the problem envelope above (`message` maps to safe `detail`; `details` becomes a sanitized extension). Use `412` consistently for stale aggregate versions even where a feature lists generic version/state conflicts together. Publish one canonical error-code registry when generating OpenAPI.

## Transaction and locking contract

Default PostgreSQL `READ COMMITTED` plus explicit scope-row locks for decisions spanning multiple rows; coherent planning/report snapshots use `REPEATABLE READ` or an immutable captured source set. Plain read-then-write is not safe for balances, allocations or credit.

Core atomic boundaries:

1. Cash/approved-credit checkout: validate authorization and compliance; lock credit, inventory/cost scopes and sale; calculate current price/tax; consume reservations/segments; post sale, stock/cost, tender allocation, AR and cash movements; save receipt snapshot, audit and outbox; commit. Held carts perform none of these postings.
2. Goods receipt: lock PO remaining quantities and inventory/provenance scopes; validate tracking; save receipt/lot allocation, movement and cost update, sourcing fulfillment, audit and outbox in one transaction. AP approval occurs at invoice matching, not a second receipt liability in the operational subledger.
3. Reservation fulfillment: decrement physical stock and the order's commitment in the same transaction. Release is not a second stock increase. Returns cap against locked original net returnable quantity.
4. Financial allocation: lock party account/open items and cash scope; insert immutable ledger/payment allocation once. GL consumes these source facts after commit; a GL backlog must be visible and blocks final financial reporting, not rewrite the source ledger.

All composite commands follow a common lock order, with sorted UUIDs within each scope: tenant safety gate; branch lifecycle and applicable accounting-period gates; regulated profile/staff/entitlement guards; procurement scope if needed; party/credit accounts; document workflow scopes (PO/sale/order/payroll/payment); branch cash scope; branch/variant costing pools; location/variant stock pools; lot/segment/reservation records. Never acquire an earlier class after a later class; preliminary discovery is revalidated after locks. Acquire multiple branch scopes in stable order. Feature-local lists describe the required resources, not permission to reverse this order. Use finite lock timeout and bounded deadlock retries with the same command key. Workers do not hold locks during provider I/O.

For a simple safe Phase 1 recall boundary, all eligibility-sensitive operations first take a shared lock (`FOR SHARE`) on the precreated tenant safety-gate row; recall activation, lot safety corrections and regulatory policy blocking take an exclusive `FOR UPDATE` lock. Then read authoritative restrictions and lock stock scopes. This makes an in-flight checkout finish before recall activates or makes the checkout see the block; no half-activated recall is reported successful. The tenant gate is coarse but permits concurrent ordinary checkouts. A later per-product gate optimization must preserve phantom protection for newly received lots and manufacturer-wide recalls. No opposite lock order in a recall worker.

Empty stock/planning pools still need locks: upsert a uniquely keyed scope row, then lock it; do not lock only currently existing balance rows. Lot expiry is rechecked with current branch date inside posting, independent of scheduled alerts. Safety/status fields are not presentation fields.

## External effects, events and recovery

Implementation status: the internal [transactional outbox foundation](../../backend/README.md#transactional-outbox-foundation) now atomically enqueues one reference-only workspace-selection schema and provides bounded, tenant-scoped leases, token fencing, retries and terminal dead letters. No scheduled publisher, external delivery adapter, consumer inbox, worker authorization or monitoring is installed, and PostgreSQL concurrency acceptance is pending. The contract below remains the release target, not a claim of installed end-to-end delivery.

Outbox row and business commit are atomic. A leased publisher delivers at least once; a consumer writes `(consumer,event_id)` inbox receipt and projection/side effect intent in its own transaction. External providers need their own stable request key and reconciliation; an inbox cannot guarantee exactly-once physical printing, money capture or message delivery.

```json
{
  "eventId": "uuid", "tenantId": "uuid", "branchId": "uuid-or-null",
  "aggregateId": "uuid", "aggregateVersion": 3,
  "eventType": "SalePosted", "schemaVersion": 1,
  "occurredAt": "2026-09-30T09:50:00Z", "correlationId": "uuid",
  "payload": {"saleId": "uuid", "businessDate": "2026-09-30"}
}
```

Events contain immutable relevant quantity/value snapshots or an immutable source revision reference, not sensitive buyer evidence/payroll fields. Stable event types may be named differently in feature prose; implementation must register one versioned schema and owner per type. Consumers reject unknown schemas to a monitored dead-letter queue. Enforce per-aggregate sequence where needed and buffer/reconcile gaps; do not assume global delivery order. Rebuild projections from source ledgers with a cutoff and dedupe boundary.

Provider payment lifecycle is pending/authorized/captured/failed/unknown/refund-pending/refunded as supported by the adapter. Persist intent before network call, dedupe provider transaction/callback IDs, query uncertain outcomes rather than retrying blind capture. A captured payment with failed sale becomes a reconciliation case for authorized retry/void/refund, never a fake posted invoice. Stock/credit is revalidated for a later post. Mandatory fiscal policy determines whether trading can continue during fiscal outage; optional message/printer failure never reposts or deletes a sale.

Jobs have tenant/scope, input revision, state, attempt count, next attempt, lease/heartbeat and sanitized failure. Use exponential backoff with jitter and a maximum before manual review. Reauthorization applies to queued exports/approvals; expired grants cannot leak a completed file. Scheduled expiry/accrual/reorder work has a unique period/source key; retry never repeats balance effects.

## Security and operational controls

- Spring Security is the selected authentication/authorization framework, using the Spring Boot-managed compatible dependency line. Apply request and method/domain checks with tenant/branch/object and field filtering; keep browser cookie/CSRF and machine-token boundaries explicit. The [access matrix](features/user-access/permission-matrix.md) defines page/section/action gates and sensitive-field rules; hidden UI is never enforcement, and settings administrators cannot self-grant sensitive roles.
- [General settings](features/general-settings/README.md) provides typed definitions, effective-value provenance, scope locks and versioned changes. Existing owners retain branch policies, print profiles, shortcuts, tax and security configuration. PKR remains the only ledger currency; locale/symbol/timezone preferences do not rewrite amounts, business dates or posted document snapshots.
- Deny by default; enforce tenant, branch, object, field and operation permissions in application services as well as route guards. PostgreSQL row-level security is recommended defense in depth using transaction-local tenant context and a non-bypass application role; workers set context per job. Never rely on RLS instead of field masking.
- Separate employee/user/customer/evidence identities. Encrypt national IDs, bank and regulated evidence using externally managed keys; audit sensitive reads without storing the sensitive values. Never store raw payment card secrets or log auth tokens. Object downloads are authorized, short-lived and non-public.
- Audit intent/outcome for sensitive commands and append audit with committed domain changes; failed auth/security attempts go to a protected security log. Protect audit retention and administrative export separately from ordinary business roles.
- Configure TLS, secret rotation, password/session policy, upload size/type/decompression limits, malware scanning, rate limits and dependency vulnerability checks. Disallow spreadsheet formula execution and escape spreadsheet-compatible exports.
- Structured logs contain correlation/command/event IDs but masked business identities. Measure posting failures, lock waits, outbox lag, projection completeness, payment unknowns, reconciliation differences and backup/restore age. Initial workload/performance/recovery budgets are in [pilot acceptance](pilot-acceptance.md); prove them through load tests and restore drills, not documentation claims.
- Back up database and referenced evidence/configuration with compatible encryption keys and manifests. Isolated restores verify counts, ledger sums, provenance and source IDs. Restore workers initially suppress payment/message/fiscal dispatch and reconcile provider outcomes before release to prevent duplicate external effects.

## Required verification and unresolved gates

Unit-test decimal/unit/tax/expiry rules with fixed clocks. Use Testcontainers PostgreSQL for migrations, constraints and simultaneous last-unit sales, recall/checkout, duplicate receipt, return caps, credit limits and planner conversion. Test HTTP/auth contracts and cross-tenant object IDs, branch revocation, field masking, sensitive export and idempotent response reauthorization. Use stubbed provider contract tests for timeouts/duplicate callbacks plus real sandbox/device trials before activation; mocks are not production certification.

Reconcile movements to stock, allocations to AR/AP, cash sources to drawer close, payroll to payout and GL control accounts to source subledgers. Verify historical conversion/cost snapshots survive later master edits. Execute end-to-end import/retry/restore and partial-failure scenarios before launch. Documentation-only changes do not require application builds.

Implementation sign-off still needs: pinned dependencies, hosting/single-writer topology and evidence against the documented recovery/performance targets; tax/rounding and legal policy; device/provider contracts; retention rules; role/approval matrix; loyalty/payroll configuration; numbering rules and complete domain OpenAPI schemas. No universal FBR, narcotics or labor-law values are invented. Offline synchronization, multi-currency, automatic ordering and advanced accounting beyond the requirements remain separate designs.
