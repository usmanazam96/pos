# Platform reads, administration and job discovery

## Status and shared contracts

Accepted documentation design, not implemented endpoints or runtime acceptance evidence. This contract closes the read/admin/job gaps for owner mobile, recovery, audit, notifications, fiscal, analytics and commerce screens. Feature backend documents retain domain commands and invariants; this document supplies their missing DTOs and discovery routes. All routes below are ERP-internal under `/api/v1`, never provider or authority APIs.

- [Browser session](browser-session.md): browser traffic uses the same-origin facade, not token-returning security routes.
- [Operation recovery](operation-recovery.md): durable command registration, receipts and unknown-outcome recovery.
- [Read models](read-models.md): scoped pagination, freshness, coverage and exact values.
- [Pilot acceptance](../pilot-acceptance.md): these scenarios are required evidence, not a statement that a pilot passed.

### Session and command boundary

Browser authentication uses `GET /browser/csrf`, `POST /browser/login`, `GET /browser/context`, `POST /browser/step-up/challenges`, `POST /browser/step-up/verify`, `POST /browser/logout`, `POST /browser/rotate` and `POST /browser/context-switch`. The browser receives an opaque same-origin `Secure`, `HttpOnly` session cookie; access/refresh tokens remain server-only. Apply the parent contract's CSRF/origin and cookie policy to mutations. Context switch verifies membership, rotates context and clears old scoped queries. `/owner/context` adds owner capabilities; it is not a second login or general session bootstrap.

Before a domain mutation, durably register `POST /operations` with `{operationType,sourceType,sourceId,sourceVersion,branchId}` as defined by the parent contract. Registration does not execute the command or grant authority. `GET /operations` discovers the caller's currently authorized operations by source/type/state/branch; `GET /operations/{id}` recovers one after reload or response loss. Both recheck live permissions. States are `PREPARED`, `RUNNING`, `SUCCEEDED`, `FAILED`, `RECONCILING`, `CANCELLED`; these do not replace feature-specific job states.

Send `Operation-Id` and the original `Idempotency-Key` on the registered domain command, plus `If-Match` for edits or existing-resource decisions. Persist the operation receipt, local result references, domain mutation, audit and outbox atomically. For queued work the initial receipt records acceptance and a job reference, not completion of the external effect. Provider/authority uncertainty is `RECONCILING` until verified; a process crash or timeout is not proof of failure. Never retry an unknown outcome with a new key. Recover registration loss through the shared discovery/replay rules before sending a command. Authentication challenges, verified provider callbacks and side-effect-free preview POSTs use their dedicated protocols, not generic durable mutation receipts.

### Common DTO, query and permission rules

- All lists accept bounded `cursor`/`limit` (default 25, maximum 100) plus the filters named below, returning `{items,nextCursor,generatedAt,dataAsOf,coverage}`. Stable ordering is `(createdAt DESC,id DESC)` unless a domain list documents another order; records without a creation timestamp use immutable `id` ordering. Cursors bind tenant, principal, current authorized scope, filters and snapshot watermark; scope/filter changes require a new first page. Reject invalid cursors and excessive ranges rather than silently broadening scope. Date filters use `[from,to)`; default to the last seven days and reject windows over 90 days with `422 RANGE_TOO_LARGE`, unless the parent read-model contract or a stricter domain policy specifies another bound.
- `coverage` contains `{completeThrough,missingSources,lagSeconds}` using shared read-model semantics; unavailable sources/unknown freshness are explicit, never an empty success or fabricated zero. For authoritative configuration reads, use the committed read timestamp and no missing sources, not an invented projection lag.
- Mutable DTOs include `version` and return an `ETag`; details include `allowedActions` as current UI hints, never authorization grants. Immutable evidence includes its revision/digest. Job DTOs contain `{id,operationId,state,createdAt,updatedAt,completedAt,progress,safeError,actionRequired,version}` plus the domain fields below. `progress` is nullable or verified `{completed,total,unit}`; no invented percent. `safeError` is null or `{code,correlationId}`. Job reads and operation lookup expose only authorized result references.
- Missing authentication is `401`, unavailable capability `403`, inaccessible IDs `404`, absent/stale edit preconditions `428`/`412`, state or idempotency conflict `409`, invalid filters/inputs `422`. Errors follow the shared architecture envelope `{type,status,code,title,correlationId,fieldErrors}` with safe field errors. Changed payload reuse is `409 IDEMPOTENCY_CONFLICT`; changing the key cannot bypass a stale review or ambiguous external result.
- Tenant derives from verified session identity. Requested branches are filters, not grants; cross-scope joins, counts, evidence and operation lists must not disclose foreign resources. Reauthorize job execution, poll, detail and artifact download after revocation. Responses use `Cache-Control: private, no-store`; no secrets, raw provider payloads, shared archives or unrestricted artifact URLs.
- Money, quantities and unit-price values are exact decimal strings with currency/unit; times are UTC instants with explicit branch timezone for business-date intervals. Mask contact/account identifiers; return opaque secret references only to configuration roles, never their values.

