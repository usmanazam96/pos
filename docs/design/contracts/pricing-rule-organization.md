# Returned rule organization

## Priority ordering

The current-rule browser offers server-returned order (default), highest priority first or lowest priority first. Comparisons use integer priority values; equal priorities use rule ID as a stable presentation tie-breaker. This is not a reimplementation of engine selection/stacking or a guarantee that a rule applies to any basket. Sorting is local to the existing bounded returned window and never changes stored priority values or write revisions.

## Stacking-group review

Group presence filtering distinguishes null (without stacking group) from stored non-null group configuration. A separate trimmed case-insensitive literal group-text search combines with presence, name/ID, type and simulation-status filters. Text search naturally excludes null groups. No matches stays distinct from an empty owner response. Group names are displayed as recorded; controls do not mutate groups or infer discount eligibility.

Changing either control resets local paging. Reset rule filters clears group mode/text and restores returned order along with the original filters. Scoped queries, offline/error/refresh hiding and command guards remain intact. Sorting/filtering never changes independent dirty forms/history; Revise still receives the exact selected record. No requests, commands, APIs, permissions or schema changes are added.

Regression tests pass for numeric/tie ordering, default-order restoration, correct revise binding, presence/text combinations and no extra reads. The completed four-feature rule-browser batch passes all 359 frontend tests across 41 files and the production build on 8 December. Browser/device acceptance remains separate.
