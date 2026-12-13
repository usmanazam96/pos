# Advisory simulation evaluation time

The existing evaluation command already accepts `businessTime`. The simulator now offers Now at submission (default) or Specified time. Specified input requires a valid ISO 8601 timestamp with timezone, validated with the shared Zod dependency and normalized to a UTC instant before submission. Invalid input creates no command and preserves basket/source fields. Changing mode clears validation errors without discarding the entered timestamp.

Time selects effective stored catalog price schedules using existing owner behavior. Rule selection still uses current enabled simulation revisions; this is not historical rule replay or a guarantee of future sale pricing. No client price calculation, tax calculation, stock reservation, API, permission or migration is added.

The time is captured once in the original command body, including in Now mode. Unknown-outcome recovery reuses that body/key rather than recalculating the timestamp. Time controls share the basket's active/unknown-command lock. Created and reopened saved preview views show the stored evaluation time independently of creation and expiry.

Regression tests cover timezone rejection, offset normalization, validation clearing and captured-time recovery. The completed simulator batch passes all 311 frontend tests and the production TypeScript/Vite build on 8 December. Browser/device acceptance remains separate.
