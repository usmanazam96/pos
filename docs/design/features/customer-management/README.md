# Customer management — backend implementation design

> **Core-first delivery priority (8 December 2026):** C2 minimal walk-in treatment; C5 customer accounts; E1 loyalty/marketing. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/customer-management/README.md) · [Shared architecture](../../architecture.md)

## Review contract completion

[Business reads](../../contracts/business-reads.md#customer-management) supplies proposed tier catalog/assignment and consent histories, duplicate candidates, merge review/history, privacy decision/job and import/export status DTOs with paginated lists and strong detail versions. Existing customer lookup/detail/checkout contracts remain compatible. [Browser session](../../contracts/browser-session.md) and [operation recovery](../../contracts/operation-recovery.md) govern online interaction; reads do not imply deployed APIs.

| Added/versioned command under `/api/v1` | Request → result |
| --- | --- |
| `POST /customer-tiers` | `{code,name,pricingPolicyRef?,effectiveFrom,effectiveTo?}` → `201 {id,version,active}`; customer owns tier identity, pricing owns price rules |
| `PATCH /customer-tiers/{id}` | `{name?,active?,pricingPolicyRef?,effectiveFrom?,effectiveTo?,reason}` with `If-Match` → new version; cannot rewrite historical captured prices |
| Existing `POST /customers/{id}/tier-assignments` | require profile `If-Match`, retain existing body; additive `supersedesId?` for reviewed correction → assignment/profile versions; reject overlapping active intervals |
| Existing `POST /customers/{id}/consents` | append evidence only; return decision ID/effective status/version; a stale capture cannot outrank a later verified opt-out |
| `PATCH /customer-merges/{id}` | `{fieldChoices,reconciledScope,reason}` with `If-Match` → `{id,version,state:REVIEW,planHash,conflicts}`; invalidate prior approval/reconciliation when source or policy changes |
| `POST /customer-merges/{id}/reject` | `{expectedVersion,reason}` → `{state:REJECTED,version}` |
| `POST /customers/{id}/privacy-requests/{requestId}/decisions` | `{expectedVersion,categoryDecisions:[{category,disposition,policyVersion,reason,legalHoldRef?}],approvalId}` → `{version,decisionHash,state:APPROVED\|RETAINED_WITH_REASON}`; separate privacy/retention authority; fulfill rechecks live holds and this hash |
| `POST /customers/{id}/privacy-requests/{requestId}/fulfill` | `{expectedVersion,decisionHash}` → `202 {jobId,operationId,state:PROCESSING}`; approved decisions only |
| `POST /customers/{id}/duplicate-candidates/{candidateId}/dismiss` | `{expectedProfileVersion,reason}` → reviewed disposition ID; does not merge or delete candidate identity |

Customer manager acquires finance reconciliation using [credit's versioned merge-reconciliation contract](../credit-management/README.md#review-contract-completion), not a client-supplied boolean. Merge approval binds source/target profile and credit guard versions, selected scope, policy and plan hash. Execute consumes that still-live reconciliation and aliases/consent/group membership atomically; stale debts/commitments force finance review again. Opt-out wins ambiguity; neither profile union nor finance reconciliation manufactures opt-in.

Register `customer.merge-execute` against approved merge/version and `customer.privacy-fulfill` against approved request/version before existing execute/new fulfill commands. Send `Operation-Id` and the registered `commandKey` as `Idempotency-Key`; `/operations` discovers lost responses. Merge result and aliases/credit grouping commit locally together. Privacy jobs use durable category checkpoints and idempotent derived-cache/export erasure; a storage timeout remains `RECONCILING`, not a second destructive request. Financial retention categories are reported with reasons, never erased through cascade deletion. Import/export jobs additionally expose redacted status and row results; they recheck grants at execution/download.

Requirements alignment: effective tiers integrate with [pricing/promotions](../pricing-promotions/README.md), which owns discount/price calculation; customer remains identity/consent owner. [Warranty/repairs](../warranty-repairs/README.md) may retain authorized original customer/source evidence for service obligations, not infer marketing consent or erase invoice attribution. Acceptance: merge two open-credit profiles only after finance approves exact versions; a new collection invalidates stale reconciliation, and replay of a completed merge yields one alias/group mapping. Privacy fulfillment removes eligible lookup hashes while a held invoice and its retention reason remain readable only to authorized finance staff.

## Ownership and Java components
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL, Flyway; package/module `com.pos.customer` owns customer profile, identifiers, scope, tiers, consent and merge aliases.
- Customer owns any future loyalty account/program; this scope does not invent earning/redemption rules. Credit owns credit eligibility/limits/holds/AR, POS owns sale snapshots, pricing owns price calculation.
- `api.CustomerController`, `ConsentController`, `MergeController` call `application.CustomerService`, `CustomerLookupService`, `TierAssignmentService`, `ConsentService`, `CustomerMergeService`, `PrivacyRequestService`.
- `domain.Customer`, `CustomerScope`, `TierAssignment`, `ConsentDecision`, `MergePlan` enforce rules; `infrastructure.jdbc` owns migrations and query predicates, encryption/storage adapters isolate private fields.
- Public interfaces `CustomerIdentityRead`, `ResolveCustomerForCheckout`, `ConsentDecisionRead`, `CustomerLifecycle` expose only caller-authorized fields.
- Cash sale accepts absent customer ID; no placeholder registered customer, phone or NTN/STRN is required for a walk-in.
- Customer response may compose read-only credit status via credit's application interface; no editable customer balance or separate credit-enabled boolean that drifts from credit policy.

## Persistence, constraints and search
- Every row has UUID ID and `tenant_id`, including aliases, consent, export jobs and audit; tenant-qualified foreign keys plus `(tenant_id,id)` uniqueness prevent cross-tenant merges.
- `customer(id,code,type,display_name,legal_name,status,scope_kind,owner_branch_id,created_by,created_at,updated_by,updated_at,version)` has unique `(tenant_id,code)`.
- Explicit `scope_kind=BRANCH|SHARED` determines visibility; `customer_branch(id,customer_id,branch_id)` enumerates permitted outlets. SHARED is not equivalent to public organization access.
- Shared customers still require customer-read permission and intersection with allowed branches; granting shared scope is a separate administrative decision with audit.
- `customer_contact(id,customer_id,kind,encrypted_value,normalized_lookup_hash,masked_value,is_primary,verified_at,version)` encrypts contact values and uses keyed lookup hashes for exact normalized matching.
- Phones use Pakistan-compatible international normalization while retaining original display form; shared family/company numbers are indexed but deliberately not unique.
- Registered profiles require nonblank name and at least one valid phone/email contact; enforce this across customer/contact updates in a transaction/deferred constraint.
- `customer_address(id,customer_id,kind,line1,line2,city,region,postal_code,country,version)` is scope-protected; optional tax identifiers use encrypted private fields and no universal registration requirement.
- `customer_private(id,customer_id,ntn_ciphertext,strn_ciphertext,key_version)` and `customer_note(id,customer_id,body_ciphertext,visibility,created_by,created_at)` have separate read permissions.
- `customer_tier_assignment(id,customer_id,tier_id,effective_from,effective_to,recorded_at,actor_id,reason,supersedes_id)` preserves assignment history.
- Active tier assignment date ranges cannot overlap per tenant/customer; a correction supersedes history without changing already-captured invoice tier/prices.
- `customer_consent(id,customer_id,channel,purpose,status,source,occurred_at,recorded_at,evidence_ref,actor_id)` is append-only; current decision derives from explicit ordered evidence.
- Purpose is explicit `PROMOTIONAL|TRANSACTIONAL`; missing promotional consent means deny, and delivery preference for transactional receipts is separate policy.
- `customer_alias(id,old_customer_id,canonical_customer_id,old_code,merge_id)` has unique tenant/old ID and tenant/old code; prevent alias cycles and canonical self-links.
- `customer_merge(id,source_id,target_id,status,plan_hash,source_version,target_version,credit_reconciliation_id,requested_by,approved_by,completed_at,version)` preserves full merge evidence.
- `merge_field_decision(id,merge_id,field_path,selected_source,reason)` records conflict choices; secure references replace copied plaintext sensitive values.
- `customer_import_row(id,import_id,external_system,external_id,row_number,payload_hash,status,customer_id,error_code)` dedupes tenant/system/external ID without treating phone as an identity key.
- `privacy_request(id,customer_id,kind,status,requested_at,retention_decision,approved_by,completed_at)` records anonymization/retention workflow rather than cascading deletion.
- `customer_export_job(id,requester_id,branch_scope,filters,permission_scope_hash,status,expires_at,object_ref)` never stores a public download URL.
- Index `(tenant_id,status,code)`, branch membership `(tenant_id,branch_id,customer_id)`, contact lookup hash, aliases, and consent `(tenant_id,customer_id,channel,purpose,occurred_at)`.
- Unicode-preserving name/business-name search uses indexed normalized text/trigrams with bounded query lengths; contacts are exact normalized searches unless a separately secured search index is approved.
- All money shown from credit uses `NUMERIC(19,2)` decimal strings; any future loyalty monetary valuation uses the same baseline, quantities `NUMERIC(20,6)`, unit calculations `NUMERIC(24,8)`.
- Tenant-scoped command receipts, outbox, inbox and append-only audit accompany all lifecycle changes; migration seeds no fabricated walk-in identities.

## REST contracts
- Prefix `/api/v1`; tenant comes only from verified authentication, and customer scope is resolved from stored membership before disclosure.
- Draft profile/merge edits require `If-Match`/returned `ETag` (`428` missing, `412` stale). Commands use `Idempotency-Key` unique tenant + operation + key with canonical request/target hash.
- Same-key replay returns the saved authorized response; changed body gives 409 `IDEMPOTENCY_CONFLICT`. Separate keys creating likely duplicates trigger review warnings, not an unsafe phone uniqueness failure.
- `POST /customers` takes `{code?,type,displayName,legalName?,contacts:[kind,value,isPrimary],addresses?,scopeKind,branchIds,taxIdentifiers?}` → 201 `{id,code,status,version,duplicateCandidates}`.
- `GET /customers?query=&branchId=&status=&cursor=&limit=` → `{items:[id,code,displayName,maskedContact,status,tierId],nextCursor}`; exact-phone search still returns masked permitted candidates.
- `GET /customers/{id}` → permitted profile/contact fields, `{effectiveTier,creditSummary?,canonicalId?,version}`; sensitive notes and balances are omitted without their own grants.
- `PATCH /customers/{id}` takes `{displayName?,legalName?,contacts?,addresses?,taxIdentifiers?}` with `If-Match` → updated profile/version; scope and credit cannot be smuggled through mass assignment.
- `POST /customers/{id}/scope-changes` takes `{scopeKind,branchIds,reason,approvalId}` → `{scopeKind,branchIds,version}`; cannot strip financial-history authorization or rewrite invoice branches.
- `POST /customers/{id}/tier-assignments` takes `{tierId,effectiveFrom,effectiveTo?,reason}` → 201 `{assignmentId,version}`; overlap/conflicting timeline is 409.
- `GET /customers/{id}/checkout-context?branchId=&businessAt=` → `{canonicalCustomerId,status,tierId,tierVersion,profileVersion,identitySnapshot,creditStatus?}`; POS snapshots context only after final validation.
- `POST /customers/{id}/deactivate` takes `{reason}` → `{status:INACTIVE,version}`; `POST .../{id}/reactivate` takes `{reason,approvalId?}` → `{status:ACTIVE,version}`.
- `POST /customers/{id}/consents` takes `{channel,purpose,status,source,evidenceRef?,occurredAt}` → 201 `{consentId,effectiveStatus}`; trusted capture time cannot be forged to outrank a later opt-out.
- `POST /customers/{id}/notes` takes `{body,visibility}` → 201 `{noteId,createdAt}`; `GET .../{id}/notes?cursor=` is independently permission checked and audited.
- `POST /customer-merges` takes `{sourceCustomerId,targetCustomerId,fieldChoices,reason}` → 201 `{id,status:REVIEW,conflicts,creditReconciliationRequired,version}`.
- `POST /customer-merges/{id}/approve` takes `{expectedSourceVersion,expectedTargetVersion,planHash,creditReconciliationId?,approvalId}` → `{status:APPROVED}`.
- `POST /customer-merges/{id}/execute` takes `{planHash}` → `{status:COMPLETED,canonicalCustomerId,aliasIds}`; unresolved balances/policy are 409 `CREDIT_RECONCILIATION_REQUIRED`.
- `POST /customers/{id}/privacy-requests` takes `{kind,reason}` → 202 `{requestId,status:REVIEW}`; retention/legal hold may restrict fulfillment with an explicit recorded decision.
- `POST /customers/exports` takes `{branchIds,filters,fields,purpose}` → 202 `{jobId,status:QUEUED}`; `GET /customers/exports/{id}/download` streams only after current permission/scope check.
- `POST /customers/imports` takes `{attachmentId,externalSystem,mapping,dryRun}` → 202 `{jobId}`; results list created/duplicate/rejected rows, never auto-merge ambiguous phones.
- Errors `{code,message,correlationId,fieldErrors?}` use 400 malformed, 401/403 authentication/capability, 404 hidden customer, 409 duplicate code/version/lifecycle, 422 missing contact/invalid scope/tier.

## Checkout, profile lifecycle and concurrency
- Customer lifecycle `ACTIVE → INACTIVE → ACTIVE`, or `ACTIVE|INACTIVE → MERGED`; anonymization is a privacy disposition that does not erase financial attribution.
- New profile/contact/tier/consent state and audit/outbox commit together. Inline customer creation is optional; failure must not prevent a walk-in cash sale from using no customer.
- Checkout resolves alias, verifies live profile status/scope and effective tier at branch business time, and captures identity/tier versions with final invoice.
- Stale cart tier is not silently trusted: POS reprices/requests customer confirmation when context version changes; finalized invoices retain old identity, tier and prices.
- Inactive customers cannot initiate new credit or tier benefits; authorized receipt/return/collection/history access remains available, and cash sale can proceed as walk-in with explicit cashier choice.
- Customer deactivation and credit checkout serialize on canonical credit guard then customer row; changes after finalized sale do not retroactively revoke the sale.
- Contact updates that remove the last contact are rejected for registered profiles unless an approved privacy disposition changes retention treatment explicitly.
- Branch-local business time controls effective assignments; future-dated changes have no effect before the captured effective instant and do not depend on worker timing.
- Core sale/stock/reservation/AR and receipt/stock transactions use owning application interfaces in one DB transaction, never `REQUIRES_NEW`; customer reads/validation join that transaction.

## Merge and privacy workflow
- Merge `REVIEW → APPROVED → COMPLETED | STALE | REJECTED`; preview is side-effect free and enumerates identity/tier/scope/consent and financial conflicts.
- Resolve current canonical IDs, lock credit guards for both groups in UUID order, then customer rows in UUID order, and recheck alias/version/plan hash after locking.
- Credit supplies a reconciliation approved by finance covering open AR, unapplied credits, commitments, limits, holds and resulting exposure policy; customer manager cannot approve financial consequences alone.
- Unreconciled open balances or active conflicting checkout commitments block execution; no automatic account forgiveness, write-off, allocation or sum-of-limits operation.
- Approved merge retains original AR/customer IDs and invoices; credit records an explicit canonical financial grouping/membership with chosen policy and preserved per-account provenance.
- Profile aliases, selected fields, consent decisions, finance reconciliation consumption, audit and outbox commit atomically through module application interfaces.
- Source becomes MERGED; old IDs/codes resolve to survivor only after authorization on effective scope, not as a side channel into another branch's customer.
- Scope must be explicitly reconciled rather than blindly unioned; historical source documents retain their own original branch authorization even if a shared profile is now visible elsewhere.
- Opt-out wins ambiguous consent conflicts; a merge never manufactures opt-in for a new channel/purpose. Re-consent requires fresh evidence.
- Failure rolls back all merge effects; repeating the same approved plan is idempotent. A completed merge is not destructively undone; later split/correction requires a separate reviewed workflow.
- Privacy request `REVIEW → APPROVED → PROCESSING → COMPLETED | RETAINED_WITH_REASON`; no promised legal timetable or invented mandatory retention period.
- Anonymize eligible contact/profile data and lookup hashes while retaining minimal immutable invoice/AR/tax evidence under configured merchant retention/legal hold.
- Financial snapshots may remain restricted rather than erased; purge derived caches/search/export objects and record exactly which categories were retained without copying their values to audit.

## Events, jobs and integration recovery
- Outbox envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; shared profiles declare explicit scope in payload, not an unrestricted branch interpretation.
- Publish `CustomerCreated`, `CustomerProfileChanged`, `TierAssigned`, `CustomerDeactivated`, `CustomerMerged`, `ConsentChanged`, `CustomerAnonymized` with IDs/versions, not raw phone/address/notes.
- POS/pricing resolves future tier; credit reads canonical identity and status; invoices retain supplied snapshot. Reporting uses IDs plus permission-checked profile enrichment.
- Messaging asks `ConsentDecisionRead` at send time and immediately before retry; promotional opt-out cancels pending promotions without disabling separately permitted transactional receipts.
- Consumers dedupe `(tenant_id,consumer,event_id)` and reject stale aggregate versions; detected version gaps trigger authorized state fetch/rebuild rather than overwriting newer contact state.
- Duplicate-candidate jobs rank code/contact/name/address evidence for human review; never auto-merge on phone similarity or Urdu transliteration.
- Import staging supports dry-run, per-row validation and stable external identity/hash; conflicting repeat rows enter review rather than duplicating or silently overwriting records.
- Export jobs use bounded pagination, snapshot filters and current authorization at generation/download; revoke access and remove expired blobs without deleting financial source records.
- Retention/key-rotation/index-rebuild jobs are tenant scoped, resumable and audited; failed alias/credit reconciliation produces an operator-visible merge status, not half a merge.

## Permissions, privacy and concrete tests
- Cashier can lookup/create basic profiles in assigned scope; customer manager edits/merges/tiers, finance alone controls credit policy, and notes/tax identifiers/contact export require separate permissions.
- Audit actor, field categories, before/after redacted state, reason and versions; sensitive read/export audits omit contact values. Rate-limit lookup to deter bulk phone enumeration.
- Walk-in cash sale succeeds with no customer/NTN; registered customer without name/contact fails, and two profiles may share a normalized Pakistan phone.
- Preserve Urdu names and shared business contacts through create/search/import; identical external import key replays safely while changed payload enters conflict review.
- Future tier then stale-cart checkout must use correct effective context; old invoice identity/prices stay unchanged after edits, rename and merge.
- Race deactivation with credit checkout; either sale commits under prior active state or all source writes roll back, never credit on a customer observed inactive.
- Merge two customers with open AR/unapplied credit and conflicting limits; unresolved case fails, approved case preserves source balances and one chosen exposure policy without forgiveness.
- Race merge with checkout/second merge and replay execution; assert no alias cycle, no duplicate grouping and no cross-branch alias data leak.
- Opt out while promotion is queued/retried and merge with an opted-in profile; promotion stays suppressed while authorized transactional receipt delivery remains independent.
- Reject cashier limit edits, unpermitted sensitive-note read, foreign-branch export/download and post-revocation export; privacy fulfillment preserves held financial evidence and removes eligible contact indexes.
