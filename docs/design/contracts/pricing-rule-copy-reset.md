# New-rule templates and create-form reset

## Copy a saved rule to a new draft

Authorized pricing managers can copy a verified current rule from the existing browser into the create form. All nine configuration fields retain stored values/decimal text, except enabled-for-simulation is deliberately set to false. A notice describes the unsaved, disabled copy. The rule ID/revision are not reused; explicit Save draft rule uses the existing create endpoint, fresh command key and no source ETag. The source rule is unchanged. No write is triggered by copying.

Dirty create/revision fields require replacement confirmation. Declining preserves fields and the original revision baseline; accepting switches to create mode and establishes the normal blank/default baseline so copied values remain unsaved. Focus goes to Rule name. Only verified online list rows offer copying; manage permission and active/unknown-command guards apply.

## Clear the create form

Clear rule form is available in create mode. Dirty edits require the existing discard confirmation; a clean form clears without prompting. Accepted clear restores name/type/value/priority/group/minimum/reference/enabled defaults, removes the copy notice, sets a clean baseline and focuses Rule name. It issues no request, changes no saved rule, and leaves independent schedule/basket/history state intact. Revision mode retains its existing Cancel revision behavior.

Both features use existing commands/permissions; no API, migration or grant is added. Regression tests pass for exact disabled-copy configuration, cancelled replacement, create POST without source identity/ETag and dirty/clean reset. The completed rule-editor batch passes all 348 frontend tests across 39 files and the production build on 8 December. Browser/device acceptance remains separate.
