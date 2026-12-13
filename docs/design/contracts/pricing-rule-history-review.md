# Recorded pricing-rule revision review

The [returned-order/review stepping controls](pricing-rule-history-order.md) now support numeric order and adjacent filtered-match review across pages. Missing predecessors remain unknown even when displayed matches are adjacent.

Later [history navigation controls](pricing-rule-history-navigation.md) add local returned-revision search and an optional earlier baseline. Immediate predecessor remains the default; span comparisons are explicitly labeled. The initial reader was verified in earlier batches; the new controls are pending their current batch verification.

The pricing workspace now opens a scoped, cancellable history reader from each rule's Revision history action. It reuses `GET /api/v1/pricing/rules/{id}/history`, whose owner requires live organization `pricing.read`. No API, permission, migration, write command or approval behavior is added. The existing rule editor remains independent; reviewing history never changes its fields or revision precondition.

The owner returns at most the oldest 501 revisions, not a complete/latest-history guarantee. The client verifies the requested rule identity, unique revision numbers and existing 500-reference bounds for included/excluded variants. Local pages show 20 returned revisions at a time and never fabricate server cursors or fetch additional windows.

Review revision displays nine allowlisted fields beside their immediately preceding stored values: name, discount type/value, priority, stacking group, minimum quantity, included/excluded variant references and enabled-for-simulation flag. Comparison uses exact recorded values without money arithmetic or current-rule lookups. Revision zero is explicitly initial; a missing predecessor for a later revision is unknown, never assumed creation. Null, empty text/list, zero and false remain distinct. Hide matching fields filters only equal recorded values. IDs are plain references, with no source-name/profile lookups, restore or publish controls.

Requests are keyed by user/business/branch/authorization epoch and rule ID, consume cancellation signals, remain in memory and are not retried automatically. Scope changes or selecting another history dispose the previous reader. Loading, failure and offline state hide old history/comparisons; explicit reload clears comparison/page selection. The table scrolls horizontally, and long variant-reference lists use keyboard-scrollable bounded cells. Historical configuration does not establish current eligibility or trading authority.

The initial reader and new search/chosen-baseline/order/navigation cases pass in the completed history batch: all 341 frontend tests across 38 files and the production build on 8 December. Browser/device acceptance remains separate.