## Owner mobile reads

| Endpoint | Response / scope |
| --- | --- |
| `GET /owner/preferences` | `{defaultBranchId,timezone,locale,snapshotTtlSeconds,version}` for current user; supplies the ETag for existing `PATCH /owner/preferences`. |
| `GET /owner/devices?state=` | Page of `{deviceId,platform,state,lastSeenAt,version}` for the current owner or an explicitly scoped device administrator; optional platform enrollment only. |
| `GET /owner/devices/{id}` | Same fields plus `{enrolledAt,revokedAt,allowedActions}`; never push token/public credential material. |

Existing `/owner/dashboard`, `/sales`, `/cash`, `/stock-alerts` and `/approvals` retain their backend DTOs and the common freshness rules. Owner approval results recover through operations and then the owning domain decision, not a cached inbox projection. Optional native-device reads do not imply browser push enrollment. The initial browser workspace keeps private cards in memory only; no offline financial snapshots or approvals.

## Backup policies, readiness and recovery requests

Read capability does not grant policy changes, drill execution, hold release, deletion or deployment cutover. Tenant views expose only their own coverage; shared-set blockers are safe reason codes, not other tenants' hold identities.

| Endpoint | DTO / behavior |
| --- | --- |
| `GET /backup/policy` | `BackupPolicy {policyId,schedule,timezone,retentionDays,rpoSeconds,rtoSeconds,destinationRef,keyRef,enabled,nextRunAt,version}`; secret references restricted to policy admins. An authorized scope with no policy receives `404 POLICY_NOT_CONFIGURED`, not a ready default; inaccessible scope reveals nothing. |
| `GET /backup/readiness?policyId=` | `BackupReadiness {policyId,policyVersion,lastCheckId,checkedAt,state,lastVerifiedRunId,lastVerifiedSnapshotAt,backupAgeSeconds,targetRpoSeconds,targetRtoSeconds,lastDrillId,measuredRpoSeconds,measuredRtoSeconds,keyReadiness,missingChecks,coverage}`. State `UNKNOWN|CHECKING|READY|BLOCKED|STALE`; READY requires current-policy evidence and never promises actual recovery time. |
| `GET /backup/readiness-checks?policyId=&state=`; `GET /backup/readiness-checks/{id}` | Page/detail of job plus `{policyId,policyVersion,checks:[name,state,checkedAt,safeCode],expiresAt}`. The existing POST returns `checkId` and `operationId`; a policy change makes previous readiness stale. |
| `GET /backup/restore-drills?runId=&state=` | Page of drill `{drillId,runId,state,startedAt,usableAt,measuredRpoSeconds,measuredRtoSeconds,unresolvedGapCount,operationId,version}`; existing drill detail returns checks and gaps. |
| `GET /backup/holds?runId=&state=`; `GET /backup/holds/{id}` | `BackupHold {holdId,runId,state:ACTIVE|RELEASED,reasonRef,placedAt,releasedAt,releaseApprovalRef,version}`; references individually authorized. Existing release command requires release grant, approval and ETag. |
| `GET /backup/cutover-requests?drillId=&state=`; `GET /backup/cutover-requests/{id}` | Job plus `{requestId,drillId,sourceDigest,targetDigest,cutoffAt,approvalRefs,approvalExpiresAt,fencingState,checks,unresolvedGaps}`. States `AWAITING_APPROVAL|FENCED|SWITCHING|VERIFIED|ABORTED`. Deployment-only execution; tenant readers receive a safe status subset. |
| `GET /backup/deletion-requests?runId=&state=`; `GET /backup/deletion-requests/{id}` | Job plus `{requestId,runId,requestedAt,approvalRef,blockedReasons,deletedAt}`; `PENDING|BLOCKED|DELETING|DELETED|FAILED`. Deletion rechecks retention/holds/dependencies immediately before removal. |

