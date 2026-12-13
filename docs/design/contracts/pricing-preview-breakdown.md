# Recorded pricing preview breakdown

The later [captured-price inspection action](pricing-schedule-basket-links.md) opens an independent owner read when catalog read is available; the returned record never replaces saved amounts/revisions.

The [snapshot context panel](pricing-snapshot-context.md) now displays device-clock expiry and expandable source/type/version/basis/branch references. Neither view implies current validity or checkout authority.

The later [snapshot review controls](pricing-snapshot-review.md) add local line search/twenty-row pages and an expandable captured rule-revision viewer. Snapshot totals remain for all lines regardless of filters.

The installed create-preview result and saved-simulation lookup share a read-only line breakdown. It renders the existing evaluation DTO; no API, permission, database or financial posting behavior is added. Saved reads retain live `pricing.read` and the active-branch owner checks. Creating a preview retains the separate simulation/catalog owner checks. Identifiers are opaque references, without additional product, price, mapping, profile or current-rule lookups.

Each line displays its recorded variant reference, quantity, unit price, gross amount, total discount and discounted subtotal. All decimal strings are rendered as received, with LTR isolation and no JavaScript quantity or money arithmetic. The table is a focusable horizontal-scroll region for narrow screens. Totals remain the server's recorded summary, not a recomputed sum of displayed rows or a checkout/tax decision.

One expanded line shows line/price/mapping references, captured price/mapping revisions, stored tax-inclusive boolean and captured price end time. Missing captures are reported explicitly rather than replaced with current data or default values. A null price end time is distinct from the saved snapshot's own expiry. Rule discount allocations show stored reference/amount pairs, sorted by UUID only for presentation; this does not assert evaluation priority. At most 20 allocations render per page. Opening/closing a line resets that local page, and expanding another line closes the previous one. These controls make no requests and do not edit any basket or schedule.

The decoder bounds saved line/capture arrays to the installed engine limit of 100 and rejects duplicate line/capture identities. Saved GET responses must match the requested snapshot UUID; the lookup additionally checks the active branch. No current amounts, referenced entity names, unit conversions or missing historical values are inferred. Historical/expired previews remain advisory records, not reusable checkout authorization.

Input/scope replacement cancels saved lookup reads; loading, failure and offline state hide prior records and their expanded lines. Current-preview recovery now has separate read loading/failure/retry state: an error hides the old facts but retains the known ID privately for explicit read retry, without evaluating or posting again. Scope changes clear current preview state and cancel recovery reads, and late replies cannot restore old-branch facts. Going offline cancels recovery and requires a successful read before restoring that view. Original simulation command recovery remains separate from these reads; existing editor inputs and command identities are preserved.
