# Draft-rule numeric and variant-scope checks

## Numeric configuration

Before create/revise, the editor validates positive plain-decimal discount value (16 integer digits, at most 8 written decimal places), percentage at most 100, nonnegative minimum quantity (same written bounds, at most 6 fractional places after trailing zeros) and integer priority 0–1000. Decimal bounds use string checks rather than floating-point money arithmetic. Exact valid text is preserved in the request. Existing server name/group/domain rules remain authoritative.

## Variant-reference scope

Included/excluded lists accept blank for an empty list or comma-separated trimmed UUIDs. Each list is limited to 500 entries. Malformed/empty tokens, case-insensitive duplicate identities and references shared across included/excluded lists are rejected locally. The server still validates ownership/catalog eligibility; UUID format is not authorization or a lookup result. No reference is silently removed to repair invalid scope.

Validation uses field-associated messages, summary and first-invalid focus. Corrections update validity without replacing values. Clear/copy/revise actions reset attempted validation. Invalid forms create no request/key. Existing revision preconditions and original-command recovery remain unchanged; locks prevent editing pending requests. No API, schema or grant changes are introduced.

Regression coverage includes numeric boundaries and decimal fidelity, significant minimum precision, UUID list size/duplicate/conflict checks, focus, preservation and no-command behavior. These additions complete the four-feature rule-editor batch: all 348 frontend tests across 39 files and the production build pass on 8 December. Browser/device acceptance remains separate.
