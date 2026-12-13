# Searchable draft pricing-rule browser

The later [variant-scope tools](pricing-rule-variant-scope.md) inspect included/excluded references and filter configured scope by UUID without catalogue lookups or discount-eligibility claims.

Later [rule organization controls](pricing-rule-organization.md) add local priority order and stacking-group presence/text filtering; these do not determine basket eligibility.

The pricing workspace uses existing `GET /api/v1/pricing/rules` with `pricing.read`. It accepts at most 501 current revisions and rejects duplicate rule identities case-insensitively. The bounded returned window is not a complete historical inventory. No endpoint, grant, migration or business command is added.

Case-insensitive literal name/ID search, simulation status and discount type combine locally, with twenty matching rows per page. Changing filters, resetting or refreshing returns to page one. Counts describe only matching returned rules. Raw decimal values and IDs are preserved. Simulation status does not establish publication or sale eligibility.

Queries include user, business, branch and authorization epoch, use cancellation signals and do not retry automatically. Refetch, failure and offline states hide unverified rows. Reconnection requires explicit refresh. Errors are sanitized. History remains read-only; replacing the revision editor requires manage access and is blocked during active/unknown commands.

Filtering, paging and refreshing preserve form values and the original revision baseline. Confirmed writes request a separate read refresh; a failed list read cannot turn the accepted write into an unknown command or resend it. Only explicit Revise or Copy to new draft changes editor fields through the existing dirty/command guards. History review remains independent of filters.

Regression tests in `PricingRuleBrowser.test.tsx` passed as part of the completed three-feature batch: 306 frontend tests and the production build on 8 December. This is component/transport verification, not browser/device or production acceptance.
