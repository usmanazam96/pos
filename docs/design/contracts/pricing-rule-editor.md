# Pricing-rule unsaved-edit protection

The later [numeric and scope validators](pricing-rule-validation.md) identify invalid discount/minimum/priority and variant-reference inputs before creating commands, preserving exact valid decimal text and original revision preconditions.

Later [copy/reset actions](pricing-rule-copy-reset.md) add disabled new-draft templates and clear-create behavior using the existing unsaved/command guards. They do not reuse a source rule's revision as create authority.

The existing pricing workspace protects local rule fields before explicit Revise or Cancel revision actions. A fingerprint of all nine editor values is compared with the values loaded by Revise, or the initial create defaults. The comparison preserves decimal strings and array input text. Declining the browser confirmation keeps every field and the original write revision and focuses Rule name. Accepting Revise loads the selected returned revision; accepting Cancel restores a clean create editor. Clean editors do not prompt.

Dirty rule forms register a browser `beforeunload` guard. Browser support governs the displayed prompt. The later [unsaved basket guard](pricing-basket-unsaved.md) also protects explicit header navigation/sign-out for dirty rule or basket edits; a router-wide guard is not installed. Filtering, history review and refresh do not replace the editor or advance its optimistic concurrency baseline.

Fields are disabled while any command is active or has an unknown outcome. Rule submission also rejects duplicate attempts during that interval. Recovery retains the original request/key. Confirmed create/revise resets the rule editor; failed writes retain values. A failed subsequent list read does not replay a confirmed command. No backend, schema or permission changes are introduced.

Verification on 8 December: all 306 frontend tests and the production build pass. The 11 pricing workspace tests were also rerun after strengthening unknown-command lock/duplicate-submit assertions. Browser/device acceptance remains separate.
