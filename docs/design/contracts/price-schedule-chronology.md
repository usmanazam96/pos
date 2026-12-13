# Returned schedule chronology and interval filtering

## Date ordering

The schedule browser can retain server-returned order or order by oldest/newest start instant. Equal starts use schedule ID as a stable tie-breaker. Comparisons normalize offsets and retain fractional-second ordering rather than sorting ISO text or rounding to milliseconds. Sorting remains within the authorized bounded returned window; it does not establish complete history or effective price precedence. Changing order returns to page one without changing independent detail or create inputs.

## Contains-timestamp filter

An optional ISO timestamp with timezone filters returned records whose stored interval contains the instant: start inclusive, end exclusive, null end unbounded. It combines with existing ID/scope/tax filters. Invalid timestamps show an associated error and hide list rows without falsely reporting no matches. Blank input disables this filter. Reset and variant changes restore empty timestamp/server order. No filtering/sorting control sends another request.

Interval containment is not branch/unit precedence resolution, tax calculation, variant activation or a selling-price decision. A selected detail remains independently inspectable under the existing verified-window guard. No API, permission, schema or business command is added.

Tests cover offset-aware ordering, sub-millisecond boundaries, open-ended intervals, invalid timestamps, reset and no additional reads. These additions complete the four-feature schedule batch: all 355 frontend tests across 41 files and the production build pass on 8 December. Browser/device acceptance remains separate.
