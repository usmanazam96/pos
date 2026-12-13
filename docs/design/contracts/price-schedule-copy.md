# Start a new schedule from inspected values

With [explicit timezone selection](price-schedule-timezone.md), copying resets interpretation to Browser local time and clears dates; it never reinterprets source dates as new validity.

Catalog readers who also have catalog.manage can use an independently verified saved schedule as input for a new create form. The inspector supplies its detail response, never list-row data. Stored variant/unit IDs, exact price text, tax-inclusive flag and branch/default choice are copied. Both validity fields are cleared so the operator must choose a new interval. Record identity, revision and dates are not reused as write authority. The source record remains unchanged.

Dirty destination inputs require explicit replacement confirmation; declining preserves all values and focuses Variant ID. Accepted copy also focuses Variant ID and does not advance the confirmed-save baseline. No automatic save occurs. Existing create validation, overlap rules, server authorization and request identity remain authoritative.

The action is absent for read-only operators, disabled/guarded during active or unresolved commands, and unavailable for a stored branch different from the current active branch. Default schedules remain eligible. Unverified/loading/failed/offline inspector data cannot supply a copy. Scope-bound queries and existing component disposal remain unchanged. Copying does not change independent rule/basket fields or send another read/write.

No API, migration or permission is added. Regression coverage passes for exact-value copying, dirty confirmation/cancellation, blank dates, focus, no automatic save, read-only absence and command/foreign-branch guards. The completed batch passes all 326 frontend tests across 36 files and the production build on 8 December. Browser/device acceptance remains separate.
