# Unsaved price-schedule protection

The existing schedule-create form tracks exact variant/unit ID text, unit-price text, validity input text, tax-inclusive flag and default-scope flag. Its initial values form a clean baseline. Every exact change marks the form unsaved; reverting all values clears that status, including decimal-format-only changes. No price arithmetic or normalization is used to determine dirtiness.

Dirty forms and unresolved schedule commands register a browser beforeunload guard. Existing explicit workspace header navigation and sign-out confirmation now also consider schedule edits, including catalog-only managers. Declining departure preserves fields. This covers explicit header actions and supported unload prompts, not every router/history navigation mechanism; no local persistent draft storage is added.

All schedule inputs lock during active or unresolved commands. Submission also rejects duplicate attempts, offline submission and missing catalog-manage capability. The original command captures a local editor fingerprint alongside its existing request/key. Confirmed writes for the same scope advance that baseline without clearing values. Network uncertainty retains the request and dirty state for original-key recovery. Definite rejection unlocks the unchanged dirty form for correction.

A later list-read failure cannot mark a confirmed write unsaved or replay it. Read filtering/refreshing does not advance the form baseline. The local fingerprint never enters the API body. No endpoint, schema, permission or backend change is introduced.

Regression cases cover exact edits/reversion, cancelled departure, unload registration, confirmed-save/failed-list separation, definite rejection and same-body/key unknown-command recovery. The completed schedule batch passes all 318 frontend tests across 35 files and the production build on 8 December. Browser/device acceptance remains separate.
