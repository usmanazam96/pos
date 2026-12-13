# Customer management — frontend design

> **Core-first delivery priority (8 December 2026):** C2 minimal walk-in treatment; C5 customer accounts; E1 loyalty/marketing. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md) · [Requirements](../../../../features/customer-management/README.md) · [Backend contract](../../../features/customer-management/README.md)

## Boundary and baseline
- Proposed browser screens use the documented `/api/v1` contracts, not assumed deployed endpoints; customer owns identity, tier, consent and aliases, while credit owns policy/exposure.
- Inherit React/strict TypeScript/Vite SPA, React Router, TanStack Query, React Hook Form/Zod, MUI RTL and i18next; credit amounts remain decimal strings with server-authoritative totals.
- Follow the proposed [browser cookie/CSRF contract](../../../contracts/browser-session.md); no localStorage tokens, offline queued commands or automatic mutation retries, and no claim of implemented transport.
- Walk-in cash sales need no customer record, phone or NTN/STRN; this feature must not impose registration through an inline checkout dialog.

## Screens and navigation
- `/app/b/:branchId/customers` is `CustomerDirectory`: bounded name/code/business/exact-phone search, active/status filter, masked contact, tier and cursor pagination.
- `/app/b/:branchId/customers/new` opens `CustomerProfileForm`; allow return to the originating checkout without placing contact details in URL parameters.
- `/app/b/:branchId/customers/:customerId` has identity/status header and Profile, Tier history, Consent, Notes and permitted Credit summary sections.
- `/app/customers/:customerId/scope` is an organization administration screen for explicit branch membership changes, never a shortcut to unrestricted shared-customer reads.
- `/app/b/:branchId/customers/merges/:mergeId` uses `MergeReviewWorkspace`: source/target side by side, per-field choices, consent conflict warnings and finance reconciliation evidence.
- `/app/b/:branchId/customers/:customerId/privacy` shows request purpose, retention review and retained-with-reason outcome, not a Delete all financial history button.
- `CustomerPicker` is a reusable masked lookup/dialog for POS and quotes; `CheckoutContextNotice` explains canonical alias/tier changes before repricing confirmation.
- `SensitiveNotesPanel` and `CreditSummaryPanel` mount only for explicit capabilities; ordinary profile requests must omit fields the viewer cannot read.
- Desktop groups contact/address panels beside read-only status; mobile stacks sections with clear headings and a non-obscuring Save/Cancel footer.

## Fields, validation and meaning
- Registered profile requires nonblank display name and at least one valid phone/email; optional legal/business name, individual/business type, addresses, city and tax identifiers stay optional as contracted.
- Phone input preserves entered display form while validating Pakistan-compatible normalization; a shared family/business phone produces review candidates, not uniqueness rejection.
- Customer code is the unique human identifier; immutable ID, status, creation/update actor/time and canonical alias are read-only metadata.
- Branch/shared scope explicitly lists authorized branches; SHARED is not public tenant access and the UI cannot union scopes during a merge by default.
- Contacts support primary/alternate choices; removing the last valid contact is blocked unless the server recognizes an approved privacy disposition.
- Tier assignment form captures tier, effective start/end and reason; show overlap errors and branch-local effective time, retaining the assignment history.
- Consent rows are channel plus purpose, status, source, occurred time and evidence; separate promotional opt-in/out from transactional delivery preferences.
- Missing promotional consent means deny; ambiguous merge conflict favors opt-out, with fresh evidence required to re-consent.
- Credit-enabled/held status and balances are read-only composition; never place an editable credit limit or independent balance field in the profile form.
- Notes are separate restricted records, not general form text copied into checkout/search/export; tax/contact values must not appear in analytics or error diagnostics.

## Workflows and states
- Profile states are `ACTIVE`, `INACTIVE`, `MERGED`; deactivation blocks new credit/tier benefits while authorized history, returns and collections remain accessible.
- Creation returns duplicate candidates for human review; the contracted duplicate-candidate read/dismiss command supports later review without merging, rewriting invoices or forgiving debt.
- After profile/tier change, checkout fetches live context; changed versions require POS revalidation/repricing confirmation and leave finalized invoices unchanged.
- For an inactive customer, offer an explicit switch to walk-in cash where appropriate, not an automatic credit-policy workaround.
- Merge follows `REVIEW → APPROVED → COMPLETED`, with `STALE`/`REJECTED` outcomes; show plan hash, source/target versions and chosen survivor before execution.
- Merge with AR, unapplied credit, commitments or conflicting limits waits for finance reconciliation; customer manager cannot authorize financial consequences alone.
- Completed merge keeps original invoice/account provenance and aliases; old identifiers resolve only after current authorization and cannot reveal another branch's customer.
- Privacy follows `REVIEW → APPROVED → PROCESSING → COMPLETED | RETAINED_WITH_REASON`; display the recorded retention decision without promising an invented legal deadline.

