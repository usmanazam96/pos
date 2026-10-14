# Shared list, detail, history and job-read conventions

[Contract catalog](README.md) · [Counter schemas](counter-reads.md) · [Business schemas](business-reads.md) · [Platform schemas](platform-reads.md)

## Transport conventions

- `/api/v1` paths; tenant from identity. UUID identifiers and UTC ISO-8601 timestamps are strings; revisions are nonnegative integer versions, with quoted strong ETags on the wire. PKR money, fractional quantities, percentages and conversion factors use decimal strings with each owner's precision/rounding rules. Dates such as business/expiry date use `YYYY-MM-DD`, not workstation timezone conversion.
- Collections accept `cursor`, `limit` (default 50, maximum 200), allowlisted filters/sorts and authorized `branchId` where relevant. Reject unsupported filters/sorts rather than silently ignoring them. Opaque signed cursors bind tenant, user authorization epoch, filters, sort, last tuple and snapshot token/expiry; they contain no readable personal data.
- `Page<T> = {items:T[],nextCursor:string|null,asOf:timestamp,sourceWatermark?:string,completeness:COMPLETE|LAGGING|PARTIAL}`. Stable sort includes unique ID tie-breaker. Cursor expiry/filter mismatch is `400 CURSOR_INVALID`, prompting a fresh first page. Empty data is `200` with empty items, never invented zero financial totals during projection failure.
- `Detail<T>` includes ID, version, state, permitted fields and server-computed `allowedActions`; return ETag matching version. Commands still recheck permissions, state and domain invariants; allowedActions is not a grant. Use `If-Match` for versioned edits; stale returns `412`, missing returns `428`.
- History is an append-only paginated projection of version/actor-safe label/time/action/reason/source links. Salary, compliance evidence and bank data require distinct field permissions and separately audited reads; don't include them in global resource summaries.
- Jobs expose `{id,type,state,createdAt,updatedAt,progress?,safeErrorCode?,operationId,resultRef?,nextCheckAt?}`. Progress is advisory, never proof of posted financial data. Download paths reauthorize and have expiration; the source module owns content and retention. Status is not a presigned public attachment URL.

## Scope, freshness and recovery

Read routes perform tenant/object/branch/field permission checks before paging and aggregation. Use `404` for resources outside visible scope, `403` for a forbidden action on a visible resource, and the shared safe error envelope for errors. Do not disclose another branch through counts, cursor metadata, facets, guessed IDs or export jobs. Recheck permission at asynchronous export execution and download.

Resource selectors return bounded id/label/status summaries, not full product/employee/customer tables. Catalog edits remain tenant-wide even when selected from a branch page. Financial summary reads include business-date range, source completeness and currency; report snapshots do not substitute for current transaction checks.

Use primary/strong reads for operation outcome and draft revision recovery; stale reporting replicas are permitted only with watermark and freshness labels. No GET triggers a payment, print, drawer, reservation, order creation or approval. Automatic read retries cannot issue writes.

Every command-centric screen must have list/discovery, detail/reload, version/history, and where asynchronous status/result reads. The catalogs below supply feature-specific fields, not a promise that a generic CRUD endpoint can replace legal/domain transitions:

- [Counter](counter-reads.md): products/masters, policies, stock/lots, receipts, legacy references, scans/scales and devices/print jobs.
- [Business](business-reads.md): suppliers/documents/plans, customers/credit, accounts/periods, employees/payroll, users/roles, branches and reports.
- [Platform](platform-reads.md): recovery/audit administration, notification templates, fiscal queue, model registry and channel jobs.

New feature designs define equivalent reads for promotions, repair cases, retail orders, settlements and onboarding. Preserve existing API routes; added DTOs are proposed contracts to implement and test, not claims of current runtime behavior.

## Acceptance

For each collection/detail pair test empty data, cursor stability across writes, filter changes, duplicate sort values, authorization epoch changes, deleted/deactivated selectors, two-branch isolation, restricted fields, `412` edits, lagging projections and unavailable upstreams. Reload each draft/job/posted result without retaining sensitive browser payloads. Use actual backend integration tests before client generation, not only UI mocks.