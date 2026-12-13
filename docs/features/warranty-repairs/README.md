# Warranty and repairs

> **Core-first delivery priority (8 December 2026):** E1 after core owners and selected custody/WIP/claim gates. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Backend design](../../design/features/warranty-repairs/README.md) · [Frontend design](../../design/frontend/features/warranty-repairs/README.md)

## Scope and ownership
- Optional Phase-2 workflow for merchants servicing electronics, appliances or other repairable goods; generic Pakistan retail does not require a repair department.
- PKR is the operating currency; tax treatment and warranty terms are merchant-approved policies, not hard-coded statutory assumptions.
- These requirements describe planned behavior, not an implemented repair application.
- Product management supplies warranty policy defaults; POS captures the actual sold policy/start date and immutable invoice/serial references.
- Repair owns job, diagnosis, estimate, consent, custody and supplier-claim workflow; customer-owned intake is never merchant sale stock.
- Inventory alone owns merchant parts/reservations/stock/MWA; batch controls lot/serial safety and provenance.
- POS owns invoiced parts/labor, tenders, refunds and cash; credit owns AR, purchase owns supplier AP/credits, accounting consumes Phase-2 source events asynchronously.
- [Owner handoffs](../../design/contracts/owner-handoffs.md) specifies POS pre-issued-part billing and allocation; the contract is specified, not implemented, and activation requires tested owner integration without duplicate stock issue.
- [Online integration](../online-store-integration/README.md) retains channel orchestration; a repair job may link an online sale without recreating its payment workflow.

## Intake and custody
- Counter staff find the original invoice/serial or record an external purchase claim with evidence and an explicit unverified entitlement state.
- Record customer/contact, variant/model, serial/IMEI when applicable, fault, condition, accessories, photos/evidence references and promised inspection date.
- Intake produces a numbered custody receipt identifying each customer-owned item and accessory, condition and handover acknowledgement.
- Do not create inventory receipt, positive on-hand quantity, MWA value or supplier payable for customer-owned goods.
- A custody location is a service shelf/bin reference, not an inventory sellable location; movement requires actor, time and from/to acknowledgement.
- Record every handoff to technician, branch courier, supplier and customer; current custodian is derived from confirmed custody transitions.
- Duplicate active intake of the same identified item requires investigation; uncertain serial/model identity cannot be silently merged.
- External repairers receive only necessary contact/item details under approved disclosure; chain of custody remains visible while away.

## Entitlement and estimate
- Warranty assessment captures original policy revision, sold/start/end dates, covered faults, exclusions, evidence and assessor decision.
- Expiry is evaluated against the captured warranty policy and claim date, not current catalog duration or batch expiry.
- Missing proof or serial mismatch enters review; a supervisor can approve a documented commercial exception but cannot rewrite the original sale.
- Diagnosis records findings and proposed resolution: repair, supplier claim, replacement, no-fault-found or unrepaired return.
- Versioned estimate separates parts, labor/service, diagnostics, configured tax, customer contribution and supplier/merchant-covered amounts.
- Estimate includes validity, maximum customer payable, target date and treatment of replaced parts; unapproved charges cannot be hidden as miscellaneous labor.
- Obtain explicit customer consent to the exact estimate version/amount through signed, recorded or approved communication evidence.
- A higher price, changed scope or substitution beyond approved tolerance invalidates consent and requires a new estimate and approval.
- Declined estimates permit approved diagnostic fees only where prior consent covers them; refusal is not authorization to invoice the full repair.

## Work, parts and serials
- Technician assignment and start require appropriate job state, current consent and confirmed custody; record actual work and test results.
- Reserve merchant parts through inventory, not a repair-maintained balance; shortage can pause the job without promising available stock.
- Issuing a part to a job creates one source-unique inventory movement and MWA snapshot, linked to actual quantity and lot/serial.
- Parts returned unused follow inventory disposition/provenance rules; installed, damaged and unused parts are different outcomes.
- Labor is a non-stock service with duration/quantity, rate and approved scope; it never creates a stock movement.
- Customer-supplied parts remain separately marked custody items and cannot create merchant stock or a fabricated purchase cost.
- Record removed serial, installed serial, provenance, reason, technician and warranty consequence; never overwrite original sold serial identity.
- Merchant replacement goods require POS exchange/warranty-resolution and inventory owner commands; a replacement serial cannot be issued twice.
- Replaced customer property is returned or disposed only with recorded authority; do not automatically add removed parts to sellable inventory.
- Safety/recall/expiry checks apply at part issue and replacement; manager consent does not bypass a hard batch block.

