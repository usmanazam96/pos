# Regulated products backend design

11 December compliance owner: [classification and independent review](../../contracts/compliance-classification.md) now record explicit APPLICABLE/NOT_APPLICABLE decisions, review deadlines, immutable evidence, terminal withdrawal and advisory inspection. APPLICABLE still requires profile controls; both production tax/compliance readiness bindings deny. No catalog activation or trading authority is added. See implementation status for actual verification.



> **Core-first delivery priority (8 December 2026):** Mandatory applicable gate before affected trading; verified policy, never deferred to polish. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/regulated-products/README.md) · [Shared architecture](../../architecture.md)

## Read and recovery contracts
- [Counter reads](../../contracts/counter-reads.md#regulated-products) defines profile/version lists/details, branch license context, masked sale-record lists/details, verification polling and protected history projections. Documented contracts are not implemented endpoints; source, purpose and field permissions apply to every read.
- [Operation recovery](../../contracts/operation-recovery.md) provides durable operation registration and scoped discovery; mutations carry `Operation-Id` plus `Idempotency-Key`. Local result recording is atomic; unknown external verification reconciles its original provider reference without a blind new key.
- [Merchant onboarding](../merchant-onboarding/README.md) can show readiness blockers but cannot certify legality or waive the separate compliance reviewer. [Sales-order fulfillment](../sales-order-fulfillment/README.md) rechecks current regulated eligibility at fulfillment; reservation or payment never replaces it.

## Release gate and module ownership
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL and Flyway. These controls implement reviewed configuration, not a claim about current Pakistani law.
- Keep regulated trading disabled until a qualified local reviewer approves jurisdiction, product scope, business/staff licenses, required evidence, receipt identity and retention.
- No default universal CNIC, prescription, age threshold or retention period is invented. Unclassified ordinary goods do not gain these requirements when the module is enabled.
- `com.retail.compliance.application` contains `ProfileService`, `ApplicabilityResolver`, `EvidenceService`, `VerificationService`, `EntitlementService`, `PostingGuard` and `RetentionService`.
- `compliance.domain` contains versioned declarative rules and decisions; `compliance.api` uses protected DTOs; infrastructure provides encrypted storage and verified-provider adapters.
- Catalog owns product/variant compliance assignments; compliance owns policy versions, approval decisions, transaction evidence and entitlement usage.
- POS orchestrates checkout; inventory owns balances/reservations/MWA; batch owns lot identity, provenance and safety; presentation owns receipt labels subject to mandatory disclosure.
- Customer owns profile/loyalty and provides only allowed prefill; credit owns AR; HR supplies employment/credential status without payroll details. FBR submission is a separate integration.
- Unavailable compliance, unresolved applicability, missing authoritative history or unsupported offline checks fail closed for classified products.

## Persistence and integrity
All tables have UUID IDs and `tenant_id`; transaction evidence includes `branch_id`. Composite references include tenant and branch where the referenced record is branch-owned.
Amounts use `NUMERIC(19,2)`, quantities `NUMERIC(20,6)`, unit/intermediate prices `NUMERIC(24,8)` where present; cumulative rules use captured base quantities.
| Table | Fields, constraints and indexes |
| --- | --- |
| `compliance_profile` | stable code/classification, version guard; unique tenant/code; owns effective-version concurrency guard |
| `compliance_profile_version` | profile/revision, jurisdiction, operations, effective range, official source, reviewer/time, next review, status, rule schema, retention/offline policy; unique tenant/profile/revision |
| `compliance_profile_branch` | profile version, permitted branch and applicability metadata; unique tenant/version/branch |
| `compliance_field_definition` | profile version, stable field key/version, subject, type, condition, bounds, verification method, allowed viewers, masking/retention class; unique version/key |
| `compliance_branch_context` | branch jurisdiction, reviewed business-license references, active revision; unique tenant/branch |
| `compliance_credential_reference` | staff ID, issuer/reference, jurisdiction/scope, valid dates, verification result/as-of, protected source reference; no salary/bank fields |
| `compliance_sale_record` | branch/cart/invoice links, state, decision version, applied profile versions, actor, verifier/approver, verification time, rule result codes, version |
| `compliance_subject_value` | sale record, subject/field definition, ciphertext, key ID, permitted lookup token, verification result, retention class; no plaintext identity index |
| `compliance_evidence` | sale record, field key, encrypted object reference/hash, MIME, scan status, validity dates, legal-hold reference, retention deadline |
| `compliance_entitlement` | stable protected entitlement/subject token, rule scope, unit, period definition, authorized quantity, guard version; unique tenant/authority/token/rule/period identity |
| `compliance_consumption` | entitlement, invoice/line, base quantity, decision version, timestamp, reversal/correction reference; unique tenant/source-line/rule; append-only |
| `compliance_entitlement_guard` | entitlement/rule scope, consumed quantity/version; unique tenant/key, deliberately not branch-limited for cross-branch allowances |
| `compliance_decision` | record/version, evaluated context hash, policy versions, rule outcomes, expiresAt, separate approver, exception authorization; immutable after finalization |
| `compliance_correction` | original finalized record, approved correction payload reference, reason, actor/time; append-only |
| `compliance_access_audit` / `compliance_legal_hold` | record/action/actor/outcome/time without field values; hold scope, authority reference, start/release approval |
Use tenant-keyed HMAC lookup tokens only where matching is required; encrypt original values separately and restrict tokens as sensitive pseudonymous data.
Period/subject keys derive from verified policy, not arbitrary client input. Rolling-window rules lock a stable subject/rule guard and sum ledger entries for the applicable window.
Index consumption by tenant/entitlement/time; index sale records by tenant/branch/status/posted time, policy version and affected product/lot references.
Prevent overlapping active versions of the same profile/applicability scope using guarded approval plus exclusion constraints where scope is directly representable.
Combined profiles may intentionally overlap; the resolver combines them and blocks contradictions rather than choosing the least restrictive profile.

## REST contracts
Paths start `/api/v1`; tenant derives from the verified session. Branch, subject and field access are rechecked on every route and background task.
Editable drafts return `ETag` and require `If-Match`; mutation commands use `Idempotency-Key` unique by tenant/operation/key, canonical payload hash and stored response.
| Method/path | Request fields | Response fields |
| --- | --- | --- |
| `POST /compliance/profiles` | code, classification, jurisdiction, operations | 201: profileId, version, status=DRAFT |
| `POST /compliance/profiles/{id}/versions` | effectiveDates, branches, authoritySource, fields, rules, licenses, mandatoryInvoiceFields, retention, nextReviewAt | 201: versionId, revision, validationSummary |
| `POST /compliance/profile-versions/{id}/preview` | branchIds | 200: affectedCounts, missingLicenses, receiptConflicts, ruleConflicts, previewHash |
| `POST /compliance/profile-versions/{id}/approve` | previewHash, reason, reviewerAttestation | 200: versionId, status=APPROVED, activationState |
| `POST /compliance/profile-versions/{id}/suspend` | reason | 200: status=SUSPENDED, guardVersion |
| `PUT /compliance/branches/{id}/context` | jurisdiction, businessLicenseRefs, reviewRef | 200: version, activationState |
| `POST /compliance/checkout-requirements` | branchId, cartId, cartVersion | 200: appliedVersions, requiredFields, maskedPrefill, blockingCodes, disclosureRequirements |
| `POST /compliance/sale-records` | branchId, cartId, cartVersion, subjectValues, evidenceRefs, entitlementRefs | 201: recordId, status=DRAFT, maskedSummary, version |
| `PATCH /compliance/sale-records/{id}` | subjectValues/evidenceRefs to change, reason? | 200: version, maskedSummary, missingFields |
| `POST /compliance/evidence-uploads` | recordId, fieldKey, contentType, byteLength, checksum | 201: evidenceId, scopedUploadUrl, status=QUARANTINED |
| `POST /compliance/sale-records/{id}/verify` | method, fieldKeys, evidenceRefs, separateApprovalRef? | 200 or 202: verificationId, status, ruleOutcomes |
| `POST /compliance/sale-records/{id}/evaluate` | cartVersion, checkoutHash | 200: decisionId, contextHash, expiresAt, allowed, blockingCodes; not posting authorization forever |
| `GET /compliance/sale-records/{id}` | requestedFieldKeys?, purpose | 200: permitted masked/protected view, appliedVersions, evidence access summary |
| `POST /compliance/sale-records/{id}/corrections` | fields, reason, reviewRef | 201: correctionId, originalRecordId |
| `POST /compliance/entitlements/{id}/restorations` | returnId, baseQuantity, policyDecisionId, reason | 201: ledgerEntryId or policy prohibition error |
| `POST /compliance/legal-holds` | recordScope, authorityRef, reason | 201: holdId, status |
| `POST /compliance/reports/exports` | branchIds, period, product/classification/lot/operator/policy filters, unmasked, purpose | 202: exportId, authorizedFieldSet, status |
There is no public endpoint that directly marks a record FINALIZED or consumes an allowance; POS calls the module's guarded transactional interface.
Errors use `{code,message,fieldErrors,correlationId,retryable}` with field keys/rule codes, never identity values or evidence contents.
401/403 apply to auth/field access; 404 hides inaccessible records; 412 `VERSION_CONFLICT`; 409 `POLICY_CHANGED`, `ENTITLEMENT_EXHAUSTED`, `IDEMPOTENCY_PAYLOAD_MISMATCH`.
422: `APPLICABILITY_UNRESOLVED`, `CONTRADICTORY_RULES`, `EVIDENCE_REQUIRED`, `EVIDENCE_EXPIRED`, `SELLER_UNAUTHORIZED`, `LICENSE_INVALID`, `REVIEW_OVERDUE`, `SELF_APPROVAL`, `NON_WAIVABLE_RULE`, `RECEIPT_IDENTITY_CONFLICT`.
503 `COMPLIANCE_UNAVAILABLE` or `AUTHORITATIVE_HISTORY_UNAVAILABLE` blocks applicable posting; 409 `OFFLINE_UNSUPPORTED` has no cashier override.

## Lifecycle and rule evaluation
Profile versions transition `DRAFT -> APPROVED -> SUPERSEDED` or `SUSPENDED`; approved content changes require a new revision, not editing historical policy.
Approval requires a separate authorized reviewer and current official-source attestation; activation preview must surface products, tracking migrations, receipt conflicts and missing licenses.
At each check, resolve all assignments inherited product-to-variant plus applicable branch/jurisdiction/date/operation profiles; absence or contradiction blocks the affected line.
Use bounded declarative predicates over allowlisted field types/operators; forbid scripts, arbitrary SQL, external URLs and unbounded rule evaluation.
Required fields are collected only when the approved policy justifies them; an identifier requirement does not implicitly authorize collecting an identity scan.
Buyer and patient/recipient are distinct subjects. CRM prefill is a convenience and does not attest current age, identity, permit or prescription verification.
Evidence moves `QUARANTINED -> SCANNED -> VERIFIED` or `REJECTED`; an upload is not usable until file/type/security and policy verification succeed.
Sale records move `DRAFT -> VERIFIED -> FINALIZED` or `ABANDONED`; changed fields/cart/policy invalidate verification decisions tied to their previous context hash.
Evaluate aggregate quantities across split lines, packs and loose units using captured base factors and prior ledger usage in the policy-defined period.
Exceptions exist only for explicitly legally waivable configured rules with reason and a separate reviewer. Safety/expiry/recall and statutory non-waivable restrictions never have an override.
Returning goods links original evidence/lot and applies current handling rules. Refund does not restore allowance unless an explicit approved rule creates a linked compensating ledger entry.
Exchanges require fresh sale-side checks; removing regulated lines allows ordinary checkout after recalculation while abandoned evidence follows draft retention.

## Atomic posting and external verification
POS validates before external payment capture/authorization and again inside final posting; holds and quotes grant no durable authorization.
Provider verification/payment I/O occurs outside DB locks. Persist signed/verifiable results with context, expiry and source; final posting checks freshness, revocation and policy eligibility.
If a configured rule needs a live guarantee that the provider cannot supply safely, keep that operation disabled rather than claiming atomicity with an external service.
`PostingGuard` joins the POS sale/stock/reservation/credit transaction with no `REQUIRES_NEW`; receipt identity, entitlement consumption and evidence linkage commit together.
Acquire shared profile/branch/staff guard locks in the agreed module order, then entitlement guards sorted by stable key; suspension/credential updates take corresponding exclusive guards.
This makes policy change versus posting have a defined commit order. Re-read status/review/license validity under guards; cached approval alone cannot authorize posting.
Lock/create unique entitlement guards before cumulative usage checks, including cross-branch registers; rolling-period sums use authoritative usage, never a lagging report projection.
Persist immutable decision, consumption entries, invoice references, audit, outbox and idempotent response in one transaction; failed stock/credit/compliance checks roll everything back.
External payment already approved/captured on a failed posting follows POS void/refund reconciliation. Evidence drafts remain under retention; there is no unrecorded completed sale.
Catalog assignment removal calls compliance review within the catalog command transaction; importer and direct API paths use the same decision service.
Tracking upgrades with history remain blocked until approved inventory/batch migration is complete. FEFO is physical selection; MWA cost stays inventory-owned.

## Events, privacy and operational jobs
Outbox events: `ComplianceProfileApproved`, `ComplianceProfileSuspended`, `ComplianceAssignmentReviewDecided`, `RegulatedSaleFinalized`, `ComplianceCorrectionRecorded`, `RetentionActionCompleted`.
Envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; tenant-wide profiles use null branch; consumers inbox-dedupe tenant/consumer/event.
Event bodies carry record IDs, policy versions and non-sensitive outcomes, not subject values, document images or identity lookup tokens.
Cashiers capture required fields and see masked saved values; compliance reviewers access evidence by field/purpose. Owner/admin role alone never grants protected access.
Use TLS, encrypted database/object storage and envelope-encrypted sensitive fields; key access and backup access are separately controlled and audited.
Audit sensitive reads, exports, failed checks, policy edits, corrections and retention without copying field values into logs; ordinary receipts/notifications/analytics/import errors exclude evidence.
Explicit audited permission is required for unmasked regulatory export; default reports mask subjects and reconcile posted quantities separately from pending/rejected checks.
Review/license-expiry jobs notify approvers and invalidate pending decisions, but synchronous time/status checks enforce blocks if those jobs are late.
Verification jobs reconcile provider unknown states using stable request IDs; no provider activation before credentials, legal basis, data minimization and failure behavior are approved.
Retention jobs use approved class deadlines, legal holds, draft minima, controlled object deletion and backup lifecycle/tombstones; holds take precedence and retention actions are audited.
Outbox/inbox retries are bounded with dead-letter alerts; unavailable approver or unresolved verification blocks rather than substituting placeholder values.
No offline regulated posting is promised. Future offline activation needs separate legal/technical approval and enforceable shared-limit/license checks, not later sync forgiveness.

## Concrete backend validation scenarios
- Ordinary product requires no CNIC/prescription; regulated product requests exactly its approved buyer/recipient/prescriber fields, with separate subjects.
- Missing evidence, wrong jurisdiction, suspended/overdue profile, expired credential or absent separate approver leaves invoice/stock/AR/entitlement uncommitted.
- Two registers/branches compete for the last allowance across split packs/lines: one wins; identical retry does not consume twice and altered payload fails.
- A held cart fails after profile suspension/license expiry; direct API, cashier switch, hidden badge, oversell approval and importer changes cannot bypass controls.
- Concurrent suspension/posting serializes through profile guards; failure after entitlement insertion rolls back stock, sale, usage and outbox together.
- Unknown external authorization followed by failed final compliance creates reconciliation/void work, not a finalized evidence or stock record.
- Mandatory receipt identity rejects suppression; evidence is absent from ordinary receipts, sharing metadata, logs, analytics and Excel error workbooks.
- Returns preserve original evidence and do not replenish allowance by default; legally allowed restoration is reviewed, linked and idempotent.
- Unauthorized owner/admin sensitive read/export fails; authorized field-level reads are audited without plaintext values, and cross-tenant references fail.
- Formula/script-like policy content, invalid attachments and unscanned uploads fail; provider-unavailable cumulative verification fails closed.
- Legal hold prevents deletion; released-hold records follow configured deadlines and backup treatment; abandoned drafts use their separate minimal policy.
