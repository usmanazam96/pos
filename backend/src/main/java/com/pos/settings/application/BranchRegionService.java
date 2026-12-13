package com.pos.settings.application;

import com.pos.access.application.AccessPolicy;
import com.pos.access.application.ActiveBranchAccess;
import com.pos.platform.api.SetupException;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import com.pos.settings.application.BranchRegionModels.Input;
import com.pos.settings.application.BranchRegionModels.Region;
import com.pos.settings.infrastructure.BranchRegionRepository;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class BranchRegionService implements BranchRegionPolicy {
  private final BranchRegionRepository repository;
  private final AccessPolicy access;
  private final LocalCommandExecutor commands;
  private final AuditRecorder audit;
  private final JsonMapper json;
  public BranchRegionService(BranchRegionRepository repository, AccessPolicy access, LocalCommandExecutor commands, AuditRecorder audit, JsonMapper json) {
    this.repository = repository; this.access = access; this.commands = commands; this.audit = audit; this.json = json;
  }
  public Region read() {
    var actor = ActiveBranchAccess.actor();
    ActiveBranchAccess.require(access, actor, "settings.read", "settings", "READ");
    return repository.read(actor.businessId(), actor.activeBranchId());
  }
  @Override
  public void requireConfigured(com.pos.access.application.BrowserActor actor) {
    if (!ActiveBranchAccess.actor().equals(actor)) throw new org.springframework.security.access.AccessDeniedException("Context mismatch");
    if (!repository.exists(actor.businessId(), actor.activeBranchId())) throw new SetupException("BRANCH_REGION_REQUIRED", 409);
  }
  @Override
  public Region capture(com.pos.access.application.BrowserActor actor) {
    requireConfigured(actor);
    return repository.read(actor.businessId(), actor.activeBranchId());
  }
  @Override @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
  public Region captureReadiness(com.pos.access.application.BrowserActor actor,UUID branch){com.pos.access.application.ReadinessAccess.branch(access,actor,branch);return repository.read(actor.businessId(),branch);}
  @Transactional
  public Region configure(UUID key, Input input) {
    var actor = ActiveBranchAccess.actor();
    Runnable authorize = () -> ActiveBranchAccess.require(access, actor, "settings.regional.manage", "settings", "REGIONAL_MANAGE");
    authorize.run();
    if (key == null || input == null || input.timezone() == null || !ZoneId.getAvailableZoneIds().contains(input.timezone())
        || input.reason() == null || input.reason().isBlank() || input.reason().length() > 500
        || input.reason().codePoints().anyMatch(Character::isISOControl)) throw new SetupException("INVALID_BRANCH_REGION", 422);
    var normalized = new Input(input.timezone(), input.reason().strip());
    var command = new LocalCommandExecutor.Command(actor.businessId(), actor.activeBranchId(), actor.userId(),
        "CONFIGURE_BRANCH_REGION", key, "BRANCH", actor.activeBranchId(), 0,
        LocalCommandExecutor.hashCanonicalPayload("branch-region-v1:" + json.writeValueAsString(normalized)));
    commands.execute(command, authorize, () -> {
      if (repository.exists(actor.businessId(), actor.activeBranchId())) throw new SetupException("BRANCH_REGION_ALREADY_CONFIGURED", 409);
      var region = new Region(UUID.randomUUID(), actor.activeBranchId(), normalized.timezone(), normalized.reason(), actor.userId(), 0,
          Instant.now().truncatedTo(ChronoUnit.MICROS));
      repository.insert(actor.businessId(), region);
      audit.appendSetupChange(new AuditRecorder.SetupChange(actor.businessId(), actor.activeBranchId(), actor.userId(),
          actor.authorizationEpoch(), UUID.randomUUID(), region.id(), AuditRecorder.SetupKind.BRANCH_REGION_CONFIGURED));
      return new LocalCommandExecutor.ResultReference("BRANCH_REGION", region.id(), 0);
    });
    return repository.read(actor.businessId(), actor.activeBranchId());
  }
}
