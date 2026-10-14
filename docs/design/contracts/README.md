# Shared API contract catalog

[Backend index](../README.md) · [Frontend index](../frontend/README.md) · [Requirements](../../README.md)

These are approved design choices for subsequent implementation, not deployed endpoints. All paths have the `/api/v1` prefix; tenant identity comes from authenticated context, never request payloads. Feature-specific ownership and safety rules still apply.

| Contract | Purpose |
| --- | --- |
| [Browser sessions](browser-session.md) | Cookie login/bootstrap, CSRF, MFA/step-up, rotation, scope switching and logout |
| [Operation recovery](operation-recovery.md) | Durable discovery before and after uncertain money/stock/job commands |
| [Read models](read-models.md) | Pagination, field-level authorization, history, freshness and domain DTO conventions |
| [Counter reads and handoffs](counter-reads.md) | Catalog/stock, scan identity, scale evidence, historical invoices and print discovery |
| [Business reads](business-reads.md) | Procurement, customers, credit, finance, HR, permissions, branches and shortcuts |
| [Platform reads](platform-reads.md) | Recovery, audit, messaging, fiscal readiness, analytics and commerce |
| [Owner handoffs](owner-handoffs.md) | Pricing allocations, counter advances, repair billing and settlement effects |
| [General-settings contracts](../features/general-settings/README.md#proposed-rest-contracts) | Typed metadata, effective scoped values, versioned drafts, activation and owner delegation |
| [Permission matrix](../features/user-access/permission-matrix.md) | Page, section, action and field requirements; scoped roles and effective-access inspection |
| [Shared OpenAPI](openapi.yaml) | Machine-readable browser-session and operation-recovery baseline |

The OpenAPI file covers the shared session/recovery surface, not every domain API. The three read catalogs and feature designs specify domain additions in Markdown; implementation must expand the OpenAPI bundle with those domain schemas and executable contract tests before generating dependent clients. No unspecified write DTO may be inferred from a read projection. This distinction prevents a partial machine-readable specification from being mistaken for a complete generated ERP client.

## Delivery order and compatibility

1. Implement shared authentication, durable operations and authorization before dependent screens. Server-side sessions wrap the same identity service; operations wrap the domain command receipt, not another financial ledger.
2. Implement each owning module's list/detail/history projections alongside its commands, then publish its concrete OpenAPI schemas and examples. Review field masking and object authorization for every read, including recovery.
3. Implement counter handoffs atomically; printing remains asynchronous after sale commit. Finish preferences/profile activation before enabling configurable shortcuts or printer routing.
4. Use additive schema evolution, bounded enums and explicit unsupported-version errors. Pin generated clients to the released API artifact; validate compatibility during mixed-version rollout.
5. Pass the [pilot acceptance gates](../pilot-acceptance.md), domain acceptance cases and real device/provider trials before activating features. Legal gates are independent of release phase.

Each feature addition has requirements, backend and frontend design folders. Optional modules remain disabled until merchant selection and their prerequisites pass; adding a design does not enlarge the mandatory first-release scope silently.