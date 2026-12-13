# General settings — backend implementation design

11 December authoritative context: [reviewed branch jurisdiction/currency](../../contracts/branch-context.md) now has immutable timezone-backed source capture, independent approval, review deadlines, withdrawal and fresh exact-match facts. Currency remains explicitly PKR/2 under the current ledger contract. Tax/compliance adapters and catalog activation remain fail-closed; context approval does not relink existing sources or confer trading authority. See implementation status for actual verification.



> **Core-first delivery priority (8 December 2026):** C1-C6 owner-backed operational policies/configuration; P1 preference richness. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/general-settings/README.md) · [Architecture](../../architecture.md) · [Frontend](../../frontend/features/general-settings/README.md) · [Permission matrix](../user-access/permission-matrix.md)

## Components and authority

Runtime inherits the shared Java/Spring baseline. Proposed `configuration` module: `SettingDefinitionRegistry`, `EffectiveSettingsQuery`, `SettingChangeService`, `SettingsPolicyValidator` and `SettingsOwnerPort`. Spring Security request rules and method authorization call the same live tenant/branch/delegation checks as other modules. A passed route check never replaces object, key, field or owner authorization.

Registry definitions are code-reviewed, versioned metadata, not administrator-created executable keys. Settings owns ordinary business display defaults and personal regional/theme preferences. Branch timezone/cutoff and branch settings remain with `branches`; hardware profiles/bindings, POS templates, access shortcuts, financial/legal policies and notification configuration remain with their owners. Existing `/branches/{id}/settings`, shortcut and hardware APIs are retained. A registry entry identifies exactly one writer; readers resolve through its port without persisting a second authoritative copy. Branch edits in either workspace use that same record, ETag and audit path.

## Persistence and typed definitions

| Record | Key fields / constraints |
| --- | --- |
| `SettingDefinition` (installed registry) | `key,schemaVersion,type,defaultValue,allowedScopes,owner,readPermission,writePermission,overrideAllowed,lockAllowed,activationPolicy,validationRules,clientEditorId` |
| `configuration_scope` | UUID, tenant, `scopeType` (BUSINESS, BRANCH, TILL or USER), scope reference and version; unique tenant/type/reference with non-null canonical reference even for business scope; validate branch/till/user tenant membership |
| `configuration_revision` | UUID, tenant/scope, monotonically increasing revision, immutable validated key/value set, reason, actor, createdAt, predecessor; unique tenant/scope/revision; JSON values validated against installed schemas, never unconstrained mass assignment |
| `configuration_head` | Tenant/scope, current revision and optimistic version; reference and scope must match; no delete of historical revisions |
| `configuration_change` | UUID, tenant/scope, expected composite version, typed operations, registry version, state (DRAFT, APPLIED or CANCELLED), version, result revision, actor/reason; editable only while draft |

Delegated values are not stored in these tables. Reset creates a successor revision without the local key. History retains explicit empty values separately from absent overrides. Index revisions and changes by tenant/scope/time/id; audit/outbox records share the commit. General-settings never stores credential values. Private approved asset IDs resolve through authorized asset storage; sanitize text, limit lengths and reject scripts/remote resource injection.

## Initial registry and resolution

- `business.displayName`, `business.contactText`, `business.logoAssetId`: business only, bounded strings/private approved asset reference; `settings.business.manage`. Legal identity is not mass-assignable through these keys.
- `regional.locale` (`en-PK|ur-PK`), `regional.dateFormat` (`dd/MM/yyyy|yyyy-MM-dd`), `regional.clockFormat` (`12h|24h`), `regional.numberStyle` (installed locale presets): business/branch/user where unlocked; `settings.regional.manage` for organizational layers and `settings.preferences.manage-own` for self. Branch overrides delegate to branch owner.
- `regional.defaultTimezone`: business default validated against IANA IDs; existing branches are not silently rewritten. Branch timezone/cutoff resolve from the branch owner; require its permission and safe-boundary activation, not a generic immediate patch.
- `finance.currencyCode=PKR` and `finance.currencyScale=2`: read-only baseline, no tenant editor or override. `display.currencyStyle` (`PKR|Rs`) is display-only at business/branch or personal UI scope; document owner pins its own presentation. No currency conversion API is added.
- `ui.theme` (`system|light|dark`): personal scope only; permission above. Shortcuts, receipts, printers and domain policies have registered owner/editor references, not duplicate local keys.

Resolve each key only through declared scopes and locks, returning `sourceScope,sourceRevision,inherited,locked`. Reject illegal scope, invalid IANA ID, ambiguous number/date input, unavailable locale and unknown key. Composite version hashes registry plus consulted owner revisions, locked layers and authorization epoch; no hash of secret values. Permission-filter before returning keys or provenance. Missing required owner state fails closed for trading configuration; never use stale configuration to bypass a safety gate.

## Proposed REST contracts

All paths below use `/api/v1`; authenticated tenant is derived server-side. Browser CSRF/Origin, shared problem responses, [read envelopes](../../contracts/read-models.md) and [operation recovery](../../contracts/operation-recovery.md) apply. Lists/history use `Page<T>` with `items,nextCursor,asOf,completeness`, default limit 50/max 200, stable ID tiebreaker and opaque scope-bound cursors. These additions are Markdown contracts; expand domain OpenAPI and tests before generating clients.

