# Bounded Edge manual device and receipt evidence — 13 December 2026

[Status](../../implementation-status.md) · [Manual jobs](hardware-manual-jobs.md) · [Operator workspace](hardware-manual-workspace.md) · [Chrome evidence](hardware-headed-evidence-2026-12-13.md)

## Retained negative steps: interrupted run

Actual headed Edge interactions against disposable real owners observed DEVICE_REGISTER_MISMATCH, REGISTER_DEVICE_ALREADY_BOUND, DEVICE_WITHDRAWN and DEVICE_CODE_RESERVED (all HTTP 409), with the queued original unchanged after withdrawn-target handoff refusal. Original-request lost acknowledgement survived same-tab reload and recovered the identical key/job. A replacement device was registered. Evidence is `.tools/hardware-edge-20261213-132442`, including negative-refusals.jsonl and request-trace.jsonl.

The interruption exceeded the harness deadline before copy/reconciliation. `.tools/hardware-edge-harness.log` reports one harness timeout/BUILD FAILURE (five controller checks passed). These retained steps are bounded evidence, not a passed whole-run acceptance or database reconciliation.

## Fresh copy checkpoint: passed

The explicit environment-gated copy-checkpoint fixture reconstructed a queued original, withdrawn target and registered replacement through real owner commands in a fresh disposable PostgreSQL database. It seeded no copy and reused neither disposed data nor old browser keys. A first restart failed because Docker was stopped; `.tools/hardware-edge-resume-harness.log` retains that initialization failure. After starting the installed engine, the fresh run migrated through V51 and used real HTTPS login/context/CSRF and the actual Edge workspace.

The operator created COPY 1 on the replacement for the queued original (observed original version 0, uncertain acknowledgement false). A test-only filter replaced the committed copy-handoff success with 503. Same-tab reload retained key `628679e7-89cd-49fa-9e56-b481d823df07`; recovery after owner session stop and tax suspension returned the same DELIVERY_UNCERTAIN job/revision 1. The artifact GET fault remained visible through command acknowledgement; only explicit GET retry loaded the frozen artifact. COPY 1 appeared in workspace, sandboxed receipt and one-page Edge print preview. Cancel was selected: no Save or paper action. Another same-tab reload and explicit job read retained the possible-dialog marker and disabled dialog button; no automatic dialog appeared.

Invoice: `627b1992-6cab-4c53-a53c-c9ffdd9276ad`. Original: `bc6725ad-fa53-479e-b69d-e604355c8b29`. Copy: `d9c18532-d498-4303-8bc9-7ba1e826aa6f`. Replacement: `0fe24b47-f928-4c60-b8e3-ad354cf661b6`. Receipt digest: `38d45ac61f9d08864874d09fef9e7531167f0bab0d2e97dd96e82854b0eec825`.

Five controller checks and one headed PostgreSQL harness/reconciliation passed; Maven verify/package BUILD SUCCESS (`.tools/hardware-edge-checkpoint-harness.log`). Evidence/result: `.tools/hardware-edge-resume-20261213-173716`. Assertions prove one invoice/stock issue/cost issue/cash movement/immutable receipt, exact frozen source equality, stock 8, carrying value 80 and drawer 336.00. Exactly original/COPY 1 exist: original QUEUED/version 0/attempts 0 on withdrawn target; copy DELIVERY_UNCERTAIN/version 1/attempts 1 on distinct replacement. Recovery traces match original key/path/If-Match/result. The backend/database exited and the owned frontend was stopped.

## Remaining boundary

This combines separately scoped observations, not a single successful original-through-copy negative run. No production source, schema, grants or merchant data changed. No physical scanner input, paper delivery, media/font/Urdu calibration, commissioned profile, bridge ACK or production readiness is established. Device profile/commissioning owners and physical acceptance remain next C2 work before C3. New identifier issuance and persistent scanner-event handoff retain their own gates.
