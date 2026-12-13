package com.pos.catalog.application;

import com.pos.access.application.AccessPolicy;
import com.pos.access.application.BrowserActor;
import com.pos.access.application.ResourceContext;
import com.pos.catalog.application.CatalogPriceModels.PriceMutation;
import com.pos.catalog.application.CatalogPriceModels.PriceSchedule;
import com.pos.catalog.application.CatalogPriceModels.PriceScheduleInput;
import com.pos.catalog.domain.CatalogValidationException;
import com.pos.catalog.domain.PricePeriod;
import com.pos.catalog.domain.PriceResolver;
import com.pos.catalog.infrastructure.CatalogPriceRepository;
import com.pos.platform.idempotency.LocalCommandExecutor;
import com.pos.platform.idempotency.LocalCommandExecutor.Command;
import com.pos.platform.idempotency.LocalCommandExecutor.ResultReference;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Catalog-owned retail price periods. Price rows are append-only; overlaps are serialized per tenant. */
@Service
public class CatalogPriceService {

  private static final UUID RETAIL_TIER = UUID.fromString("00000000-0000-0000-0000-000000000001");
  private final CatalogPriceRepository repository;
  private final AccessPolicy access;
  private final LocalCommandExecutor commands;
  private final JsonMapper json;

  public CatalogPriceService(CatalogPriceRepository repository, AccessPolicy access,
      LocalCommandExecutor commands, JsonMapper json) {
    this.repository = repository;
    this.access = access;
    this.commands = commands;
    this.json = json;
  }

  @Transactional
  public PriceMutation create(UUID key, PriceScheduleInput input) {
    var actor = actor();
    var value = normalize(input);
    var id = UUID.randomUUID();
    Runnable authorize = () -> require(actor, "catalog.manage", value.branchId(), "MANAGE");
    var command = new Command(actor.businessId(), value.branchId(), actor.userId(), "CATALOG_PRICE_CREATE",
        key, "BUSINESS", actor.businessId(), 0, hash(value));
    var result = commands.execute(command, authorize, () -> {
      authorize.run();
      requireBranch(actor, value.branchId());
      var mapping = repository.mapping(actor.businessId(), value.variantId(), value.unitId());
      if (mapping == null) { throw new CatalogException("INVALID_PRICE", 422); }
      var price = new PricePeriod(actor.businessId(), value.variantId(), value.unitId(), RETAIL_TIER,
          value.branchId(), id, 0, decimal(value.unitPrice(), "INVALID_PRICE"), value.taxInclusive(),
          value.validFrom(), value.validUntil());
      if (repository.overlappingCandidates(actor.businessId(), value.variantId(), value.unitId(), value.branchId())
          .stream().anyMatch(price::overlaps)) {
        throw new CatalogException("PRICE_PERIOD_OVERLAP", 409);
      }
      repository.insert(actor.businessId(), price, Instant.now());
      return new ResultReference("CATALOG_PRICE", id, 0);
    });
    authorize.run();
    var saved = repository.schedule(actor.businessId(), result.resourceId());
    return new PriceMutation(saved.id(), saved.version(), "READY");
  }

  public List<PriceSchedule> schedules(UUID variantId) {
    var actor = actor();
    var schedules = repository.schedules(actor.businessId(), variantId);
    if (actor.activeBranchId() == null) {
      require(actor, "catalog.read", null, "READ");
      return schedules.stream().filter(value -> value.branchId() == null).toList();
    }
    requireBranch(actor, actor.activeBranchId());
    require(actor, "catalog.read", actor.activeBranchId(), "READ");
    return schedules.stream().filter(value -> value.branchId() == null
        || value.branchId().equals(actor.activeBranchId())).toList();
  }

  public PriceSchedule schedule(UUID id) {
    var actor = actor();
    var schedule = repository.schedule(actor.businessId(), id);
    if (schedule.branchId() != null) {
      requireBranch(actor, schedule.branchId());
      require(actor, "catalog.read", schedule.branchId(), "READ");
    } else {
      require(actor, "catalog.read", null, "READ");
    }
    return schedule;
  }

  public PriceResolver.ResolvedPrice resolveForSimulation(BrowserActor actor, UUID variantId,
      UUID unitId, BigDecimal quantity, Instant at) {
    if (actor == null || actor.activeBranchId() == null) {
      throw new CatalogException("ACTIVE_BRANCH_REQUIRED", 422);
    }
    requireBranch(actor, actor.activeBranchId());
    require(actor, "catalog.read", actor.activeBranchId(), "READ");
    try {
      return repository.resolve(actor.businessId(), variantId, unitId, actor.activeBranchId(), quantity, at)
          .orElseThrow(() -> new CatalogException("PRICE_NOT_FOUND", 422));
    } catch (CatalogValidationException exception) {
      throw new CatalogException(exception.code(), 422);
    }
  }

  private PriceScheduleInput normalize(PriceScheduleInput input) {
    if (input == null || input.variantId() == null || input.unitId() == null
        || input.taxInclusive() == null || input.validFrom() == null) {
      throw new CatalogException("INVALID_PRICE", 422);
    }
    if (input.branchId() != null) { requireBranch(actor(), input.branchId()); }
    var price = decimal(input.unitPrice(), "INVALID_PRICE");
    return new PriceScheduleInput(input.variantId(), input.unitId(), input.branchId(),
        price.stripTrailingZeros().toPlainString(), input.taxInclusive(), input.validFrom(), input.validUntil());
  }

  private void require(BrowserActor actor, String permission, UUID branch, String action) {
    var scope = branch == null ? ResourceContext.ScopeKind.ORGANIZATION : ResourceContext.ScopeKind.BRANCH;
    access.require(actor, permission, new ResourceContext(actor.businessId(), scope, branch,
        "catalog", null, null, action, ResourceContext.OwnershipPolicy.NONE, null,
        ResourceContext.Sensitivity.INTERNAL));
  }

  private static void requireBranch(BrowserActor actor, UUID branch) {
    if (branch != null && actor.authorizedBranches().stream().noneMatch(option -> option.id().equals(branch))) {
      throw new AccessDeniedException("The action is not authorized");
    }
  }

  private String hash(Object payload) {
    return LocalCommandExecutor.hashCanonicalPayload("catalog-price-v1:" + json.writeValueAsString(payload));
  }

  private static BigDecimal decimal(String value, String code) {
    if (value == null || !value.matches("(?:0|[1-9][0-9]{0,15})(?:\\.[0-9]{1,8})?")) {
      throw new CatalogException(code, 422);
    }
    var result = new BigDecimal(value);
    if (result.signum() < 0) { throw new CatalogException(code, 422); }
    return result;
  }

  private static BrowserActor actor() {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated()
        || !(authentication.getPrincipal() instanceof BrowserActor actor) || actor.businessId() == null) {
      throw new AccessDeniedException("The action is not authorized");
    }
    return actor;
  }
}