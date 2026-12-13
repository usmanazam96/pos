# Page, section, action and field permission matrix

[Access requirements](../../../features/user-access/README.md) · [Backend enforcement and preview](README.md) · [Access frontend](../../frontend/features/user-access/README.md)

## Status and interpretation

This is a proposed authorization registry covering the 32 existing feature slugs plus the [general-settings feature](../general-settings/README.md) (33 total). It specifies stable permission names and mapping obligations, not implemented endpoints, installed grants or completed security tests. Page names below are logical page IDs/labels; do not infer new URL paths from them. Bind existing frontend routes and backend contracts explicitly before implementation. Existing machine/mobile routes remain compatible; this matrix does not rename endpoints or replace browser cookie/CSRF/step-up contracts.

Reuse the already documented `marker.manage`, `marker.assign`, `receiptPolicy.configure`, `receiptPolicy.approve`, `threshold.configure` and `pricing.view`, `pricing.draft`, `pricing.approve`, `pricing.publish`, `pricing.suspend`, `pricing.audit` codes exactly. Other codes below are stable proposals until reconciled with the installed permission catalog; an existing equivalent must be mapped/reused rather than silently renamed or duplicated. Operation types such as `hr.payroll-lock`, shortcut action IDs such as `pos.reviewPayment`, role labels and API paths are not automatically permission codes. Mapping remains required even when strings happen to match.

- Deny by default. A row names permissions for distinct actions, not a bundle automatically granted by opening its page. `+` means all named capabilities are required; semicolon-separated action → code pairs are independent. Domain/approval constraints always apply in addition. No wildcard/admin inheritance and no implicit read-from-write or export-from-read grant.
- Page entry requires its stated read permission; sections and sensitive fields add their own gates. The unified settings container may display independently authorized domain links without granting general-settings read or any sibling section. A route being visible never authorizes its APIs.
- Every row is tenant-bound. `B` means explicitly granted branch set, checked against stored resource branches; `O` means explicit organization scope, never null-branch inference; `SELF` derives identity from session. Multi-branch operations require the relevant authority at every participating endpoint. Grants also respect ownership, current object state, dates, limits and separation of duties.
- User exceptions are narrow roles assigned with scope, reason and explicit expiry. There are no direct user allow/deny overrides. Multiple roles contribute a union of live permissions subject to mandatory policy; remove excessive access by revoking/replacing all contributing grants, not by adding a restrictive role.
- Delegation is separately governed by permission class, target, scope and duration; possession is not delegation. Sensitive finance/payroll grants require independent designated stewards. Role edits, shared-role holders, service accounts, alternate identities, recovery/linkage and governance changes must not enable indirect self-escalation. A settings administrator is not a system, finance or payroll superuser.
- Browser UI is online-first. No cached authorization snapshot or queued risky command is authorized here. Unknown submitted outcomes use existing operation discovery; offline selling requires separate approved design.

## Registry mapping and release gate

