package com.pos.inventory.application;

import com.pos.access.application.AccessPolicy;
import com.pos.access.application.ActiveBranchAccess;
import com.pos.inventory.application.LocationModels.Input;
import com.pos.inventory.application.LocationModels.Location;
import com.pos.inventory.infrastructure.LocationRepository;
import com.pos.platform.api.SetupException;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import com.pos.settings.application.BranchRegionPolicy;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class LocationService {
  private final LocationRepository repository;
  private final BranchRegionPolicy regions;
  private final AccessPolicy access;
  private final LocalCommandExecutor commands;
  private final AuditRecorder audit;
  private final JsonMapper json;
  public LocationService(LocationRepository repository, BranchRegionPolicy regions, AccessPolicy access,
      LocalCommandExecutor commands, AuditRecorder audit, JsonMapper json) {
    this.repository = repository; this.regions = regions; this.access = access; this.commands = commands; this.audit = audit; this.json = json;
  }
  public List<Location> list() {
    var actor = ActiveBranchAccess.actor(); ActiveBranchAccess.require(access, actor, "inventory.read", "inventory", "READ");
    return repository.list(actor.businessId(), actor.activeBranchId());
  }
  public Location read(UUID id) {
    var actor = ActiveBranchAccess.actor(); ActiveBranchAccess.require(access, actor, "inventory.read", "inventory", "READ");
    return repository.read(actor.businessId(), actor.activeBranchId(), id);
  }
  @Transactional
  public Location create(UUID key, Input input) {
    var actor = ActiveBranchAccess.actor();
    Runnable authorize = () -> ActiveBranchAccess.require(access, actor, "inventory.locations.manage", "inventory", "LOCATIONS_MANAGE");
    authorize.run();
    if (key == null || input == null || input.code() == null || !input.code().matches("[A-Z0-9][A-Z0-9_-]{0,39}")
        || invalidText(input.name(), 200) || invalidText(input.reason(), 500) || input.type() == null)
      throw new SetupException("INVALID_LOCATION", 422);
    var normalized = new Input(input.code(), input.name().strip(), input.type(), input.reason().strip());
    var result = commands.execute(new LocalCommandExecutor.Command(actor.businessId(), actor.activeBranchId(), actor.userId(),
        "CREATE_INVENTORY_LOCATION", key, "BRANCH", actor.activeBranchId(), 0,
        LocalCommandExecutor.hashCanonicalPayload("inventory-location-v1:" + json.writeValueAsString(normalized))), authorize, () -> {
      regions.requireConfigured(actor);
      var location = new Location(UUID.randomUUID(), actor.activeBranchId(), normalized.code(), normalized.name(), normalized.type(),
          normalized.reason(), actor.userId(), 0, Instant.now().truncatedTo(ChronoUnit.MICROS));
      repository.insert(actor.businessId(), location);
      audit.appendSetupChange(new AuditRecorder.SetupChange(actor.businessId(), actor.activeBranchId(), actor.userId(),
          actor.authorizationEpoch(), UUID.randomUUID(), location.id(), AuditRecorder.SetupKind.INVENTORY_LOCATION_CREATED));
      return new LocalCommandExecutor.ResultReference("INVENTORY_LOCATION", location.id(), 0);
    });
    return repository.read(actor.businessId(), actor.activeBranchId(), result.resourceId());
  }
  private static boolean invalidText(String text, int limit) {
    return text == null || text.isBlank() || text.length() > limit || text.codePoints().anyMatch(Character::isISOControl);
  }
}
