# Warranty and repairs — backend design

> **Core-first delivery priority (8 December 2026):** E1 after core owners and selected custody/WIP/claim gates. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/warranty-repairs/README.md) · [Frontend](../../frontend/features/warranty-repairs/README.md) · [Architecture](../../architecture.md)

## Module boundary
- Optional Phase-2 `RepairJobService`, `CustodyService`, `EstimateService`, `ConsentService` and `SupplierClaimService` own workflow, not operational balances.
- `WarrantyEntitlementQuery` reads POS's captured policy/start/serial; catalog defaults never overwrite historical entitlement.
- Inventory owns part reservations/issues/returns/MWA and batch safety; customer-owned intake never calls a stock-receive method.
- POS owns customer billing/tenders/refunds/cash; credit AR, purchase AP/approved supplier credits and asynchronous Phase-2 GL remain distinct owners.
- [Owner handoffs](../../contracts/owner-handoffs.md) specifies POS pre-issued-part billing and source allocation; specified does not mean implemented, and repair activation remains gated on that owner integration.
- All tenant/branch IDs are session-authorized; monetary/quantity JSON fields are decimal strings with shared precision and UTC audit timestamps.

## Records and constraints
- `repair_job(id,tenant_id,branch_id,number,customer_id,sale_line_id?,state,assignee_id,version)` has unique tenant/branch number.
- `repair_item(id,job_id,variant_id?,model,serial_text?,serial_ref?,ownership,condition,evidence_refs)` preserves intake identity rather than editing inventory serials.
- Active identified customer item guard is unique by tenant/verified identity; external serial collisions require explicit investigation, not name-based merging.
- `repair_custody_event(id,item_id,from_party,to_party,from_location,to_location,ack_ref,occurred_at,operation_id)` is append-only and source-unique.
- `repair_entitlement(job_id,policy_snapshot_ref,claim_at,decision,reason,assessor,evidence_ref)` keeps each assessed revision.
- `repair_estimate(id,job_id,revision,parts,labor,tax,customer_amount,covered_amount,valid_until,hash,state)` is immutable once offered.
- `repair_consent(id,estimate_id,estimate_hash,decision,approved_max,evidence_ref,recorded_by,occurred_at)` never applies to a later revision implicitly.
- `repair_part_use(id,job_id,variant_id,base_qty,reservation_ref,movement_ref,cost_ref,disposition,operation_id)` references inventory, not copied mutable stock.
- `repair_serial_change(id,job_id,removed_serial_ref,installed_serial_ref,source_ref,reason,warranty_policy_ref)` preserves lineage and installed-item uniqueness.
- `repair_claim(id,job_id,supplier_id,receipt_ref?,state,requested_remedy,purchase_credit_ref?,version)` contains no AP balance.
- `repair_billing_link(job_id,estimate_revision,pos_invoice_id?,consumption_allocation_refs,financial_disposition)` is unique by approved billable slice.
- Index tenant/branch/state/updatedAt/ID, assigned technician, serial identity, custody item/time and supplier claim/state; evidence uses protected owner-managed references.

## Read contracts
- All paths below start `/api/v1`; [browser session](../../contracts/browser-session.md) and [read models](../../contracts/read-models.md) apply.
- Every collection/history DTO sketch extends shared `Page<T> = {items:T[],nextCursor:string|null,asOf:timestamp,sourceWatermark?:string,completeness:COMPLETE|LAGGING|PARTIAL}`. Collections accept `cursor`/`limit` (50 default, 200 maximum), stable ID-tiebroken sorting and `400 CURSOR_INVALID`; custody adds current-custodian metadata to the page envelope.
- Detail DTOs extend shared `Detail<T>` with `id,version,state,allowedActions` and matching `ETag`; capabilities remain additional metadata. Async status reads extend the shared job schema, including its `operationId` reference, not a renamed Operation field.
- `GET /repairs/jobs?branchId=&state=&assigneeId=&serial=&cursor=` -> `{items:[id,number,state,custodian,dueAt,version],nextCursor,asOf}`.
- `GET /repairs/jobs/{id}` -> `{job,items,entitlement,estimate,consent,parts,billingLinks,claimRefs,capabilities,version}` with `ETag` and masked costs.
- `GET /repairs/jobs/{id}/history?cursor=` -> `{items:[action,actorId,reason,occurredAt,operationId,sourceRefs],nextCursor}`.
- `GET /repairs/jobs/{id}/custody?cursor=` -> `Page<{itemRefs,from,to,ackRef,occurredAt}> & {currentCustodian}`; intake item detail remains on the job read.
- `GET /repairs/jobs/{id}/estimates/{revision}` -> `{lines,totals,validUntil,hash,consent,version}`; historic prices are not recalculated.
- `GET /repairs/warranty-entitlements?saleLineId=&serial=&claimAt=` -> `{policySnapshot,startAt,endAt,coverage,decision,missingEvidence}` under source-read permission.
- `GET /repairs/claims?branchId=&supplierId=&state=&cursor=` and `GET /repairs/claims/{id}` return claim/source/remedy/credit/custody references and version.
- `GET /repairs/claims/{id}/history?cursor=` returns append-only supplier decisions, evidence references, actors and operation IDs.

