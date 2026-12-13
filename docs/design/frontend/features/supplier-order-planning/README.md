# Supplier order planning — frontend design

> **Core-first delivery priority (8 December 2026):** C4 manual reviewed demand; E1 history/threshold planning after reliable stock and sales. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md) · [Requirements](../../../../features/supplier-order-planning/README.md) · [Backend contract](../../../features/supplier-order-planning/README.md)

## Boundary and baseline
- Design a deterministic, explainable buyer workflow, not AI forecasting; documented APIs below are contracts, not verified deployed services.
- Use the shared React/strict TypeScript/Vite SPA, React Router, TanStack Query, React Hook Form/Zod, MUI RTL and i18next baseline.
- Decimal strings carry source quantities/rates/costs; formulas explain server results, not a competing browser calculation or inventory/demand ledger.
- Online-first: no queued purchase commands or automatic mutation retries. Follow the proposed [browser session](../../../contracts/browser-session.md); no localStorage tokens or assertion that transport is deployed.

## Routes and screen composition
- `/app/b/:branchId/supplier-order-plans/new` opens `PlanSetupForm` for selected supplier, receiving location, needed-by, filters, history range and default calculation mode.
- `/app/b/:branchId/supplier-order-plans/:planId` opens `SupplierPlanWorkbench` with supplier/location header, immutable revision badge, freshness/completeness and calculation status.
- `/app/b/:branchId/supplier-order-plans/:planId/review` shows exact selected line IDs, mode/input changes, surplus approvals, reused demand choices and conversion confirmation.
- `PlanCandidateTable` includes zero, blocked and excluded candidates with reasons; selected rows never disappear merely because recommendation becomes zero.
- `ModeInputPanel` edits one line's mode and relevant inputs; `CalculationExplanationDrawer` shows history, stock roles, rounding and source exclusions.
- `SourceEvidencePanel` paginates authorized evidence for one revision/line, retaining captured factors, source versions, algorithm version and source watermark.
- `DemandReusePanel` distinguishes shared existing demand, draft allocations and intentionally additional requirement; `ConvertedOrderLinks` groups returned POs by location/terms.
- Internal export action labels Draft/Reviewed preview, Not an issued purchase order; supplier communication remains in purchasing.

## Inputs and candidate layout
- Supplier selection includes approved direct and Manufacturer/company coverage, excludes pending/excluded/inactive items, and offers separate brand/category/selected-product filters.
- Sales history covers chosen products at the selected location regardless of original receipt supplier; it never filters sales by which supplier delivered stock.
- Range choices are Previous complete calendar month, Another completed month, Rolling 30 complete days and Explicit inclusive range; display actual dates, timezone and calendar-day count.
- On 30 September, previous complete month means 1–31 August; historical range is distinct from future coverage horizon and needed-by date.
- Coverage must be positive, normally configured lead time plus review interval; show safety quantity and achievable delivery warning before calculation.
- Candidate columns show sold, returns, net, rate, physical/eligible/committed/available, incoming, unreserved demand, existing allocations, raw/rounded quantities, surplus, quote and estimated cost/tax.
- All quantities carry base/purchase units; null completeness, conversion or price remains Unknown with reason rather than numeric zero.
- Manual selected quantity edits require reason; expose raw suggestion alongside the override, not a replacement that hides the original calculation.
- Keep historical captured conversions and current offer/conversion revisions separately; variable-weight planning is an estimate until actual net-weight receiving.

## Mode semantics and lifecycle
- Exactly one of `PAST_MONTH_SALES`, `MIN_TARGET`, `REQUIRED_STOCK_LEVEL`, `EXACT_PURCHASE_QTY` applies per line; a mode switch creates a replacement revision, never adds both quantities.
- History uses posted completed sale quantity minus posted returns on each event's business date; Udhar counts when posted, not collected; held/voided sales and opening stock are excluded.
- Negative net sales stays visible; daily rate is `max(0, netSold) / calendarDays` without intermediate rounding, including closure/stockout days.
- Missing/unmapped history blocks automatic sales recommendations; genuine complete zero history is valid, and reviewed manual/threshold switching is explicit.
- Explain `S=eligibleOnHand`, `C=activeCommitments`, `I=qualifyingIncoming`, `D=unreservedDemand`, `P=S-C+I-D`; incoming includes all suppliers and qualifying transfers.
- Sales mode explains `F=dailyRate*coverageDays` and `Q=max(0,max(F,C+D)+safety-S-I)`, avoiding a second count of known obligations.
- Minimum/target uses `P <= minimum ? max(0,target-P) : 0`; require `target >= minimum >= 0`, with safety already inside target.
- Required stock level uses `max(0,requiredLevel-P)`; Exact purchase quantity is a positive additional amount and is not reduced by stock/incoming again.
- Positive raw quantities alone undergo supplier unit/MOQ/multiple rounding; raw demand, rounded base equivalent and approval-required surplus remain distinct.
- Holds are not inventory reservations; reserved online orders belong in owner-defined commitments. Never infer commitments from every saved cart or duplicate them as unreserved demand.
- Draft procurement allocations are already being worked on, not incoming stock or recursive customer demand; preserve negative projected stock to explain real deficits.
- Lifecycle is `DRAFT → CALCULATING → READY → REVIEWED → CONVERTED`; edits/refresh invalidate review, cancellation retains history and converted source links.
- Review freezes calculation revision/hash, selected IDs, source evidence and approvals; conversion reuses demand and generates only the selected supplier's draft POs.
- Material source changes before conversion or PO approval require fresh quantities and renewed surplus approval; no automatic supplier substitution or order dispatch.

