# Returned rule variant scope review

## Read-only reference inspection

Each verified returned rule offers an expandable variant-scope viewer. Included/excluded reference lists show recorded IDs/counts and twenty entries per page. Empty inclusion means no inclusion restriction, while exclusions still apply; empty exclusion means no exclusions recorded. Closing/reopening resets both pages. A revision-keyed viewer resets on revision change and disappears with its unverified/hidden row. No variant-name, catalog or current-rule lookup is performed.

## Filter by configured variant reference

An optional trimmed UUID filters returned rules by stored inclusion/exclusion configuration: exclusion wins, while empty inclusion admits any reference. Matching is identity-based and case-insensitive. It combines with existing status/type/group/search controls and local priority order. Invalid UUID text shows an associated error and hides rows without claiming no matches. Reset clears the variant input; changes return to page one.

This is configuration review, not a pricing-engine result: quantity/minimums, enabled status unless separately filtered, stacking, catalog ownership/eligibility and current sale authority are not evaluated. Controls issue no requests or writes and preserve draft editor/history state. Existing scope, offline/refetch/error hiding and permissions remain unchanged.

Tests cover bounded reference pages/reset, empty-list semantics, case-insensitive scope matching, exclusion precedence, invalid input/reset and no extra reads. These additions complete the four-feature rule-browser batch: all 359 frontend tests across 41 files and the production build pass on 8 December. Browser/device acceptance remains separate.