## Command contracts
- `POST /repairs/jobs` `{branchId,customerId,saleLineId?,items:[variantId?,model,serial?,condition,accessories,evidenceRefs],fault,promisedAt}` -> `201 {jobId,number,state:INTAKE,custodyReceiptRef,version}`.
- `PATCH /repairs/jobs/{id}` `{assigneeId?,faultDetails?,promisedAt?}` -> `{version,state}`; identity corrections require audited review, not silent serial replacement.
- `POST /repairs/jobs/{id}/assessments` `{decision,policySnapshotRef?,diagnosis,evidenceRefs,reason,exceptionApprovalId?}` -> `{assessmentId,state,version}`.
- `POST /repairs/jobs/{id}/estimates` `{parts:[variantId,unitId,quantity,unitPrice],labor:[serviceVariantId,quantity,rate],coveredAmount,taxPolicyRef,validUntil,scope,reason}` -> `{revision,hash,totals,state:AWAITING_CONSENT,version}`.
- `POST /repairs/jobs/{id}/consents` `{estimateRevision,estimateHash,decision,approvedMax,evidenceRef,customerAcknowledgedAt}` -> `{consentId,state,version}`.
- `POST /repairs/jobs/{id}/start` `{estimateRevision,consentId}` -> `{state:IN_REPAIR,version}`; expired/revoked consent blocks start.
- `POST /repairs/jobs/{id}/parts/reserve` `{estimateRevision,lines:[variantId,unitId,quantity]}` -> `{reservationRefs,availability,version}` via inventory.
- `POST /repairs/jobs/{id}/parts/issue` `{estimateRevision,consentId,lines:[variantId,quantity,unitId,reservationId?,lotId?,serialIds?]}` -> `{partUseIds,movementIds,costRefs,version}`.
- `POST /repairs/jobs/{id}/parts/returns` `{partUseId,quantity,disposition,reason}` -> `{returnMovementId,remainingUsedQty,version}` via inventory provenance/cap checks.
- `POST /repairs/jobs/{id}/serial-replacements` `{removedSerialRef,installedSerialRef,partUseId,resolutionRef,reason,warrantyPolicyRef}` -> `{lineageId,version}`; it cannot itself issue stock.
- `POST /repairs/jobs/{id}/custody-transfers` `{itemIds,fromCustodianRef,toCustodianRef,toLocationRef,ackRef,reason}` -> `{eventIds,currentCustodian,version}`.
- `POST /repairs/jobs/{id}/complete` `{testResults,estimateRevision,partsDisposition,qualityApprovalId?}` -> `{state:READY,billableSnapshot,version}`.
- `POST /repairs/jobs/{id}/prepare-billing` `{estimateRevision,registerId,shiftId,requestedTenders,onAccountAmount?}` -> `{posCartId,checkoutHash,expiresAt,totals,requiredActions}` through POS's pre-issued-part billing preparation; no stock is issued or money posted by preparation.
- `POST /repairs/jobs/{id}/billing` `{estimateRevision,registerId,shiftId,checkoutHash,tenders,onAccountAmount?,approvalId?}` -> `{invoiceId?,financialDisposition,refundState?,version}` through POS.
- `POST /repairs/jobs/{id}/handover` `{itemIds,recipientRef,ackRef,accessoryChecklist}` -> `{state:DELIVERED,custodyEventIds,version}`; `/close` `{reason}` checks zero unresolved local obligations.
- `POST /repairs/jobs/{id}/cancel` `{reason,partsDisposition,financialResolutionRef?,handoverRef?}` -> `{state,remainingObligations,version}`, never deletes effects.
- `POST /repairs/jobs/{id}/claims` `{supplierId,receiptRef?,itemIds,requestedRemedy,evidenceRefs}` -> `201 {claimId,state:PREPARED,version}`.
- `POST /repairs/claims/{id}/send` `{custodyTransferRef,evidenceRefs,supplierDestinationRef}` -> `202 {submissionId,state,version}`; outbox acknowledgement advances to `SENT`, and claim detail/history expose submission progress without duplicating physical custody transfer.
- `POST /repairs/claims/{id}/decisions` `{decision,supplierReference,evidenceRef,purchaseCreditRef?,replacementReceiptRef?,reason}` -> `{state,ownerSourceRefs,version}`.
- Claims move `PREPARED -> SENT -> ACCEPTED|REJECTED -> RESOLVED`; only owner-verified purchase/receipt outcomes satisfy monetary/replacement resolution.

