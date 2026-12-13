# Notifications and localization — frontend design

> **Core-first delivery priority (8 December 2026):** Essential supported-language usability in core; E1 messaging/expanded coverage; P1 presentation. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/notifications-localization/README.md) · [Backend](../../../features/notifications-localization/README.md) · [Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Routes and screen composition

- `/app/notifications`: current recipient's inbox; unread filter, localized title/body, source hint, available time and read state.
- `/app/preferences/notifications`: language, resolved fallback, timezone, optional channels, quiet hours and mandatory policy explanations.
- `/app/notification-admin`: authorized template, policy and delivery tabs. These are not general cashier settings.

Bell preview is small and privacy-safe; it never contains raw buyer data or payroll. Opening a notification fetches/rechecks the underlying record; reading a message does not approve an order or change a delivery outcome.

## Forms and components

| Form/panel | Fields | Validation and behavior |
| --- | --- | --- |
| Preferences | Locale, timezone, channel switches, quiet-hours range | Allowlisted locales/timezones; mandatory channels have a reason rather than a silently ignored toggle. |
| Endpoint enrollment | Channel, destination, consent reference, then challenge proof | Mask destination after submission; show pending verification, expiry and throttling. |
| Template editor | Key/version, locale, channel, subject/body, parameter schema, direction | Plain-text editing and safe fixture preview; reject unknown/unsafe parameters server-side. |
| Publication review | Exact template version and reviewer reference | Editing requires a new review/version; no silent edit of a published template. |
| Policy editor | Event, template/version, required channels, quiet-hour bypass, fallback locale | Explicit review required for critical bypass; never bypass consent by UI preference. |
| Deliveries | State, attempts, next retry, safe failure | Separate accepted, delivered, read and uncertain states. |

Use `InboxList`, `LocalePicker`, `QuietHoursEditor`, `TemplatePreview` and `DeliveryTimeline`. Browser fixture previews remain illustrative; server previews validate only the exact saved template/version/locale and do not prove provider formatting, consent or successful delivery.

## Accepted design API binding

Under `/api/v1`: `GET /notifications`, `POST /notifications/{id}/read`, `GET/PATCH /notification-preferences`; endpoint creation, verification and revocation use `/notification-endpoints` and its command routes. Templates create via `POST /notification-templates` and publish via `/{id}/publications`. Policy creation/edits use `/notification-policies`; deliveries read via `GET /notification-deliveries` and authorized retry via `POST /notification-deliveries/{id}/retries`.

[Platform reads](../../../contracts/platform-reads.md#notification-administration-and-server-preview) defines list/detail `GET /notification-templates`, `/notification-policies`, `/notification-endpoints` and their `/{id}` routes, plus delivery detail `GET /notification-deliveries/{id}`. These are accepted design bindings, not implemented endpoint claims. Template detail returns patterns/schema/direction/current ETag; endpoints return masked destinations and verification/consent state, never proofs or raw tokens. [Read models](../../../contracts/read-models.md) and [pilot acceptance](../../../pilot-acceptance.md) govern pagination/freshness and required evidence.

Save draft edits with `PATCH /notification-templates/{id}`; published content requires `POST /notification-templates/{id}/versions` and fresh review. `PATCH /notification-policies/{id}` selects a compatible published version and reviewed mandatory/bypass policy. After saving, use side-effect-free `POST /notification-templates/{id}/previews {expectedVersion,parameters,locale,timezone}` with current ETag to display `{requestedLocale,resolvedLocale,direction,subject,body,parameterErrors,warnings}` from the server renderer. Stale versions require reload; preview neither sends a message nor creates a delivery. The browser never calls `/notification-provider-callbacks`.

Use [browser session](../../../contracts/browser-session.md) for authentication/step-up: opaque same-origin `Secure`, `HttpOnly` cookie, tokens server-only. [Operation recovery](../../../contracts/operation-recovery.md) registers `POST /operations {operationType,sourceType,sourceId,sourceVersion,branchId}` before mutations; send `Operation-Id` and `Idempotency-Key` plus ETag for edits. Discover/recover with current-scope `GET /operations`/`GET /operations/{id}` after reload or lost response. Show PREPARED/RUNNING/SUCCEEDED/FAILED/RECONCILING/CANCELLED separately from delivery status; receipts commit atomically with local changes, and uncertain external delivery remains reconciling with no new-key send. One-use verification, callbacks and side-effect-free preview use their dedicated protocols, not generic replay of proof or message content.

## Localization behavior

English is the fallback baseline; Urdu releases require reviewed translations. Set document language/direction and MUI/i18next configuration together. Apply logical spacing and directional icons selectively; do not reverse barcodes, SKUs, phone numbers or numerals. Keep exact values as decimal strings; localized formatting never changes transmitted values.

Preferences show requested and resolved language when fallback occurs. Missing keys show safe fallback text, not code keys. Server error codes map to localized messages and field labels; raw provider messages are not translation strings. Locale change preserves safe unsaved form inputs and refreshes language-dependent queries without resubmitting commands.

Dates distinguish user display timezone, branch business date and lot plain-date expiry. Quiet hours crossing midnight display both days/timezone. No automatic translation of product identity or legal template text.

## States and safety

Inbox read state updates only after confirmed command or clearly reversible UI handling; it never changes the domain. Poll unread counts boundedly and stop on sign-out; live socket support is optional and requires a defined authenticated transport. Failed count retrieval is not a zero badge.

Revoked endpoints show ineligible state; suppress unsafe retries. A delayed reminder may target a completed approval, so open fresh domain detail. Sign-out and user switching clear all recipient queries. Render imported/template text safely; no arbitrary HTML, full contact values in telemetry, or signed deep links sent to analytics.

## Acceptance scenarios

1. English/Urdu inbox, template preview and mixed-direction values remain readable at phone/till widths and keyboard focus is stable.
2. Optional consent withdrawal and mandatory-channel policy produce distinct explanations and server outcomes.
3. Timeout after external acceptance shows uncertainty and does not trigger an automatic duplicate send.
4. Reassigned recipient cannot open a previously received protected source link.
5. Locale change preserves quantity/PKR precision and midnight quiet-hours boundaries.
6. Published template changes require revision review; malicious text is inert and missing translations fall back visibly.
7. Template/policy/endpoint reloads preserve ETags and masked data; saved-version server preview rejects unsafe parameters, exposes fallback and creates no intent, delivery or provider call.