Existing cutover/deletion POSTs return the request ID and operation reference used above. A rejected `409 LEGAL_HOLD|RETENTION_ACTIVE|DEPENDENCY_EXISTS` remains visible through its failed operation receipt; an accepted request that later becomes blocked remains discoverable as a job. Archive verification, drill pass and successful cutover are separate outcomes. No endpoint supplies shared database downloads or direct browser-controlled fencing.

## Audit integrity and holds

| Endpoint | DTO / behavior |
| --- | --- |
| `GET /audit/integrity?branchId=&from=&to=` | `AuditIntegrity {scope,from,to,checkedAt,verifiedThrough,state,segmentsChecked,missingAnchors,sequenceGaps,delayedIngestion,safeEvidenceRefs}`; `VERIFIED|DEGRADED|FAILED|UNKNOWN`. VERIFIED covers only the checked range and anchored evidence, not all future events or immunity to compromise. |
| `GET /audit/holds?branchId=&state=&from=&to=` | Page of `AuditHold {holdId,scope,from,to,state,placedAt,releasedAt,version}`; scope-safe ranges/counts only. |
| `GET /audit/holds/{id}` | Above plus `{reasonRef,placedBy,releaseApprovalRef,releaseReason,allowedActions}` with controlled references. |
| `POST /audit/holds/{id}/releases` | `{approvalRef,reason}` with ETag and operation headers → `{holdId,state:RELEASED,releasedAt,version,operationId}`. Distinct release grant, fresh step-up if policy requires, and approval bound to the hold/version; stale approval is `409 APPROVAL_STALE`. |

Extend existing hold creation with explicit authorized `branchId` or approved tenant-wide scope, and return `{holdId,state,version,operationId}`. Persist scope, version and immutable placement/release evidence; release never deletes historical events or triggers immediate retention purge. A branch auditor cannot infer tenant-wide segment details: return scoped verification or UNKNOWN with a safe explanation when proof cannot be safely projected. Integrity reads require their own investigative grant; export and hold management remain separate capabilities.

## Notification administration and server preview

| Endpoint | DTO / behavior |
| --- | --- |
| `GET /notification-endpoints?channel=&state=`; `GET /notification-endpoints/{id}` | `NotificationEndpoint {endpointId,channel,maskedDestination,state,verifiedAt,revokedAt,consentState,challengeExpiresAt,version}`. Current recipient only unless explicitly delegated administration; no destination secret/token or verification proof. |
| `GET /notification-templates?templateKey=&locale=&channel=&state=`; `GET /notification-templates/{id}` | Page metadata `{templateId,templateKey,version,locale,channel,state,direction}`; authorized detail adds `{subject,body,parameterSchema,reviewRef,publishedAt,allowedActions}`. ETag tracks edits independently of the named content version. |
| `PATCH /notification-templates/{id}` | Draft-only `{subject,body,parameterSchema,direction}` with ETag/operation headers → updated draft DTO. Published content returns `409 TEMPLATE_IMMUTABLE`. |
| `POST /notification-templates/{id}/versions` | `{version,locale,channel,subject,body,parameterSchema,direction}` with source ETag/operation headers → `201 {templateId,templateKey,version,state:DRAFT,operationId}`. Allocate a distinct immutable publication identity; reject duplicate key/version/locale/channel. Review does not carry over. |
| `POST /notification-templates/{id}/previews` | Side-effect-free `{expectedVersion,parameters,locale,timezone}` with current ETag → `{templateId,version,requestedLocale,resolvedLocale,direction,subject,body,parameterErrors,warnings,renderedAt}`. The server validates declared parameters and renders through the delivery renderer, without creating intent, delivery or provider request. |
| `GET /notification-policies?eventType=`; `GET /notification-policies/{id}` | `NotificationPolicy {policyId,eventType,templateKey,activeVersion,mandatoryChannels,quietHoursBypass,fallbackLocale,reviewRef,version}`. |
| `PATCH /notification-policies/{id}` | `{templateKey,activeVersion,mandatoryChannels,quietHoursBypass,fallbackLocale,reviewRef}` plus ETag/operation headers → updated policy. Only a published compatible template version may activate; `409 TEMPLATE_NOT_PUBLISHED` otherwise. Bypass changes require explicit review, never override consent. |
| `GET /notification-deliveries/{id}` | Job plus `{deliveryId,channel,requestedLocale,resolvedLocale,templateId,templateVersion,attemptCount,nextAttemptAt,acceptedAt,deliveredAt,readAt,attempts:[number,startedAt,outcome,safeError]}` for delivery operators. No full contact or rendered private message payload. |

