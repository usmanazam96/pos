package com.pos.inventory.application;

import com.pos.access.application.AccessPolicy;
import com.pos.access.application.ActiveBranchAccess;
import com.pos.catalog.application.OpeningStockCatalog;
import com.pos.inventory.application.OpeningStockModels.*;
import com.pos.inventory.infrastructure.LocationRepository;
import com.pos.inventory.infrastructure.OpeningStockRepository;
import com.pos.platform.api.SetupException;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import com.pos.settings.application.BranchRegionPolicy;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class OpeningStockService {
  private final OpeningStockRepository repository;
  private final com.pos.inventory.infrastructure.OpeningPostingRepository postings;
  private final LocationRepository locations;
  private final BranchRegionPolicy regions;
  private final OpeningStockCatalog catalog;
  private final AccessPolicy access;
  private final LocalCommandExecutor commands;
  private final AuditRecorder audit;
  private final JsonMapper json;
  private final Clock clock;

  public OpeningStockService(OpeningStockRepository repository, com.pos.inventory.infrastructure.OpeningPostingRepository postings, LocationRepository locations, BranchRegionPolicy regions,
      OpeningStockCatalog catalog, AccessPolicy access, LocalCommandExecutor commands, AuditRecorder audit, JsonMapper json) {
    this.repository = repository; this.postings = postings; this.locations = locations; this.regions = regions; this.catalog = catalog;
    this.access = access; this.commands = commands; this.audit = audit; this.json = json; this.clock = Clock.systemUTC();
  }

  /** Cost-bearing source detail is separately gated; inventory.read alone never discloses valuation. */
  @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
  public Detail read(UUID id) {
    var actor = ActiveBranchAccess.actor();
    require("inventory.read", "READ"); require("inventory.cost.read", "COST_READ");
    var source = repository.source(actor.businessId(), actor.activeBranchId(), id);
    var approval = repository.approval(actor.businessId(), actor.activeBranchId(), id);
    var posting = postings.posting(actor.businessId(), actor.activeBranchId(), id);
    return new Detail(source, approval, posting != null ? "POSTED" : approval == null ? "AWAITING_APPROVAL" : "APPROVED_PENDING_POSTING",
        posting != null ? 2 : approval == null ? 0 : 1, posting);
  }

  @Transactional
  public Result propose(UUID key, Input input) {
    var actor = ActiveBranchAccess.actor();
    Runnable authorize = () -> require("inventory.adjust.post", "ADJUST_POST"); authorize.run();
    if (key == null || input == null || input.locationId() == null || input.variantId() == null
        || invalidText(input.evidenceReference(), 200) || invalidText(input.reason(), 500))
      throw new SetupException("INVALID_OPENING_SOURCE", 422);
    var quantity = decimal(input.baseQuantity(), true, 6);
    var cost = decimal(input.totalCostPkr(), false, 8);
    var normalized = new Input(input.locationId(), input.variantId(), quantity.toPlainString(), cost.toPlainString(),
        input.evidenceReference().strip(), input.reason().strip());
    var result = commands.execute(new LocalCommandExecutor.Command(actor.businessId(), actor.activeBranchId(), actor.userId(),
        "PROPOSE_OPENING_STOCK", key, "BRANCH", actor.activeBranchId(), 0,
        LocalCommandExecutor.hashCanonicalPayload("opening-source-v1:" + json.writeValueAsString(normalized))), authorize, () -> {
      authorize.run();
      var region = regions.capture(actor);
      var location = locations.read(actor.businessId(), actor.activeBranchId(), normalized.locationId());
      if (location.type() == LocationModels.Type.TRANSIT) throw new SetupException("OPENING_TRANSIT_NOT_ALLOWED", 409);
      var captured = catalog.capture(normalized.variantId(), quantity);
      var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
      var source = new Source(UUID.randomUUID(), actor.activeBranchId(), normalized.locationId(), captured,
          normalized.baseQuantity(), normalized.totalCostPkr(), normalized.evidenceReference(), normalized.reason(), actor.userId(),
          region.id(), region.version(), region.timezone(), now.atZone(ZoneId.of(region.timezone())).toLocalDate(), now);
      repository.insert(actor.businessId(), source);
      evidence(source.id(), AuditRecorder.SetupKind.OPENING_STOCK_PROPOSED);
      return new LocalCommandExecutor.ResultReference("OPENING_SOURCE", source.id(), 0);
    });
    // Original command response remains revision zero even if the source has since been approved.
    authorize.run();
    return new Result(result.resourceId(), result.resourceVersion(), "AWAITING_APPROVAL");
  }

  @Transactional
  public Result approve(UUID key, UUID id, long expectedVersion, ApprovalInput input) {
    var actor = ActiveBranchAccess.actor();
    Runnable authorize = () -> { require("inventory.adjust.approve", "ADJUST_APPROVE"); require("inventory.cost.read", "COST_READ"); };
    authorize.run();
    if (key == null || id == null || input == null || invalidText(input.reason(), 500))
      throw new SetupException("INVALID_OPENING_APPROVAL", 422);
    if (expectedVersion != 0) throw new SetupException("OPENING_VERSION_MISMATCH", 412);
    var reason = input.reason().strip();
    var result = commands.execute(new LocalCommandExecutor.Command(actor.businessId(), actor.activeBranchId(), actor.userId(),
        "APPROVE_OPENING_STOCK", key, "OPENING_SOURCE", id, expectedVersion,
        LocalCommandExecutor.hashCanonicalPayload("opening-approval-v1:" + json.writeValueAsString(new ApprovalInput(reason)))), authorize, () -> {
      authorize.run();
      var source = repository.source(actor.businessId(), actor.activeBranchId(), id);
      if (source.proposerId().equals(actor.userId())) throw new SetupException("INDEPENDENT_APPROVER_REQUIRED", 409);
      if (repository.approval(actor.businessId(), actor.activeBranchId(), id) != null)
        throw new SetupException("OPENING_ALREADY_APPROVED", 409);
      if (!catalog.capture(source.catalog().variantId(), new BigDecimal(source.baseQuantity())).equals(source.catalog()))
        throw new SetupException("OPENING_CATALOG_CHANGED", 409);
      var approval = new Approval(UUID.randomUUID(), id, actor.userId(), reason, clock.instant().truncatedTo(ChronoUnit.MICROS));
      repository.insert(actor.businessId(), actor.activeBranchId(), approval);
      evidence(approval.id(), AuditRecorder.SetupKind.OPENING_STOCK_APPROVED);
      return new LocalCommandExecutor.ResultReference("OPENING_SOURCE", id, 1);
    });
    authorize.run();
    return new Result(result.resourceId(), result.resourceVersion(), "APPROVED_PENDING_POSTING");
  }

  private void require(String permission, String action) {
    ActiveBranchAccess.require(access, ActiveBranchAccess.actor(), permission, "inventory", action);
  }
  private void evidence(UUID id, AuditRecorder.SetupKind kind) {
    var actor = ActiveBranchAccess.actor();
    audit.appendSetupChange(new AuditRecorder.SetupChange(actor.businessId(), actor.activeBranchId(), actor.userId(),
        actor.authorizationEpoch(), UUID.randomUUID(), id, kind));
  }
  private static BigDecimal decimal(String value, boolean positive, int scale) {
    if (value == null || !value.matches("(?:0|[1-9][0-9]{0,13})(?:\\.[0-9]{1," + scale + "})?"))
      throw new SetupException("INVALID_OPENING_DECIMAL", 422);
    var number = new BigDecimal(value).stripTrailingZeros();
    if (positive && number.signum() <= 0) throw new SetupException("INVALID_OPENING_QUANTITY", 422);
    return number.scale() < 0 ? number.setScale(0) : number;
  }
  private static boolean invalidText(String value, int max) {
    return value == null || value.isBlank() || value.length() > max || value.codePoints().anyMatch(Character::isISOControl);
  }
}
