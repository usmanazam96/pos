package com.pos.access.application;

import java.util.Objects;
import java.util.UUID;

/** Scope and metadata loaded by the owning module, never copied from request selectors. */
public record ResourceContext(
    UUID businessId,
    ScopeKind scopeKind,
    UUID branchId,
    String resourceType,
    UUID resourceId,
    Long resourceVersion,
    String action,
    OwnershipPolicy ownershipPolicy,
    UUID ownerId,
    Sensitivity sensitivity) {

  public ResourceContext {
    Objects.requireNonNull(businessId);
    Objects.requireNonNull(scopeKind);
    Objects.requireNonNull(resourceType);
    Objects.requireNonNull(action);
    Objects.requireNonNull(ownershipPolicy);
    Objects.requireNonNull(sensitivity);
    if (resourceType.isBlank() || action.isBlank()
        || (scopeKind == ScopeKind.BRANCH && branchId == null)
        || (scopeKind == ScopeKind.ORGANIZATION && branchId != null)
        || (ownershipPolicy == OwnershipPolicy.SELF && ownerId == null)
        || (ownershipPolicy == OwnershipPolicy.NONE && ownerId != null)
        || (resourceVersion != null && (resourceId == null || resourceVersion < 0))) {
      throw new IllegalArgumentException("Invalid authoritative resource context");
    }
  }

  public enum ScopeKind { ORGANIZATION, BRANCH }

  public enum OwnershipPolicy { NONE, SELF }

  public enum Sensitivity { INTERNAL, RESTRICTED }
}