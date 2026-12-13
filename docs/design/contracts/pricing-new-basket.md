# Start a new advisory basket

Start new basket asks before discarding the simulator's local inputs. Declining preserves source identity, lines, exact decimal strings, time mode/input, validation errors and visible saved preview. Accepting creates a new source identity and new empty line (quantity 1), returns evaluation time to Now, clears time validation and hides the previous preview. Keyboard focus moves to the new line's Variant ID field.

Reset cancels an in-flight read recovery and clears local preview state. Stored snapshots remain unchanged and available through the independent saved simulation lookup. Reset sends no command, deletes no evidence and changes no rule/price editor. It is disabled and guarded while any command is active or has an unknown outcome, preserving the original recovery body/key. Permission remains pricing.simulate with pricing.read.

The feature is part of a three-feature frontend batch alongside line duplication and evaluation-time selection. All 311 frontend tests across 35 files and the production build pass on 8 December. Reset tests cover declined/accepted confirmation, retained inputs/validation, new identities, defaults, focus, no writes and unresolved-command locking. Browser/device acceptance remains separate.
