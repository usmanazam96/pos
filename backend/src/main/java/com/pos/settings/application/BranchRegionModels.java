package com.pos.settings.application;

import java.time.Instant;
import java.util.UUID;

public final class BranchRegionModels {
  private BranchRegionModels() {}
  public record Input(String timezone, String reason) {}
  public record Region(UUID id, UUID branchId, String timezone, String reason, UUID actorId, long version, Instant createdAt) {}
}
