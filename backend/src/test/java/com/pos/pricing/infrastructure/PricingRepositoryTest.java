package com.pos.pricing.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.pos.pricing.application.PricingException;
import com.pos.pricing.application.PricingModels.EvaluationSnapshot;
import com.pos.pricing.application.PricingModels.LineAllocation;
import com.pos.pricing.application.PricingModels.PriceCapture;
import com.pos.pricing.application.PricingModels.RuleReference;
import com.pos.pricing.application.PricingModels.RuleRevision;
import com.pos.pricing.application.PricingModels.SavedEvaluation;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import tools.jackson.databind.json.JsonMapper;

class PricingRepositoryTest {

  private static final Instant NOW = Instant.parse("2026-10-01T00:00:00Z");

  @Test
  void revisionsAndFrozenEvaluationRoundTripAndRemainTenantScoped() {
    var database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
    try {
      Flyway.configure().dataSource(database).load().migrate();
      var jdbc = JdbcClient.create(database);
      var tenant = UUID.randomUUID();
      var foreignTenant = UUID.randomUUID();
      var actor = UUID.randomUUID();
      var branch = UUID.randomUUID();
      var ruleId = UUID.randomUUID();
      var variant = UUID.randomUUID();
      var lineId = UUID.randomUUID();
      var priceId = UUID.randomUUID();
      var mappingId = UUID.randomUUID();
      jdbc.sql("insert into business values (?, 'Pricing tenant'), (?, 'Other tenant')")
          .params(tenant, foreignTenant).update();
      jdbc.sql("insert into app_user values (?, 'pricing@example.test', 'Pricing test', 'unused', true)")
          .param(actor).update();
      jdbc.sql("insert into branch values (?, ?, 'Pricing branch')").params(branch, tenant).update();

      var json = JsonMapper.builder().build();
      var repository = new PricingRepository(jdbc, json);
      var first = rule(ruleId, 0, "10", NOW);
      repository.insertRule(tenant, actor, first);
      var second = rule(ruleId, 1, "15", NOW.plusSeconds(1));
      repository.reviseRule(tenant, actor, second, 0);
      assertEquals(second, repository.rule(tenant, ruleId));
      assertEquals(List.of(first, second), repository.history(tenant, ruleId));
      assertEquals(1, repository.rules(tenant).size());
      assertThrows(PricingException.class, () -> repository.rule(foreignTenant, ruleId));

      var allocation = new LineAllocation(lineId, variant, "1", "3", "3.00",
          Map.of(ruleId, "0.30"), "0.30", "2.70");
      var snapshot = new EvaluationSnapshot(NOW, List.of(allocation), "3.00", "0.30", "2.70");
      var evaluation = new SavedEvaluation(UUID.randomUUID(), "RETAIL_SIMULATION", UUID.randomUUID(), 4,
          "RETAIL_SIMULATION", branch, NOW, NOW, NOW.plusSeconds(900), "a".repeat(64),
          List.of(new RuleReference(ruleId, 1)),
          List.of(new PriceCapture(lineId, priceId, 0, "3", false, null, mappingId, 2)),
          snapshot, "ADVISORY_ONLY_NO_TAX_OR_CHECKOUT_AUTHORITY");
      repository.insertEvaluation(tenant, branch, evaluation);
      assertEquals(evaluation, repository.evaluation(tenant, branch, evaluation.id()));
      assertThrows(PricingException.class,
          () -> repository.evaluation(foreignTenant, branch, evaluation.id()));
    } finally {
      database.shutdown();
    }
  }

  private static RuleRevision rule(UUID id, long revision, String value, Instant at) {
    return new RuleRevision(id, revision, "Price rule", "PERCENTAGE", value, 10, "summer", "0",
        List.of(), List.of(), true, at);
  }
}