## API mapping
All paths in this section are relative to authoritative `/api/v1`.
- Directory/profile: `GET /customers` with query/branch/status/cursor/limit; `GET /customers/{id}` returns permitted fields, effective tier, optional credit summary and version.
- Create/edit: `POST /customers` → ID/code/version/duplicate candidates; `PATCH /customers/{id}` changes profile/contact/address/tax fields only.
- Scope and tier: `POST /customers/{id}/scope-changes` sends scope/branches/reason/approval; `POST /customers/{id}/tier-assignments` sends tier/effective dates/reason.
- Checkout selection: `GET /customers/{id}/checkout-context` with branch/business instant → canonical ID, profile/tier versions and identity snapshot for final POS validation.
- Lifecycle: `POST /customers/{id}/deactivate` and `/reactivate` send reason and required approval; retain returned status/version.
- Consent: `POST /customers/{id}/consents` appends channel/purpose/evidence decision; notes use `POST /customers/{id}/notes` and separately authorized `GET /customers/{id}/notes`.
- Merge: `POST /customer-merges` creates reviewed field choices/conflicts; `POST /customer-merges/{id}/approve` supplies versions/hash/reconciliation/approval; `/execute` consumes approved hash.
- Privacy: `POST /customers/{id}/privacy-requests` → `202` review request; authorized decision/fulfill commands and job reads are in the backend completion below.
- Export: `POST /customers/exports` sends branches/filters/fields/purpose → job; `GET /customers/exports/{id}/download` rechecks current permission.
- Import: `POST /customers/imports` sends attachment/external system/mapping/dry-run → job; use contracted import detail/row reads for progress and redacted outcomes.

## Queries, failure states and concurrency
- Query keys include authorized scope/epoch, branch/customer/canonical identity, filters and field capabilities; phone searches are debounced, bounded and not stored in shareable URLs.
- Profile edits use returned `ETag` with `If-Match`; commands carry `Idempotency-Key` with stable body/target and have no automatic mutation retry.
- Critical merge/privacy commands register the approved source/version through [operations](../../../contracts/operation-recovery.md), then use `Operation-Id` and registered `commandKey`. Reload discovers the operation and authorized canonical/request result; no new destructive intent or blind repeat. Ordinary profile create retains stable idempotent intent and duplicate review.
- `412` keeps unsaved nonsecret fields for comparison and asks for review against a fresh profile; never overwrite concurrent consent or scope changes.
- `CREDIT_RECONCILIATION_REQUIRED` keeps execution blocked and names the finance step; stale merge versions require a new review rather than reusing old approval.
- Loading directory, no matching customer, masked/omitted field, unavailable credit summary and unauthorized record are distinct; omitted balance is not PKR zero.
- Display field errors beside contact/tier fields and a focusable summary; generic 404 avoids confirming hidden customer/alias existence, and 429 preserves search input without aggressive retries.
- Successful mutation refreshes permitted profile/directory/context; consent is never optimistically treated as marketing authorization, and merge redirects only to an authorized canonical route.
- On session/branch/capability changes cancel in-flight work and purge affected customer/credit/note caches; do not persist PII drafts or downloaded objects in an offline application cache.

## Permissions, accessibility and localization
- Cashier looks up/creates basic records; customer manager edits/merges/tiers; finance controls credit; scope changes, notes, tax fields and contact export have independent grants.
- The shell must not prefetch restricted notes, credit, cost or payroll data; hiding tabs after caching full responses is not a privacy boundary.
- WCAG 2.2 AA target: accessible combobox results, keyboard source/target choices, labeled consent switches, error-summary focus and text plus color for account state.
- Touch layouts retain source/target names on each merge choice; destructive-looking actions use explicit outcome summaries, not swipe-only gestures.
- Preserve Urdu names without forced transliteration; RTL text fields and LTR-isolated phones, codes, SKU references, dates and decimal balances must remain readable/copyable.

## Contract completion and remaining boundaries
- [Business reads](../../../contracts/business-reads.md#customer-management) specifies tier catalog/assignment, consent history, merge workspace, privacy decisions/jobs, duplicate candidates and import/export progress. Masked, missing and denied values are not zero or opt-in.
- [Backend additions](../../../features/customer-management/README.md#review-contract-completion) define versioned tier/merge edits, reject/dismiss and privacy decision/fulfillment. Credit owns reconciliation create/edit/approve; show exact source versions and block execute after financial changes.
- Tier selection delegates prices to pricing/promotions; source sales/returns and warranty evidence use owner-authorized links. Attachments remain owner-managed, and optional loyalty does not invent points/redemption rules.
- Deployment, legal retention configuration and live permission checks remain verification gates, not reasons to claim the new contracts are absent.

## Acceptance scenarios
- Reload a merge after finance reconciliation, then record another collection: stale execute stays blocked and history preserves the new receipt. Privacy job completion shows erased contact categories and retained invoice reasons without exposing retained values to the customer manager.
- Walk-in checkout proceeds without registration; registered create without contact fails, while two authorized profiles sharing a Pakistan phone produce review candidates.
- Future tier becomes effective at branch business time; stale cart revalidates while older invoices retain original names/tier/prices.
- Merge with unresolved AR remains blocked; approved execution/retry preserves balances and alias provenance without summing limits or widening branch access.
- Opt-out survives an ambiguous merge and queued promotion; separately permitted transactional receipts remain independent.
- Deactivation during checkout forces server revalidation; collections/history stay authorized and no cached UI state permits new forbidden credit.
- Urdu search/keyboard merge, mobile consent entry and revoked export download preserve usability without disclosing private notes or other-branch aliases.