Preview requires template-read capability, rate/size limits and safe fixture inputs; it neither persists supplied parameters nor logs rendered content. Unknown/unsafe parameters fail `422 INVALID_PATTERN|UNSAFE_PARAMETER`. Preview the saved exact version; unsaved editor changes must first save a draft. Server rendering is authoritative for that template/version/locale only, not proof of provider formatting, consent or delivery. Client fixture rendering remains illustrative. Enrollment verification is one-use/expiring; discovery never enables replay of proof or secret-bearing response bodies.

## Fiscal registration and submission queue

Every endpoint here is local ERP metadata. No authority URL, credential format, payload, fiscal rate, legal permission or certification is invented. [Merchant onboarding](../features/merchant-onboarding/README.md) may consume readiness; it cannot substitute for qualified legal/tax review.

| Endpoint | DTO / behavior |
| --- | --- |
| `GET /fiscal/registrations?branchId=&state=`; `GET /fiscal/registrations/{id}` | `FiscalRegistration {registrationId,branchId,state,version,maskedRegistrationRef,applicabilityRef,credentialConfigured,credentialRotatedAt,dependentGateIds,missingChecks}`; configuration grants only, no credential values. Existing PATCH consumes secret references and invalidates dependent gate reviews. |
| `GET /fiscal/evidence?branchId=&state=`; `GET /fiscal/evidence/{id}` | `FiscalEvidence {evidenceId,sourceReference,documentVersion,retrievedAt,artifactDigest,applicabilitySummary,supersedesId,state,authorizedArtifactRef}`; reference requires fresh artifact authorization, not a public download. |
| `GET /fiscal/gates/{id}` | `FiscalGate {gateId,branchId,businessCategoryRef,state,evidenceSetDigest,evidenceIds,adapterVersion,registrationVersion,missingChecks,remainingReviews,reviewRefs,sandboxEvidenceRef,authorizationEvidenceRef,validUntil,version}`. |
| `GET /fiscal/submissions?branchId=&state=&sourceType=&sourceId=&from=&to=` | Page of `{submissionId,candidateId,sourceType,sourceId,sourceVersion,branchId,state,attemptCount,nextAttemptAt,lastCheckedAt,actionRequired,version}`; server-filtered compliance queue, not client filtering of one sale. |
| `GET /fiscal/submissions/{id}` | Above plus `{gateId,adapterVersion,localReference,requestFingerprint,operationId,attempts:[number,startedAt,endedAt,outcome,safeError],confirmedDisplayData,allowedActions}`; display data only with verified acknowledgement. |
| `GET /fiscal/reconciliation-runs?branchId=&state=&from=&to=` | Page of job plus `{runId,sourceWatermark,matchedCount,unresolvedCount,coverage}`; existing run detail supplies authorized unresolved source refs. |
| `GET /fiscal/submissions/{id}/reconciliation-requests`; `GET /fiscal/submissions/{id}/reconciliation-requests/{requestId}` | Page/detail of job plus `{requestId,submissionId,checkedAt,resolution,manualReviewRequired}`. Discover response loss via operations before another request. |

Gate activation requires current evidence digest, registration/adapter versions, legal/product approvals, sandbox proof and required authorization. Expiry/change invalidates reviews and suspends activation; no UI toggle or onboarding completion creates legal authority. Already-sent uncertain work remains reconciling when new sends are suspended. If verified rules prohibit trading or require pre-commit authorization, block that path until its approved design exists. Cashiers retain only authorized source-status reads, not compliance queue or configuration grants.

## Analytics registry, runs and advisory planning handoff

