# Stored price schedule inspection

The later [schedule/basket links](pricing-schedule-basket-links.md) let authorized simulators append inspected variant/unit references and catalog readers inspect a captured price from a saved preview. The destination read is independent of captured snapshot facts.

The create editor now provides independent [price/reference validation](price-schedule-input-validation.md), preserving exact values and existing owner authority before a create command.

The create editor now offers [interval validation and UTC review](price-schedule-period.md), preserving independent stored-record inspection and backend overlap authority.

The later [new schedule action](price-schedule-copy.md) lets catalog managers copy independently verified detail values into the create editor. Validity dates remain blank, dirty replacement requires confirmation and no write is issued by the action.

The installed pricing workspace now exposes a read-only schedule inspector using the existing `GET /api/v1/catalog/price-schedules/{id}` owner endpoint. It introduces no API, database, permission or command changes. Catalog read access is sufficient to enter the schedule workspace; advanced pricing read/manage/simulate capabilities remain independently gated. Catalog managers can reach the existing catalog price form without gaining promotion permissions. The Catalog workspace link recognizes these existing catalog capabilities.

The operator enters a known schedule UUID explicitly or selects Inspect schedule from the variant browser. No detail read occurs on ordinary mount or on input changes; explicit row selection mounts a fresh inspector with the validated record ID and focuses its ID input. A valid explicit submit reads the record; resubmitting the same ID explicitly refreshes it. Invalid IDs are associated with the input and rejected locally. The transport validates the returned UUID against the requested identity (case-insensitively), requires a safely representable nonnegative revision and nonnegative plain-decimal price string, and preserves amount text without rounding or floating-point arithmetic.

The inspector displays only stored fields: schedule/variant/unit IDs, business-default or stored branch scope, PKR unit price, stored tax-inclusive boolean, valid-from/until, creation timestamp and schedule revision. A null end date is shown as no end date stored. Timestamps retain their source ISO representation. It does not infer whether the record is current, select branch/default precedence, resolve checkout prices, calculate tax, reprice history, publish a promotion or authorize a sale.

The backend remains authoritative for tenant ownership and live catalog read within the target record's scope. Default records use the owner's organization read check; branch records use the existing branch membership/read checks. UI capability hints grant no authority and do not imply that every entered ID will be readable. Missing, forbidden and failed reads use one sanitized UI message, without rendering server codes or prior prices. No additional branch, product or unit-name lookups are made.

Queries use same-origin credentials, `cache: no-store`, cancellation signals and in-memory query keys including user/business/active-branch/authorization epoch and schedule ID. Input changes cancel replaced reads and hide prior results. Loading, failure and offline state hide old data. Automatic retries and focus refetches are disabled; restoring connectivity can revalidate an already submitted read through its online gate. Scope changes replace the inspector through its owner key; losing catalog read removes it. Existing rule, schedule-create, simulation and command-recovery state is not modified by this component. There is no browser persistence or automatic create/write after an uncertain command.

## Variant schedule browser

The independent [clear schedule form action](price-schedule-reset.md) restores local create defaults and focus, with dirty confirmation and unresolved-command guards. It retains saved records and browser state.

Schedule creation now has independent [unsaved-edit protection](price-schedule-unsaved.md). Dirty inputs are protected on explicit header departure/unload; fields lock during unresolved commands. Confirmed-write baselines remain separate from list refresh outcomes.

The later [returned-window filters](price-schedule-filtering.md) support schedule/unit ID, scope and stored tax flags with local 20-row pages. They add no server cursors or completeness guarantee and preserve independently read details when local filters hide a row.

`GET /api/v1/catalog/price-schedules?variantId=…` remains the owner list endpoint. The scoped browser validates the variant UUID before reading, binds every returned row to that variant, rejects more than 201 rows and verifies that branch-specific rows match the active list branch (business-only context permits defaults only). Backend authorization remains authoritative. The owner query reads at most 201 rows before applying branch/default visibility, so this is explicitly a bounded window, not a complete or paginated history, even when fewer rows are returned. No pagination or completeness guarantee is fabricated.

Rows preserve stored price/unit/scope/interval text and offer an explicit Inspect action. Selection performs the independent record read rather than copying list amounts into a detail view. Changing the variant cancels replaced list reads and clears list-selected detail. Loading, read errors and offline state hide old rows; a list-selected inspector is disposed when its row is no longer verified. Independent manual-ID inspection remains available without a loaded list. All list requests use scope-bound in-memory query keys, cancellation, no automatic retries and no focus refetch.

A confirmed schedule-create response now shows its saved record ID and starts a separate browser refresh only when catalog read is available. The local refresh token is UI read identity, not an Operation-Id or durable recovery record. Confirmation is retained if that read fails; the UI retries only the list read, never the accepted write. A lost write response still uses the existing original-command recovery and starts no automatic list refresh until confirmed. Both confirmation and refresh requests are bound to their originating user/business/branch/epoch; late outcomes cannot auto-read into a replacement scope. Existing create/rule/simulation fields remain intact.
