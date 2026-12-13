# Customer Management

> **Core-first delivery priority (8 December 2026):** C2 minimal walk-in treatment; C5 customer accounts; E1 loyalty/marketing. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Scope
Manage walk-in and registered retail/wholesale customers, contacts, addresses, price tiers and consent. Store customer identity once for POS and credit; do not require registration for cash sales. Customer balances are derived from the credit ledger, not editable customer fields.

## Workflows
1. Create customer with name, phone and optional business details, contact preferences, address and tier. Detect likely duplicates before saving; allow an authorized merge preserving transaction history and old identifiers.
2. Search by name, phone, customer code or business name; assign registered customer to sale or quote. Update contact/tier with effective date and audit record; historical invoices retain original captured identity/tier/price.
3. Deactivate a customer to block new credit or tier benefits while keeping sales and receivables accessible. Handle deletion/anonymization requests according to applicable retention obligations without removing financial documents.

## Fields and records
- Immutable ID and unique customer code; type (individual/business), display and legal/business names, primary/alternate phone in normalized Pakistan-compatible format, optional email, billing/shipping addresses, city, optional NTN/STRN, assigned price tier, outlet ownership or shared scope, status, created/updated actor/time.
- Credit-enabled flag and credit policy reference (limit, terms and hold state managed by credit module); optional notes with restricted visibility, communication consent by channel with source/time, and aliases from merges.

## Business rules and permissions
- Require name and at least one contact method for registered records; never mandate NTN/STRN for walk-ins or all businesses. Phone alone is not a universal unique key (shared family/business numbers); flag duplicates for review, while customer code is unique.
- Price tier changes affect only future pricing; credit enabling and limit edits require credit authorization. Cashier may lookup and create basic records; customer manager may edit/merge and manage tier; finance may manage credit flags; exports and sensitive notes require separate permission. Server enforces outlet access and logs before/after changes.
- Store phone/contact data securely and restrict bulk export; track opt-in/out and suppress promotional messaging without affecting transactional receipts. Configure retention based on merchant legal needs.

## Edge cases
Shared numbers, Urdu names, missing email, same customer across outlets, duplicate imports, customer merge with open credit, stale POS carts after tier change and account deactivation during checkout. Merging must map aliases to surviving ID, retain immutable invoice references and not silently combine or forgive balances; require reconciliation of outstanding credit before merge.

## Reports and integrations
Provide lookup and effective tier to POS, verified customer identity to credit, billing details to invoices and consent status to messaging provider. Reports: customer sales and returns, active/inactive accounts, new customers, tier distribution, duplicate candidates and outstanding balances sourced from credit; restrict personally identifiable exports and audit access.

## Review contract alignment
- [Backend completion](../../design/features/customer-management/README.md#review-contract-completion) and [business reads](../../design/contracts/business-reads.md#customer-management) specify versioned tier catalog/assignments, append-only consent history, merge edits/reject, finance reconciliation and privacy decision/job reads. Resumable review cannot reconstruct balances or consent from local browser state.
- Tier identity/assignment belongs here; [pricing/promotions](../pricing-promotions/README.md) owns prices/discounts. Merge requires credit-approved exact source versions and never sums limits, forgives balances or unions branch access automatically. Privacy category decisions retain financial and relevant [warranty/repair](../warranty-repairs/README.md) evidence according to configured obligations, without manufacturing marketing consent.

## Acceptance criteria
- Approve merge reconciliation, then collect against an account before execution: stale financial versions block merge until reviewed again. Registered merge/privacy recovery yields one alias/group mapping or category job; erased lookup hashes disappear while held invoice evidence remains restricted and retained-with-reason.
- Cash sale to walk-in succeeds without customer registration or tax number.
- Changing tier leaves historical invoices unchanged and new sales use the new effective tier.
- A duplicate candidate can be reviewed; merge preserves invoice/credit audit links and rejects unresolved conflicting open balances.
- Promotional messages are suppressed for opted-out customers; unauthorized users cannot change credit limits or bulk export contact data.