| Endpoint | DTO / behavior |
| --- | --- |
| `GET /analytics/policies?branchId=&enabled=`; `GET /analytics/policies/{id}` | `AnalyticsPolicy {policyId,branchId,purpose,horizonDays,trainingDays,holdoutDays,minHistoryDays,thresholds,calendarVersion,enabled,version}`; analyst grants for edit, current ETag for existing PATCH. |
| `GET /analytics/models?branchId=&purpose=&state=`; `GET /analytics/models/{id}` | `AnalyticsModel {modelId,modelVersion,runId,state,featureSchemaVersion,artifactChecksum,evaluationDigest,baselineMetrics,candidateMetrics,qualityGate,approvalRefs,approvedAt,version}`; metrics retain cohort/window/sample/denominator and null-reason semantics. No raw training rows or unrestricted artifacts. |
| `GET /analytics/model-runs?branchId=&policyId=&state=` | Page of `{runId,policyId,scope,state,seed,modelType,startedAt,finishedAt,qualityGate,operationId,version}`; existing detail additionally returns checksums, metrics, source watermarks and safe failure. |
| `GET /analytics/deployments?branchId=&purpose=&state=`; `GET /analytics/deployments/{id}` | `AnalyticsDeployment {deploymentId,branchId,purpose,modelId,modelVersion,approvalId,previousModelId,state,activatedAt,operationId,version}`; deployment authority remains distinct from training/read grants. |
| `GET /analytics/forecasts/{id}` | `AnalyticsForecast {forecastId,branchId,skuId,quantity,unit,horizonFrom,horizonTo,interval,confidence,modelVersion,runId,dataAsOf,expiresAt,reasonCodes,coverage,version}`; immutable revision, existing provenance route supplies dataset/evaluation lineage. |
| `POST /analytics/forecasts/{id}/planning-handoffs` | `{supplierId,locationId,neededBy,selectedQuantity,reason,expectedForecastVersion}` with forecast ETag and operation headers → `201 {handoffId,forecastId,draftPlanId,draftRevision,state:DRAFT,advisoryOnly:true,warnings,operationId}`. |
| `GET /analytics/planning-handoffs?forecastId=&branchId=`; `GET /analytics/planning-handoffs/{id}` | Page/detail of `{handoffId,forecastId,forecastVersion,modelVersion,dataAsOf,expiresAt,draftPlanId,draftRevision,selectedQuantity,unit,state:DRAFT,advisoryOnly:true,createdAt,operationId}`. DRAFT describes the handoff result; query planning for current plan state. |

The handoff is an explicit user-confirmed **advisory draft only**. Require both forecast-read and supplier-plan-create grants; recheck branch/location/SKU/base-unit eligibility, expiry, coverage and current forecast version. Fail `409 FORECAST_EXPIRED|DATA_INCOMPLETE|FORECAST_INELIGIBLE`, `412 VERSION_CONFLICT` or `422 INVALID_QUANTITY|SCOPE_MISMATCH` rather than fabricating certainty. A low-confidence but eligible forecast carries warnings and requires explicit review.

Delegate draft creation to the existing [supplier planning](../features/supplier-order-planning/README.md) owner interface; preserve advisory source ID/version, model version, data-as-of, expiry and user-selected quantity/reason as provenance, not a second plan store. Commit draft reference, provenance and operation receipt together. The plan must perform its normal fresh calculation, review and conversion; this endpoint never creates demand, allocations, reservations, a PO, supplier transmission, payment or stock posting. Suggestions do not choose a supplier automatically. Repeated commands recover the same draft; revocation blocks handoff reads and protected plan links. Analytics cannot activate [pricing/promotions](../features/pricing-promotions/README.md) from a prediction.

## Commerce accounts, mappings, publications and refunds

