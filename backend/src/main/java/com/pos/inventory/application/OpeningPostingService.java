package com.pos.inventory.application;

import com.pos.access.application.AccessPolicy;
import com.pos.access.application.ActiveBranchAccess;
import com.pos.catalog.application.OpeningStockCatalog;
import com.pos.inventory.application.OpeningPostingModels.*;
import com.pos.inventory.infrastructure.LocationRepository;
import com.pos.inventory.infrastructure.OpeningPostingRepository;
import com.pos.inventory.infrastructure.OpeningStockRepository;
import com.pos.inventory.domain.StockAmounts;
import com.pos.platform.api.SetupException;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import com.pos.settings.application.BranchRegionPolicy;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class OpeningPostingService {
  private final OpeningPostingRepository repository;
  private final OpeningStockRepository sources;
  private final LocationRepository locations;
  private final BranchRegionPolicy regions;
  private final OpeningStockCatalog catalog;
  private final AccessPolicy access;
  private final LocalCommandExecutor commands;
  private final AuditRecorder audit;
  private final JsonMapper json;

  public OpeningPostingService(OpeningPostingRepository repository, OpeningStockRepository sources, LocationRepository locations,
      BranchRegionPolicy regions, OpeningStockCatalog catalog, AccessPolicy access, LocalCommandExecutor commands, AuditRecorder audit, JsonMapper json) {
    this.repository = repository; this.sources = sources; this.locations = locations; this.regions = regions;
    this.catalog = catalog; this.access = access; this.commands = commands; this.audit = audit; this.json = json;
  }
  public Policy policy() {
    require("inventory.adjust.policy.manage", "ADJUST_POLICY_MANAGE"); require("inventory.cost.read", "COST_READ");
    return requiredPolicy();
  }
  @Transactional(timeout = 15)
  public Policy configure(UUID key, PolicyInput input) {
    var actor = ActiveBranchAccess.actor();
    Runnable authorize = () -> require("inventory.adjust.policy.manage", "ADJUST_POLICY_MANAGE"); authorize.run();
    if (key == null || input == null || invalidReason(input.reason()) || input.maximumBranchValuePkr() == null
        || !input.maximumBranchValuePkr().matches("(?:0|[1-9][0-9]{0,15})(?:\\.[0-9]{1,8})?"))
      throw new SetupException("INVALID_OPENING_POLICY", 422);
    var normalized = new PolicyInput(StockAmounts.text(new BigDecimal(input.maximumBranchValuePkr())), input.reason().strip());
    var ref = commands.execute(new LocalCommandExecutor.Command(actor.businessId(), actor.activeBranchId(), actor.userId(),
        "CONFIGURE_OPENING_POLICY", key, "BRANCH", actor.activeBranchId(), 0, hash("opening-policy-v1:", normalized)), authorize, () -> {
      authorize.run(); regions.requireConfigured(actor);
      if (repository.policy(actor.businessId(), actor.activeBranchId()) != null) throw new SetupException("OPENING_POLICY_ALREADY_CONFIGURED", 409);
      var policy = new Policy(UUID.randomUUID(), actor.activeBranchId(), normalized.maximumBranchValuePkr(), normalized.reason(), actor.userId(), now());
      repository.insert(actor.businessId(), policy); evidence(policy.id(), AuditRecorder.SetupKind.OPENING_POLICY_CONFIGURED);
      return new LocalCommandExecutor.ResultReference("OPENING_POLICY", policy.id(), 0);
    });
    authorize.run();
    // The caller supplied this immutable value; a write grant confers no separate valuation read authority.
    var saved = requiredPolicy();
    if (!saved.id().equals(ref.resourceId())) throw new IllegalStateException("Opening policy recovery mismatch");
    return saved;
  }
  @Transactional(timeout = 15)
  public PostResult post(UUID key, UUID sourceId, long expectedVersion, PostInput input) {
    var actor = ActiveBranchAccess.actor();
    Runnable authorize = () -> {
      require("inventory.adjust.post", "ADJUST_POST"); require("inventory.adjust.approve", "ADJUST_APPROVE"); require("inventory.cost.read", "COST_READ");
    };
    authorize.run();
    if (key == null || sourceId == null || input == null || invalidReason(input.reason())) throw new SetupException("INVALID_OPENING_POST", 422);
    if (expectedVersion != 1) throw new SetupException("OPENING_VERSION_MISMATCH", 412);
    var normalized = new PostInput(input.reason().strip());
    var ref = commands.execute(new LocalCommandExecutor.Command(actor.businessId(), actor.activeBranchId(), actor.userId(),
        "POST_OPENING_STOCK", key, "OPENING_SOURCE", sourceId, expectedVersion, hash("opening-post-v1:", normalized)), authorize, () -> {
      authorize.run();
      var source = sources.source(actor.businessId(), actor.activeBranchId(), sourceId);
      var approval = sources.approval(actor.businessId(), actor.activeBranchId(), sourceId);
      if (approval == null) throw new SetupException("OPENING_APPROVAL_REQUIRED", 409);
      if (!approval.approverId().equals(actor.userId()) || source.proposerId().equals(actor.userId()))
        throw new SetupException("OPENING_APPROVER_MUST_POST", 409);
      if (repository.posting(actor.businessId(), actor.activeBranchId(), sourceId) != null) throw new SetupException("OPENING_ALREADY_POSTED", 409);
      var policy = requiredPolicy();
      var cumulative = repository.branchPostedValue(actor.businessId(), actor.activeBranchId()).add(new BigDecimal(source.totalCostPkr()));
      if (cumulative.compareTo(new BigDecimal(policy.maximumBranchValuePkr())) > 0) throw new SetupException("OPENING_VALUE_LIMIT_EXCEEDED", 409);
      var region = regions.capture(actor);
      if (!region.id().equals(source.regionId()) || region.version() != source.regionVersion() || !region.timezone().equals(source.timezone()))
        throw new SetupException("OPENING_REGION_CHANGED", 409);
      var location = locations.read(actor.businessId(), actor.activeBranchId(), source.locationId());
      if (location.type() == LocationModels.Type.TRANSIT) throw new SetupException("OPENING_TRANSIT_NOT_ALLOWED", 409);
      // The command mutex precedes catalog history pinning, document, costing and physical stock writes.
      catalog.pin(source.catalog(), new BigDecimal(source.baseQuantity()));
      var posting = new Posting(UUID.randomUUID(), sourceId, approval.id(), policy.id(), actor.userId(), normalized.reason(), now());
      repository.post(actor.businessId(), actor.activeBranchId(), source, posting);
      evidence(posting.id(), AuditRecorder.SetupKind.OPENING_STOCK_POSTED);
      return new LocalCommandExecutor.ResultReference("OPENING_POSTING", posting.id(), 2);
    });
    authorize.run();
    return new PostResult(sourceId, ref.resourceId(), ref.resourceId(), ref.resourceId(), ref.resourceVersion(), "POSTED");
  }
  public Balance balance(UUID location, UUID variant) {
    require("inventory.read", "READ"); var actor = ActiveBranchAccess.actor();
    return repository.balance(actor.businessId(), actor.activeBranchId(), location, variant);
  }
  public Valuation valuation(UUID variant) {
    require("inventory.read", "READ"); require("inventory.cost.read", "COST_READ"); var actor = ActiveBranchAccess.actor();
    return repository.valuation(actor.businessId(), actor.activeBranchId(), variant);
  }
  public Movement movement(UUID id) {
    require("inventory.read", "READ"); require("inventory.history.read", "HISTORY_READ"); var actor = ActiveBranchAccess.actor();
    return repository.movement(actor.businessId(), actor.activeBranchId(), id);
  }
  private Policy requiredPolicy() {
    var actor = ActiveBranchAccess.actor(); var policy = repository.policy(actor.businessId(), actor.activeBranchId());
    if (policy == null) throw new SetupException("OPENING_POLICY_REQUIRED", 409);
    return policy;
  }
  private void require(String permission, String action) { ActiveBranchAccess.require(access, ActiveBranchAccess.actor(), permission, "inventory", action); }
  private String hash(String prefix, Object input) { return LocalCommandExecutor.hashCanonicalPayload(prefix + json.writeValueAsString(input)); }
  private static Instant now() { return Instant.now().truncatedTo(ChronoUnit.MICROS); }
  private static boolean invalidReason(String reason) { return reason == null || reason.isBlank() || reason.length() > 500 || reason.codePoints().anyMatch(Character::isISOControl); }
  private void evidence(UUID id, AuditRecorder.SetupKind kind) {
    var actor = ActiveBranchAccess.actor();
    audit.appendSetupChange(new AuditRecorder.SetupChange(actor.businessId(), actor.activeBranchId(), actor.userId(), actor.authorizationEpoch(), UUID.randomUUID(), id, kind));
  }
}
