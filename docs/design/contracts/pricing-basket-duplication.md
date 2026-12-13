# Advisory basket line duplication

The existing simulator can duplicate a line immediately after its source. Variant ID, unit ID and quantity are copied exactly, including decimal formatting and incomplete input. The copy receives a new line identity and focuses its Variant ID input. Editing/removing the copy leaves the source and other lines unchanged. No duplicate action saves a preview, resolves current prices or reserves stock.

Both Add and Duplicate are bounded at 100 lines, matching the existing owner command limit. Duplication requires simulation access. All simulation inputs, line actions and source identity are disabled during active or unresolved commands. Submission also guards that interval so synthetic duplicate submits cannot create another command. Retry reuses the captured request and operation identity. Existing saved previews remain independent historical results.

No API, grant, schema or backend calculation changes are introduced. Regression cases in PricingWorkspace.test.tsx cover exact copied values, fresh IDs, placement, focus, independent removal and identical-body/key recovery. The completed three-feature simulator batch passes 311 frontend tests and the production build on 8 December. Browser/device acceptance remains separate.
