# Schedule and simulation navigation

## Add inspected references to a basket

An independently verified schedule can supply variant/unit IDs for a new simulator line. The inspector offers this only through the workspace's simulation-capable callback, with catalog read access already required for inspection. It appends a fresh line ID with quantity 1, preserves existing basket/source/time inputs and focuses the added variant field. Price, tax flag, dates and schedule identity/version are not copied into the request. Saving a preview still resolves prices independently through the owner at the chosen business time.

An active branch is required. A stored branch must match it; default records are permitted. The action is disabled/guarded while any command is active or unresolved and when the basket reaches 100 lines. It sends no command and does not clear incomplete existing lines. The action is absent for operators without simulation access.

## Inspect a captured price record

Expanded saved-preview lines offer an explicit captured-price inspection action when the operator also has catalog.read. It opens the existing independent schedule inspector for the captured price ID, focuses its input and reads through existing owner authorization. Both newly created and reopened previews use the shared viewer. The returned stored details never replace captured prices/revisions or recalculate snapshot amounts. Permission failures remain sanitized through the inspector.

Only explicit selection starts a read. The destination is read-only and adds no copy/basket actions of its own. Existing parent scope/loading/error/offline gates and snapshot keys remain in effect; separate detail queries include user/business/branch/authorization epoch. No endpoint, schema, grant or business command is added.

Regression tests pass for fresh-reference appending, preservation/focus, no automatic save and independent captured-price read without snapshot replacement. On 9 December the full frontend run passed 360 of 361 tests; the inherited captured-price test fixture was given its required QueryClient provider, and all seven preview tests then passed. Production build passes. See implementation status for exact outcomes; browser/device acceptance remains separate.
