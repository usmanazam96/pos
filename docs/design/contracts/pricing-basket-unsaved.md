# Unsaved simulation edits

The simulator compares exact source identity, ordered line values/identities, time mode and timestamp text with its initial or last confirmed-save baseline. Decimal strings are compared without rounding or normalization. Reverting every value restores a clean editor. Start new basket establishes a fresh clean baseline.

Dirty baskets register a browser reload/close guard. Catalog workspace, Access and session, and Sign out ask before discarding unsaved pricing-rule or simulator edits. Declining keeps values unchanged. These header actions are blocked while a command is active or unresolved; unknown evaluation outcomes also keep the unload guard active. This covers explicit header actions and supported browser unload prompts, not browser history or every application navigation mechanism. It adds no persistent draft storage.

Evaluation commands capture the editor fingerprint alongside their original body/key in local recovery state. Only a confirmed save for the current scope advances the baseline. Failed commands and read-only saved-preview recovery leave it unchanged. Saved results remain immutable and display a notice when the basket differs from their confirmed-save baseline; changing inputs never silently recalculates displayed amounts.

The feature adds no API, schema or permission. Frontend tests cover exact decimal edits/reversion, cancelled navigation, unload registration, unresolved-command navigation locking and clean-save/dirty-after-save behavior. Immediate verification on 8 December: 312 frontend tests across 35 files and the production TypeScript/Vite build pass. Browser/device acceptance remains separate.
