# Measurable pilot and activation acceptance

[Product roadmap](../README.md) · [Backend architecture](architecture.md) · [Frontend architecture](frontend/architecture.md) · [Onboarding](../features/merchant-onboarding/README.md)

These are initial acceptance targets for a small/medium retail pilot, not achieved measurements or universal hardware promises. Record merchant approval and environment before implementation benchmarking; larger catalogs/branch counts require their own tested envelope. A target change is versioned and approved, never silently loosened after a failure.

## Reference workload and equipment

| Dimension | Pilot target / evidence |
| --- | --- |
| Catalog/data | 100,000 active variants, 250,000 barcode/alias identifiers, 1 million stock movements and 1 million historical sales; mixed Urdu/English, kg/packs, lots and serials |
| Concurrency | 20 active tills across 3 branches; 50 authenticated users including back-office readers; burst 10 scans/second per active till and 5 posted baskets/second tenant-wide |
| Basket distribution | Typical 20 lines, p95 100 lines, maximum 500; split tender, regulated gate when enabled, concurrent last-unit purchases and return cases |
| Till | Windows 11, 4-core CPU, 8 GB RAM, 1366×768 display, USB keyboard/wedge scanner; record exact model, OS patch and browser build |
| Server baseline | 4 vCPU/16 GB RAM application and 4 vCPU/16 GB RAM PostgreSQL with SSD storage; deployment and connection-pool limits recorded, no extrapolation to smaller hosts |
| Network | Controlled 50 ms round trip, 10 Mbps/till; separately test 200 ms/2 Mbps and connection loss. Slow-link tests may warn but must preserve correctness |
| Browsers | Chrome and Edge stable at pilot plus previous major supported during rollout, exact build pinned in evidence; test current Chrome Android responsive owner view separately |

## Performance and operational gates

Measure warm and cold runs separately, with 30-minute sustained workload after warm-up and three repeated runs. Record p50/p95/p99 and error rates, DB contention and outbox lag. Report server duration separately from browser/network and real provider latency. Never hide timeouts by counting only successful requests.

| Measure | Initial release target |
| --- | --- |
| Exact barcode/SKU server resolve | p95 ≤100 ms, p99 ≤250 ms |
| Name/alias search server result, top 50 | p95 ≤250 ms, p99 ≤600 ms |
| Scan to visible cart after server validation | p95 ≤400 ms, p99 ≤1 s on reference link |
| Local cash-only checkout commit, excluding printing/provider calls | p95 ≤800 ms, p99 ≤2 s; zero duplicate/lost postings |
| Keyboard/input response on till | p95 ≤100 ms; no dropped/replayed scanner events |
| Cold protected POS usable after login | p95 ≤3 s on reference link; initial route assets ≤500 KiB gzip excluding separately cached fonts, lazy admin modules excluded |
| Reports/notifications projection lag | p95 ≤5 s during reference load; visibly incomplete when lagging; recovery and checkout never trust lagging projections |
| Technical failure rate | <0.1% excluding expected validation/authorization denials; every uncertain financial outcome rediscoverable |
| Recovery point/time | RPO ≤15 min; RTO ≤4 h for reference dataset, measured with compatible keys/attachments and reconciliation. Scheduled encrypted backup and successful isolated restore required before pilot |
| Safety/isolation | Zero unauthorized cross-tenant/branch/field reads, duplicate postings, strict recall/expiry bypasses or loss of traceability in the acceptance pack |

## Hardware and human verification matrix

Keep a release artifact listing actual model, firmware, transport, adapter/driver, bridge version, OS/browser, profile/template/font revision, operator/date and pass/fail evidence. A family name is not device certification. No default model is certified by this document.

- Test selected 58 mm and 80 mm thermal models, one office printer for A4/A5/Letter/Legal, and every enabled custom/label/dot-matrix profile. If no merchant needs a family, retain its design but mark support UNVERIFIED and disable bindings until commissioned.
- Print mixed Urdu/English, large totals, long invoices, aliases/mandatory disclosure, QR/barcode quiet zones and kg/pack units at actual size; measure margins/labels and scan printed codes. Check lost acknowledgment, spool restart and paper-out recovery without reposting sales.
- Test approved scanner repeated scans/replay/CR-LF/IME behavior; scale zero/tare/stable/expired proof; drawer test/reprint never pulses it. Verify each enabled shortcut on actual browser/OS/laptop and external keyboards.
- Complete keyboard-only cashier and owner journeys, screen-reader/manual RTL checks, automated axe checks with no serious/critical findings, and WCAG 2.2 AA review of touch targets, focus and text alternatives. Automated checks alone do not establish conformance.

## Sign-off and regression

Record environment, versioned dataset/seed, scripts, percentiles, raw safe timings, reconciled counts/amounts, restore evidence and unresolved defects. Product/merchant signs usability and scope; engineering signs integrity/performance; operations signs recovery/device matrix; qualified reviewers sign legal/fiscal policy. Unknown payment state, missing backup restoration proof or mandatory compliance failure blocks trading, regardless of roadmap.

Contract/API tests include login/CSRF/MFA/revocation, operation reload recovery, scope changes, concurrent stock, partial-return promotion allocation, repair custody, deposit cancellation, settlement matching and onboarding stale-evidence invalidation. Rerun affected gates on renderer/provider/schema/security changes and recovery drills at least quarterly. Production targets remain monitored; failed budget or safety gates require correction or an explicitly smaller approved operating envelope.