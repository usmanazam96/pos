# Shared API contract catalog

[Device profile and commissioning evidence owners](device-profile-reviews.md) persist fixed device-bound manual presets, independently reviewed operator evidence, expiry and withdrawal without asserting physical ACK or runtime commissioning.

[Controlled real-owner counter/receipt acceptance](cash-counter-acceptance.md) defines the disposable PostgreSQL/full-HTTP-security suite, exact reconciliation and original-command recovery evidence, plus remaining physical/browser gates. See implementation status for actual execution.

12 December: [minimal operator CASH workspace](cash-sale-workspace.md) connects existing sessions, source-safe preparation/posting, same-tab original-command recovery and frozen receipt read-back; full C2 acceptance remains pending.

11 December authoritative context: [reviewed branch jurisdiction/currency](branch-context.md) now has immutable timezone-backed source capture, independent approval, review deadlines, withdrawal and fresh exact-match facts. Currency remains explicitly PKR/2 under the current ledger contract. Tax/compliance adapters and catalog activation remain fail-closed; context approval does not relink existing sources or confer trading authority. See implementation status for actual verification.



11 December compliance owner: [classification and independent review](compliance-classification.md) now record explicit APPLICABLE/NOT_APPLICABLE decisions, review deadlines, immutable evidence, terminal withdrawal and advisory inspection. APPLICABLE still requires profile controls; both production tax/compliance readiness bindings deny. No catalog activation or trading authority is added. See implementation status for actual verification.



11 December applicability owner: [explicit product/branch tax assignments](tax-assignments.md) now support immutable catalog/policy capture, independent approval, terminal withdrawal and live advisory inspection with atomic evidence/recovery. Both production readiness bindings still deny; full regulated profile controls and positive activation integration remain pending; authoritative branch context is now installed as linked above. Verification is recorded in implementation status.



11 December persisted owner: [generic tax policies](tax-policies.md) now support immutable disabled/rate configuration, independent approval and terminal suspension with atomic evidence/original-key recovery. Explicit branch/product applicability is now installed as linked above; positive tax/compliance readiness bindings remain pending; configuration approval does not enable catalog trading. See current implementation status for actual verification.