| Endpoint | DTO / behavior |
| --- | --- |
| `GET /channels?branchId=&provider=&state=`; `GET /channels/{id}` | `ChannelAccount {accountId,provider,maskedExternalAccountRef,branchIds,state,policies,credentialConfigured,webhookKeyConfigured,missingActivationChecks,version}`. Config grants only; no secret values. |
| `GET /channels/{id}/mappings?branchId=&skuId=&active=`; `GET /channels/{id}/mappings/{mappingId}` | `ChannelMapping {mappingId,accountId,branchId,externalProductId,externalVariantId,skuId,unit,catalogVersion,priceListId,taxPolicyRef,stockBuffer,active,version}`; parent account and mapping scope must both match. |
| `PATCH /channels/{id}/mappings/{mappingId}` | `{skuId,priceListId,taxPolicyRef,stockBuffer,active}` with ETag/operation headers → updated mapping. Does not rewrite accepted order snapshots or publish automatically; identity/routing changes require a separately reviewed mapping. |
| `GET /channels/{id}/publications?branchId=&state=`; `GET /channels/{id}/publications/{jobId}` | Job plus `{jobId,branchId,sourceWatermark,mappingVersions,requestedCount,confirmedCount,unresolvedCount,nextAttemptAt,items:[skuId,sourceVersion,state,safeError]}`; detail item list is bounded and cursor-paged. `QUEUED|RUNNING|SUCCEEDED|FAILED|RECONCILING`; success requires verified adapter outcome, not transport acceptance. |
| `GET /channel-orders/{id}/refund-requests`; `GET /channel-orders/{id}/refund-requests/{attemptId}` | Page/detail of job plus `{attemptId,orderId,returnId,amount,currency,approvalRef,safeProviderReference,posRefundRef,paymentState,requestedAt,lastCheckedAt,nextCheckAt}`. `PENDING|SENDING|RECONCILING|SUCCEEDED|FAILED`; payment state remains independently authoritative. |
| `GET /channels/{id}/reconciliations?branchId=&state=&from=&to=` | Page of job plus `{runId,sourceWatermark,unresolvedCount,coverage}`; existing detail lists authorized order/stock/payment/settlement differences. |

Configuration read access is not refund authority. A refund request remains `RECONCILING` after possible provider acceptance until the payment owner confirms its receipt; lookup by operation and attempt IDs, never submit a new key or infer refundable amount from stale attempts. Detail comes from payment-owner evidence and guards, not a new commerce funds balance. Publication source versions and unknown outcomes survive reload; catalog retries cannot authorize fulfillment.

Channel commerce retains channel-specific orchestration and ownership of its order aggregate; [sales-order fulfillment](../features/sales-order-fulfillment/README.md) owns retail counter orders. Both use identical inventory reservation and POS payment/sale owner interfaces, not each other's order aggregates. Channel ingestion and shipment/cancel/return routes remain channel orchestration; cross-workspace references must never re-admit or process the same source twice. Preserve source/operation identity through owner-interface calls so reservations, shipments and postings are not duplicated. Inventory remains the only reserve/consume/release writer, POS owns sale/tender/prepayment/refund postings, and [payment settlement](../features/payment-settlement/README.md) owns settlement reconciliation rather than a commerce bank balance. [Pricing/promotions](../features/pricing-promotions/README.md) supplies approved commercial snapshots; [warranty/repairs](../features/warranty-repairs/README.md) links original sale lines without recreating channel sales.

## Acceptance evidence required before implementation sign-off

1. Reload each configuration editor and job detail from these list/detail routes; preserve version, filters, source scope and freshness. Revoked grants deny lists, details, operation results and artifact downloads without leaking existence or secrets.
2. Drop the response before/after local commit and during external acceptance. Register/discover one operation, recover its receipt and resource, and show `RECONCILING` for unknown external effects; never generate a new key to force retry. Exercise `PREPARED` recovery before any domain resource ID exists.
3. Recovery policy changes stale prior readiness; a hold blocks deletion; approved releases are versioned; failed cutover fencing/reconciliation cannot become verified. Audit integrity UNKNOWN or incomplete evidence is never labeled verified.
4. Template reload/version conflict, immutable publication, reviewed policy changes, masked endpoints and saved-version server preview work without sending a message. One-use enrollment proof and uncertain delivery remain non-replayable.
5. Fiscal queue reads are branch-scoped; registration change/expired legal evidence blocks activation and new sends while retaining reconciliation of uncertain submissions. No invented authority call or certification claim appears.
6. Analytics registry/run provenance remains reproducible; stale/ineligible forecasts cannot create handoffs. An authorized fresh handoff creates only one advisory draft and cannot reserve, order or pay without normal owner review/conversion.
7. Commerce account/mapping reloads preserve ETags; publication/refund loss recovers the original job/attempt. Channel and retail counter-order orchestration use identical inventory/POS interfaces, with each source processed by exactly one orchestration owner; cross-workspace references cannot duplicate orders, reservations, shipments or sales or create parallel stock/payment ledgers.

Parent-owned contracts and independent feature changes must be joined before cross-document/link verification and pilot acceptance review. This document supplies design acceptance scenarios only; no tests, builds, provider calls or runtime certification were performed for this review closure.
