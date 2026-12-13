# Notifications and localization — backend design

> **Core-first delivery priority (8 December 2026):** Essential supported-language usability in core; E1 messaging/expanded coverage; P1 presentation. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Scope and implementation baseline
- Proposed backend design for [requirements](../../../features/notifications-localization/README.md); see [shared architecture](../../architecture.md).
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL with Flyway; notification delivery is asynchronous and never the source of business truth.
- Product owners approve initial locales, for example `en-PK` and `ur-PK`; a locale existing in a library does not mean product translation coverage is approved.
- Notifications do not complete approvals, post sales or reserve inventory; online-first deep links always reauthorize against the owning module.
- Source money is `numeric(19,2)`, quantity `numeric(20,6)` and intermediate unit price `numeric(24,8)`; presentation must never alter exact numeric values.

## Java components and ports
- `notifications.application.IntentProjector` consumes subscribed source events using the consumer inbox and creates tenant-scoped intents.
- `RecipientResolver` queries current role/branch eligibility and mandatory subscription policy; `PreferenceService` owns optional channel, locale and quiet-hour settings.
- `TemplateRegistry` manages immutable published template versions, declared parameter schemas and approved locale fallback chains.
- `LocalizedRenderer` uses validated message patterns and locale/date/number formatting, with explicit text direction in its output contract.
- `DeliveryPlanner` calculates schedule in the recipient's timezone and binds the template version; `DeliveryWorker` performs provider I/O outside database locks.
- `ChannelAdapter` implementations provide in-app, email, SMS or push only when configured and approved; no provider is assumed by this design.
- `DeliveryReceiptController` authenticates callbacks through provider-specific verified adapters, rather than believing an arbitrary status field.
- `SourceAccessPort` rechecks the deep-linked record; `OwnerDevicePort` supplies active push destinations and device/session eligibility from owner-mobile/security.
- `NotificationAuditPort` records policy/template changes and delivery administration without copying message contents into audit logs.

## Storage and tenant-aware constraints
- Every row has UUID `tenant_id`; source branch `branch_id` is present for scoped events and carried through intent/delivery checks.
- `notification_template(id, tenant_id, template_key, version, locale, channel, subject_pattern, body_pattern, parameter_schema, state, direction)`.
- Unique `(tenant_id,template_key,version,locale,channel)`; published versions are immutable, and activation changes a separate versioned policy pointer.
- `notification_policy(id, tenant_id, event_type, template_key, active_version, mandatory_channels, quiet_hours_bypass, fallback_locale, version)`; unique tenant/event type.
- `notification_preference(id, tenant_id, user_id, locale, timezone, quiet_start, quiet_end, optional_channels, consent_refs, version)`; unique tenant/user.
- `notification_endpoint(id, tenant_id, user_id, channel, destination_secret_ref, destination_hash, verified_at, revoked_at, consent_ref, version)`; scoped uniqueness for active user/channel/destination.
- Push endpoint tokens remain with the mobile device owner; store a device reference rather than a second independently mutable token registry.
- `notification_intent(id, tenant_id, branch_id, source_event_id, reminder_id, template_key, template_version, safe_parameters, source_type, source_id, created_at)`.
- Source-event processing is inbox protected; explicit reminders receive a new intent/event ID and link back to the originating event, rather than bypassing deduplication.
- `notification_delivery(id, tenant_id, branch_id, intent_id, dedupe_event_id, recipient_id, channel, locale, scheduled_at, state, attempt_count, lease_until, next_attempt_at, version)`.
- Unique `(tenant_id,dedupe_event_id,recipient_id,channel)` enforces one channel delivery for a source event; changing a template version does not create another delivery.
- `notification_message(id, tenant_id, branch_id, intent_id, recipient_id, title, body, direction, source_link_ref, available_at, read_at)`; unique tenant/intent/recipient.
- `notification_attempt(id, tenant_id, delivery_id, attempt_number, request_digest, provider_ref, started_at, finished_at, outcome, safe_error)`; unique tenant/delivery/attempt.
- `notification_receipt(id, tenant_id, provider_account_id, external_receipt_id, delivery_id, provider_status, received_at)`; unique tenant/provider account/receipt ID.
- Index delivery `(tenant_id,state,next_attempt_at,id)`, inbox `(tenant_id,recipient_id,read_at,available_at DESC,id)` and receipt provider reference for reconciliation.
- Composite FKs prevent tenant/branch mismatches; rendered external bodies are encrypted with short policy retention, while long-lived records retain safe metadata only.

