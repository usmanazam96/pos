package com.pos.pricing.application;

import com.pos.access.application.AccessPolicy;
import com.pos.access.application.BrowserActor;
import com.pos.access.application.ResourceContext;
import com.pos.catalog.application.CatalogPriceService;
import com.pos.catalog.domain.PriceResolver;
import com.pos.platform.idempotency.LocalCommandExecutor;
import com.pos.platform.idempotency.LocalCommandExecutor.Command;
import com.pos.platform.idempotency.LocalCommandExecutor.ResultReference;
import com.pos.pricing.application.PricingModels.EvaluationInput;
import com.pos.pricing.application.PricingModels.MutationResult;
import com.pos.pricing.application.PricingModels.PriceCapture;
import com.pos.pricing.application.PricingModels.RuleInput;
import com.pos.pricing.application.PricingModels.RuleReference;
import com.pos.pricing.application.PricingModels.RuleRevision;
import com.pos.pricing.application.PricingModels.SavedEvaluation;
import com.pos.pricing.domain.PricingEngine;
import com.pos.pricing.domain.PricingEngine.PricedLine;
import com.pos.pricing.domain.PricingEngine.Rule;
import com.pos.pricing.domain.PricingValidationException;
import com.pos.pricing.infrastructure.PricingRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class PricingService {

  private static final String BASIS = "RETAIL_SIMULATION";
  private final PricingRepository repository;
  private final CatalogPriceService catalogPrices;
  private final AccessPolicy access;
  private final LocalCommandExecutor commands;
  private final JsonMapper json;

  public PricingService(PricingRepository repository, CatalogPriceService catalogPrices,
      AccessPolicy access, LocalCommandExecutor commands, JsonMapper json) {
    this.repository = repository;
    this.catalogPrices = catalogPrices;
    this.access = access;
    this.commands = commands;
    this.json = json;
  }

  public List<RuleRevision> rules() {
    var actor = actor();
    require(actor, "pricing.read", null, "READ");
    return repository.rules(actor.businessId());
  }

  public RuleRevision rule(UUID id) {
    var actor = actor();
    require(actor, "pricing.read", null, "READ");
    return repository.rule(actor.businessId(), id);
  }

  public List<RuleRevision> history(UUID id) {
    var actor = actor();
    require(actor, "pricing.read", null, "READ");
    repository.rule(actor.businessId(), id);
    return repository.history(actor.businessId(), id);
  }

  @Transactional
  public MutationResult createRule(UUID key, RuleInput input) {
    var actor = actor();
    require(actor, "pricing.manage", null, "MANAGE");
    var normalized = normalize(input);
    repository.requireVariants(actor.businessId(), combinedVariants(normalized));
    var id = UUID.randomUUID();
    var command = command(actor, null, "PRICING_CREATE_RULE", key, "BUSINESS", actor.businessId(), 0, normalized);
    var result = commands.execute(command, () -> require(actor, "pricing.manage", null, "MANAGE"), () -> {
      var revision = revision(id, 0, normalized, now());
      repository.insertRule(actor.businessId(), actor.userId(), revision);
      return new ResultReference("PRICING_RULE", id, 0);
    });
    return mutation(repository.revision(actor.businessId(), result.resourceId(), result.resourceVersion()));
  }

  @Transactional
  public MutationResult reviseRule(UUID id, long expectedRevision, UUID key, RuleInput input) {
    var actor = actor();
    require(actor, "pricing.manage", null, "MANAGE");
    if (expectedRevision < 0 || expectedRevision >= 499) {
      throw new PricingException("INVALID_PRECONDITION", 400);
    }
    var normalized = normalize(input);
    repository.requireVariants(actor.businessId(), combinedVariants(normalized));
    var command = command(actor, null, "PRICING_REVISE_RULE", key, "PRICING_RULE", id,
        expectedRevision, List.of(normalized, expectedRevision));
    var result = commands.execute(command, () -> require(actor, "pricing.manage", null, "MANAGE"), () -> {
      var current = repository.rule(actor.businessId(), id);
      if (current.revision() != expectedRevision) { throw new PricingException("VERSION_CONFLICT", 412); }
      var next = revision(id, expectedRevision + 1, normalized, now());
      repository.reviseRule(actor.businessId(), actor.userId(), next, expectedRevision);
      return new ResultReference("PRICING_RULE", id, next.revision());
    });
    return mutation(repository.revision(actor.businessId(), result.resourceId(), result.resourceVersion()));
  }

  @Transactional
  public SavedEvaluation evaluate(UUID key, EvaluationInput input) {
    var actor = actor();
    if (actor.activeBranchId() == null) { throw new PricingException("ACTIVE_BRANCH_REQUIRED", 422); }
    require(actor, "pricing.simulate", actor.activeBranchId(), "SIMULATE");
    validateEvaluationInput(input);
    var command = command(actor, actor.activeBranchId(), "PRICING_EVALUATE", key,
        "RETAIL_SIMULATION", input.sourceId(), input.sourceVersion(), input);
    var result = commands.execute(command,
        () -> require(actor, "pricing.simulate", actor.activeBranchId(), "SIMULATE"), () -> {
          var saved = evaluateNow(actor, input);
          repository.insertEvaluation(actor.businessId(), actor.activeBranchId(), saved);
          return new ResultReference("PRICING_EVALUATION", saved.id(), input.sourceVersion());
        });
    require(actor, "pricing.read", actor.activeBranchId(), "READ");
    return repository.evaluation(actor.businessId(), actor.activeBranchId(), result.resourceId());
  }

  public SavedEvaluation evaluation(UUID id) {
    var actor = actor();
    if (actor.activeBranchId() == null) { throw new PricingException("ACTIVE_BRANCH_REQUIRED", 422); }
    require(actor, "pricing.read", actor.activeBranchId(), "READ");
    return repository.evaluation(actor.businessId(), actor.activeBranchId(), id);
  }

  private SavedEvaluation evaluateNow(BrowserActor actor, EvaluationInput input) {
    var ruleRevisions = repository.currentRules(actor.businessId());
    var ruleRefs = ruleRevisions.stream().map(rule -> new RuleReference(rule.id(), rule.revision())).toList();
    var engineRules = ruleRevisions.stream().map(PricingService::engineRule).toList();
    var lines = input.lines().stream().map(line -> {
      var quantity = decimal(line.quantity(), false, "INVALID_QUANTITY");
      var resolved = catalogPrices.resolveForSimulation(actor, line.variantId(), line.unitId(), quantity,
          input.businessTime());
      return new ResolvedLine(new PricedLine(line.lineId(), line.variantId(), line.unitId(), quantity,
          resolved.unitPrice(), resolved.priceId(), resolved.priceVersion(), resolved.mappingId(),
          resolved.mappingVersion()), resolved);
    }).toList();
    var evaluation = PricingEngine.evaluate(input.businessTime(), engineRules,
        lines.stream().map(ResolvedLine::line).toList());
    var prices = lines.stream().map(line -> new PriceCapture(line.line().lineId(), line.price().priceId(),
        line.price().priceVersion(), line.price().unitPrice().stripTrailingZeros().toPlainString(),
        line.price().taxInclusive(), line.price().validUntil(), line.price().mappingId(),
        line.price().mappingVersion())).toList();
    var created = now();
    var snapshot = new PricingModels.EvaluationSnapshot(evaluation.businessTime(), evaluation.lines().stream()
        .map(line -> new PricingModels.LineAllocation(line.lineId(), line.variantId(),
            line.quantity().stripTrailingZeros().toPlainString(), line.unitPrice().stripTrailingZeros().toPlainString(),
            line.grossAmount().toPlainString(), line.ruleDiscounts().entrySet().stream()
                .sorted(java.util.Map.Entry.comparingByKey(Comparator.comparing(UUID::toString)))
                .collect(java.util.stream.Collectors.toMap(java.util.Map.Entry::getKey,
                    entry -> entry.getValue().toPlainString(), (first, second) -> first,
                    java.util.LinkedHashMap::new)), line.discountAmount().toPlainString(),
            line.payableBeforeTax().toPlainString())).toList(), evaluation.subtotal().toPlainString(),
        evaluation.discountTotal().toPlainString(), evaluation.payableBeforeTax().toPlainString());
    var provisional = new SavedEvaluation(UUID.randomUUID(), BASIS, input.sourceId(), input.sourceVersion(),
        BASIS, actor.activeBranchId(), input.businessTime(), created, created.plus(15, ChronoUnit.MINUTES),
        "0".repeat(64), ruleRefs, prices, snapshot,
        "ADVISORY_ONLY_NO_TAX_OR_CHECKOUT_AUTHORITY");
    var digest = LocalCommandExecutor.hashCanonicalPayload("pricing-evaluation-v1:" + json.writeValueAsString(
        new DigestState(actor.activeBranchId(), input, ruleRefs, prices, snapshot)));
    return new SavedEvaluation(provisional.id(), provisional.sourceType(), provisional.sourceId(),
        provisional.sourceVersion(), provisional.basis(), provisional.branchId(), provisional.businessTime(),
        provisional.createdAt(), provisional.expiresAt(), digest, provisional.ruleRevisionIds(),
        provisional.prices(), provisional.evaluation(), provisional.authority());
  }

  private RuleInput normalize(RuleInput input) {
    if (input == null || input.enabled() == null || input.priority() == null
        || input.name() == null || input.name().isBlank()
        || input.name().length() > 120) { throw new PricingException("INVALID_PRICING_RULE", 422); }
    PricingEngine.RuleType type;
    try { type = PricingEngine.RuleType.valueOf(input.type()); }
    catch (RuntimeException exception) { throw new PricingException("INVALID_PRICING_RULE", 422); }
    var value = decimal(input.value(), false, "INVALID_PRICING_RULE");
    var minimum = decimal(input.minimumQuantity(), true, "INVALID_PRICING_RULE");
    var included = sortedUnique(input.includedVariantIds());
    var excluded = sortedUnique(input.excludedVariantIds());
    var normalized = new RuleInput(input.name().trim(), type.name(), value.stripTrailingZeros().toPlainString(),
        input.priority(), input.stackingGroup() == null || input.stackingGroup().isBlank()
            ? null : input.stackingGroup().trim(), minimum.stripTrailingZeros().toPlainString(), included, excluded,
        input.enabled());
    var id = UUID.randomUUID();
    try {
      new Rule(id, 0, normalized.name(), type, value, normalized.priority(), normalized.stackingGroup(),
          minimum, Set.copyOf(included), Set.copyOf(excluded), normalized.enabled());
    } catch (PricingValidationException exception) {
      throw new PricingException(exception.code(), 422);
    }
    if (included.stream().anyMatch(excluded::contains)) {
      throw new PricingException("CONFLICTING_VARIANT_SCOPE", 422);
    }
    return normalized;
  }

  private static List<UUID> sortedUnique(List<UUID> values) {
    if (values == null || values.size() > 500 || values.stream().anyMatch(java.util.Objects::isNull)) {
      throw new PricingException("INVALID_PRICING_RULE", 422);
    }
    var sorted = values.stream().distinct().sorted(Comparator.comparing(UUID::toString)).toList();
    if (sorted.size() != values.size()) { throw new PricingException("INVALID_PRICING_RULE", 422); }
    return sorted;
  }

  private static List<UUID> combinedVariants(RuleInput input) {
    return java.util.stream.Stream.concat(input.includedVariantIds().stream(), input.excludedVariantIds().stream())
        .distinct().toList();
  }

  private static RuleRevision revision(UUID id, long revision, RuleInput input, Instant at) {
    return new RuleRevision(id, revision, input.name(), input.type(), input.value(), input.priority(),
        input.stackingGroup(), input.minimumQuantity(), input.includedVariantIds(), input.excludedVariantIds(),
        input.enabled(), at);
  }

  private static Rule engineRule(RuleRevision value) {
    return new Rule(value.id(), value.revision(), value.name(), PricingEngine.RuleType.valueOf(value.type()),
        new BigDecimal(value.value()), value.priority(), value.stackingGroup(), new BigDecimal(value.minimumQuantity()),
        Set.copyOf(value.includedVariantIds()), Set.copyOf(value.excludedVariantIds()), value.enabled());
  }

  private void validateEvaluationInput(EvaluationInput input) {
    if (input == null || !BASIS.equals(input.basis()) || !BASIS.equals(input.sourceType())
        || input.sourceId() == null || input.sourceVersion() == null || input.sourceVersion() < 0
        || input.sourceVersion() == Long.MAX_VALUE
        || input.businessTime() == null || input.lines() == null || input.lines().isEmpty()
        || input.lines().size() > 100) {
      throw new PricingException("INVALID_PRICING_INPUT", 422);
    }
    for (var line : input.lines()) {
      if (line == null || line.lineId() == null || line.variantId() == null || line.unitId() == null) {
        throw new PricingException("INVALID_PRICING_LINE", 422);
      }
      decimal(line.quantity(), false, "INVALID_QUANTITY");
    }
  }

  private static BigDecimal decimal(String text, boolean allowZero, String code) {
    if (text == null || !text.matches("(?:0|[1-9][0-9]{0,15})(?:\\.[0-9]{1,8})?")) {
      throw new PricingException(code, 422);
    }
    var result = new BigDecimal(text);
    if (result.signum() < 0 || (!allowZero && result.signum() == 0)) {
      throw new PricingException(code, 422);
    }
    return result;
  }

  private MutationResult mutation(RuleRevision revision) {
    return new MutationResult(revision.id(), revision.revision(), "DRAFT");
  }

  private Command command(BrowserActor actor, UUID branch, String operation, UUID key,
      String sourceType, UUID sourceId, long sourceVersion, Object payload) {
    if (key == null) { throw new PricingException("IDEMPOTENCY_KEY_REQUIRED", 400); }
    var hash = LocalCommandExecutor.hashCanonicalPayload("pricing-command-v1:" + json.writeValueAsString(payload));
    return new Command(actor.businessId(), branch, actor.userId(), operation, key, sourceType,
        sourceId, sourceVersion, hash);
  }

  private void require(BrowserActor actor, String permission, UUID branch, String action) {
    var scope = branch == null ? ResourceContext.ScopeKind.ORGANIZATION : ResourceContext.ScopeKind.BRANCH;
    access.require(actor, permission, new ResourceContext(actor.businessId(), scope, branch,
        "pricing", null, null, action, ResourceContext.OwnershipPolicy.NONE, null,
        ResourceContext.Sensitivity.INTERNAL));
  }

  private static BrowserActor actor() {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated()
        || !(authentication.getPrincipal() instanceof BrowserActor actor) || actor.businessId() == null) {
      throw new AccessDeniedException("The action is not authorized");
    }
    return actor;
  }

  private static Instant now() { return Instant.now().truncatedTo(ChronoUnit.MICROS); }

  private record ResolvedLine(PricedLine line, PriceResolver.ResolvedPrice price) {}

  private record DigestState(UUID branch, EvaluationInput input, List<RuleReference> rules,
      List<PriceCapture> prices, PricingModels.EvaluationSnapshot evaluation) {}
}