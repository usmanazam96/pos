# Snapshot timing and source context

## Device-clock expiry status

The shared created/recovered preview viewer now displays stored expiry and a device-clock status. A one-second timer and browser focus update the display; reaching the expiry instant counts as expired. An invalid/inconsistent interval or device time before snapshot creation produces an unassessed status. Timers/listeners are disposed with the viewer. This is not trusted server time, an eligibility check or authorization. Amounts remain historical, no prices are refreshed and no commands or lookups are issued.

## Captured source review

An expandable source panel displays stored source type, ID, version, evaluation basis and branch reference. Revision zero is shown directly. The panel does not resolve the source, fetch branch/profile names, compare current versions or create a new basket. Parent snapshot keys reset expanded state when the selected snapshot changes; existing parent scope/loading/offline/error gates still hide unverified viewers.

Both features reuse the existing snapshot DTO without API, database or permission changes. Tests cover expiry boundaries, clock uncertainty, focus updates, timer cleanup, source expansion, zero version and no requests. These additions complete the four-feature snapshot-review batch. All 337 frontend tests have passed across the full run and corrected 15-test preview rerun; the production build passes after removing duplicated expiry text from the old lookup header. See implementation status for exact outcomes. Browser/device acceptance remains separate.
