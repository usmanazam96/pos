# Basket removal recovery and empty-line cleanup

Remove line now retains the most recently removed line, including its ID, exact fields and former index. Undo last line removal reinserts it without replacing edits made to surviving lines. Bulk Remove empty lines uses the same one-level undo group. Restoration uses former indices clamped to the current basket length, preserves IDs and focuses the first restored Variant ID input. A later removal replaces this local undo group.

Empty means variant and unit text are both exactly empty and quantity is exactly `1`. Incomplete IDs, whitespace or reformatted quantities are preserved. Bulk removal always leaves at least one line. No lookup, command, amount calculation or snapshot modification occurs. Existing dirty tracking observes removals and undo; restoring the original basket can restore a clean baseline.

Undo is disabled when restoration would exceed 100 lines. Removal, cleanup and undo lock during active/unknown commands and require simulation capability. Starting a new basket or changing workspace scope clears undo history. Recovery remains the original captured body/key; undo never rewrites a pending command. Saved snapshots remain immutable.

Tests cover exact-value/ID restoration, preserving later edits, focus, conservative empty detection, grouped restoration, minimum line count, no additional requests and command locks. These additions complete the four-feature batch. The full run passed 331 of 332 tests; one overbroad no-request assertion was corrected, and all 27 pricing workspace tests then passed. Production build passes. See implementation status for details; browser/device acceptance remains separate.
