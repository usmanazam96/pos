package com.pos.access.application;

import java.util.List;
import java.util.UUID;

public record BrowserActor(
    UUID userId,
    UUID businessId,
    UUID activeBranchId,
    String displayName,
    long authorizationEpoch,
    List<BrowserSessionService.BranchOption> authorizedBranches,
    List<String> permissions) {

  public BrowserActor {
    authorizedBranches = List.copyOf(authorizedBranches);
    permissions = List.copyOf(permissions);
  }
}