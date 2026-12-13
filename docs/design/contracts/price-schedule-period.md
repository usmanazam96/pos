# Schedule interval validation and UTC review

The later [explicit timezone selector](price-schedule-timezone.md) adds UTC interpretation as an alternative to the browser-local default. The selected mode is displayed and controls both validation and submitted instants.

The create form displays the browser's timezone and converts its datetime-local values to UTC instants for review. A valid start is required; a blank end remains open-ended. An entered end must be strictly later than the start, matching the catalog owner's existing rule. The UI labels the interval start-inclusive/end-exclusive and does not infer price eligibility or overlap approval.

Local parsing verifies calendar/time components after browser conversion, rejecting invalid dates and normalized nonexistent local times instead of silently changing them. Browser timezone rules still govern local-time interpretation, including ambiguous daylight-saving times. Values with an explicit offset are not accepted in these local controls; the separate simulation timestamp field continues to support offsets. Optional seconds/milliseconds are preserved by conversion.

Submitting an invalid interval sends no command and shows an error associated with both date inputs. Correcting the interval removes the error and shows the corresponding UTC start/end without changing amount, IDs, flags, dirty baseline or recovery identity. Copying stored values or clearing the form resets attempted validation. Unknown-outcome retries still reuse the previously captured command instants rather than recomputing dates.

No endpoint, migration or permission is added. Regression tests cover malformed/invalid calendar input, seconds/milliseconds, open ends, equal/reversed bounds and corrected UTC command values. The completed batch passes all 326 frontend tests across 36 files and the production build on 8 December. Browser/device acceptance remains separate.