## Supplier claims and financial closure
- Supplier claim records supplier, original purchase/receipt reference where available, defect, serial, evidence, requested remedy and custody shipment.
- Supplier acceptance, rejection, replacement and credit are separate recorded outcomes; expected credit is not a confirmed AP reduction.
- Purchase posts approved supplier credits/returns against eligible provenance; repair holds claim links and status only.
- A supplier replacement must use inventory/purchase receiving rules for merchant-owned goods or custody return for customer-owned goods.
- Final billing uses POS for approved customer-payable parts/labor and diagnostic fees; no repair wallet, second tender ledger or editable debt balance exists.
- Parts already issued to the job must not be issued again when invoiced; POS links the job consumption/cost reference through an explicit owner contract.
- Merchant part issue is stock-to-repair-WIP, not sale COGS; billing recognizes each consumed slice's WIP-to-COGS once, while covered work uses configured warranty/service expense. Unused-part reversals and billed POS returns cannot both restore the same slice.
- Warranty-covered work can close without a customer sale where policy allows; retain cost and supplier-claim evidence rather than fabricate cash receipt.
- Refunds reference original POS payment/return entitlement; an unresolved provider refund remains reconciling even if physical handover finishes.
- Close only after quality check, financial disposition and item/accessory handover acknowledgement; unfinished supplier claims remain visible independently.

## States and recoverability
- Job states: `INTAKE -> ASSESSING -> AWAITING_CONSENT -> AUTHORIZED -> IN_REPAIR -> READY -> DELIVERED -> CLOSED`.
- Explicit `ON_HOLD`, `AWAITING_PARTS`, `WITH_SUPPLIER`, `DECLINED` and `CANCELLED` retain custody and financial obligations; cancellation is not deletion.
- Cancellation after part issue requires disposition/reversal and any owed fee/refund; uncollected goods remain custody obligations, not abandoned inventory.
- Versions protect edits/consent; job and inventory guards serialize part issue, consumption return and competing completion commands.
- Follow [operation recovery](../../design/contracts/operation-recovery.md): registration returns `Operation.id` for `Operation-Id` and `Operation.commandKey` for domain `Idempotency-Key`, distinct from the registration key. State/version and `result{resourceType,resourceId,resourceVersion}` follow the shared schema; no `operationId` response alias.
- Stable client source UUID/version zero is only for allowlisted draft/resource creation with create-permission/scope checks and registered UUID uniqueness; registration has no business side effects, including custody intake. Parts issue, billing/refunds and financial posts require actual persisted owner drafts/reviews and current revisions.
- Scoped discovery/list/history extend shared [read-model](../../design/contracts/read-models.md) `Page<T>` including `asOf`, nullable `nextCursor`, optional `sourceWatermark` and `completeness`; details expose `allowedActions`/version. Errors use `{type,status,code,title,correlationId,fieldErrors}`.
- Never resubmit an unknown intake, part issue, billing or refund with a new key; final result commits with source records, external work uses reconciling outbox.
- Offline viewing cannot authorize work/stock/payment; no queued offline billing or automatic SMS resend implies completion.

## Permissions, reports and acceptance
- Distinct intake, diagnose, estimate, approve-exception, consent-record, parts-issue, handover, supplier-claim and audit grants are branch-scoped.
- Technicians see required item/fault data, not unrestricted customer balances, supplier costs or payment references; exports apply the same field filtering.
- List/detail/history include status, assignee, elapsed time, custody owner, estimate/consent revision and safe financial/source links.
- Reports separate overdue custody, waiting consent/parts, warranty decisions, repeat faults, parts/labor cost and unresolved supplier claims.
- Screens support barcode/serial scanning plus manual keyboard input, English/Urdu labels, accessible evidence alternatives and non-color state labels.
- Test intake of a customer serial leaves stock/MWA/AP unchanged; two active intake attempts cannot claim the same identified item silently.
- Test consent revocation/estimate revision races against work start and confirm no unauthorized parts/charges are posted.
- Test part issue retry, unused return, installed serial replacement and final POS billing without duplicate stock reduction.
- Test supplier rejection leaves AP unchanged; approved credit links purchase's posted source and cannot apply twice.
- Test lost handover/billing responses, partial payments, provider uncertainty and permission revocation without losing custody history.
- [Pilot acceptance](../../design/pilot-acceptance.md) must include end-to-end serial and custody reconciliation before activation; insurance, loan devices and automated legal disposal need separate scope.