An initial [installed transport registry](../../../../backend/README.md#installed-endpoint-boundaries) now covers the eight implemented browser/current-access method/path pairs, controller bindings, authentication and CSRF boundaries, with startup mapping validation and runtime deny-by-default matching. The broader entries and DTO/query/output mappings below remain proposed; this transport slice does not install the 33-feature permission catalog or any domain endpoint.

Each installed registry entry must bind `{module,pageId,routeNames,sectionId,actionId,permissionCodes,scopeKinds,ownershipPolicy,objectPolicy,approvalPolicy,delegationClass,sensitivity,fieldRules,apiBindings,queryRules,artifactRules,exportRules,registryVersion}`. `apiBindings` enumerates HTTP method/path plus application method/domain policy; no prefix wildcard automatically authorizes a new endpoint. `fieldRules` enumerates DTO/property paths and read/write conditions, including nested references, errors, history before/after and derived values. Unknown properties deny by default; reject forbidden writes, omit forbidden reads server-side.

`queryRules` binds tenant/branch/owner predicates and allowed filters, sorts, groupings, counts and aggregates to the same field sensitivity. `artifactRules` identifies source authorization, purpose, download/preview/print permission and live epoch checks. `exportRules` freezes authorized columns/scope and rechecks worker execution, publication, job poll and download; a previously generated file is not a bearer bypass. Reports and mobile/analytics projections cannot broaden the source owner's permission, including through small-group or complementary aggregate inference. Configuration secrets are write-only via secret references where contracted, never echoed to admins.

Concrete binding examples (all backend paths under `/api/v1`; existing contracts remain authoritative):

| Page → section → action | API/DTO/query/artifact binding | Required policy |
| --- | --- | --- |
| Access → effective preview → inspect | `GET /access/users/{id}/effective-access`; item field capabilities/provenance; cursor bound to both epochs | `access.effective.read`, inspector subject/scope visibility; `access.sensitive.inspect` for sensitive provenance, never domain data access |
| Catalog → variant → view cost | `GET /catalog/variants/{id}`; `VariantDetail.referenceCost`; cost sorts/filters and history diffs | `catalog.read` + `inventory.cost.read`; no client-hidden cost field |
| POS → shift close → expected totals | `GET /pos/shifts/{id}/close-preview`; `ClosePreview.expectedByTender`, `varianceByTender` | `pos.shift.read-own` with ownership or separately delegated `pos.shift.read-team`; additionally `pos.shift.expected.read`; blind count omits values |
| HR → payroll → view components | `GET /hr/payroll-runs/{id}/items/{itemId}/components`; `PayrollComponent.ratePkr`, `amountPkr` and run/item totals | `payroll.read` + `payroll.salary.read`; employee/payroll scope, protected source references |
| Reports → export → download | `GET /reports/exports/{id}/download`; frozen `ReportSchema.exportFields`; source predicates and suppression | `reporting.read` + `reporting.export` + applicable source and field reads, checked again at download |
| Hardware → artifact → download | `GET /hardware/print-artifacts/{id}`; immutable source/revision and artifact purpose | `hardware.print.read` plus source document read/print or preview authority; profile administration alone is insufficient |
| Shortcuts → own bindings → save/reset | `PUT`/`DELETE /preferences/shortcuts`; authenticated owner, validated till/branch, locked binding allowlist | `settings.preferences.manage-own`; domain action availability still checked live |

Before release, enumerate every method/path, DTO field and output channel from the owner designs/read registries, link it to a row and test unmapped/denied paths. The matrix is not a claim that all such machine-readable bindings already exist. Feature owners retain API signatures and state machines; stable code mapping must be reviewed jointly rather than inventing an alternative service. Requirements for the mappings include [counter reads](../../contracts/counter-reads.md), [business reads](../../contracts/business-reads.md), [platform reads](../../contracts/platform-reads.md) and [printing](../hardware-integration/printing.md).

## 01 — pos

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Counter | Cart/quote, products and customer-safe totals | Open/read → `pos.read`; edit/hold/resume → `pos.cart.manage`; post sale/tender → `pos.sale.post` | B, assigned till and own/delegated cart; source lookup permissions required; no cost/margin/provider secrets |
| Counter | Discount/manual price/manual weight | Request/apply discount → `pos.discount.apply`; override price → `pos.price.override`; enter manual weight → `pos.weight.manual` | Separate limits/reasons and independent approval above threshold; no promotion or scale-proof bypass |
| Invoices/returns | Receipt, return lookup, refund | Read → `pos.invoice.read`; print/share → `pos.receipt.print` / `pos.receipt.share`; return → `pos.return.post`; refund → `pos.refund.post`; approve refund → `pos.refund.approve` | B, original immutable source and remaining caps; customer-safe labels, source read and safe delivery target required |
| Cash sessions | Own/team session, blind count | Read own/team → `pos.shift.read-own` / `pos.shift.read-team`; open/close own → `pos.shift.manage-own`; expected totals → `pos.shift.expected.read`; approve variance → `pos.shift.variance.approve` | B + till/operator; independent variance approver; expected/variance fields omitted during blind count |
| Invoice configuration | Content, identity/numbering | Read → `pos.invoice-settings.read`; edit allowed template/numbering policy → `pos.invoice-settings.manage` | B/O explicitly; preserve issued numbers, source facts, statutory content and fiscal owner checks; no arbitrary counter reset |

## 02 — product-management

The installed unit-to-unit preview requires live organization `catalog.read` in a verified browser context, matching existing mapping/conversion reads. It exposes no costs or stock and creates no new grant or posting authority. See [unit conversion](../../contracts/catalog-unit-conversion.md).

The installed stateless barcode check-digit calculator requires live organization `catalog.read` plus verified browser Origin/CSRF, matching syntax validation. It does not require/manage assignments or install grants. See [calculator contract](../../contracts/barcode-check-digit.md).

Installed unit display-name corrections require both organization `catalog.manage` and `catalog.units.manage`, including replay. Unit detail/list reads remain `catalog.read`; history additionally needs `catalog.history.read`. No new grants are installed. See [unit name corrections](../../contracts/catalog-master-names.md#unit-display-names).

Installed master-status PATCH commands require organization `catalog.manage`; unit status additionally requires organization `catalog.units.manage`. Reads remain `catalog.read`. Same-key replay repeats the live manage checks. No new capabilities/grants, status cascades or product activation are installed by [master status changes](../../contracts/catalog-workspace.md#master-status-changes).

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Catalog | Search/details, variants, units | Read → `catalog.read`; create/edit/activate → `catalog.manage`; change unit mapping → `catalog.units.manage` | O catalog with B enrichment; immutable historical conversions; cost requires `inventory.cost.read` |
| Price setup | Retail/wholesale/unit schedules | Read → `catalog.prices.read`; draft effective prices → `catalog.prices.manage`; approve exceptions → `catalog.prices.approve` | B/O explicit; PKR only; no overlap, tax owner and promotion publication separate |
| Catalog history/output | Master changes and export | History → `catalog.history.read`; export → `catalog.export` + `catalog.read` | Filter cost/margin/source references on every projection; export grants do not grant field reads |

## 03 — product-presentation

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Presentation | Markers/theme and assignments | Read configuration → `presentation.read`; manage markers → `marker.manage`; assign → `marker.assign` | O/B per policy; read resolved cashier displays via source POS/stock DTO, not administrative history |
| Receipt policy | Aliases, mode and preview | Configure → `receiptPolicy.configure`; approve → `receiptPolicy.approve` | Independent revision approval as configured; never hide mandatory legal fields or leak original names via filenames/history |
| Presentation | Threshold highlight settings | Configure → `threshold.configure` | B; same owning threshold authority reused by replenishment, no permission to alter actual stock or safety state |

## 04 — regulated-products

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Compliance policy | Profiles, branch applicability/licenses | Read → `compliance.policy.read`; configure → `compliance.policy.manage`; approve → `compliance.policy.approve` | B/O jurisdiction and reviewed effective version; role assignment cannot establish legal authority |
| Sale authorization | Required buyer evidence/verification | Capture → `compliance.evidence.capture`; read protected fields → `compliance.evidence.read`; verify → `compliance.verify` | B + source/purpose/field allowlist; national IDs masked; own capture does not imply later unrestricted read |
| Compliance records | History, evidence output | Read safe record → `compliance.record.read`; download/export → `compliance.evidence.export` + `compliance.evidence.read` | Per-field purpose, audit and retention; no role can override a non-waivable regulatory block |

## 05 — legacy-excel-import

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Import workspace | Upload/mapping/validation | Read → `migration.read`; upload/map/validate → `migration.stage` | B/O explicitly, bounded workbook; staging does not publish data or grant owner write permissions |
| Cutover review | Frozen opening/historical plan | Approve → `migration.approve`; execute → `migration.publish` + each owning-domain permission | Independent approval; no duplicate revenue/stock/AR/AP, no bypass of supplier/lot/compliance rules |
| Import results | Reconciliation, row errors/download | Read → `migration.read`; download/export → `migration.export` | Source field gates for cost, contacts and finance openings; redact error cells and protected source files |

## 06 — inventory-management

Installed [opening posting](../../contracts/opening-stock-posting.md) requires the original independent approver plus all of `inventory.adjust.post`, `inventory.adjust.approve` and `inventory.cost.read`. An initial cumulative branch ceiling has no default and is configured through `inventory.adjust.policy.manage`; policy reads add cost read. Exact balance reads require `inventory.read`, valuation adds `inventory.cost.read`, movement reads add `inventory.history.read`. New permissions are registered without automatic grants. No approval-limit bypass or sale eligibility is implied.


| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Stock | Balances, movements and valuation | Read quantity → `inventory.read`; cost/MWA/margin → `inventory.cost.read` | B + location, including report/filter/export derivatives; no valuation from a generic quantity grant |
| Inventory locations — initial setup | `GET/POST /inventory/locations`, `GET /inventory/locations/{id}` | Read → `inventory.read`; create → `inventory.locations.manage` | Active B only; initial branch region required, unique code, recorded reason; no stock posting or lifecycle updates implied |
| Counts/adjustments | Count input, discrepancy and posting | Capture → `inventory.count.manage`; adjust → `inventory.adjust.post`; approve → `inventory.adjust.approve`; approve negative stock policy exception → `inventory.negative.approve` | Independent approval by limits; no recall/expiry/quarantine bypass, no direct balance setters |
| Stock output | Movement history/export | History → `inventory.history.read`; export → `inventory.export` + `inventory.read` | B; cost columns add cost read; source references independently authorized |

## 07 — availability-replenishment

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Availability | Eligible/committed/inbound breakdown | Read → `availability.read` | B + location; scoped source refs; availability is not a stock mutation or promise of reservation |
| Replenishment | Minimum/target/safety thresholds | Read → `availability.policy.read`; configure → `threshold.configure` | B, units and version checks; reuse presentation threshold permission, no second conflicting grant |
| Suggestions | Review/convert suggestion | Read → `availability.read`; create planning draft → `planning.create` | B and source freshness; reviewed planning/purchase rules still control commitment |

## 08 — batch-traceability

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Lot register | Identity, expiry and provenance | Read → `batch.read`; correct lot → `batch.correct` | B, reason and immutable correction evidence; never silently replace provenance |
| Quality | Quarantine/release/disposition | Quarantine → `batch.quarantine`; release → `batch.quality.release`; disposition → `batch.disposition.approve` | Independently authorized state transition; expiry/recall/legal restrictions remain hard blocks |
| Recall | Activate/manage/trace/export | Read → `batch.recall.read`; manage → `batch.recall.manage`; export → `batch.export` + relevant read | Affected B scope; customer/supplier evidence fields need owning permission; no ordinary manager release bypass |

## 09 — purchase-management

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Suppliers | Profile, contacts and terms | Read → `purchase.supplier.read`; create/edit → `purchase.supplier.manage`; financial fields → `purchase.finance.read` | O supplier identity, B commercial context; bank/tax fields masked unless specifically allowed |
| Purchase orders | Draft, approval and issue | Read → `purchase.order.read`; draft → `purchase.order.manage`; approve → `purchase.order.approve`; issue → `purchase.order.issue` | B, source demand/offer revisions and surplus approval; no supplier transmission from preview |
| Receiving | Receipt, inspection and supplier return | Read → `purchase.receipt.read`; post → `purchase.receipt.post`; return → `purchase.return.post` | B, lot/quantity/quality constraints; cost fields require finance/cost policy |
| Supplier finance | Invoice matching, credits and payments | Read → `purchase.finance.read`; invoice draft → `purchase.invoice.manage`; approve → `purchase.invoice.approve`; pay → `purchase.payment.post`; approve credit → `purchase.credit.approve` | B, explicit finance grants and independent limits; payment not implied by receiving |
| Purchase output | Supplier statement/export | Export → `purchase.export` + corresponding read | Authorized columns/source scope; competing offers and private supplier bank data never spill into supplier-facing PO |

## 10 — supplier-sourcing

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Coverage | Company/selective rules, preview | Read → `sourcing.read`; assign coverage → `sourcing.coverage.manage`; approve publication → `sourcing.coverage.approve` | O/B explicitly; manufacturer is not tenant; frozen membership/exclusions and stale-preview checks |
| Offers | Prices, packs, lead time | Read → `sourcing.offers.read`; manage → `sourcing.offers.manage` | B/O commercial scope; normalized costs and supplier identity protected; no competing-offer disclosure |
| Demand allocations | Split/reallocate, surplus | Read → `sourcing.demand.read`; split → `sourcing.demand.split`; approve surplus → `sourcing.surplus.approve`; approve distinct demand → `sourcing.demand.additional.approve` | B, independent approval and shared demand guards; received quantity cannot be released again |

## 11 — supplier-order-planning

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Plans | Inputs and calculation modes | Read → `planning.read`; create/edit → `planning.create`; calculate → `planning.calculate` | B + location/supplier, frozen sources, no stock or PO commitment from calculation |
| Plan review | Quantity changes/surplus/provenance | Review → `planning.review`; surplus → `sourcing.surplus.approve` | Explicit selected lines and revision/hash; protected cost/source data remains separately gated |
| Conversion/output | Demand reuse, draft POs, export | Convert → `planning.convert` + `purchase.order.manage`; export → `planning.export` + `planning.read`; cancel → `planning.cancel` | B; owner sourcing checks and no double commitment; export is labeled preview, not supplier dispatch |

## 12 — customer-management

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Customers | Profile, consent, tiers | Read safe profile → `customer.read`; edit → `customer.manage`; manage consent → `customer.consent.manage`; assign tier → `customer.tier.manage` | O identity/B transactions; full contacts/private notes require `customer.sensitive.read`, no implied credit limit edit |
| Customer history | Sales/loyalty | Read → `customer.history.read` + source read; loyalty adjustment → `customer.loyalty.adjust` | B; monetary/credit source authority retained; no invented marketing consent |
| Merge/privacy | Reconciliation, merge and retention | Propose → `customer.merge.manage`; approve/execute → `customer.merge.approve` / `customer.merge.execute`; fulfill privacy → `customer.privacy.fulfill`; export → `customer.export` | Independent finance reconciliation for open debt; financial/legal retention preserved and protected exports field-filtered |

## 13 — credit-management

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Credit accounts | Aging, exposure and terms | Read → `credit.read`; edit terms → `credit.terms.manage`; approve limit → `credit.limit.approve` | B; customer profile rights do not grant debt/limit authority |
| Collections | Receipt and allocation | Collect → `credit.collection.post`; allocate/reallocate → `credit.allocation.manage`; reverse/adjust → `credit.adjust.approve` | B, posted source/caps and independently approved exceptions; no balance rewrite |
| Statements/reconciliation | Customer output and merge review | Export → `credit.export` + `credit.read`; approve merge reconciliation → `credit.merge.approve` | Safe party-specific statement, branch/source versions; no write-off implied by merge |

## 14 — barcode-system

Installed administrative `POST /catalog/barcodes/lookup` requires organization `catalog.read` + `barcode.read`; Origin/CSRF still apply to this stateless POST. It creates no command receipt and grants no `barcode.resolve` or owning workflow authority.

Installed draft subset: assignment GET requires organization `catalog.read` + `barcode.read`; assignment POST requires organization `catalog.manage` + `barcode.manage`. These barcode capabilities use catalog resource actions `BARCODE_READ`/`BARCODE_MANAGE` and are installed without grants. The stateless checksum checker still requires only `catalog.read`. Active workflow resolution and label capabilities below remain proposed. See [draft barcode assignments](../../contracts/catalog-draft-barcodes.md).

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Identifiers | Assignment, symbology and resolution | Read → `barcode.read`; assign/configure → `barcode.manage`; resolve for workflow → `barcode.resolve` + owning workflow permission | O catalog/B workflow; scanned data never overrides cart/version/device or batch/compliance checks |
| Labels | Layout, preview and job | Configure layout → `barcode.layout.manage`; preview/print → `barcode.print` + source read | B printer/source; safe fields, price/cost permissions and hardware target binding |
| Label recovery | Job history/download/reprint | Read → `barcode.jobs.read`; download/reprint → `barcode.print` + source read | Immutable job and unique hardware dispatch; no duplicate physical sends or public artifacts |

## 15 — user-access

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Users | Directory, invitation/status | Read → `access.users.read`; invite/edit → `access.users.manage`; disable → `access.users.disable` | Authorized subject O/B management scope; safe identity fields only, no password takeover/employee linkage via generic PATCH |
| Roles/grants | Catalog, scoped assignment | Read → `access.roles.read`; edit roles → `access.roles.manage`; grant/revoke → `access.grants.manage` | Separate live delegation policy restricts class/scope/duration/holder impact; no direct user permissions |
| Effective access | Page/section/action/field preview | Inspect → `access.effective.read`; sensitive metadata → `access.sensitive.inspect` | Scoped subject visibility, redacted provenance, expiry/live epochs; no impersonation or data-read grant |
| Sessions | Own/team devices | Read/revoke own → `access.sessions.manage-own`; manage others → `access.sessions.manage` | SELF or explicitly governed subject; no tokens/factors; protected identity governance unchanged |
| Approvals/audit | Intent decisions, redacted history | Read own intents → `access.approvals.read-own`; delegated inbox → `access.approvals.read`; decide → owning action approval permission; audit → `access.audit.read`; export → `access.audit.export` | B/O by intent; approval read is not generic approval power, independent actor and step-up required |
| Shortcuts | Presets/own overrides | Read own → `access.preferences.read-own`; manage presets → `access.shortcuts.manage`; own save/reset → `settings.preferences.manage-own` | SELF/B/till; allowed actions, locks and domain checks; no scripts or direct risky execution |

## 16 — reporting-dashboard

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Dashboard/reports | Catalog, cards and query | Read → `reporting.read` + source read; finance fields → `accounting.read`; costs → `inventory.cost.read`; salary summary → `payroll.summary.read` | B/O explicitly, source predicates and small-group/complementary suppression; finance summary does not imply employee pay |
| Drill-through/export | Source rows and CSV | Drill → `reporting.drill` + source read; export → `reporting.export` + source/field reads | Same snapshot, scopes and suppression for query/filter/count/CSV/download, no hidden-data sorting |
| Completeness | Reconciliation and repair | Read reconciliation → `reporting.reconciliation.read`; rebuild → `reporting.rebuild` | Authorized feeds/branches; repair does not grant ledger posting or access to raw payroll |

## 17 — hardware-integration

Installed bounded profile owner: `hardware.profiles.read`, `.manage`, `.approve` and `.withdraw` are separate branch-scoped grants (none assigned automatically). Approval requires an actual actor independent of the creator. These rights grant no device mutation, source-document read/print, scanner use or trading authority. See [profile contract](../../contracts/device-profile-reviews.md).


| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Devices | Registry, pairing and health | Read → `hardware.read`; pair/configure → `hardware.manage` | B + till/device, allowlisted adapters; secrets/bridge keys never readable through admin DTOs |
| Printing | Profiles, media/bindings and calibration | Read → `hardware.print.read`; edit/test/activate → `hardware.print.manage` | B/O explicitly; documented printer capability/calibration gates; no source-document read from profile administration |
| Output/recovery | Print jobs/artifacts/reprint | Job read → `hardware.print.read` + source read; dispatch/reprint → `hardware.print.dispatch` + source print | Purpose-bound artifact downloads; no payroll print without HR source authority, no uncertain auto-reprint or drawer pulse |
| Counter input | Scale validation/drawer | Scale workflow → `hardware.scale.use` + owning workflow; manual drawer opening → `hardware.drawer.open` | Assigned device/till and reason; validated proof bound to cart/version; no browser-generated bridge ACK |

## 18 — hr

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Employees | Profile/employment/identity | Read → `hr.employee.read`; manage employment → `hr.employee.manage`; sensitive fields → `hr.sensitive.read` | B/assigned employee; salary/bank/national-ID absent from ordinary lists; employee-user linkage separately governed |
| Attendance/leave | Shifts, timesheets, leave | Read → `hr.attendance.read`; capture/correct → `hr.attendance.manage`; approve timesheet → `hr.timesheet.approve`; approve leave → `hr.leave.approve` | Assigned B/employee, independent approval; leave reasons restricted; no wage visibility from attendance |
| Payroll terms/runs | Salary, components and preparation | Read run → `payroll.read`; salary/rates → `payroll.salary.read`; edit terms → `payroll.terms.manage`; prepare/preview → `payroll.prepare` | Protected payroll scope and independent grant steward; no salary inference through history/query/export |
| Payroll approval | Approve/lock, adjustments and payout | Approve/lock → `payroll.approve`; approve adjustment → `payroll.adjustment.approve`; payout → `payroll.payout` | Separate preparer/approver/payer as required, no self-approval; owner funding caps/unknown-outcome rules |
| Employee self-service | Own profile, leave and payslip | Read/request own → `hr.self-service`; own payslip → `payroll.payslip.read-own`; payroll export → `payroll.export` + `payroll.salary.read` | SELF binding server-derived; own payslip never reveals coworkers, payout/export grants independent |

## 19 — accounting

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Ledger | Accounts, journals and expenses | Read → `accounting.read`; draft journal/expense → `accounting.draft`; approve/post → `accounting.post`; reverse → `accounting.reverse` | B/O finance, balanced source rules and independent approvals; summarized payroll events only |
| Reconciliation | Statements, bank transfer/matches | Import/match → `accounting.reconcile`; sign off → `accounting.reconcile.approve`; transfer → `accounting.transfer.post` | Relevant B/bank scope at both ends; no duplicate AR/AP allocation or hidden account identifiers |
| Configuration/periods | Chart/mappings/tax/fiscal-year close | Read → `accounting.settings.read`; configure → `accounting.settings.manage`; tax policy → `accounting.tax.manage`; close → `accounting.period.close` | Reviewed effective rules; qualified tax review, no general-settings override or closed-period rewrite |
| Financial output | Statements/report exports | Export → `accounting.export` + `accounting.read` | B/O explicitly, cost fields independently gated, no employee salary drill-through from journal totals |

## 20 — multi-branch

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Branches | Registry/resource links | Read → `branch.read`; create/configure → `branch.manage`; approve closure → `branch.close.approve` | B/O explicitly, closure checks preserve unsettled obligations; finance resource links gated |
| Branch settings | Regional/default and domain links | Regional edit → `settings.regional.manage`; prices → `catalog.prices.manage`; tax/accounting → owner codes | B plus corresponding reads; no catch-all branch-setting write bypass, immutable posted business dates |
| Transfers | Request/approve/dispatch/receive | Read → `transfer.read`; request → `transfer.create`; approve → `transfer.approve`; dispatch → `transfer.dispatch`; receive → `transfer.receive`; resolve exception → `transfer.resolve` | Source/destination-specific grants; custody/quality constraints, cost field read separate |

## 21 — owner-mobile-app

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Owner workspace | Sales/cash/stock cards | Open → `owner.workspace.read` + each source read | B/O explicitly; owner label has no extra access; safe scoped aggregates and salary suppression |
| Mobile approvals | Inbox/intent review | Read → `access.approvals.read`; decide → owning approval code | Live scope/version/step-up and different approver; not generic mobile approval authority |
| Preferences/devices | Own workspace display/session | Edit own → `settings.preferences.manage-own`; own sessions → `access.sessions.manage-own` | SELF; no offline private snapshots or queued approvals, optional native enrollment separately governed |

## 22 — backup-cloud

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Recovery readiness | Coverage, runs and policies | Read → `backup.read`; configure → `backup.policy.manage`; request backup → `backup.run` | Tenant scope, key/destination references only; no database-download grant |
| Restore drills | Isolated execution/evidence | Run drill → `backup.drill`; review evidence → `backup.read` | Isolation and deployment authority required; no tenant UI production restore or archive data browsing |
| Retention/cutover | Holds, deletion and cutover | Place hold → `backup.hold.manage`; release → `backup.hold.release`; request deletion → `backup.delete.request`; approve cutover → `backup.cutover.approve` | Dual control/retention/dependency gates; deployment-only execution, no system-admin payroll read via backup |

## 23 — audit-security

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Audit investigation | Events, detail, integrity | Read → `audit.read`; integrity → `audit.integrity.read`; sensitive source fields → owning field permission | B/O scoped; safe metadata, secrets never logged/read; event visibility is not access to old salary values |
| Audit output/holds | Export and evidence retention | Export → `audit.export` + `audit.read`; place hold → `audit.hold.manage`; release → `audit.hold.release` | Live source field gates, independent release approval; append-only retained events |
| Security governance | Policy/delegation controls | Read → `security.policy.read`; propose → `security.policy.manage`; approve → `security.policy.approve` | Independently governed, no editing one's own escalation ceiling or disabling sensitive segregation |

## 24 — notifications-localization

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Inbox/preferences | Own notices/endpoints/language | Read → `notifications.read-own`; own preferences → `settings.preferences.manage-own`; verify endpoint → `notifications.endpoint.manage-own` | SELF verified destination; mandatory policy/consent constraints, no unreadable message body via notification |
| Templates/policies | Safe preview and publication | Read → `notifications.templates.read`; edit → `notifications.templates.manage`; publish/policy → `notifications.policy.manage` | O/B explicit, fixture allowlist; preview not a send or private data browser |
| Delivery operations | Status/retry/export | Read → `notifications.delivery.read`; retry verified failed delivery → `notifications.delivery.retry`; export → `notifications.export` | B/source scope; masked contact, no raw rendered sensitive message, consent recheck before sending |

## 25 — fbr-integration

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Fiscal configuration | Registration/evidence/gates | Read → `fiscal.read`; configure → `fiscal.settings.manage`; review/activate → `fiscal.gate.approve` | B and qualified independent legal/tax evidence; credential references only, no invented certification |
| Submission queue | Status/send/reconciliation | Read queue → `fiscal.submissions.read`; submit → `fiscal.submit`; reconcile → `fiscal.reconcile` | Approved adapter/current gate; preserve uncertain outcomes, no blind resubmission |
| Fiscal output | Source receipt reference/evidence download | Source status → source read; evidence export → `fiscal.evidence.export` + `fiscal.read` | Source/artifact/purpose checks; cashier source status does not grant compliance queue/configuration |

## 26 — ai-analytics

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Forecasts/anomalies | Advisory output/provenance | Read → `analytics.read` + source sensitivity grants; export → `analytics.export` | B/scope/suppression; no raw training or payroll rows from forecast visibility |
| Models/policies | Configure/train/evaluate/deploy | Configure → `analytics.policy.manage`; train → `analytics.train`; approve/deploy → `analytics.deploy.approve` | Distinct grants, quality/evaluation gate; no automatic business action |
| Planning handoff | Create advisory draft | Handoff → `analytics.read` + `planning.create` | Eligible B/location/source; no PO/stock/payment or pricing activation from prediction |

## 27 — online-store-integration

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Channels | Account/mapping/publication settings | Read → `commerce.settings.read`; configure → `commerce.settings.manage`; publish → `commerce.publish` | B/channel, secret references only, owner catalog/price rules retained |
| Channel orders | Intake/fulfillment/cancellation | Read → `commerce.orders.read`; accept → `commerce.orders.accept`; fulfill → `commerce.orders.fulfill`; cancel → `commerce.orders.cancel` | B + unique channel source, reservation/POS owner policies; no duplicate counter order orchestration |
| Refund/reconciliation | Return evidence, refund and settlement status | Request return/refund → `commerce.refund.request` + POS owner return/refund rights; reconcile → `commerce.reconcile` | Original source/caps and approvals; provider uncertainty cannot be retried with new identity; sensitive fields gated |

## 28 — pricing-promotions

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Campaigns | Rules, coupons/bundles, simulation | Read → `pricing.view`; draft/simulate → `pricing.draft`; coupon administration → `pricing.coupons.manage` | B; existing view/draft codes reused; protected margin/cost and private coupon budget omitted |
| Publication | Review, schedule/activate/suspend | Approve → `pricing.approve`; publish → `pricing.publish`; suspend → `pricing.suspend` | Immutable revision/independence and live bounds; cannot grant cashier price override |
| Pricing audit | History, redemption evidence/export | Audit → `pricing.audit`; export → `pricing.export` + `pricing.view` | Source/field gates; return allocations remain immutable; no salary or cost inference through output |

## 29 — warranty-repairs

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Claims/intake | Sale eligibility, custody and consent | Read → `repairs.read`; intake/edit → `repairs.intake` | B/customer/source scope, minimum protected contacts; customer goods not merchant inventory |
| Repair job | Estimate, approval and work | Draft/work → `repairs.work`; approve estimate → `repairs.estimate.approve`; issue/return parts → `repairs.parts.manage` + owner inventory action rights | Consent/version/stock safety; cost read separate, no silent customer-charge acceptance |
| Completion/recovery | Billing, handover, supplier recovery/output | Bill → `repairs.bill` + `pos.sale.post`; release custody → `repairs.handover`; supplier claim → `repairs.supplier-claim.manage`; export → `repairs.export` | Source allocations/caps; no duplicate stock/AR/AP or bypass of refund permissions |

## 30 — sales-order-fulfillment

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Retail quotes/orders | Draft, acceptance and revisions | Read → `orders.read`; draft → `orders.manage`; accept → `orders.accept` | B/customer, confirmed pricing/source revisions; held cart is not a committed order |
| Deposits/credit | Advance, allocation and refund | Record deposit → `orders.deposit` + POS funding authority; credit commitment → `orders.credit.commit` + credit owner policy; refund → `orders.refund` + `pos.refund.post` | Original source/caps and approvals, no independent money ledger |
| Fulfillment | Reservation, delivery/cancellation/output | Fulfill → `orders.fulfill` + owner stock/sale policy; cancel → `orders.cancel`; export → `orders.export` + `orders.read` | B/source custody, partial fulfillment guards; no unsafe stock or duplicate channel-order processing |

## 31 — payment-settlement

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Settlement batches | Provider evidence/import and match | Read → `settlement.read`; import → `settlement.import`; match → `settlement.match` | B/provider account and finance scope; mask bank/provider references, never credentials |
| Settlement review | Fees, adjustments and sign-off | Propose adjustment → `settlement.adjust`; approve → `settlement.approve` | Independent reviewed evidence; owner accounting posting, no duplicate tenders/AR/AP |
| Disputes/output | Chargebacks, reconciliation/export | Manage dispute → `settlement.dispute.manage`; export → `settlement.export` + `settlement.read` | Source caps/evidence fields, no payroll bank detail from finance role or uncertain automatic re-charge |

## 32 — merchant-onboarding

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| Setup checklist | Presets/readiness and owner handoffs | Read → `onboarding.read`; coordinate → `onboarding.manage` | O/B explicit; only safe readiness facts, not credentials or an alternate settings backend |
| Setup tasks | Apply owner configuration/imports | Execute → corresponding settings/catalog/hardware/migration/domain permission | No onboarding superuser; controlled initial owner/data steward provisioning remains deployment-governed |
| Go-live | Cutover review/approval | Approve → `onboarding.go-live.approve` | Independent live evidence/versions and legal/recovery gates; cannot waive fiscal or payroll separation |

## 33 — general-settings

| Page | Section | Action → permission | Scope / field and safety restrictions |
| --- | --- | --- | --- |
| General settings | Safe overview/current configuration | Read → `settings.read` | O/B authorized safe fields, resolved value/source/version; not domain secrets or unrestricted admin catalog |
| Business profile | Display/legal contact/address fields approved by owner | Edit → `settings.business.manage` | Explicit O/B field allowlist and audit; no credentials, roles, tax rates, posted invoice rewrite or invoice counter reset |
| Regional defaults | Timezone, locale/date display and currency | Edit timezone/locale defaults → `settings.regional.manage`; read currency → `settings.read` | O/B defaults with owner effective-date guards; PKR-only read-only currency, no FX/multi-currency control; UTC instants and issued business dates preserved |
| My preferences | Own language/display/shortcuts | Read own → `access.preferences.read-own`; edit/reset own → `settings.preferences.manage-own` | SELF; branch/till locks preserved; personal timezone is display-only, cannot mutate merchant timezone/fiscal dates |
| Invoice/receipt links | Content/numbering, names/disclosures, output profiles | POS configuration → `pos.invoice-settings.read` / `pos.invoice-settings.manage`; aliases → `receiptPolicy.configure` / `receiptPolicy.approve`; printer profile → `hardware.print.read` / `hardware.print.manage` | Independent owner read/action grants; safe summary does not expose protected owner configuration, mandatory content and immutable issued facts retained |
| Domain settings links | Hardware, taxes, accounting/fiscal, notifications and access | Owning read/manage codes from sections 15, 17, 19, 24 and 25 | No `settings.admin`, universal settings wildcard or cross-domain mass assignment; generic settings authority grants none of these |

## Example roles and deny-unspecified behavior

These are example starting grants, not mandatory role names or wildcard bundles. Explicitly add only required page/read prerequisites from the matrix, scope every grant, and review the resulting effective-access preview. Everything not explicitly granted is denied, including optional modules. Permissions never replace object/field checks. Independent approval/steward policies can deny an action even if its code is present.

| Example role | Illustrative explicit grant set | Deliberately not granted |
| --- | --- | --- |
| Cashier — branch A/till 1 | `pos.read`, `pos.cart.manage`, `pos.sale.post`, `pos.invoice.read`, `pos.receipt.print`, `pos.shift.read-own`, `pos.shift.manage-own`, `catalog.read`, `catalog.prices.read`, `barcode.resolve`, `access.preferences.read-own`, `settings.preferences.manage-own` | Refund approval, price override, expected blind-count totals, costs, finance, payroll, roles/settings administration; printer dispatch only if separately granted for this till |
| Inventory operator — branch A | `inventory.read`, `inventory.count.manage`, `availability.read`, `batch.read` | Adjustment approval, quality release, recall management, costs/export and purchase payment |
| Branch supervisor — branch A | `pos.read`, `pos.invoice.read`, `pos.shift.read-team`, `pos.shift.expected.read`, `access.approvals.read`, `pos.refund.approve`, `pos.shift.variance.approve` | Organization access, role delegation, salary, own-request approval; acting as cashier needs separate cashier grant |
| System administrator — delegated subjects/scopes | `access.users.read`, `access.users.manage`, `access.users.disable`, `access.roles.read`, `access.roles.manage`, `access.grants.manage`, `access.sessions.manage`, `access.effective.read`, `access.audit.read` | Finance/payroll/salary, sensitive provenance by default, domain settings, identity takeover, self-escalation and unrestricted delegation |
| General settings administrator — approved O/B scope | `settings.read`, `settings.business.manage`, `settings.regional.manage`, `access.preferences.read-own`, `settings.preferences.manage-own` | Currency changes/FX, access delegation, payroll/finance, tax/fiscal rules, invoice numbering, device/profile administration |
| Finance reader — assigned branches | `accounting.read`, `purchase.finance.read`, `credit.read`, `settlement.read`, `reporting.read` | Employee salary/rates/payslips, role administration, posting, exports, payroll approval/payout; add finance commands separately |
| Payroll preparer — steward-approved employee/branch scope | `hr.employee.read`, `payroll.read`, `payroll.salary.read`, `payroll.prepare` | Approve own run, payout, system administration, salary export and finance access outside payroll |
| Payroll approver — independent employee/branch scope | `payroll.read`, `payroll.salary.read`, `payroll.approve` | Preparation, own-request approval, payout, terms changes, exports and role/delegation administration |
| Employee self-service | `hr.self-service`, `payroll.payslip.read-own`, `access.sessions.manage-own`, `access.preferences.read-own`, `settings.preferences.manage-own` | Any coworker's identity-sensitive fields, wages, bank details or payroll run |
| Temporary stock counter exception | Additional role with only `inventory.read`, `inventory.count.manage`, branch A, reason, reviewed start/end | Other branches, adjustment approval, costs; expiry removes these grants, not unrelated base-role permissions |

Payroll payout, sensitive grant stewardship and policy/delegation approval are separately assigned functions, not inherited by the system administrator, finance reader or payroll preparer. Salary-bearing identity recovery requires independent protected-channel verification; no Login as user or admin-set-password takeover is allowed. Broad roles must be split/replaced before applying an exception intended to reduce access.

## Acceptance and implementation status

Required implementation evidence: guessed page/API/object IDs denied; read-only page cannot mutate; unknown field/method denies; restricted salary/cost fields absent from DTO/error/history/print/export and query dimensions; scope checked on counts/joins/jobs/downloads; grant expiry and revocation affect live decisions and preview; no indirect self-escalation or settings-admin payroll bypass; PKR immutable; no offline risky queue; machine compatibility and browser CSRF retained.

Implementation acceptance requires coverage of all 33 slugs, the four general-settings codes, invoice/tax/printing owner boundaries, preview linkage and reused permission names. Settings contracts and screens are specified in the [general-settings backend](../general-settings/README.md) and [frontend](../../frontend/features/general-settings/README.md) designs. This proposed registry does not establish implementation, security-test or deployment completion.
