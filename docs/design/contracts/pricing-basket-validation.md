# Inline simulation input validation

Before creating a preview command, the simulator validates source, variant and unit UUID text and positive quantity strings. IDs are validated after trimming, matching the existing command normalization for line references. Quantities retain exact text and must match the pricing owner's current format: up to 16 integer digits, no leading zeros except zero itself, up to 8 decimal places, positive, no exponent/sign/whitespace. No floating-point arithmetic or rounding is used.

Invalid input sends no command, identifies fields using associated messages and aria-invalid, shows a summary and focuses the first invalid field. Values remain unchanged for correction; derived errors disappear as fields become valid. New basket clears attempted validation. Existing timestamp validation runs first. Validation adds no entity lookups and does not establish ownership, stock, unit compatibility, quantity policy, price availability or trading eligibility; the server still enforces those rules.

Recovery continues to use the original body/key with locked inputs. Client validation does not modify saved snapshots or create a new request during recovery. No API, permission or migration is added.

Regression tests cover UUID trimming, quantity boundaries and rejected formats, no command on failure, field focus, correction and exact decimal transport. Verification passes across the full 332-test run and corrected focused pricing rerun, with production build passing on 8 December. See implementation status for the corrected fixture assertion and exact run outcomes. Browser/device acceptance remains separate.