## REST user and administrator contracts
- [Platform reads](../../contracts/platform-reads.md#notification-administration-and-server-preview) closes the administration gaps as accepted design: list/detail `GET /notification-endpoints`, `/notification-templates`, `/notification-policies` and their `/{id}` routes, plus `GET /notification-deliveries/{id}` with masked safe DTOs and versions.
- `PATCH /notification-templates/{id}` edits only a draft; `POST /notification-templates/{id}/versions` creates a separately reviewed draft from published content. `PATCH /notification-policies/{id}` explicitly changes the published template pointer and reviewed policy fields. All require current ETags and operation headers; a named template content version is distinct from its edit ETag.
- `POST /notification-templates/{id}/previews {expectedVersion,parameters,locale,timezone}` renders the saved version server-side and returns resolved locale/direction/subject/body/errors/warnings. It is side-effect-free, rate/size limited, uses safe parameters and creates no intent/delivery/provider call. It validates ERP rendering, not provider appearance or delivery success.
- Browser access follows [browser session](../../contracts/browser-session.md). Mutations follow [operation recovery](../../contracts/operation-recovery.md): register `POST /operations`, send `Operation-Id` and `Idempotency-Key`, recover with scoped `GET /operations`/`GET /operations/{id}`. Commit local receipt with local change; external send uncertainty remains `RECONCILING` and never authorizes a new-key send. One-use enrollment verification, provider callbacks and preview use their specific protocols.
- Apply [read models](../../contracts/read-models.md) and [pilot acceptance](../../pilot-acceptance.md); reload/version-conflict, immutable publication, consent, preview-without-send and lost-response scenarios are design acceptance, not evidence of implementation.
- Paths start `/api/v1`; tenant derives from verified identity, never request content. Errors use the shared architecture envelope `{type,status,code,title,correlationId,fieldErrors}`.
- Command POSTs require `Idempotency-Key` and tenant/operation/key uniqueness with canonical request hash; changed payload reuse returns `409 IDEMPOTENCY_CONFLICT`.
- Edits require `If-Match`, with `428 PRECONDITION_REQUIRED`/`412 VERSION_CONFLICT`; all resource responses that can change expose version/ETag.
- `GET /notifications?unreadOnly=&cursor=&limit=` → `{items:[id,title,body,direction,locale,availableAt,readAt,sourceLink],nextCursor}` scoped to current recipient.
- `POST /notifications/{id}/read`: `{read:true}` → `{id,readAt,version}`; reading never changes external delivery acknowledgement or underlying domain state.
- `GET /notification-preferences` → `{locale,resolvedLocale,timezone,channels,quietHours,mandatoryPolicies,version}`.
- `PATCH /notification-preferences`: `{locale,timezone,channels,quietHours}` → same representation; `422 INVALID_TIMEZONE|UNSUPPORTED_LOCALE|MANDATORY_CHANNEL_REQUIRED`.
- `POST /notification-endpoints`: `{channel,destination,consentRef}` → `202 {endpointId,state:AWAITING_VERIFICATION,version}`; never echo unmasked destination.
- `POST /notification-endpoints/{id}/verifications`: `{challengeId,proof}` → `{endpointId,state,version}`; challenges expire, throttle and permit one successful use.
- `POST /notification-endpoints/{id}/revocations`: `{reason}` with current version → `{endpointId,state:REVOKED,version}`.
- `POST /notification-templates`: `{templateKey,version,locale,channel,subject,body,parameterSchema,direction}` → `201 {templateId,state:DRAFT,version}`.
- `POST /notification-templates/{id}/publications`: `{reviewRef}` plus current ETag → `{state:PUBLISHED,version}`; `422 INVALID_PATTERN|UNSAFE_PARAMETER`, `409 VERSION_ALREADY_PUBLISHED`.
- `POST /notification-policies`: `{eventType,templateKey,activeVersion,mandatoryChannels,quietHoursBypass,fallbackLocale,reviewRef}` → `{policyId,version}`; policy edits use `PATCH` and ETag.
- `GET /notification-deliveries?state=&branchId=&cursor=` → safe `{deliveryId,state,attemptCount,nextAttemptAt,errorCode}` metadata for authorized operators.
- `POST /notification-deliveries/{id}/retries`: `{reason}` plus ETag → `202 {deliveryId,state,version}`; `409 DELIVERY_UNCERTAIN|DESTINATION_REVOKED` where unsafe.
- `POST /notification-provider-callbacks/{accountId}` accepts only that adapter's verified schema → `202 {receiptId,accepted}`; external identity binds tenant/account, not callback JSON.
- Provider callbacks use authenticated external receipt/event identity for idempotency; `401` invalid signature, `400` malformed body, `409` authenticated contradictory receipt conflict.
- User-facing cross-tenant or other-recipient IDs return `404`; template/policy administration without grants returns `403`.

## Intent, delivery and localization workflows
- Domain transaction commits business change plus outbox; projector commits inbox marker, intent and recipient deliveries atomically, never modifies the source record.
- Inventory supplies low-stock/availability facts; notifications do not calculate a second stock balance. Batch supplies safety alerts through its authorized contract.
- Resolve recipients at creation and recheck current membership, branch scope, consent, endpoint and mobile-session eligibility immediately before sending.
- A recipient who lost access becomes `SUPPRESSED`, not retried with stale contact details; recheck inbox reads and deep links against current permissions too.
- Delivery states: `SCHEDULED → READY → SENDING → ACCEPTED → DELIVERED`; safe transient failures use `RETRY_WAIT`, permanent failures `FAILED`, exhausted retries `DEAD_LETTER`.
- Provider acceptance means only accepted-for-processing; `DELIVERED` requires a verified delivery receipt or channel-defined durable delivery evidence.
- In-app delivery becomes delivered when inbox message persistence commits; `read_at` is an independent fact and never inferred from provider delivery.
- Ambiguous send timeout becomes `DELIVERY_UNCERTAIN`; query the provider by stable reference when supported before another send.
- Provider idempotency uses stable delivery ID across retries where supported; otherwise do not claim exactly-once external delivery and expose possible-duplicate policy explicitly.
- Freeze template version, locale and safe parameters for reproducibility, but reevaluate current suppression/quiet-hour rules before sending a delayed attempt.
- Fallback chain is exact approved locale → approved language locale → tenant default → product default; record `requestedLocale`, `resolvedLocale` and missing-key metric.
- Publication validates all required parameters, plural/select syntax and escaping; no arbitrary Java, reflection, executable markup or untrusted template expressions.
- Store instants as UTC; format using explicit recipient/store IANA timezone and locale, never server JVM defaults or handset timestamps.
- Quiet hours spanning midnight use local dates; DST gaps advance to the next valid instant and overlaps choose a documented deterministic instant, with boundary tests.
- Mandatory/security alerts bypass quiet hours only for an approved policy; channel consent and lawful delivery constraints are not silently overridden.
- PKR formatting and localized digits are display-only; canonical numeric JSON remains decimal strings with unchanged precision, including six-place quantities.
- Render `direction:RTL` for Urdu and apply bidi isolation to mixed SKU/amount/reference tokens; client layout/accessibility needs separate visual acceptance.

## Events, privacy and recovery
- Standard outbox envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; inbox unique `(tenant_id,event_id,consumer)`.
- Subscriptions include owner-approved `LowStockDetected`, `ApprovalRequested`, `BackupFailed`, `DeviceHealthChanged` and other explicit event schemas, not generic database-change dumps.
- Publish `NotificationDeliveryChanged` and policy/template audit events in state-change transactions; avoid recursively notifying on every notification failure.
- Ordering uses source aggregate versions; obsolete approval reminders are suppressed after querying the domain, not sent merely because an older event arrived late.
- External messages carry minimal hints and opaque deep links; omit PAN, payment credentials, sensitive totals, full customer identities and authentication secrets.
- Only verified destinations can receive optional external messages; subscription consent and unsubscribe precedence remain auditable and adapter-specific.
- Lease work in short `SKIP LOCKED` transactions; send outside DB locks, record completion with expected version, and recover expired leases into safe/uncertain states.
- Use bounded exponential backoff with jitter and `Retry-After` where trustworthy; bad numbers, revoked tokens and permanent bounces disable destinations and require user repair.
- Monitor oldest pending intent, provider acceptance/delivery lag, uncertain count, template fallback rate, dead letters and scope-based suppression.
- Phase 1 encrypted backup and isolated restore include templates, preferences, consent and dedupe history; fence external sends during restore and reconcile provider outcomes before replay.
- No notification callback may post POS/credit/purchase changes; their core transactions remain atomic without `REQUIRES_NEW`, with Phase 2 GL consuming source events separately.

## Concrete backend verification
- Deduplication test: deliver the same low-stock event repeatedly/concurrently; one intent and one delivery per recipient/channel survive, while a distinct reminder is independently deliverable.
- Transaction test: source rollback creates no intent; projector failure rolls back inbox marker and deliveries so replay recovers all recipients.
- Authorization test: reassign branch or revoke device between queueing and sending; message is suppressed and deep-link/inbox reads deny protected content.
- Locale tests: approved English/Urdu templates render exact PKR amounts, six-decimal quantities, plural forms, mixed-direction SKU references and deterministic fallback.
- Quiet-hour tests cover midnight, timezone change, daylight-saving gap/overlap and explicit security-policy bypass without disabling consent checks.
- Provider tests cover accepted-but-undelivered, duplicate/out-of-order receipts, transient rate limit, permanent bounce and timeout after remote acceptance.
- Idempotency test: unknown provider send is reconciled before retry; no exactly-once assertion is made for a provider without that capability.
- Privacy tests prove secrets and full contact/payment fields never appear in message previews, telemetry or audit exports; unauthorized template injection is rejected.
- Recovery test: worker crash and restored queue do not silently discard intents or blindly resend uncertain external messages.
- Proposed backend tests and client-facing RTL acceptance are documented only; no tests or builds run in this task.
