# Rule-history search and chosen-baseline comparison

## Search returned revisions

The existing history reader supports case-insensitive literal name substring search or an exact displayed revision-number match. Search filters only the already returned window (at most the oldest 501 revisions), with counts and local twenty-row pages. It does not claim complete/latest history or issue further reads. Search/reset/page changes close comparison and reset its baseline. Empty owner responses and no matches remain distinct. Comparisons draw from the full verified history rather than filtered rows.

## Compare with an earlier baseline

Review defaults to the exact immediate predecessor, preserving initial/missing-predecessor behavior. The operator may instead choose any earlier revision in the returned history, including zero. The table labels the chosen baseline and compares exact recorded fields without arithmetic. A notice distinguishes a span comparison from individual intervening changes. Changing baseline clears Hide matching fields; selecting another target restores immediate-predecessor mode. Only earlier revisions are offered; no restore, publish or editor write occurs.

Both controls inherit scope-bound reads, cancellation, offline/error/loading hiding and existing permissions. They perform no current-rule lookups and preserve independent draft editor state. No API, schema or grant changes are added.

Regression coverage passes for name/exact-number search, no-match/reset, predecessor availability through filters, chosen revision zero, missing intermediate history, matching-field reset and no extra reads. The completed four-feature history batch passes all 341 frontend tests across 38 files in the full run and the production build on 8 December. Browser/device acceptance remains separate.
