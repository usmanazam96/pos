# Returned price-schedule filters and paging

Later [chronology controls](price-schedule-chronology.md) add start-instant order and optional timestamp containment, combined with existing filters and without resolving an effective selling price.

The existing catalog schedule browser filters its authorized returned window by literal case-insensitive schedule/unit ID substring, stored branch/default scope and stored tax-inclusive flag. Filters combine locally without extra API calls. Twenty matching rows appear per page; counts refer only to matching returned rows. No match is distinguished from an empty owner response. Reset restores all filters/page one. Changing variant clears filters and detail; explicit load or confirmed-write refresh returns to page one while retaining filters for the same displayed variant.

The owner window remains at most 201 records and may be truncated before visibility filtering. Local pages do not imply server pagination, completeness, effective-price selection, tax calculation or sale eligibility. Stored amount strings remain unchanged. No API, permission, migration or command is added.

An independently loaded detail remains open when local filters/page changes hide its row, as long as that record remains in the verified unfiltered owner window. Variant changes, loading, failed refresh and offline state retain the browser's existing stale-result protection. Filters never replace schedule-create inputs or write identities.

Regression cases cover combined scope/tax/ID filters, no additional reads, paging/reset and independent detail preservation. The completed schedule batch passes all 318 frontend tests across 35 files and the production build on 8 December. Browser/device acceptance remains separate.
