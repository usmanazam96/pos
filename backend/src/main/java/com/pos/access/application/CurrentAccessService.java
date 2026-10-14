package com.pos.access.application;

import java.util.List;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
public class CurrentAccessService {

  @PreAuthorize("isAuthenticated()")
  public CurrentAccess currentAccess() {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !(authentication.getPrincipal() instanceof BrowserActor actor)) {
      throw new AccessDeniedException("A verified browser context is required");
    }
    return new CurrentAccess(actor.userId(), actor.displayName(), actor.authorizedBranches(),
        actor.permissions(), List.of(), actor.authorizationEpoch());
  }

  public record CurrentAccess(
      UUID userId,
      String displayName,
      List<BrowserSessionService.BranchOption> authorizedBranches,
      List<String> permissions,
      List<FieldCapability> fieldCapabilities,
      long authorizationEpoch) {
  }

  public record FieldCapability(String fieldId, boolean read, boolean write) {
  }
}