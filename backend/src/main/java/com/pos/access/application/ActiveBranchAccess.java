package com.pos.access.application;

import com.pos.platform.api.SetupException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;

/** Verified context only; the policy still checks live identity, membership and grants. */
public final class ActiveBranchAccess {
  private ActiveBranchAccess() {}
  public static BrowserActor actor() {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated()
        || !(authentication.getPrincipal() instanceof BrowserActor actor) || actor.businessId() == null)
      throw new AccessDeniedException("Verified business context required");
    if (actor.activeBranchId() == null) throw new SetupException("ACTIVE_BRANCH_REQUIRED", 422);
    return actor;
  }
  public static void require(AccessPolicy access, BrowserActor actor, String permission, String resource, String action) {
    access.require(actor, permission, new ResourceContext(actor.businessId(), ResourceContext.ScopeKind.BRANCH,
        actor.activeBranchId(), resource, null, null, action, ResourceContext.OwnershipPolicy.NONE, null,
        ResourceContext.Sensitivity.INTERNAL));
  }
}
