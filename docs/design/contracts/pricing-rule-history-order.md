# Returned history order and review stepping

## Numeric ordering

The history list offers oldest/newest returned revision order. Sorting is numeric and local, after name/exact-number filtering. Changing order returns to page one and clears comparison/baseline. The response is still at most the oldest 501 stored revisions: newest returned is not a guarantee of latest stored history. No cursor, read or completeness claim is added.

## Adjacent match review

Within an expanded comparison, Review previous/next match follows the filtered list in its chosen order. Crossing a twenty-row page boundary also updates the list page. Each target change restores immediate-predecessor comparison, clears Hide matching fields and focuses the review heading. Boundary controls are disabled. Neighbouring matches can skip stored revision numbers; a notice makes that distinction explicit. The exact predecessor and optional earlier baselines still come from the full verified response, never inferred from display adjacency.

All controls remain read-only and inherit existing scope/cancellation/offline/error hiding. No rule-editor values or write revisions change. Regression tests cover numeric ordering, truncated-window notice, cross-page stepping, missing predecessors, baseline/filter reset, focus and no additional reads. These additions complete the four-feature history batch: all 341 frontend tests across 38 files and the production build pass on 8 December. Browser/device acceptance remains separate.
