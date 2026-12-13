# Saved snapshot review controls

## Recorded line search and paging

The shared create/recovered-preview breakdown now filters recorded lines by literal case-insensitive variant or line ID and displays twenty matches per page. Counts show matching/total recorded lines. A notice explains that snapshot totals always include all recorded lines; no filtered sums or monetary arithmetic are performed. No matches is distinct from an empty snapshot. Changing search resets paging and closes expanded details; paging also closes details and resets allocation paging. Recorded values and saved line order are preserved.

## Captured rule-revision review

An expandable viewer shows the snapshot's captured rule references/revisions, with twenty rows per page and local ID substring search. Revision zero is displayed directly. Empty captures and no search matches are distinguished. Closing/reopening clears search/page. Captured references are not current rule configuration and do not imply that each rule applied to every basket line. Line allocation amounts remain in the separate existing expansion. No rule names/current configuration are fetched.

Both controls use only the existing immutable DTO, add no API/permission/schema or write, and do not modify basket/schedule editor state. Parent scope, loading, offline and failed-read hiding still control whether the viewer is mounted. Snapshot-keyed viewers reset local state when a different snapshot is opened. Snapshot totals and authority remain unchanged.

Regression tests cover twenty-row bounds, search/page reset, expanded-detail disposal, total-scope notice, revision zero and no requests. The completed snapshot-review batch verifies 337 frontend tests across the full run and corrected focused preview rerun; the production build passes on 8 December. See implementation status for the duplicate-expiry correction and exact run outcomes. Browser/device acceptance remains separate.
