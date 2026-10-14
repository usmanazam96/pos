# Business read contracts and endpoint registry

[Shared read conventions](read-models.md) · [Operation recovery](operation-recovery.md) · [Browser session](browser-session.md)

## Status, compatibility and notation

This is an accepted **proposed implementation contract**, not a claim that these endpoints exist in application code. Existing documented routes, methods and response fields remain compatible. New fields are additive; new paged child reads do not silently remove existing embedded arrays. Implementations must document bounds for legacy embedded responses and support child cursors before clients migrate. No application code or endpoint deployment is implied by this review.

New browser workflows adopt the registered-operation and stronger version-precondition profile as one release-gated contract. Additional required browser intent IDs/headers must not silently break existing machine integrations: retain their documented payloads and idempotency behavior until explicit migration, or negotiate a new contract version before changing required fields. Authorization, source uniqueness and domain safety remain mandatory in every profile.

Every path below is relative to `/api/v1`. Tables are the read endpoint registry for the ten owned modules; their linked backend additions own mutations, operation types and invariants. A row listing several paths registers each explicitly. No generic cross-module CRUD, search, job executor or financial repair API is introduced.

### Shared request and response schemas

- `Id` is a UUID string; `Version` is a nonnegative integer revision as in shared OpenAPI, transported as a quoted strong ETag in `If-Match`; `Date` is `YYYY-MM-DD`; `Instant` is UTC ISO-8601. Clients treat versions as concurrency tokens rather than calculating the next value. `Money` and `Qty` are decimal strings, never JSON floats. Monetary fields are PKR unless an existing contract explicitly includes currency. `?` means optional; `null` means known absence/unknown as described, not a redacted zero.
- `ListRequest = {cursor?:string,limit?:integer=50[1..200],sort?:string}` plus only filters in the endpoint row. Default sort is `createdAt:desc,id:desc` for documents/jobs, `code:asc,id:asc` for masters and `occurredAt:asc,id:asc` for history. Tables explicitly override this where appropriate. Invalid filters, ranges, sort values or mixed cursors return `400`; signed cursors bind exact authorized filters, sort, snapshot, epoch and expiry. Collection snapshots preserve ordering under concurrent writes; expired/mismatched cursor is `400 CURSOR_INVALID`, not silent restart.
- `Page<T> = {items:T[],nextCursor:string|null,asOf:Instant,sourceWatermark?:string,completeness:COMPLETE|LAGGING|PARTIAL}` from the shared convention. Any named extra totals are for the whole filtered snapshot, not a page sum. Totals carry the same scope/cutoff; unauthorized totals are omitted. Explicit unauthorized branch filters fail, rather than silently narrowing a requested financial total.
- `Resource = {id:Id,version:Version,state:string,allowedActions:string[]}`; details include this and return strong `ETag`. `allowedActions` are owner-defined action identifiers, never reusable grants. Lists carry `id,version,state` plus the declared summary fields. `Ref = {resourceType:string,resourceId:Id,resourceVersion?:Version}` contains no arbitrary URL. Linked reads independently authorize the source.
- `History = {id:Id,version:Version,occurredAt:Instant,actor:{id:Id,label:string},action:string,reason?:string,sourceRefs:Ref[],operationId?:Id}`; redacted actor labels/field categories replace private payloads. Every history route takes `ListRequest` and optional `from,to` instants, and returns `Page<History>` unless a richer row is named. Historical source facts stay immutable.
- `Job = {id:Id,version:Version,type:string,state:string,allowedActions:string[],createdAt:Instant,updatedAt:Instant,progress?:{completed:integer,total:integer|null},safeErrorCode?:string,operationId:Id,resultRef?:Ref,nextCheckAt?:Instant}`; detail returns ETag for guarded cancellation. Calculation states are `QUEUED|RUNNING|SUCCEEDED|FAILED|CANCELLED`; export states are `QUEUED|RUNNING|READY|FAILED|CANCELLED|EXPIRED`. Domain workflow state and operation state are distinct. Workers checkpoint a frozen input snapshot, reauthorize current requester scope, and never report successful partial activation. An absent progress total is not zero.
- `ExportJob = Job & {snapshotId:string,format:string,rowCount?:integer,expiresAt:Instant,downloadPath?:string}`. Paths are same-origin, allowlisted authenticated streams; `409 EXPORT_NOT_READY`, `410 EXPORT_EXPIRED`, and live `403/404` apply. No permanent object-store bearer URL, browser-generated unpermissioned export, or silent row truncation. Generation and download check requested fields, scope and purpose again; CSV neutralizes formula-like text and preserves Unicode.
- `Freshness = {generatedAt:Instant,sourceWatermarks:[{feed:string,partition:string,watermark:string,observedAt:Instant,lagSeconds:integer|null,gap:boolean}],completeness:UNAVAILABLE|PARTIAL|PROVISIONAL|COMPLETE,missingFeeds:string[],reasonCodes:string[]}`. This business completeness differs from transport page completeness. Null financial data includes a reason; a complete zero is an actual decimal zero.

Use primary/strong reads for draft versions, operations and financial posting outcomes. Projection reads disclose freshness and are never proof that a payment failed. All paths enforce live tenant/object/branch/field authorization before filtering, paging, totals or replay. `404` hides inaccessible IDs; `403` denies forbidden actions on visible resources. Authenticated responses are `no-store`; restricted fields are omitted, not fetched into a hidden UI. Edits use `If-Match` (`428` missing, `412` stale). Browser unsafe requests use the shared cookie/CSRF contract.

## Purchase management