## API mapping
Every path below is relative to authoritative `/api/v1`.
- `POST /supplier-order-plans` sends supplier/location/date/filters/mode/range/coverage → draft ID/version; chosen URL branch is still server-authorized context.
- `PUT /supplier-order-plans/{id}/lines/{lineId}` sends mode inputs or selected quantity/reason → new draft revision with prior review invalidated.
- `POST /supplier-order-plans/{id}/calculate` sends expected revision/range/coverage/safety → `202` calculation job ID.
- `GET /supplier-order-plans/{id}` returns current state/revision, completeness, candidates, quantities and warnings; use this documented read to refresh plan state.
- `GET /supplier-order-plans/{id}/revisions/{revision}/sources` with line/cursor returns authorized reproducibility evidence.
- `POST /supplier-order-plans/{id}/review` sends revision/hash/selected IDs/reasons/surplus approval references → reviewed immutable revision.
- `POST /supplier-order-plans/{id}/convert` sends reviewed revision/selected IDs/reuse choices → linked demand, allocations and draft PO IDs.
- `POST /supplier-order-plans/{id}/cancel` sends version/reason → delegated cancellable release result; `POST /supplier-order-plans/{id}/exports` creates a restricted preview export job.

## State handling and concurrency
- Query keys include scope/epoch, branch/location, supplier, plan/revision and field capabilities; source evidence and selected rows remain pinned to the reviewed revision.
- Use `If-Match`/revision guards for draft line writes and `Idempotency-Key` for commands; disable duplicate submission without claiming that a disabled button provides locking.
- Register calculate/export/convert against plan revision before dispatch using [operations](../../../contracts/operation-recovery.md), `Operation-Id` and registered `commandKey`. On unknown outcome discover the operation and authoritative plan/conversion links; never regenerate demand or a job blindly.
- No optimistic conversion, allocation consumption or financial totals; successful conversion invalidates planning/sourcing/purchase views while stock/AP remain unchanged.
- Show calculation progress and last completed revision separately; an older revision is labeled stale, never presented as current reviewable results while calculation runs.
- Loading candidates, no approved supplier items, zero recommendations, history incomplete and calculation failure have distinct states with preserved input and correlation reference.
- `PLAN_STALE` invalidates review; `PLANNING_SCOPE_CONFLICT` offers reviewed demand reuse/amendment, not a Force duplicate button.
- `HISTORY_INCOMPLETE`, `HISTORY_CONVERSION_UNKNOWN`, `MODE_INPUT_INVALID` and `SURPLUS_UNAPPROVED` point to inputs/evidence; `SOURCE_ALREADY_CONVERTED` reconciles existing links.
- Refresh after reconnect without replaying commands; 401/403 clears protected cost/history caches and requires fresh authorized context.

## Permissions and inclusive interaction
- Buyer prepares assigned-branch plans; inventory manager owns thresholds; purchasing approver controls commitments, surplus and distinct additional-demand exceptions.
- Cost read/export are separate; supplier-facing documents omit internal sales/customer history and competing prices, and the shell never prefetches restricted fields.
- Non-waivable expiry/recall/quarantine/regulatory blocks cannot be bypassed through an exact-quantity mode or manual override reason.
- WCAG 2.2 AA target: keyboard row selection and mode changes, named units, error-summary focus and text plus color for blocked/zero/selected rows.
- On mobile, use candidate cards with expandable History, Stock and Rounding sections; show selection count and review action without hiding warnings behind hover.
- Urdu RTL labels coexist with isolated LTR SKU, dates, decimals and equations; changing locale must preserve raw decimal strings, selection and the branch date range.

## Contract completion and remaining boundaries
- [Business reads](../../../contracts/business-reads.md#supplier-order-planning) defines plan inbox/revisions/lines/sources, calculation job progress, export status/download, demand candidates, source diffs and conversion mappings. Pin revision/hash during pagination and show previous completed results as stale while a new job runs.
- [Backend additions](../../../features/supplier-order-planning/README.md#review-contract-completion) specify cancel/publication races and immutable review hash. Job failure or cancellation never makes partial rows reviewable; CSV/PDF remains an internal preview, not issued PO.
- Selector identities use catalog/purchase owners; surplus and distinct-demand approval use owner-validated access intent. These APIs still need implementation verification; available aggregate quantities do not authorize demand reuse.

## Acceptance scenarios
- Reload calculation/export after losing create response: operation discovery finds one job, progress/lines retain the frozen snapshot, and source diff after offer change forces new review rather than converting stale quantities.
- Sold 330 minus returns 30 over 30 days, coverage 15, S40/C10/I30/D5 and safety20 yields raw100, nine cartons/108 and surplus8 requiring approval.
- Minimum20/target80 yields 65 at P15, 60 at P20 and zero at P21; qualifying incoming from another supplier can prevent a duplicate order.
- Required100 at P35 yields65 while exact100 remains100; required25kg at P7.5 yields17.5kg, four fixed5kg bags and surplus2.5.
- August versus rolling30 and February/leap-day ranges retain correct counts; a return-only month shows negative net/zero rate, unlike missing history.
- Concurrent plans across suppliers/modes reuse shared demand or block overlap; same reviewed-revision retry returns existing POs and fulfilled quantities cannot be bought again.
- Source/quote changes invalidate review, zero lines do not gain MOQ orders, and exports/drafts create neither stock/AP nor supplier dispatch.
- Keyboard-only and Urdu/mobile review retain evidence and selection; restricted viewers receive no cost-bearing cached rows or internal supplier-facing history.