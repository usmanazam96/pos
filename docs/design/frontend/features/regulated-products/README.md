# Regulated products frontend design

11 December compliance owner: [classification and independent review](../../../contracts/compliance-classification.md) now record explicit APPLICABLE/NOT_APPLICABLE decisions, review deadlines, immutable evidence, terminal withdrawal and advisory inspection. APPLICABLE still requires profile controls; both production tax/compliance readiness bindings deny. No catalog activation or trading authority is added. See implementation status for actual verification.



> **Core-first delivery priority (8 December 2026):** Mandatory applicable gate before affected trading; verified policy, never deferred to polish. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/regulated-products/README.md) · [Backend](../../../features/regulated-products/README.md)
[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Release boundary and baseline
- Use React + strict TypeScript + Vite SPA, React Router, TanStack Query, React Hook Form + Zod, MUI RTL and i18next.
- Trading stays disabled until a qualified local reviewer approves applicable jurisdiction, products, staff/business licenses, evidence, disclosure and retention.
- These screens configure reviewed requirements, not statements of Pakistani law; never enable universal CNIC, prescription or age fields by default.
- APIs below use `/api/v1`; authorized branch is route context, tenant only the verified session's identity.
- Follow [browser session](../../../contracts/browser-session.md) for credentialed same-origin HttpOnly Secure cookies and CSRF; no localStorage tokens or protected evidence persistence. This is a documented, not implemented, contract.
- Quantity/entitlement/price values remain decimal strings; all cumulative calculations and authorization are server authoritative, never float-based.
- Online-first: no offline regulated sales, queued payments or deferred evidence checks; unavailable control/history fails closed.

## Screens, routes and layout
- `/app/b/:branchId/compliance/profiles` is the policy workbench using documented profile/version discovery and authorized detail/history reads.
- `/app/b/:branchId/compliance/profiles/:profileId/versions/:versionId` shows jurisdiction, effective dates, source/review metadata and structured rules.
- `/app/b/:branchId/compliance/context` configures reviewed branch jurisdiction and business-license references.
- `/app/b/:branchId/pos/carts/:cartId/compliance` is a protected checkout panel, not a general CRM notes form.
- `/app/b/:branchId/compliance/records/:recordId` shows a purpose-bound, field-permitted masked record and correction history where available.
- `/app/b/:branchId/compliance/reports` requests masked regulatory exports with branch/period/product/classification/lot/operator/policy filters.
- Components: `ReleaseGateBanner`, `ProfileRuleEditor`, `ImpactPreview`, `RequiredSubjectForm`, `EvidenceUpload`, `VerificationStatus`, `DecisionSummary`, `ProtectedRecordView`.
- Desktop groups buyer, recipient, prescriber, seller and transaction separately; mobile renders explicit subject steps with a persistent blocked/ready summary.

## Policy and checkout interactions
- Profile identity captures code, classification, jurisdiction and operations; new versions capture branches, dates, official source, next review and retention.
- Field editor permits stable key, localized label, subject, allowlisted type/conditions/bounds, verification, viewers, masking and retention class.
- Do not accept JavaScript, arbitrary SQL, executable validation expressions or unapproved remote rule URLs.
- Impact preview shows affected counts, missing licenses, rule contradictions and receipt conflicts; approval binds previewHash and reviewer attestation.
- Separate authorized reviewer approves; self-approval rejection is explicit, and suspended/overdue policies cannot be treated as warnings only.
- Checkout requests current requirements for cart version; ordinary lines do not trigger blanket identity collection.
- Build React Hook Form/Zod controls only from allowlisted schema types; server rules remain authoritative and unknown rule types block completion.
- Buyer and recipient can differ; permitted masked CRM prefill is labelled unverified until current policy checks succeed.
- Capture only required fields; a required identifier does not justify an identity scan or attachment.
- Create a draft record, then upload only approved field evidence through scoped upload URL; show QUARANTINED, SCANNED, VERIFIED or REJECTED separately.
- Verification can be pending; upload success alone never enables payment. Separate approval must refer to another authorized identity when required.
- Evaluate against cartVersion/checkoutHash; display expiresAt and blocking rule codes without protected subject values in general error banners.
- Any cart/evidence/policy change invalidates prior readiness; check before external payment capture and again during POS final posting.
- Removing regulated lines permits ordinary checkout after recalculation; evidence abandonment follows approved server draft retention, not local deletion assumptions.
- Returns reference original record and current handling rules; no automatic allowance restoration. Exchanges start fresh sale-side checks.
- Corrections append reason/review reference to finalized evidence; there is no editable “finalized” checkbox or direct allowance-consume action.

## API mapping
| UI action | Existing backend contract |
| --- | --- |
| Create profile / revision | `POST /compliance/profiles`; `POST /compliance/profiles/{id}/versions` |
| Preview / approve / suspend | `POST /compliance/profile-versions/{id}/preview`, `/approve`, `/suspend` |
| Branch context | `PUT /compliance/branches/{id}/context` |
| Resolve checkout fields | `POST /compliance/checkout-requirements` with branchId/cartId/cartVersion |
| Draft / update record | `POST /compliance/sale-records`; `PATCH /compliance/sale-records/{id}` |
| Evidence / verify | `POST /compliance/evidence-uploads`; `POST /compliance/sale-records/{id}/verify` |
| Evaluate / purpose-bound read | `POST /compliance/sale-records/{id}/evaluate`; `GET /compliance/sale-records/{id}` |
| Correction / reviewed restoration | `POST /compliance/sale-records/{id}/corrections`; `POST /compliance/entitlements/{id}/restorations` |
| Legal hold / restricted export | `POST /compliance/legal-holds`; `POST /compliance/reports/exports` |
- Requirement/preview/evaluation calls are advisory decisions, never permission to mark a record FINALIZED; only guarded POS posting does that.

## State, concurrency and failures
- Profile states DRAFT/APPROVED/SUPERSEDED/SUSPENDED are distinct from sale record DRAFT/VERIFIED/FINALIZED/ABANDONED.
- Initial requirements loading blocks protected checkout; unavailable requirements never render an empty form implying no restrictions.
- No applicable requirements for an ordinary cart is a valid empty state; unresolved applicability for a classified line is a blocking state.
- Draft edits use ETag/`If-Match`; mutation commands use stable `Idempotency-Key`; no automatic mutation retries or optimistic verification success.
- Unknown command/verification outcome must reconcile with the existing record/request before a fresh key; unresolved asynchronous status remains blocked.
- 412 retains unsaved edits only in memory for comparison; never persist evidence in browser storage or reapply to a new policy silently.
- `POLICY_CHANGED` requires requirements refresh and reevaluation; `ENTITLEMENT_EXHAUSTED` explains the server limit without exposing another customer's data.
- `EVIDENCE_REQUIRED`, `LICENSE_INVALID`, `REVIEW_OVERDUE`, `SELF_APPROVAL` and `NON_WAIVABLE_RULE` link to permitted remedial actions, not overrides.
- Missing authoritative history, offline state or `COMPLIANCE_UNAVAILABLE` prevents capture/post; a captured payment follows POS reconciliation if final checks fail.
- Query keys include authorized field/purpose scope, branch and record/version; clear evidence/subject caches on logout, scope change and panel exit.

## Permissions, privacy and accessibility
- Cashiers capture minimum required fields and see saved identifiers masked; owner/admin status alone does not confer evidence access.
- Review, sensitive read, unmasked export, correction, legal hold and restoration each require explicit server permission and purpose/audit context.
- Exclude evidence/identifiers from routes, analytics, logs, notifications, receipts, crash payloads and import error workbooks.
- Do not expose HR salary/bank data when displaying seller credential eligibility; display safe validity/reason only.
- No expiry, recall, quarantine or statutory non-waivable override; a legally waivable configured rule still needs explicit reviewed backend authorization.
- WCAG 2.2 AA target: labelled subject groups, keyboard evidence controls, error summary, visible focus and non-color verification indicators.
- Protected values are not read through broad live regions; announce “Verification failed” and safe rule labels instead.
- Urdu RTL labels/help use i18next; identifier, date-reference and quantity fields isolate LTR text and preserve original evidence content.
- Mobile evidence steps support touch targets and accessible file selection, with clear save/pending status and no camera capture requirement by default.

## Documented contracts and remaining release gates
- [Counter reads](../../../contracts/counter-reads.md#regulated-products) defines profile/version list/detail, branch license context, masked sale-record list/detail, verification polling and history GET schemas. Fetch detail/ETag for deep links and restrict subject fields by purpose; these are documented contracts, not implemented endpoints. Approval-reference picker remains an owner gate.
- `GET /compliance/verifications/{id}` exposes pending/reconciling outcome safely. Upload completion/scan-status and protected attachment retrieval still need their owner lifecycle contracts; evidence ID does not authorize a download.
- The evaluate checkoutHash and prepare-checkout requiredActions handoff needs an agreed sequence permitting evaluation without premature capture or circular readiness checks.
- Legal-hold release, draft abandonment, entitlement discovery and export status/download contracts are missing; expose no invented lifecycle commands.
- [Operation recovery](../../../contracts/operation-recovery.md) registers durable intent and scoped list/detail; commands retain `Operation-Id` plus `Idempotency-Key`. Local results commit atomically; unknown verification reconciles its original reference, never a blind new key. [Browser session](../../../contracts/browser-session.md) governs auth/CSRF; frontend retention remains minimization only.
- [Merchant onboarding](../merchant-onboarding/README.md) can present compliance blockers, not waive them; [sales-order fulfillment](../sales-order-fulfillment/README.md) must revalidate current eligibility before stock/sale posting.

## Acceptance scenarios
- Ordinary product needs no identity; regulated product requests exactly approved fields, and different buyer/recipient never collapse into one subject.
- A held cart loses authorization after license expiry or policy suspension; payment/post stays blocked even if badge is hidden or supervisor is present.
- Two tills compete for final allowance across pack/piece lines: one wins and replay consumes once; the other shows entitlement exhaustion.
- Unscanned evidence and unknown provider verification stay pending; mandatory receipt identity cannot be suppressed.
- Unauthorized owner cannot read evidence; authorized purpose-bound access is masked/audited, and refund does not silently restore allowance.