Owner and write contracts: [purchase management](../features/purchase-management/README.md#review-contract-completion).

| GET path | Additional request filters | Response |
| --- | --- | --- |
| `/purchase/suppliers` | `query?,active?,branchId?`; code/name allowlist sort | `Page<SupplierSummary>` |
| `/purchase/suppliers/{id}` | authorized `branchId?` for optional AP composition | `SupplierDetail` |
| `/purchase/suppliers/{id}/history` | history bounds | `Page<History>` |
| `/purchase/orders` | `branchId,supplierId?,state?,expectedFrom?,expectedTo?,query?` | `Page<OrderSummary>` |
| `/purchase/orders/{id}` | none | `OrderDetail` |
| `/purchase/orders/{id}/lines` | `revision?,variantId?`; sort `lineNumber,id` | `Page<OrderLine>` |
| `/purchase/orders/{id}/revisions` | none; revision descending | `Page<{revision,approvedAt?,actor,reason?,totals,sourceRefs}>` |
| `/purchase/orders/{id}/revisions/{revision}` | none | immutable `OrderDetail` at revision |
| `/purchase/orders/{id}/history` | history bounds | `Page<History>` |
| `/purchase/receipts` | `branchId,orderId?,supplierId?,state?,from?,to?` business dates | `Page<ReceiptSummary>` |
| `/purchase/receipts/{id}` | none | `ReceiptDetail` |
| `/purchase/receipts/{id}/lines` | none; `lineNumber,id` | `Page<ReceiptLine>` |
| `/purchase/receipts/{id}/history` | history bounds | `Page<History>` |
| `/purchase/supplier-invoices` | `branchId,supplierId?,state?,dueFrom?,dueTo?` | `Page<InvoiceSummary>` |
| `/purchase/supplier-invoices/{id}` | none | `InvoiceDetail` |
| `/purchase/supplier-invoices/{id}/matches` | none | `Page<InvoiceMatch>` |
| `/purchase/supplier-invoices/{id}/history` | history bounds | `Page<History>` |
| `/purchase/payments` | `branchId,supplierId?,state?,from?,to?` business dates | `Page<PaymentSummary>` |
| `/purchase/payments/{id}` | none | `PaymentDetail` |
| `/purchase/payments/{id}/allocations` | none | `Page<PaymentAllocation>` |
| `/purchase/payments/{id}/history` | history bounds | `Page<History>` |
| `/purchase/suppliers/{id}/open-items` | `branchIds,asOf,recordedThrough?,dueBefore?,kind?` | `Page<OpenItem> & {currency,cutoff,totalOutstandingPkr,unappliedAdvancePkr}` |
| `/purchase/delivery-jobs/{id}` | none | `Job & {orderId,revision,channel,deliveryState,attemptCount,deliveredAt?}`; no second PO issue |
| `/purchase/supplier-drafts/{id}` | none | `Resource & {proposedProfile,duplicateCandidates,createdAt}` |
| `/purchase/payment-intents/{id}` | none | `Resource & {supplierId,branchId,amount,method,allocations,unappliedAdvanceAmount,operationId?,paymentId?}` |
| `/purchase/order-generation-requests/{id}` | none | `Resource & {approvedAllocationIds,allocationVersions,selectionHash,createdAt,operationId?,orders:[{id,supplierId,deliveryBranchId,lineIds}],sourceLinks}` |
| `/purchase/reports` | existing `report,branchIds,supplierId?,dates,cursor,format`; additive `limit` | existing report response, with typed rows below and `Freshness` |

`SupplierSummary={id,version,state,code?,displayName,city?,maskedContact,termsCode,active}`. `SupplierDetail=Resource & {legalName,displayName,contacts,addresses,taxIds?,paymentTerms:{days,dueRule},active,duplicateCandidates:[{id,reasonCodes}],apSummary?:{outstandingPkr,asOf,branchIds}}`; bank/tax/AP fields require separate grants.

`OrderSummary={id,version,state,number?,supplierId,branchId,locationId,expectedDate,approvedRevision?,currency,totalPkr?,orderedBaseQty,acceptedBaseQty,cancelledBaseQty,remainingBaseQty}`. Quantity totals are only meaningful per unit; for mixed units return `quantitiesByUnit` instead of a false scalar sum. `OrderDetail=Resource & {number?,supplierId,branchId,locationId,terms,expectedDate,currency,revision,approvedRevision?,totals?:{netPkr,taxPkr,totalPkr},lineCount,linesNextCursor?,approvalRefs:Ref[],operationIds:Id[]}` plus existing embedded lines where contracted. `OrderLine={id,lineNumber,variantId,unitId,conversionVersion,factor,orderedQty,orderedBaseQty,acceptedBaseQty,rejectedBaseQty,cancelledBaseQty,returnedBaseQty,remainingBaseQty,unitCost?,discount?,tax?,allocationId?,offerVersion?,tolerance,revision}`.

`ReceiptSummary={id,version,state,number?,orderId,supplierId,branchId,locationId,businessDate,postedAt?}`. `ReceiptDetail=Resource & {number?,orderId,approvedOrderRevision,supplierId,branchId,locationId,deliveryNote,discrepancies:[{id,reason,approvalRef?}],movementIds:Id[],lineCount,linesNextCursor?,operationId?}`. `ReceiptLine={id,lineNumber,poLineId,unitId,factor,actualQty,acceptedQty,rejectedQty,acceptedBaseQty,weight?:{gross,tare,net,unit,source},allocations:[{id,lotId?,serialId?,qualityState,baseQty,receiptProvenanceId,returnableBaseQty}],unitCost?}`. Large tracking allocations use `/purchase/receipts/{id}/lines/{lineId}/allocations` with `ListRequest` and the same allocation DTO, not an unbounded serial array.

`InvoiceSummary={id,version,state,supplierId,branchId,externalNumber,invoiceDate,dueDate,totalPkr,outstandingPkr}`. `InvoiceDetail=Resource & InvoiceSummary & {normalizedExternalNumber,matchSummary:{matchedPkr,variancePkr,approvalRequired},taxPkr,chargesPkr,approvalRef?,apEntryId?,matchesNextCursor?}`. `InvoiceMatch={id,invoiceLineId,orderRevision,receiptLineId,matchedBaseQty,matchedPkr,priceVariancePkr,quantityVarianceBaseQty,approvalRef?}`.

`PaymentSummary={id,version,state,supplierId,branchId,amountPkr,allocatedPkr,unappliedPkr,method,businessDate,maskedReference}`. `PaymentDetail=Resource & PaymentSummary & {operationId,intentId?,providerState?:PENDING|CONFIRMED|RECONCILING|FAILED,verifiedAt?,apEntryId?,cashMovementId?,allocationsNextCursor?}`. `PaymentAllocation={id,openItemId,amountPkr,effectiveDate,reversalOfId?,sourceRef}`. `OpenItem={id,kind:INVOICE|CREDIT|ADVANCE,sourceRef,branchId,documentDate,dueDate?,originalPkr,allocatedPkr,outstandingPkr,version}`. Payable totals are ledger-derived, not editable supplier totals.

Report row schemas: `open-orders=OrderSummary`; `matching={invoiceId,receiptId,orderedBaseQty,acceptedBaseQty,matchedBaseQty,unitId,variancePkr}`; `payables=OpenItem`; `returns={returnId,receiptId,allocationId,baseQty,unitId,creditId?,creditState}`; `spend={supplierId,branchId,currency,invoicePkr,creditPkr,netSpendPkr}`. Existing `rows,totals,nextCursor` names remain; report exports additionally follow the reporting export contract with an owner-authorized purchase snapshot.

## Supplier sourcing

Owner: [supplier sourcing](../features/supplier-sourcing/README.md#review-contract-completion).

| GET path | Filters | Response |
| --- | --- | --- |
| `/supplier-catalogs/{supplierId}/items` | existing `branch,manufacturer,category,filter`; additive `branchId,manufacturerId,categoryId,query,eligibility,cursor,limit`; aliases must agree | `Page<CoverageItem>` |
| `/supplier-catalogs/{supplierId}/rules` | `branchId?,manufacturerId?,state?` | `Page<CoverageRule>` |
| `/supplier-catalogs/{supplierId}/rules/{id}` | none | `Resource & CoverageRule & {approvedBy?,approvedAt?,memberCount}` |
| `/supplier-catalogs/{supplierId}/rules/{id}/members` | `state?,variantId?` | `Page<CoverageItem>` at rule revision |
| `/supplier-catalogs/{supplierId}/history` | history bounds | `Page<History>` |
| `/supplier-catalogs/{supplierId}/previews/{id}` | none | `CoveragePreview` |
| `/supplier-catalogs/{supplierId}/previews/{id}/items` | `outcome?`; sort `variantId,id` | `Page<CoveragePreviewRow>` pinned to preview hash |
| `/supplier-catalogs/{supplierId}/jobs/{id}` | none | `Job & {previewId,reviewedHash,appliedCount,rejectedCount,ruleIds:Id[]}` |
| `/supplier-offers` | `supplierId?,variantId?,branchId?,state?,validAt?` | `Page<OfferSummary>` |
| `/supplier-offers/{id}` | none | `Resource & OfferDetail` |
| `/supplier-offers/{id}/history` | history bounds | `Page<History>` |
| `/purchase-demands` | `branchId,locationId?,state?,neededFrom?,neededTo?,sourceType?,sourceId?` | `Page<DemandSummary>` |
| `/purchase-demands/{id}` | none | `Resource & DemandSummary & {lineCount,linesNextCursor?,reviewHash?,sourceRefs:Ref[]}` |
| `/purchase-demands/{id}/lines` | `variantId?`; sort `lineNumber,id` | `Page<DemandLine>` |
| `/purchase-demands/{id}/options` | existing `branch,currency`; additive `branchId,lineId,cursor,limit` | `Page<OfferOption>`; preserves existing normalized options representation |
| `/purchase-demands/{id}/history` | history bounds | `Page<History>` |
| `/sourcing-allocations` | `demandId?,demandLineId?,branchId,supplierId?,state?` | `Page<Allocation>` |
| `/sourcing-allocations/{id}` | none | `Resource & Allocation & {generationKey?,sourceRefs:Ref[]}` |
| `/sourcing-allocations/{id}/history` | history bounds | `Page<History>` |

`CoverageItem={id,variantId,productId,manufacturerId?,brandId?,eligibility:ELIGIBLE|BLOCKED|PENDING,reasonCodes:string[],provenance:[{kind,sourceId,version,state}],purchaseUnits:[{unitId,factor,conversionVersion}],offerIds:Id[],observation?:{status,reportedQty?,unitId,source,observedAt,validUntil?}}`. Fields exposing costs require cost permission; supplier-facing views never include competing quotes.

`CoverageRule={id,version,state,supplierId,manufacturerId,branchIds,mode:SNAPSHOT|ONGOING_REVIEWED,effectiveFrom,effectiveTo?,memberCount}`. `CoveragePreview=Resource & {supplierId,selectionMode:ALL_CURRENT|SELECTED,manufacturerId?,branchIds,includeFutureItems,selectionHash,catalogRevision,ruleVersions,expiresAt,counts:{matched,added,excluded,pending,unchanged,rejected},itemsNextCursor?,jobId?}`. `CoveragePreviewRow={id,productId,variantId,catalogVersion,outcome:ADD|EXCLUDE|PENDING|UNCHANGED|REJECT,reasonCodes,existingProvenance}`. Preview stores expanded variant IDs, not a live filter; each page uses the same selection hash. Existing preview `hash`, new `selectionHash` and apply `reviewedHash` refer to the same canonical manifest digest, never three independently computed hashes.

`OfferSummary={id,version,state,supplierId,variantId,unitId,conversionVersion,validFrom,validTo,currency,unitPrice?}`; `OfferDetail=OfferSummary & {supplierItemCode,factor,tiers:[{fromBaseQty,toBaseQty?,unitPrice}],discount,taxBasis,moq,orderMultiple,leadTimeDays,promisedShelfLifeDays,quoteRef}`. `OfferOption={id,demandLineId,supplierId,offerId?,offerVersion?,eligible,reasonCodes,normalizedCostPkr?:string|null,costUnknownReason?,baseUnit,moq,orderMultiple,observation?,freshness}`.

`DemandSummary={id,version,state,branchId,locationId,neededBy,sourceType,sourceId,lineCount}`. `DemandLine={id,lineNumber,variantId,baseUnit,requestedBaseQty,approvedSurplusBaseQty,allocatedBaseQty,fulfilledBaseQty,unallocatedBaseQty,sourceRefs:Ref[]}`. `Allocation={id,version,state,demandLineId,supplierId,offerId,offerVersion,unitId,factor,orderedQty,allocatedBaseQty,receivedBaseQty,cancelledBaseQty,releasableBaseQty,poId?,poLineId?,operationId?}`; received quantity is progress within consumption, never added again.

## Supplier order planning

Owner: [supplier order planning](../features/supplier-order-planning/README.md#review-contract-completion).

| GET path | Filters | Response |
| --- | --- | --- |
| `/supplier-order-plans` | `branchId,locationId?,supplierId?,state?,from?,to?` creation dates | `Page<PlanSummary>` |
| `/supplier-order-plans/{id}` | none | existing detail plus `Resource & PlanDetail` |
| `/supplier-order-plans/{id}/revisions` | none; revision descending | `Page<PlanRevision>` |
| `/supplier-order-plans/{id}/revisions/{revision}` | none | immutable `PlanDetail` |
| `/supplier-order-plans/{id}/revisions/{revision}/lines` | `variantId?,mode?,selected?,blocked?`; sort `lineNumber,id` | `Page<PlanLine>` including zero/blocked candidates |
| `/supplier-order-plans/{id}/revisions/{revision}/sources` | existing `line,cursor`; additive `lineId,role,limit` | `Page<PlanSource>` |
| `/supplier-order-plans/{id}/history` | history bounds | `Page<History>` |
| `/supplier-order-plans/{id}/demand-candidates` | `lineId,revision` | `Page<{id,demandId,demandLineId,version,sourceRef,requestedBaseQty,allocatedBaseQty,fulfilledBaseQty,reusableBaseQty,overlapReason}>` |
| `/supplier-order-plans/{id}/changes` | `fromRevision,toRevision` | `Page<{id,lineId,field,oldValue,newValue,sourceRef,material,reasonCode}>`; permitted fields only |
| `/supplier-order-plans/{id}/conversions` | `revision?` | `Page<{id,revision,lineId,demandId,allocationId,orderId,orderLineId,baseQty,operationId}>` |
| `/supplier-order-plans/{id}/calculation-jobs` | `state?,revision?` | `Page<CalculationJob>` |
| `/supplier-order-plans/{id}/calculation-jobs/{jobId}` | none | `CalculationJob` |
| `/supplier-order-plans/{id}/exports` | `state?,revision?` | `Page<ExportJob>` |
| `/supplier-order-plans/{id}/exports/{jobId}` | none | `ExportJob & {planId,revision,label:DRAFT_PREVIEW\|REVIEWED_PREVIEW}` |
| `/supplier-order-plans/{id}/exports/{jobId}/download` | none | authorized private stream, never issued PO |

`PlanSummary={id,version,state,supplierId,branchId,locationId,neededBy,currentRevision,calculatedAt?,sourceCompleteness}`. `PlanRevision={id,revision,state,calculatedAt,algorithmVersion,sourceWatermark,sourceHash,reviewHash?,reviewedBy?,reviewedAt?,selectedLineCount}`. `PlanDetail=PlanSummary & {historyStart,historyEnd,timezone,calendarDays,coverageDays,horizonEnd,algorithmVersion,sourceHash,reviewHash?,warnings:string[],lineCount,linesNextCursor?,activeCalculationJobId?,operationIds:Id[]}`.

`PlanLine={id,lineNumber,variantId,baseUnit,mode,selected,inputs:{safetyQty?,minimum?,target?,requiredStockLevel?,exactPurchaseQty?},soldBaseQty,returnedBaseQty,netSoldBaseQty,dailyRate,forecastBaseQty,physicalBaseQty,eligibleBaseQty,committedBaseQty,incomingBaseQty,unreservedDemandBaseQty,projectedBaseQty,existingAllocationIds:Id[],rawSuggestedBaseQty,selectedBaseQty,roundedPurchaseQty,roundedBaseQty,surplusBaseQty,purchaseUnitId,factor,conversionVersion,offerVersion?,estimatedCostPkr?,overrideReason?,approvalRefs:Ref[],reasonCodes,sourceCompleteness}`. Unknown inputs/outputs are nullable with reasons, including daily rate when history is incomplete.

`PlanSource={id,lineId,role:SALE|RETURN|STOCK|COMMITMENT|INCOMING|DEMAND|POLICY|OFFER,sourceRef,capturedFactor?,includedBaseQty?,excluded:boolean,reasonCode?,businessDate?,snapshotManifestRef?}`. `CalculationJob=Job & {planId,inputRevision,resultRevision?,algorithmVersion,snapshotHash,sourceCompleteness,blockingIssueCount}`. Review hash binds revision/source manifest/selection/override approvals; new source differences invalidate it, not silently alter a reviewed revision.

## Customer management

Owner: [customer management](../features/customer-management/README.md#review-contract-completion).

| GET path | Filters | Response |
| --- | --- | --- |
| `/customers` | existing `query,branchId,status,cursor,limit`; bounded name/code or exact normalized contact | `Page<CustomerSummary>` |
| `/customers/{id}` | none | `Resource & CustomerDetail` |
| `/customers/{id}/history` | history bounds | `Page<History>` |
| `/customers/{id}/tier-assignments` | `effectiveAt?`; sort `effectiveFrom,id` | `Page<TierAssignment>` |
| `/customers/{id}/consents` | `channel?,purpose?,effectiveAt?` | `Page<ConsentDecision>`; latest per channel/purpose, missing promotional decision means deny |
| `/customers/{id}/consents/history` | `channel?,purpose?`, history bounds | `Page<ConsentDecision>` ordered `occurredAt,id` |
| `/customers/{id}/duplicate-candidates` | none | `Page<{id,customerId,maskedLabel,reasonCodes,reviewState}>` |
| `/customer-tiers` | `active?`; code sort | `Page<{id,version,code,name,active,pricingPolicyRef?}>` |
| `/customer-tiers/{id}` | none | `Resource & {code,name,active,pricingPolicyRef?,effectiveFrom,effectiveTo?}` |
| `/customer-merges` | `branchId,customerId?,state?` | `Page<MergeSummary>` |
| `/customer-merges/{id}` | none | `Resource & MergeDetail` |
| `/customer-merges/{id}/history` | history bounds | `Page<History>` |
| `/customers/{id}/privacy-requests` | `state?,kind?` | `Page<PrivacyRequest>` |
| `/customers/{id}/privacy-requests/{requestId}` | none | `Resource & PrivacyRequest & {jobId?,decisionHash?,decisions,retainedCategories,erasedCategories}` |
| `/customers/{id}/privacy-requests/{requestId}/history` | history bounds | `Page<History>` |
| `/customers/privacy-jobs/{id}` | none | `Job & {requestId,retainedCategories,erasedCategories}`; no erased values |
| `/customers/exports` and `/customers/exports/{id}` | list: `branchId?,state?`; detail: none | `Page<ExportJob>` / `ExportJob` |
| `/customers/exports/{id}/download` | none | existing protected stream |
| `/customers/imports/{id}` | none | `Job & {externalSystem,dryRun,counts:{created,duplicate,rejected},rowsNextCursor?}` |
| `/customers/imports/{id}/rows` | `outcome?`; sort `rowNumber,id` | `Page<{id,rowNumber,externalId,outcome,customerId?,reasonCodes}>`, masked external identity where needed |
| `/customers/{id}/notes` | existing cursor plus limit | `Page<{id,createdAt,actor,body,visibility}>`, independent notes grant |
| `/customers/{id}/checkout-context` | existing `branchId,businessAt` | existing canonical ID/status/tier versions/identity snapshot/optional credit status |

`CustomerSummary={id,version,code,displayName,maskedContact,status,tierId?}`. `CustomerDetail={code,type,displayName,legalName?,contacts:[{id,kind,maskedValue,value?,primary}],addresses?,taxIdentifiers?,scopeKind,branchIds,status,effectiveTier?:TierAssignment,creditSummary?,canonicalId?}`; sensitive values require independent field grants. `TierAssignment={id,version,tierId,effectiveFrom,effectiveTo?,recordedAt,actorId,reason,supersedesId?}`. `ConsentDecision={id,channel,purpose,status,source,occurredAt,recordedAt,evidenceRef?,effectiveStatus,reasonCode?}`; evidence references require authorized retrieval and contain no plaintext contact.

`MergeSummary={id,version,state,sourceCustomerId,targetCustomerId,planHash,requestedAt}`. `MergeDetail=MergeSummary & {sourceVersion,targetVersion,fieldChoices:[{fieldPath,selectedSource,reason}],conflicts:[{category,reasonCode,resolved}],reconciledScope:{scopeKind,branchIds},creditReconciliationRequired,creditReconciliationId?,approvalRef?,canonicalCustomerId?,aliasIds:Id[],operationId?}`. Do not return restricted financial snapshots merely because customer merge is allowed. `PrivacyRequest={id,version,state,customerId,kind,requestedAt,reason,retentionDecision?,approvedBy?,completedAt?}`; decisions identify category, `ERASE|ANONYMIZE|RETAIN`, reason/policy version and legal-hold reference, not an invented legal retention period.

## Credit management

Owner: [credit management](../features/credit-management/README.md#review-contract-completion).

| GET path | Filters | Response |
| --- | --- | --- |
| `/credit/accounts` | `branchId,query?,status?,overdue?` | `Page<CreditSummary>`; no unauthorized merchant-wide totals |
| `/credit/customers/{customerId}` | existing scope | existing exposure fields plus version/actions and policy refs |
| `/credit/customers/{id}/policies` | `effectiveAt?` | `Page<CreditPolicy>` |
| `/credit/customers/{id}/history` | history bounds | `Page<History>` |
| `/credit/customers/{id}/open-invoices` | `branchIds,asOf?,dueBefore?`; sort `dueDate,id` | `Page<CreditInvoice> & {cutoff,totalOutstandingPkr}` |
| `/credit/receipts` | `branchId,customerId?,state?,from?,to?` business dates | `Page<CollectionSummary>` |
| `/credit/receipts/{id}` | none | `Resource & CollectionDetail` |
| `/credit/receipts/{id}/allocations` | none | `Page<{id,invoiceId,amountPkr,effectiveDate,reversalOfId?,entryId}>` |
| `/credit/receipts/{id}/history` | history bounds | `Page<History>` |
| `/credit/receipts/{id}/allocation-suggestions` | `cursor?,limit?` | `Page<{id,invoiceId,dueDate,outstandingPkr,suggestedPkr,invoiceVersion}> & {receiptVersion,unappliedPkr}` |
| `/credit/collection-intents/{id}` | none | `Resource & {customerId,branchId,amountPkr,channel,businessDate,allocations,operationId?,receiptId?}` |
| `/credit/adjustments` and `/credit/adjustments/{id}` | list: `branchId,customerId?,state?` | `Page<Adjustment>` / `Resource & Adjustment` |
| `/credit/adjustments/{id}/history` | history bounds | `Page<History>` |
| `/credit/overrides` and `/credit/overrides/{id}` | list: `branchId,customerId?,orderId?,state?` | `Page<Override>` / `Resource & Override` |
| `/credit/merge-reconciliations/{id}` | none | `Resource & MergeReconciliation`, finance only |
| `/credit/customers/{id}/statement` | existing `asOf,recordedThrough,branchIds,cursor`; additive `from,limit` | existing `entries` plus `openingPkr,closingPkr,unappliedPkr,cutoff,nextCursor,snapshotId` with `StatementEntry` rows |
| `/credit/aging` | existing `asOf,branchIds,cursor`; additive `recordedThrough,limit` | existing bucket rows/totals/cutoff/nextCursor plus `snapshotId,Freshness` |
| `/credit/exports` and `/credit/exports/{id}` | list: `branchId?,state?` | `Page<ExportJob>` / `ExportJob` |
| `/credit/exports/{id}/download` | none | protected statement/aging stream |

`CreditSummary={id,version,customerId,maskedCustomerLabel,status,policyVersion,scope,limitPkr?,postedUnpaidPkr?,committedPkr?,availablePkr?,unappliedPkr?,asOf}`; enforcement may see merchant-wide exposure internally without exposing it to a limited branch user. `CreditPolicy={id,version,limitPkr,termsDays?,dueRule?,overdueRule,scope,branchIds,effectiveFrom,effectiveTo?,approvalRef,reason}`. `CreditInvoice={id,version,customerId,branchId,sourceRef,businessDate,dueDate,originalPkr,allocatedPkr,outstandingPkr}`.

`CollectionSummary={id,version,state,receiptNumber?,customerId,branchId,businessDate,channel,amountPkr,allocatedPkr,unappliedPkr,maskedReference}`. `CollectionDetail=CollectionSummary & {operationId,intentId?,providerState?:PENDING|CONFIRMED|RECONCILING|FAILED,entryId?,fundingSourceId?,reversalEntryId?,allocationsNextCursor?,verifiedAt?}`. `Adjustment={id,version,state,customerId,branchId,kind,amountPkr,targetInvoiceId?,businessDate,reason,createdBy,approvedBy?,entryId?}`. `Override={id,version,state,customerId,branchId,orderId,allowedExposurePkr,reason,expiresAt,requestedBy,approvedBy?,consumedAt?}`.

`StatementEntry={id,sourceRef,kind,businessDate,recordedAt,dueDate?,signedAmountPkr,runningBalancePkr,allocationRefs:Ref[],reversalOfId?}`. Opening/closing/running balances share fixed business-date and recorded-through cutoffs across pages; opening is before `from` (or ledger inception), closing through `asOf`, not a fresh recalculation per page. `MergeReconciliation={id,version,state,sourceAccountId,targetAccountId,sourceVersions,exposureSnapshot:{openInvoicePkr,unappliedPkr,committedPkr},policyDecision:{limitPkr,termsRule,holdDisposition,scope},conflicts,approvedBy?,expiresAt,consumedAt?,mergeId}`. Never sum limits or erase source debts.

## Accounting

Owner: [accounting](../features/accounting/README.md#review-contract-completion).

| GET path | Filters | Response |
| --- | --- | --- |
| `/accounting/accounts` and `/accounting/accounts/{id}` | list: `query?,type?,active?,parentId?,controlKind?`; code sort | `Page<Account>` / `Resource & Account` |
| `/accounting/accounts/{id}/history` | history bounds | `Page<History>` |
| `/accounting/posting-rules` and `/accounting/posting-rules/{id}` | list: `sourceKind?,postingKind?,effectiveAt?,jurisdiction?,tenderCode?` | `Page<PostingRule>` / `Resource & PostingRule` |
| `/accounting/posting-rules/{id}/history` | history bounds | `Page<History>` |
| `/accounting/periods` and `/accounting/periods/{id}` | list: `from?,to?,state?`; sort `startDate,id` | `Page<Period>` / `Resource & Period` |
| `/accounting/periods/{id}/close-checks` | `branchIds` | `{periodId,version,checkedAt,expectedWatermarks,checks:[{code,state,blocking,sourceRef?,count}],canClose}` |
| `/accounting/periods/{id}/history` | history bounds | `Page<History>` |
| `/accounting/expenses` and `/accounting/expenses/{id}` | list: `branchId,state?,from?,to?,accountId?` | `Page<Expense>` / `Resource & Expense & {payee?:string}`; unmasked edit value only with payee read/edit grant |
| `/accounting/expenses/{id}/history` | history bounds | `Page<History>` |
| `/accounting/journals` and `/accounting/journals/{id}` | existing branch/date/account/cursor; additive `limit,sourceType,sourceId` | existing list/entry fields; line DTO below and additive `linesNextCursor` |
| `/accounting/journals/{id}/lines` | none; sort `lineNumber,id` | `Page<JournalLine>` |
| `/accounting/bank-accounts` | `branchId,active?` | `Page<{id,version,code,label,maskedNumber,accountId,branchId,active}>` |
| `/accounting/bank-transfers` and `/accounting/bank-transfers/{id}` | list: `branchId,state?,from?,to?` | `Page<BankTransfer>` / `Resource & BankTransfer` |
| `/accounting/statement-imports` and `/accounting/statement-imports/{id}` | list: `branchId,bankAccountId?,state?` | `Page<StatementImport>` / `Resource & StatementImport` |
| `/accounting/statement-imports/{id}/lines` | `matchState?`; sort `valueDate,id` | `Page<StatementLine>` |
| `/accounting/statement-import-jobs/{id}` | none | `Job & {requestId,statementImportId?,counts:{accepted,duplicate,rejected},dryRun}` |
| `/accounting/statement-import-jobs/{id}/rows` | `outcome?`; sort `rowNumber,id` | `Page<{id,rowNumber,outcome,statementLineId?,safeErrorCode?}>`; no raw bank payload |
| `/accounting/reconciliations` and `/accounting/reconciliations/{id}` | list: `branchId,accountId?,state?,from?,to?` | `Page<Reconciliation>` / `Resource & Reconciliation` |
| `/accounting/reconciliations/{id}/candidates` | `side:STATEMENT\|JOURNAL,query?,unmatchedOnly?` | `Page<MatchCandidate>` pinned to reconciliation version |
| `/accounting/reconciliations/{id}/matches` | none | `Page<{id,statementLineId,journalLineId,matchedPkr,version}>` |
| `/accounting/reconciliations/{id}/history` | history bounds | `Page<History>` |
| `/accounting/source-postings` and `/accounting/source-postings/{id}` | list: `branchId,state?,sourceType?,sourceId?` | `Page<{id,version,state,sourceType,sourceId,postingKind,safeErrorCode?,journalId?,updatedAt}>` / same detail plus `sourceVersion,attempts,nextAttemptAt?` |
| `/accounting/cutover-manifests/{id}` | none | `Resource & {cutoffByBranch,sourceWatermarks,openingJournalId?,approvedBy?,hash,reconciliationRefs:Ref[]}` |
| `/accounting/accounts/{id}/statement` | `branchIds,from,to,recordedThrough?,cursor?,limit?` | `{snapshotId,accountId,currency,openingPkr,entries:AccountStatementRow[],closingPkr,cutoff,nextCursor,freshness}` |
| `/accounting/reports/trial-balance` | existing `branchIds,from,to`; additive `cursor,limit,recordedThrough` | existing rows/totals/completeness/watermarks plus `snapshotId,nextCursor` |
| `/accounting/exports` and `/accounting/exports/{id}` | list: `branchId?,state?` | `Page<ExportJob>` / `ExportJob` |
| `/accounting/exports/{id}/download` | none | protected GL/cashbook/expense/statement stream |
| `/accounting/job-requests/{id}` | none | `Resource & {kind:STATEMENT_IMPORT\|EXPORT,request,sourceHash,createdAt,operationId?,resultRef?}`; typed request is the corresponding backend command DTO |
| `/accounting/bank-transfer-intents/{id}` | none | `Resource & {fromBankId,toBankId,amountPkr,businessDate,maskedReference,approvalId?,operationId?,transferId?}` |

`Account={id,version,code,name,type,parentId?,active,controlKind?,leaf,postingAllowed}`. `PostingRule={id,version,sourceKind,postingKind,accountId,effectiveFrom,effectiveTo?,jurisdiction?,tenderCode?,published}`. `Period={id,version,state,startDate,endDate,closedBy?,closedAt?}`. `Expense={id,version,state,branchId,businessDate,maskedPayee,accountId,netPkr,taxPkr,totalPkr,fundingKind,fundingRef?,attachmentId?,createdBy,approvedBy?,journalId?,operationId?}`.

`JournalLine={id,lineNumber,accountId,debitPkr,creditPkr,partyId?,fundingRef?,memo?}`. `BankTransfer={id,version,state,fromBankId,toBankId,amountPkr,businessDate,maskedReference,journalIds,operationId?}`. `StatementImport={id,version,state,bankAccountId,branchId,externalStatementId,contentHash,from,to,openingPkr,closingPkr,lineCount,jobId?,duplicateCount,errorCount}`. `StatementLine={id,externalLineId,valueDate,signedAmountPkr,maskedReference,matchedPkr,remainingPkr,matchState}`. `Reconciliation={id,version,state,branchId,accountId,statementImportId,from,to,statementBalancePkr,ledgerBalancePkr,differencePkr,signedBy?,signedAt?,operationId?}`. `MatchCandidate={id,side,sourceRef,valueDate,signedAmountPkr,matchedPkr,remainingPkr,version,reasonCodes}`; matching never allocates AP/AR.

`AccountStatementRow={id,journalId,journalLineId,businessDate,postedAt,sourceRef,debitPkr,creditPkr,runningBalancePkr}`. Signed balances use debit minus credit with explicit account normal-side metadata; cutoff and opening/closing totals stay fixed across pages. Missing costs/unreconciled feeds remain labeled and cannot produce final P&L; this addition does not enable a P&L endpoint.

## HR

Owner: [HR](../features/hr/README.md#review-contract-completion).

| GET path | Filters | Response |
| --- | --- | --- |
| `/hr/employees` and `/hr/employees/{id}` | list: `branchId,query?,status?`; employee code sort | `Page<EmployeeSummary>` / existing permitted profile plus version/actions |
| `/hr/employees/{id}/history` | history bounds | `Page<History>` without salary |
| `/hr/employees/{id}/terms` | `effectiveAt?,from?,to?` | `Page<EmploymentTerms> & {timelineVersion}` plus timeline ETag; separate salary/terms grants |
| `/hr/employees/{id}/terms/{termsId}` | none | `Resource & EmploymentTerms` |
| `/hr/shift-assignments` and `/hr/shift-assignments/{id}` | list: `branchId,employeeId?,from,to,state?` instants | `Page<Shift>` / `Resource & Shift` |
| `/hr/attendance/punches` | `branchId,employeeId?,from,to,exception?`; sort `occurredAt,id` | `Page<Punch>` |
| `/hr/attendance/corrections/{id}` | none | `Resource & {sessionId,punchId?,proposedValues,reason,requestedBy,approvedBy?,timesheetRevision?}` |
| `/hr/timesheets` and `/hr/timesheets/{id}` | list: `branchId,employeeId?,periodFrom?,periodTo?,state?` | `Page<Timesheet>` / `Resource & Timesheet` |
| `/hr/timesheets/{id}/rows` | none; sort `businessDate,id` | `Page<{id,businessDate,shiftId?,punchIds,regularHours,overtimeHours,absenceHours,correctionRefs,policyVersion,exceptionIds}>` |
| `/hr/timesheets/{id}/history` | history bounds | `Page<History>` |
| `/hr/leave-requests` and `/hr/leave-requests/{id}` | list: `branchId,employeeId?,from?,to?,state?` | `Page<LeaveRequest>` / `Resource & LeaveRequest` |
| `/hr/leave-requests/{id}/history` | history bounds | `Page<History>` |
| `/hr/me/profile`, `/hr/me/punches`, `/hr/me/leave-requests` | self derived from session; punches/leave accept date bounds and list request | own masked profile / `Page<Punch>` / `Page<LeaveRequest>` |
| `/hr/me/leave-balances` | existing `asOf` | existing own policy/accrued/used/available/unit fields |
| `/hr/payroll-runs` and `/hr/payroll-runs/{id}` | list: `scopeKind,branchIds,periodFrom?,periodTo?,kind?,state?` | `Page<PayrollRun>` / `Resource & PayrollRun` |
| `/hr/payroll-runs/{id}/items` | `employeeId?,payoutState?` | `Page<PayrollItem>` |
| `/hr/payroll-runs/{id}/items/{itemId}/components` | none; sort `effectiveFrom,id` | `Page<PayrollComponent>` |
| `/hr/payroll-runs/{id}/history` | history bounds | `Page<History>` with salary-redacted metadata |
| `/hr/payroll-runs/{id}/payouts` and `/hr/payroll-payouts/{id}` | list: `employeeId?,state?` | `Page<Payout>` / `Resource & Payout` |
| `/hr/payroll-payouts/{id}/history` | history bounds | `Page<History>` |
| `/hr/payroll-runs/{id}/payout-intents/{intentId}` | none | `Resource & {runId,calculationVersion,items,sourceHash,operationId?,payoutIds}`; payroll-only |
| `/hr/payroll-adjustments` and `/hr/payroll-adjustments/{id}` | list: `branchId,employeeId?,state?,originalItemId?` | `Page<PayrollAdjustment>` / `Resource & PayrollAdjustment` |
| `/hr/payroll-adjustments/{id}/history` | history bounds | `Page<History>` |
| `/hr/me/payslips` and `/hr/me/payslips/{id}` | existing period filters plus list request | `Page<{id,runId,periodStart,periodEnd,netPkr,payoutState}>` / existing own itemized locked pay with masked bank/profile |

`EmployeeSummary={id,version,employeeCode,displayName,homeBranchId,authorizedBranchIds,status,hireDate,terminationDate?}`; never salary/bank/national ID. `EmploymentTerms={id,version,employeeId,validFrom,validTo?,payBasis,ratePkr,currency,payFrequency,standardHours,policyVersion,overtimePolicyId,leavePolicyId,taxPolicyId,supersedesId?,recordedAt}`. `Shift={id,version,state,employeeId,branchId,startsAt,endsAt,zoneId,startOffset,endOffset,businessDate}`. `Punch={id,employeeId,branchId,deviceId,sourceId,kind,occurredAt,receivedAt,sessionId?,exceptionIds}`.

`Timesheet={id,version,state,revision,employeeId,branchId,periodStart,periodEnd,regularHours,overtimeHours,absenceHours,blockingExceptions:[{id,kind,state}],submittedBy?,approvedBy?,rowsNextCursor?}`. `LeaveRequest={id,version,state,employeeId,branchId,policyId,startsAt,endsAt,units,unit,reason?,requestedBy,approvedBy?,payrollAdjustmentRequired,adjustmentId?}`; private reasons require assigned scope and field permission.

`PayrollRun={id,version,state,scopeKind:BRANCH|ORGANIZATION,branchIds,periodStart,periodEnd,kind:REGULAR|OFF_CYCLE,calculationVersion?,sourceFingerprint?,preparedBy,approvedBy?,lockedAt?,totals?:{grossPkr,deductionsPkr,advancesPkr,netPkr,paidPkr,inFlightPkr,outstandingPkr},blockingIssues:[{employeeId?,code}],itemsNextCursor?}`. `PayrollItem={id,employeeId,payingBranchId,grossPkr,deductionsPkr,advancesPkr,netPkr,paidPkr,inFlightPkr,outstandingPkr,payoutState,componentCount}`. `PayrollComponent={id,branchId,earningKind,units,ratePkr,amountPkr,effectiveFrom,effectiveTo,termsVersion,policyVersion,sourceRefs:Ref[],originalComponentId?}`.

`Payout={id,version,state,runId,employeeId,amountPkr,channel,maskedReference,providerState?,attemptId,operationId,acceptedAt?,verifiedAt?,fundingSourceId?,safeErrorCode?}`. `PayrollAdjustment={id,version,state,employeeId,branchId,originalItemId,originalComponentIds,components:[{kind,units,ratePkr,amountPkr}],reason,createdBy,approvedBy?,consumedRunId?}`. Payout state `PENDING_VERIFICATION` is not operation `FAILED`. Own payslip identity derives from authenticated employee binding, never an arbitrary employee query parameter.

## User access and shortcuts

Owner: [user access](../features/user-access/README.md#review-contract-completion), including the full shortcut write/validation contract. Browser session routes are owned by the [shared adapter](browser-session.md); existing machine/mobile token routes remain compatible.

| GET path | Filters | Response |
| --- | --- | --- |
| `/access/users` and `/access/users/{id}` | list: `query?,status?,branchId?` | `Page<UserSummary>` / `Resource & UserSummary & {verifiedAt?,createdAt,lastLoginAt?,authorizationEpoch}` |
| `/access/users/{id}/history` | history bounds | `Page<History>` |
| `/access/roles` and `/access/roles/{id}` | list: `query?,active?` | `Page<Role>` / `Resource & Role & {permissionCodes,delegationRequirements}` |
| `/access/roles/{id}/history` | history bounds | `Page<History>` |
| `/access/permissions` | `resource?,riskLevel?,delegableOnly?,branchId?`; code sort | `Page<Permission>` |
| `/access/users/{id}/grants` and `/access/grants/{id}` | list: `branchId?,state?,effectiveAt?` | `Page<Grant>` / `Resource & Grant` |
| `/access/grants/{id}/history` | history bounds | `Page<History>` |
| `/access/sessions` and `/access/sessions/{id}` | list: `userId?,state?,deviceId?`; own by default | `Page<Session>` / `Resource & Session` |
| `/access/approvals` and `/access/approvals/{id}` | list: `branchId?,state?,actionType?,targetId?,requestedBy?` | `Page<Approval>` / `Resource & Approval` |
| `/access/approvals/{id}/history` | history bounds | `Page<History>` |
| `/access/invitations/{userId}` | none | `{userId,version,status,expiresAt,deliveryState,maskedDestination,lastAttemptAt?,canResend}`; no challenge/token |
| `/access/me` and `/access/audit` | preserve existing contracts; audit adds limit | existing capability/bootstrap and redacted paginated audit |
| `/preferences/shortcuts?branchId={branchId}&tillId={tillId}` | both IDs required for till context; verified till/branch association | `EffectiveShortcuts` with composite ETag |
| `/shortcut-presets` and `/shortcut-presets/{id}` | list: `scopeKind?,branchId?,tillId?,active?` | `Page<ShortcutPreset>` / `Resource & ShortcutPreset` |
| `/shortcut-presets/{id}/history` | history bounds | `Page<History>` |

`UserSummary={id,version,displayName,maskedEmail?,maskedPhone?,status}`. `Role={id,version,name,description,systemDefined,active,pendingApproval}`. `Permission={id,code,resource,action,riskLevel,sensitivity,delegable,allowedScopeKinds,requiresIndependentApproval}`; delegation checks remain live. `Grant={id,version,userId,roleId,scopeKind,branchId?,effectiveFrom,effectiveTo?,state,grantedBy,approvedBy?,reason,revokedAt?}`. `Session={id,version,userId,deviceLabel,issuedAt,expiresAt,lastSeenAt,revokedAt?,state,current:boolean}`; no cookie/token/factor/IP secrets. `Approval={id,version,state,actionType,targetRef,targetVersion,branchIds,payloadHash,amountLimitPkr?,requesterId,approverId?,expiresAt,reason,consumedAt?,safeIntentSummary}`; safe summaries omit protected domain details unless separately granted.

`ShortcutBinding={actionId,scope:MODAL|COMPONENT|WORKSPACE|SHELL,chord:{key,ctrl,alt,shift,meta}|null,enabled,locked}`. `ShortcutPreset={id,version,name,scopeKind:SYSTEM|BRANCH|TILL,branchId?,tillId?,active,platformProfile,actionCatalogVersion,bindings:ShortcutBinding[]}`. `EffectiveShortcuts={branchId,tillId,userId,version,overrideVersion,presetChain:[{id,version,scopeKind}],actionCatalogVersion,platformProfile,bindings:[ShortcutBinding & {source:SYSTEM|BRANCH|TILL|USER,presetId?,available,disabledReason?}],actions:[{actionId,labelKey,scope,requiredCapability,bindable}],reservedChords,validationRulesVersion}`. Server allowlist metadata cannot authorize final payment/refund/approval execution. Bounds: at most 200 installed actions/bindings; oversize config is rejected, not truncated. User overrides are scoped to authenticated user and validated context, never arbitrary submitted ownerId.

## Multi-branch

Owner: [multi-branch](../features/multi-branch/README.md#review-contract-completion).

| GET path | Filters | Response |
| --- | --- | --- |
| `/branches` and `/branches/{id}` | list: `query?,status?`; code sort | existing items plus `Page<BranchSummary>` metadata / `Resource & BranchDetail` |
| `/branches/{id}/history` | history bounds | `Page<History>` |
| `/branches/{id}/settings` | `key?,effectiveAt?` | `Page<{id,version,key,value,effectiveFrom,effectiveTo?,updatedBy}>` |
| `/branches/{id}/resource-links` | `resourceType?,active?` | `Page<{id,version,resourceType,resourceId,label,status,ownerVersion}>`; bank references permission-gated |
| `/branches/{id}/price-overrides` | `skuId?,effectiveAt?` | `Page<{id,version,skuId,unitPricePkr,taxRuleId,effectiveFrom,effectiveTo?,reason}>` from pricing owner |
| `/branches/{id}/sale-context` | existing `registerId,businessAt` | existing business date/settings/catalog/tax/register contract |
| `/branches/{id}/closure-requests` and `/branches/{id}/closure-requests/{reviewId}` | list: `state?` | `Page<ClosureReview>` / `Resource & ClosureReview` |
| `/branches/{id}/closure-requests/{reviewId}/blockers` | `kind?,state?` | `Page<ClosureBlocker>` |
| `/branches/{id}/closure-requests/{reviewId}/history` | history bounds | `Page<History>` |
| `/transfers` and `/transfers/{id}` | existing endpoint/status/cursor; additive `branchId,from,to,limit` | `Page<TransferSummary>` / `Resource & TransferDetail` preserving existing embedded history |
| `/transfers/{id}/lines` | `skuId?`; sort `lineNumber,id` | `Page<TransferLine>` |
| `/transfers/{id}/dispatches` and `/transfers/{id}/dispatches/{dispatchId}` | list: `from?,to?` | `Page<Dispatch>` / `Dispatch` |
| `/transfers/{id}/receipts` and `/transfers/{id}/receipts/{receiptId}` | list: `from?,to?` | `Page<TransferReceipt>` / `TransferReceipt` |
| `/transfers/{id}/exceptions` and `/transfers/{id}/exceptions/{exceptionId}` | list: `state?,kind?` | `Page<CustodyException>` / `Resource & CustodyException` |
| `/transfers/{id}/history` | history bounds | `Page<History>` with both endpoint refs |

`BranchSummary={id,version,code,displayName,status,zoneId}`. `BranchDetail=BranchSummary & {legalName,address,province,businessDayCutoff,taxConfigId,openedAt,closedAt?,settingsVersion}`. `ClosureReview={id,version,state,branchId,reason,checkedAt,sourceWatermarks,blockingCount,continuedOwnershipCount,approvedBy?,canDeactivate}`. `ClosureBlocker={id,version,kind:DRAWER|RESERVATION|TRANSFER|OFFLINE_SYNC|UNSETTLED_OBLIGATION,sourceRef,state,blocking,resolutionOwnerId?,disposition?:RESOLVE|CONTINUED_OWNERSHIP,reason?,approvalRef?}`; owner source read still authorizes separately and retained obligations are not written off.

`TransferSummary={id,version,state,sourceBranchId,destinationBranchId,sourceLocationId,destinationLocationId,reference?,requestedAt,dispatchClosed}`. `TransferDetail=TransferSummary & {approvedSides,approvalRefs:Ref[],lineCount,linesNextCursor?,operationIds:Id[]}`. `TransferLine={id,lineNumber,skuId,unit,requestedQty,approvedQty,reservedRemainingQty,dispatchedQty,receivedGoodQty,resolvedLossQty,resolvedQuarantineQty,unresolvedTransitQty}`. `Dispatch={id,transferId,operationId,dispatchedAt,businessDate,lines:[{id,transferLineId,lotId?,qty,sourceMovementId,transitMovementId,costSnapshotId?}]}`. `TransferReceipt={id,transferId,dispatchId,operationId,receivedAt,businessDate,lines:[{id,dispatchLineId,goodQty,damagedQty,shortQty,destinationMovementId?,exceptionIds}]}`. Large dispatch/receipt details add `/transfers/{id}/dispatches/{dispatchId}/lines` and `/transfers/{id}/receipts/{receiptId}/lines`, each `Page` of its declared line DTO. `CustodyException={id,version,state,transferId,lineId,dispatchLineId,kind,qty,remainingQty,unit,reason,evidenceRef?,resolutionOwnerId?,approvedBy?,resolutionMovementId?}`.

## Reporting dashboard

Owner: [reporting](../features/reporting-dashboard/README.md#review-contract-completion). Keep `POST /reports/queries` and `POST /reports/drill-through` as existing read-only routes; do not rename them to GET.

| GET path | Filters | Response |
| --- | --- | --- |
| `/reports/definitions` | additive `reportType?,cursor?,limit?` | existing metric definitions plus `Page<MetricDefinition>` metadata |
| `/reports/catalog` | `branchIds?` | `{schemaVersion,reports:ReportSchema[],limits:{dashboardDays,exportDays,maxRows,maxBytes},generatedAt}` filtered by live capabilities |
| `/reports/snapshots/{id}` | additive `cursor?,limit?` | existing snapshot plus `ReportSnapshot` fields below |
| `/reports/snapshots` | `branchId?,reportType?,from?,to?` creation dates; own by default | `Page<{id,reportType,metricVersion,generation,generatedAt,completeness,expiresAt}>` |
| `/reports/snapshots/{id}/freshness` | none | `{snapshotId,generation,superseded:boolean,supersededAt?,latestAvailableWatermarks,originalFreshness:Freshness}`; no silent snapshot replacement |
| `/reports/exports` and `/reports/exports/{id}` | list: `branchId?,state?,reportType?` | `Page<ExportJob>` / existing status fields plus `ExportJob` |
| `/reports/exports/{id}/download` | none | existing protected CSV stream |
| `/reports/reconciliations` | existing branches/from/to; additive cursor/limit | existing differences/evidence with stable `Page` metadata |
| `/reports/rebuilds/{id}` | none | existing state/progress/error plus `{id,targetGeneration,sourceWatermarks,updatedAt,safeErrorCode?,operationId}` |
| `/reports/rebuild-requests/{id}` | none | `Resource & {feeds,branchIds,from,to,reason,sourceHash,createdAt,operationId?,resultRef?}` |

`MetricDefinition={id,code,version,unit,formula,sourceStatuses,denominatorRule,requiredFeeds,availability}`. `ReportSchema={reportType,schemaVersion,availability,allowedGroupBy:string[],filters:[{name,type,required,allowedValues?,maxItems?}],columns:[{key,type:ID|DATE|DECIMAL|INTEGER|TEXT|STATE,unit?,nullable,requiredCapability?}],allowedSorts,exportFields:string[],requiredFeeds,suppression:{enabled,minGroupSize?,reasonCode?}}`; unavailable modules disclose only safe availability, not privileged schema/field names. Dates/ranges are validated against server limits. Initial report types/rows:

| reportType | allowed groupBy | Concrete row fields (all carry stable `rowId,groupKey`) |
| --- | --- | --- |
| `SALES` | `BRANCH,BUSINESS_DATE,REGISTER` | `branchId?,businessDate?,registerId?,grossPkr,saleDiscountPkr,returnGrossPkr,returnDiscountPkr,netPkr,taxPkr,saleCount,averageBasketPkr:null\|Money` |
| `TENDERS` | `BRANCH,BUSINESS_DATE,METHOD` | `branchId?,businessDate?,method?,acceptedPkr,refundPkr,collectionInflowPkr,netTenderPkr` |
| `INVENTORY` | `BRANCH,LOCATION,SKU` | `branchId,locationId?,skuId,unit,physicalQty,eligibleQty,committedQty,availableQty,projectedQty,inTransitQty,asOf` |
| `SUPPLIER_COVERAGE` | `SUPPLIER,MANUFACTURER,SKU` | `supplierId,manufacturerId?,variantId,eligibility,reasonCodes,offerVersion?,normalizedCostPkr?,observedAt?` |
| `SOURCING_DEMAND` | `BRANCH,SUPPLIER,SKU` | `branchId,supplierId?,variantId,unit,requestedQty,approvedSurplusQty,allocatedQty,fulfilledQty,unallocatedQty` |
| `LOT_QUALITY` | `BRANCH,LOCATION,SKU,LOT,QUALITY` | `branchId,locationId,skuId,lotId,qualityState,unit,qty,expiryDate?,recallState,receiptRefs:Ref[]` |
| `AR_AGING` / `AP_AGING` | `BRANCH,PARTY` | `branchId?,partyId?,currentPkr,days1To30Pkr,days31To60Pkr,days61To90Pkr,over90Pkr,unappliedPkr` |
| `ACCOUNT_BALANCES` | `BRANCH,ACCOUNT` | `branchId?,accountId,debitPkr,creditPkr,balancePkr,costCompleteness` |
| `HR_ATTENDANCE` | `BRANCH,PERIOD` | `branchId,periodStart,periodEnd,approvedStaffCount,regularHours,overtimeHours,suppressed:boolean,suppressionReason?` |
| `PAYROLL_SUMMARY` | `BRANCH,PERIOD` | `branchId,periodStart,periodEnd,lockedStaffCount?,grossPkr?,netPkr?,suppressed:boolean,suppressionReason?`; never employee IDs |

These are proposed catalog identifiers, not claims about deployed enum values. Existing implementations, if any, must retain accepted report identifiers via explicit aliases. Filters are the existing query fields: business-date bounds, branches, register, SKU/category IDs, groupBy, timezone and metric version; supplier/manufacturer/quality/state filters are additive only for the corresponding schema. Invalid combinations fail `422`, not ignored filters. Stock/lot rows cannot be summed across dates; mixed units remain separate. Small-group suppression applies before totals, drill-through and export, including complementary groups that could reveal a suppressed value by subtraction.

`ReportSnapshot={snapshotId,reportType,rowSchemaVersion,metricVersion,generation:string,rows,cards,totals,definitions,generatedAt,sourceWatermarks,lagSeconds,completeness,missingFeeds,sourceCount,dateSemantics,nextCursor,expiresAt,superseded,suppression}` supplements the existing response. `generation` is opaque and pinned throughout paging/export; metadata can report newer availability without mutating stored totals. Cards retain value/unit/denominator/status/sourceCount with per-card `Freshness`; undefined or suppressed values are null with a reason, never zero. `groupKey` is opaque and snapshot-bound.

Drill-through accepts existing `{snapshotId,metricCode,groupKey,cursor?}` plus `limit?`; an optional `drillThroughToken` is a server-signed binding to those exact fields and authorization epoch, not authorization itself. Return existing `sourceRecords` plus `{sourceType,sourceId,businessDate,amountPkr?,sourceLink?:{routeName,params}}`; route names/parameter keys come from an installed internal route allowlist, never executable or external URLs. Permission loss fails the read, including cached snapshots and completed exports.

## Cross-module acceptance and parent join

Each module's requirements, backend additions and frontend acceptance scenarios bind the concrete schemas above to its workflow. Before implementation acceptance, verify cursor stability, reload with no saved sensitive payloads, stale `If-Match`, unknown outcome after commit, current authorization loss and restricted fields for each module. This documentation change does not execute tests or assert deployment readiness.

The parent integration must join this registry with `browser-session.md`, `operation-recovery.md`, `read-models.md` and `pilot-acceptance.md`: retain `PREPARED/RUNNING/SUCCEEDED/FAILED/RECONCILING/CANCELLED`, register before dispatch, use `Operation-Id` plus the registered `commandKey` as `Idempotency-Key`, and never retry an unknown financial outcome with a fresh identity. Module intent drafts below supply durable sources where create commands previously had no recoverable ID. No shared contract or index is modified by this work.