11 December: the [activation-review snapshot](catalog-lifecycle.md#activation-review-preparation-11-december) is a protected advisory backend read using the exact activation candidate builder. The [generic tax arithmetic foundation](generic-tax-policy.md) remains arithmetic; the separate persisted owner linked above now supplies configuration APIs, while positive production bindings remain pending.

Installed gated catalog lifecycle: [activation and active identifiers](catalog-lifecycle.md) now provides atomic activation/reactivation/withdrawal, permanent reservation/publication/retirement and current identity resolution with immutable history. **Production activation remains blocked:** the real tax and compliance owners are not installed; both production bindings deny readiness. Positive transaction tests use test-only owner substitutes. This is not checkout, stock eligibility or C1 completion.


Installed operator integration: [opening-stock workspace](opening-stock-workspace.md) at `/app/inventory` now exercises existing setup/source/review/post/read-back owners with permission gates, exact strings and original-key recovery. This is frontend integration, not a new backend stock or activation feature. Trading readiness remains pending.

Current C1 continuation: [approved opening-stock posting](opening-stock-posting.md) adds immutable source-unique movements, exact balances, branch cost pools/events, catalog historical pins and an explicit cumulative opening ceiling. Quantity and valuation reads have separate permissions. Verification is recorded in implementation status; C1 still needs activation/trading prerequisites and a usable operator workflow.

10 December increment: [opening source capture and independent review](opening-stock-sources.md) adds immutable exact quantity/cost sources, independent review, scoped valuation reads and atomic command/evidence recovery. The formerly deferred source/review tests are now part of the posting verification batch; see current implementation status. Review is `APPROVED_PENDING_POSTING`; the separate posting command advances the source to `POSTED`. An operator UI remains pending. C1 remains incomplete.

The installed [operational branch setup contract](operational-branch-setup.md) and [OpenAPI](operational-branch-setup.openapi.json) add initial branch timezone and inventory location ownership for C1. Opening-stock posting remains pending.

New contract work follows the [core-first roadmap](../../core-first-roadmap.md). Next priority is inventory/opening-stock ownership and atomic cash-sale handoffs, not additional advisory pricing browse/display contracts. Existing installed contracts and recovery semantics remain preserved.

The [schedule/basket navigation links](pricing-schedule-basket-links.md) add reference-only basket entry and independent captured-price record inspection.

The [rule variant-scope controls](pricing-rule-variant-scope.md) add paged reference inspection and configured UUID matching without lookups or eligibility decisions.

The [rule organization controls](pricing-rule-organization.md) add priority ordering and stacking-group review within the existing bounded returned list.

The [schedule chronology controls](price-schedule-chronology.md) add start-instant order and explicit timestamp containment within the returned window, without choosing selling prices.

The [schedule input validators](price-schedule-input-validation.md) identify malformed exact-price and variant/unit reference inputs before command creation.

The [rule editor validators](pricing-rule-validation.md) add exact numeric and included/excluded-reference checks before existing create/revise commands.

The [rule copy/reset actions](pricing-rule-copy-reset.md) prepare disabled new drafts from saved configuration and clear local create inputs with dirty-state protection.

The [history order/review controls](pricing-rule-history-order.md) add numeric returned-window ordering and cross-page adjacent match review without extra reads.

The [rule-history navigation controls](pricing-rule-history-navigation.md) add returned-window search and comparison against an explicitly selected earlier revision.

The [snapshot context viewer](pricing-snapshot-context.md) adds device-clock expiry assessment and expandable captured source references without changing saved facts.

The [snapshot review controls](pricing-snapshot-review.md) add recorded-line search/paging and captured rule-revision review through existing immutable snapshot data.

The [basket removal workflow](pricing-basket-removal.md) adds one-level undo and conservative bulk empty-line cleanup with stable IDs and command locks.

The [basket line ordering controls](pricing-basket-order.md) preserve stable references and exact inputs while preparing reviewed simulation order.

The [inline basket validator](pricing-basket-validation.md) identifies malformed IDs and quantity text before creating simulation commands, preserving exact decimal inputs.

The [schedule timezone selector](price-schedule-timezone.md) adds explicit UTC interpretation alongside browser-local dates, preserving captured-instant recovery.

The [schedule interval review](price-schedule-period.md) shows timezone/UTC instants and rejects invalid local date ranges before submission.

The [new schedule from inspected values](price-schedule-copy.md) action copies verified values into the create editor for review without reusing dates or saving automatically.

The [schedule form reset](price-schedule-reset.md) clears local inputs after dirty confirmation while preserving saved schedules and independent browsing.

The [unsaved schedule guard](price-schedule-unsaved.md) protects schedule-create inputs and retains original-command recovery while separating confirmed writes from list refreshes.

The [returned schedule filters](price-schedule-filtering.md) add local ID, scope and stored-tax filtering with 20-row pages of the existing bounded owner window.

The [unsaved basket guard](pricing-basket-unsaved.md) protects local simulation edits and labels saved amounts after basket changes.

The [new basket action](pricing-new-basket.md) confirms local simulator reset, generates fresh source/line identities and preserves saved snapshots.

The [simulation evaluation time](pricing-evaluation-time.md) selector supports explicit timezone-aware instants through the existing advisory command.

The [advisory basket editor](pricing-basket-duplication.md) duplicates line inputs with fresh identities and locks the basket during unresolved preview commands.

The [pricing-rule editor](pricing-rule-editor.md) protects unsaved edits during revision selection/cancellation and locks fields while command outcomes remain unresolved.

The [draft pricing-rule browser](pricing-rule-browser.md) adds scoped returned-window filters, paging and independent read refresh through the existing pricing rules endpoint.

[Backend index](../README.md) · [Frontend index](../frontend/README.md) · [Requirements](../../README.md)

These are approved design choices for subsequent implementation, not deployed endpoints. All paths have the `/api/v1` prefix; tenant identity comes from authenticated context, never request payloads. Feature-specific ownership and safety rules still apply.

| Contract | Purpose |
| --- | --- |
| [Pricing-rule history review](pricing-rule-history-review.md) | Recorded predecessor comparisons and local revision pages; implemented, verification queued |
| [Recorded preview breakdown](pricing-preview-breakdown.md) | Installed line amounts, captured references and paged rule allocations from saved advisory evaluations |
| [Stored price inspector](price-schedule-inspector.md) | Installed catalog-authorized detail read by schedule UUID; stored values without checkout resolution |
| [Exact unit-to-unit preview](catalog-unit-conversion.md) | Installed read-only conversion between saved mappings; no rounding or stock effects |
| [Barcode check digit](barcode-check-digit.md) | Installed stateless EAN-13/UPC-A completion from supplied digits; no allocation or assignment |
| [Draft barcode assignments](catalog-draft-barcodes.md) | Installed administrative code lookup, draft canonical reservation, captured unit factor, retirement and parent-versioned catalog commands ([OpenAPI](catalog-draft-barcodes.openapi.json)) |
| [Browser sessions](browser-session.md) | Cookie login/bootstrap, CSRF, MFA/step-up, rotation, scope switching and logout |
| [Operation recovery](operation-recovery.md) | Durable discovery before and after uncertain money/stock/job commands |
| [Read models](read-models.md) | Pagination, field-level authorization, history, freshness and domain DTO conventions |
| [Counter reads and handoffs](counter-reads.md) | Catalog/stock, scan identity, scale evidence, historical invoices and print discovery |
| [Business reads](business-reads.md) | Procurement, customers, credit, finance, HR, permissions, branches and shortcuts |
| [Platform reads](platform-reads.md) | Recovery, audit, messaging, fiscal readiness, analytics and commerce |
| [Owner handoffs](owner-handoffs.md) | Pricing allocations, counter advances, repair billing and settlement effects |
| [General-settings contracts](../features/general-settings/README.md#proposed-rest-contracts) | Typed metadata, effective scoped values, versioned drafts, activation and owner delegation |
| [Permission matrix](../features/user-access/permission-matrix.md) | Page, section, action and field requirements; scoped roles and effective-access inspection |
| [Shared OpenAPI](openapi.yaml) | Machine-readable browser-session and operation-recovery baseline |

The OpenAPI file covers the shared session/recovery surface, not every domain API. The three read catalogs and feature designs specify domain additions in Markdown; implementation must expand the OpenAPI bundle with those domain schemas and executable contract tests before generating dependent clients. No unspecified write DTO may be inferred from a read projection. This distinction prevents a partial machine-readable specification from being mistaken for a complete generated ERP client.

## Delivery order and compatibility

1. Implement shared authentication, durable operations and authorization before dependent screens. Server-side sessions wrap the same identity service; operations wrap the domain command receipt, not another financial ledger.
2. Implement each owning module's list/detail/history projections alongside its commands, then publish its concrete OpenAPI schemas and examples. Review field masking and object authorization for every read, including recovery.
3. Implement counter handoffs atomically; printing remains asynchronous after sale commit. Finish preferences/profile activation before enabling configurable shortcuts or printer routing.
4. Use additive schema evolution, bounded enums and explicit unsupported-version errors. Pin generated clients to the released API artifact; validate compatibility during mixed-version rollout.
5. Pass the [pilot acceptance gates](../pilot-acceptance.md), domain acceptance cases and real device/provider trials before activating features. Legal gates are independent of release phase.

Each feature addition has requirements, backend and frontend design folders. Optional modules remain disabled until merchant selection and their prerequisites pass; adding a design does not enlarge the mandatory first-release scope silently.

Maintained English, Urdu and Roman Urdu product search aliases are installed for draft catalog exact/prefix discovery, with a full-list editor, parent ETags and atomic command evidence. See [search aliases](catalog-search-aliases.md).

Manufacturer, brand and unit display-name corrections are installed as separate, versioned, audited commands. Unit names require both catalog/unit manage permissions and preserve conversion semantics. See [master name corrections](catalog-master-names.md).

Manufacturer-compatible brand selection is installed through a bounded, tenant-scoped read and product create/edit pickers. Compatibility predicates apply before pagination; cursors bind the manufacturer/unlinked scope. Existing IDs, form values and write ETags are preserved. No migration or new grant is added. See [compatible brands](catalog-compatible-brands.md).

Draft variant descriptive details now support manufacturer part numbers, supplied country of origin and multiline storage notes through scoped GET/PUT, a reasoned parent-version command and an on-demand editor. Explicit empty strings clear fields; identifiers, conversions, tracking and trading status are preserved. V21 adds tenant-qualified current detail storage; all changes commit with history/audit/outbox/receipts. Origin is supplied text, not verification or compliance approval. See [variant descriptive details](catalog-variant-details.md).

Draft pack hierarchy is installed with at most 50 unit relationships, exact saved-factor validation, cycle/duplicate checks, parent revisions, both live manage grants and atomic history/audit/outbox/receipts. Unit-factor edits revalidate the saved graph; variable-weight tracking and historical relationship changes are guarded. The on-demand editor preserves independent reviewed baselines and uncertain request identities. V22 adds current tenant-qualified edges. This is configuration, not inventory unpack/repack or trading authority. See [pack hierarchy](catalog-pack-hierarchy.md).

Draft catalog discovery now includes literal case-sensitive exact/prefix manufacturer part-number matches. Leading zeros and punctuation are preserved, duplicate parts remain separate variant candidates, and pagination binds the literal query independently from name/SKU normalization. V23 adds a PostgreSQL lookup index without rewriting metadata or evidence. See [part-number search](catalog-part-number-search.md).

Catalog product/master history now expands recorded before/after values, revisions, reason, timestamp and actor reference. Review uses existing authorized history pages, adds no profile lookup or write, preserves dirty forms/ETags and hides cached values during refetch/offline/error/access loss. Explicit retry and invalid-cursor restart are available. See [recorded-change review](catalog-history-review.md).

- [Scoped catalog readiness](catalog-readiness.md) — explicit branch coverage and live candidate-bound tax/compliance decisions; [OpenAPI](catalog-readiness.openapi.json).

- [Operational eligibility and availability](operational-eligibility.md) — exact reviewed stock scope and live gates; [OpenAPI](operational-eligibility.openapi.json).

- [Cash-session ownership and atomic-sale prerequisites](cash-sale-prerequisites.md) — owned float/session and persistent cash-only preparation; [OpenAPI](cash-sale-prerequisites.openapi.json).

- [Atomic CASH sale posting](atomic-cash-sale.md) — invoice, remaining-receipt stock/cost, cash, frozen receipt and original recovery; [OpenAPI](atomic-cash-sale.openapi.json).

- [Declared scanner and manual receipt jobs](hardware-manual-jobs.md) — register-bound ownership, frozen receipt jobs, uncertain handoff and explicit copy recovery; [OpenAPI](hardware-manual-jobs.openapi.json). Backend manual channel only; operator rendering and commissioned hardware remain pending.

- [Operator manual receipt/device workspace](hardware-manual-workspace.md) — durable hardware command recovery, protected frozen rendering and explicit uncertain dialog output.

- [Headed manual receipt/recovery evidence, 13 December](hardware-headed-evidence-2026-12-13.md) — real-owner Chrome original/copy preview, lost-response reload recovery and reconciliation; physical devices remain pending.
