# Advisory basket line ordering

Move line up/down reorders adjacent simulator inputs while preserving each line ID, variant/unit text and exact quantity string. The first line cannot move up and the last cannot move down. Focus follows the moved line to its Variant ID field; validation message associations remain attached to stable IDs. The ordered input list remains part of existing dirty tracking.

The new order is submitted only through the normal explicit preview save. Existing saved snapshots are not reordered or recalculated. Commands capture the ordered body once; unknown-outcome recovery reuses it unchanged. Move controls are disabled through the existing input lock and guarded during active/unknown commands. The simulation capability requirement remains unchanged. No API, database, arithmetic or stock action is added.

Regression coverage passes for boundary controls, exact values, stable IDs, focus, reviewed request order and unchanged-body recovery. Verification on 8 December covers 332 frontend tests across the full run and corrected focused pricing rerun; production build passes. See implementation status for exact outcomes. Browser/device acceptance remains separate.
