# Clear schedule form

Catalog managers can clear the existing schedule-create form without affecting saved schedules or the browser. Dirty values require confirmation; declining keeps every field and focuses Variant ID. Accepting clears variant/unit/price/validity text and resets both tax-inclusive/default-scope flags to false. The empty values establish a clean baseline and Variant ID receives focus. A clean form clears without prompting.

Reset is disabled and guarded during active or unresolved commands, preserving original request recovery. It issues no read/write, deletes no stored record, retains prior saved-record confirmation and does not change list filters, selected detail, rule editor or basket. Existing access checks remain unchanged.

Regression coverage includes confirmed/declined reset, exact decimals, flags, default values, focus, unload-guard removal, no requests and unresolved-command locking. The completed three-feature schedule batch passes all 318 frontend tests across 35 files and the production build on 8 December. Browser/device acceptance remains separate.