| Method / path | Request and response |
| --- | --- |
| `GET /settings/definitions` | `section?,scopeType?,cursor?,limit?` → permission-filtered `Page<SettingDefinitionView>`: key/type/constraints/default/scopes/owner/installed editor ID and allowed actions; no arbitrary API URLs or secrets |
| `GET /settings/effective` | `scopeType,scopeId,branchId?,tillId?,section?` → `{scope,resolutionContext,registryVersion,configurationVersion,authorizationEpoch,asOf,values:[{key,value,sourceScope,sourceRevision,inherited,locked,allowedActions}]}` plus composite ETag; user scope is self unless explicit access policy permits otherwise |
| `GET /settings/history` | Authorized `scopeType,scopeId,key?,cursor?,limit?` → `Page<{id,revision,actorId,occurredAt,reason,changes,ownerRef}>`; delegated history remains owner-authorized, redacted before projection |
| `POST /settings/changes` | `{scopeType,scopeId,resolutionContext,expectedConfigurationVersion,changes:[{key,action,value?}],reason}` plus Idempotency-Key → `201 {id,version,state:DRAFT}`; action is SET (requires correctly typed value) or RESET (forbids value). Only general-settings-owned keys; reject delegated/mixed-owner writes |
| `GET /settings/changes/{id}` | Authorized persisted draft/result, version, safe validation status, allowed actions and ETag; no hidden fields recovered through draft read |
| `PATCH /settings/changes/{id}` | Replacement `changes,reason,expectedConfigurationVersion` with If-Match → new draft version; invalidate previous review |
| `POST /settings/changes/{id}/validate` | Expected draft version → `{draftVersion,configurationVersion,valid,fieldErrors,affectedScopes,warnings,requiredApprovals}`; read-only validation, not authorization or activation proof |
| `POST /settings/changes/{id}/apply` | `{expectedConfigurationVersion,reason}` plus If-Match, Operation-Id, registered Idempotency-Key → applied draft plus `{revision,configurationVersion}`; only ordinary immediate general-settings changes, no delegated policy activation |
| `POST /settings/changes/{id}/cancel` | If-Match and Idempotency-Key → cancelled draft; applied changes cannot be cancelled |

`settings.read` allows only otherwise-authorized organizational settings keys; self preference reads follow `settings.preferences.manage-own`. It never grants role, payroll, financial or credential access. Write grants are key/scope-specific and do not imply delegation. Unauthorized guessed scopes return shared 403/404 semantics. Additional errors: `422 SETTING_UNKNOWN|SETTING_VALUE_INVALID|SETTING_SCOPE_INVALID|CURRENCY_UNSUPPORTED`, `409 SETTING_LOCKED|SETTING_OWNER_REQUIRED|CONFIGURATION_STALE`, `428 PRECONDITION_REQUIRED`, `412 VERSION_CONFLICT`; error details must not leak restricted values.

`resolutionContext={branchId?,tillId?}` selects inheritance, not authority; require branch when till is supplied, verify their stored relationship and caller scope, and include it in ETags and persisted draft identity. Omitted context resolves only business/self layers, never an arbitrary branch. A personal value saved in one context cannot bypass a lock in another: each effective read applies that context's ancestor locks and suppresses inapplicable overrides. Organizational values never inherit from the viewer's personal layer.

## Commit, owners and recovery

Create a persisted draft before registering a `configuration.change-apply` operation with source `CONFIGURATION_CHANGE` and its current revision. Apply locks the scope/head and required ancestor configuration revisions in deterministic order, rechecks live authorization, locks, registry and expected effective version, validates, then atomically writes successor revision/head, applied draft, audit, operation result and outbox. Scope creation races use the same unique scope lock. No network calls inside the transaction. A competing ancestor change makes the review stale, not silently overwritten. Replay returns the authorized original result; payload mismatch is rejected.

Owner-only links dispatch that owner's versioned workflows, approvals and operation recovery. Generic settings cannot bulk-write taxes, safety gates, grants, invoice numbers or print bindings. The UI shows separate owner outcomes; do not advertise distributed all-or-nothing activation. An owner change event invalidates derived views/onboarding evidence, but financial/security commands revalidate authoritative versions synchronously rather than waiting for an event. User-access revocation has immediate server enforcement independent of settings cache expiry.

Financial drafts bind relevant configuration versions; checkout revalidates or requests re-review under the owning policy. Posted documents keep facts/currency/business dates; queued print jobs keep pinned source/template/profile revisions. Rollback means a new validated change, never database history deletion. Encrypted backups include configuration revisions and referenced assets; restoration keeps dispatch suppressed until normal recovery checks pass.

## Implementation tests

Verify tenant/scope isolation through every endpoint and history; self-only preference edits; payload key allowlists; lock/inheritance/reset and source versions; PKR-only validation and decimal invariance; simultaneous ancestor/local updates and response-loss replay; disabled/inaccessible owners and secrets excluded from metadata; DST/cutoff safe activation through branches; immutable historical invoices and printer job revisions; revoked grant after preview/apply dispatch; onboarding evidence invalidation. These are tests to implement, not executed evidence.