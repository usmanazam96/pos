# Schedule price and reference validation

## Exact price input

After interval validation, schedule creation checks a nonnegative plain decimal with at most 16 integer digits and 8 decimal places, matching the existing catalog transport format. Zero is allowed, including `0.00000000`. Signs, exponent notation, leading integer zeros, whitespace and excess digits/precision are rejected. No floating-point price conversion or rounding occurs; valid price text is sent unchanged.

## Variant and unit references

Variant/unit text must be valid UUIDs after trimming. Invalid fields have associated messages and aria-invalid state, with a local summary and first-invalid focus. Input remains available for correction. Successful submission retains the existing trim behavior while dirty tracking still compares exact entered text. Format validation does not perform lookups or prove ownership, unit mappings, variant activation, price eligibility or access; owner checks remain authoritative.

Both checks run before command creation and send no requests on invalid input. Corrections update the displayed validity; copy/clear reset attempted validation. Existing command locks, original-key/body recovery, interval/timezone semantics and separate write/list-refresh handling remain unchanged. No API, migration or permission changes are added.

Regression tests pass for numeric boundaries, exact zero, UUID validation/trimming, no-request errors, input preservation, focus and corrected command transport. The completed schedule batch passes all 355 frontend tests across 41 files and the production build on 8 December. Browser/device acceptance remains separate.