## Transactions, money and state
- Job lifecycle is `INTAKE -> ASSESSING -> AWAITING_CONSENT -> AUTHORIZED -> IN_REPAIR -> READY -> DELIVERED -> CLOSED`, with explicit hold/parts/supplier/declined/cancel states.
- Revisions/consent require `If-Match`; lock safety/branch/credit gates before document/payment guards, then inventory cost/pool/reservations in global order.
- Part issue atomically records inventory movement/MWA, job consumption, consent check, audit/outbox and operation result; source uniqueness prevents repeated issue.
- Merchant part movements use `sourcePurpose:REPAIR_WIP`; stock-to-WIP is recognized once, not ordinary sale COGS. Billed slices produce source-unique `RepairCostRecognized` for WIP-to-COGS; covered unbilled work transfers WIP to configured warranty/service expense without a fictitious sale.
- `PosRepairBillingPort` is a required owner extension: invoice billable parts with immutable already-issued movement/cost allocations, not a new stock issue.
- The public preparation facade resolves approved consumption/service/customer references into `PosRepairBillingPort.prepare` as specified in owner handoffs; register billing against its actual persisted POS cart/review revision. There is no public `skipStock` flag or arbitrary external movement shortcut.
- The owner port caps each consumption slice's billed quantity, rechecks approved customer amount and posts service/parts revenue, tenders/cash/AR once.
- Unused-part returns reverse the original issue/WIP; billed customer returns instead use POS original-line guards and one condition/quarantine-aware receipt. A billed slice cannot also be returned as unused job stock; missing GL mappings block accounting and mark reporting incomplete, never duplicate inventory expense.
- Separate customer-supplied parts and covered work from billable merchant parts; covered part cost uses inventory source facts without fake zero-cash receipts.
- Whole-item replacement calls POS exchange/warranty-resolution and inventory issue through one source transaction; lineage links, never mutates, the original serial sale.
- Supplier AP changes occur only through purchase credits; intake, expected reimbursement and claim acceptance alone have no ledger effect.
- Custody handover is atomic with acknowledgement/history, but external supplier delivery/notifications use stable-reference outbox, not I/O while locks are held.

## Recovery, errors and access
- Follow [operation recovery](../../contracts/operation-recovery.md): `POST /operations` with a stable registration `Idempotency-Key` and `{operationType,sourceType,sourceId,sourceVersion,branchId?}` returns `201 Operation`; uncertain registration reuses that registration key or source/action discovery.
- `Operation` uses `id,operationType,sourceType,sourceId,sourceVersion,branchId?,state,commandKey,createdAt,updatedAt,version,result?{resourceType,resourceId,resourceVersion},safeErrorCode?,nextCheckAt?,allowedActions[]`; no `operationId` response field. Bind domain `Operation-Id: Operation.id`, `Idempotency-Key: Operation.commandKey` and applicable `If-Match`.
- Stable client source UUID/version zero is only for allowlisted draft/resource creation, with create-permission/scope checks and registered UUID uniqueness. Registration has no business side effects, including custody intake; parts issue, billing, refunds and other financial posts require the actual persisted owner draft/review and current revision.
- Final response commits with business effects; external pending work uses outbox and `RECONCILING`, never a second billing/refund key after timeout.
- Scoped authoritative `GET /operations?branchId=&sourceType=&sourceId=&cursor=` returns shared `Page<Operation>`; `GET /operations/{id}` returns `Operation`, with separate authorization of result reads.
- States follow `PREPARED -> RUNNING -> SUCCEEDED|FAILED|RECONCILING`, `RECONCILING -> SUCCEEDED|FAILED`, `PREPARED -> CANCELLED`; terminal results are immutable. `FAILED` requires owner-proven absence of a successful effect needing reconciliation, not a transport timeout.
- Shared problem envelope `{type,status,code,title,correlationId,fieldErrors}` uses `401/403`, scoped `404`, `428 PRECONDITION_REQUIRED`, `412 VERSION_CONFLICT` and `409 IDEMPOTENCY_PAYLOAD_MISMATCH|OPERATION_BINDING_MISMATCH|SOURCE_OPERATION_ACTIVE`; no separate `message`/`retryable` envelope.
- `409 CONSENT_STALE|CUSTODY_CONFLICT|PART_ALREADY_BILLED|PART_RETURN_LIMIT|FINANCIAL_UNRESOLVED|CLAIM_SOURCE_MISMATCH`; `422 SERIAL_REQUIRED|ESTIMATE_LIMIT|UNSAFE_PART|EVIDENCE_REQUIRED`.
- Enforce branch intake/diagnose/estimate/consent/parts/handover/claims/audit grants; exception approval, cost and export rights are separate, and no UI action bypasses safety.
- Protected evidence/contact fields use scoped references and redacted audit; publish `RepairPartConsumed`, `RepairReady`, `CustodyTransferred` via deduplicated outbox without reposting inventory.

## Verification and activation limits
- Test customer intake/custody has zero stock/MWA/AP effect, serial collision review, evidence access and consent bound to exact estimate hash.
- Test concurrent issue/return/bill/close with PostgreSQL locks, source uniqueness, no double part decrement and rollback on stale consent/safety blocks.
- Test replaced-serial lineage, supplier rejection/credit, labor-only and covered closure, lost handover response and external refund reconciliation.
- Repair activation requires implemented POS pre-issued-part billing and custody evidence contracts plus [pilot acceptance](../../pilot-acceptance.md); no unsupported port is assumed deployed.
