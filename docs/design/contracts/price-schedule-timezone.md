# Explicit schedule date interpretation

The create editor now offers Browser local time (default) or UTC. Its existing date controls keep their text when changing mode; the selected mode determines interpretation, and the help text explicitly describes reinterpretation. The UTC review updates before submission. UTC mode verifies UTC calendar components and is independent of host timezone. Both modes retain strict interval validation and open-ended support.

Mode is part of the local dirty fingerprint and locks with all other schedule fields during active/unknown commands. A write captures converted instants once; recovery reuses those instants and the original request/key. Clearing the form or copying an inspected record returns to local mode with blank dates. No timestamp mode is sent as an additional API field and no stored schedule is changed by selecting a mode.

This completes a three-feature batch with inspected-value copying and interval review. Tests cover exact UTC conversion, invalid calendar/order rejection, original-body recovery and mode locking. All 326 frontend tests across 36 files and the production TypeScript/Vite build pass on 8 December. Browser/device acceptance remains separate. Browser-local ambiguous daylight-saving times retain browser interpretation; UTC provides an explicit alternative.
