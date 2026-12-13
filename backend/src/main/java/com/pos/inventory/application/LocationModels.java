package com.pos.inventory.application;

import java.time.Instant;
import java.util.UUID;

public final class LocationModels {
  private LocationModels() {}
  public enum Type { SELLABLE, QUARANTINE, TRANSIT }
  public record Input(String code, String name, Type type, String reason) {}
  public record Location(UUID id, UUID branchId, String code, String name, Type type, String reason,
      UUID actorId, long version, Instant createdAt) {}
}
