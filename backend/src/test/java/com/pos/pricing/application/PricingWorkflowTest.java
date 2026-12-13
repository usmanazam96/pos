package com.pos.pricing.application;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.pos.access.application.AccessPolicy;
import com.pos.access.application.BrowserActor;
import com.pos.access.application.BrowserSessionService.BranchOption;
import com.pos.catalog.application.CatalogPriceModels.PriceScheduleInput;
import com.pos.catalog.application.CatalogPriceService;
import com.pos.catalog.infrastructure.CatalogPriceRepository;
import com.pos.platform.idempotency.JdbcLocalCommandExecutor;
import com.pos.pricing.application.PricingModels.EvaluationInput;
import com.pos.pricing.application.PricingModels.EvaluationLine;
import com.pos.pricing.application.PricingModels.RuleInput;
import com.pos.pricing.application.PricingModels.SavedEvaluation;
import com.pos.pricing.infrastructure.PricingRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

class PricingWorkflowTest {

  private static final Instant AT = Instant.parse("2026-10-01T00:00:00Z");

  @Test
  void persistsIdempotentDraftsAndBranchEvaluationAgainstFrozenCatalogPrices() throws Exception {
    var database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
    try (var connection = database.getConnection()) {
      var dataSource = new SingleConnectionDataSource(connection, true);
      Flyway.configure().dataSource(dataSource).load().migrate();
      var jdbc = JdbcClient.create(dataSource);
      var tenant = UUID.randomUUID();
      var user = UUID.randomUUID();
      var branch = UUID.randomUUID();
      var category = UUID.randomUUID();
      var unit = UUID.randomUUID();
      var product = UUID.randomUUID();
      var variant = UUID.randomUUID();
      var source = UUID.randomUUID();
      var lineId = UUID.randomUUID();
      jdbc.sql("insert into business values (?, 'Pricing workflow')").param(tenant).update();
      jdbc.sql("insert into app_user values (?, 'pricing-workflow@example.test', 'Pricing operator', 'unused', true)")
          .param(user).update();
      jdbc.sql("insert into branch values (?, ?, 'Pricing branch')").params(branch, tenant).update();
      jdbc.sql("insert into catalog_category (id,tenant_id,name,active,version,created_at,updated_at) "
          + "values (?,?,'Category',true,0,current_timestamp,current_timestamp)").params(category, tenant).update();
      jdbc.sql("insert into catalog_unit "
          + "(id,tenant_id,code,dimension,quantity_precision,fractional_allowed,active,version,created_at,updated_at) "
          + "values (?,?,'EA','COUNT',0,false,true,0,current_timestamp,current_timestamp)").params(unit, tenant).update();
      jdbc.sql("insert into catalog_product "
          + "(id,tenant_id,sku,normalized_sku,name_en,description,category_id,status,product_type,version,created_at,updated_at) "
          + "values (?,?,'P','P','Product','',?,'DRAFT','STOCKED_GOOD',0,current_timestamp,current_timestamp)")
          .params(product, tenant, category).update();
      jdbc.sql("insert into catalog_variant "
          + "(id,tenant_id,product_id,sku,normalized_sku,attributes,attribute_signature,base_unit_id,status,version,created_at) "
          + "values (?,?,?,'V','V','{}',?,?,'DRAFT',0,current_timestamp)")
          .params(variant, tenant, product, "0".repeat(64), unit).update();

      var json = JsonMapper.builder().build();
      var commands = new JdbcLocalCommandExecutor(JdbcClient.create(dataSource), dataSource);
      AccessPolicy allowVerifiedActor = (actor, permission, resource) -> null;
      var catalogPrices = new CatalogPriceService(new CatalogPriceRepository(jdbc), allowVerifiedActor, commands, json);
      var pricing = new PricingService(new PricingRepository(jdbc, json), catalogPrices, allowVerifiedActor, commands, json);
      var transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
      var actor = new BrowserActor(user, tenant, branch, "Pricing operator", 1,
          List.of(new BranchOption(branch, "Pricing branch")), List.of("catalog.manage", "catalog.read",
              "pricing.manage", "pricing.read", "pricing.simulate"));
      var security = SecurityContextHolder.createEmptyContext();
      security.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of()));
      SecurityContextHolder.setContext(security);
      try {
        var priceKey = UUID.randomUUID();
        var priceInput = new PriceScheduleInput(variant, unit, branch, "10", false, AT.minusSeconds(60), null);
        var price = transactions.execute(status -> catalogPrices.create(priceKey, priceInput));
        var replayedPrice = transactions.execute(status -> catalogPrices.create(priceKey, priceInput));
        assertEquals(price, replayedPrice);
        assertEquals(1, jdbc.sql("select count(*) from catalog_price_period where tenant_id = ?")
            .param(tenant).query(Integer.class).single());

        var ruleKey = UUID.randomUUID();
        var ruleInput = rule("10");
        var rule = transactions.execute(status -> pricing.createRule(ruleKey, ruleInput));
        assertEquals(rule, transactions.execute(status -> pricing.createRule(ruleKey, ruleInput)));
        var changedPayload = rule("11");
        org.junit.jupiter.api.Assertions.assertThrows(
            com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException.class,
            () -> transactions.execute(status -> pricing.createRule(ruleKey, changedPayload)));

        var evaluationKey = UUID.randomUUID();
        var input = new EvaluationInput("RETAIL_SIMULATION", source, 0L, "RETAIL_SIMULATION", AT,
            List.of(new EvaluationLine(lineId, variant, unit, "1")));
        var saved = transactions.execute(status -> pricing.evaluate(evaluationKey, input));
        var replayed = transactions.execute(status -> pricing.evaluate(evaluationKey, input));
        assertEquals(saved.id(), replayed.id());
        assertEquals("9.00", saved.evaluation().discountedSubtotal());

        var revised = transactions.execute(status -> pricing.reviseRule(rule.id(), 0,
            UUID.randomUUID(), rule("20")));
        assertEquals(1, revised.version());
        var recovered = pricing.evaluation(saved.id());
        assertEquals("9.00", recovered.evaluation().discountedSubtotal());
        assertEquals(1, jdbc.sql("select count(*) from pricing_evaluation where tenant_id = ?")
            .param(tenant).query(Integer.class).single());
      } finally {
        SecurityContextHolder.clearContext();
      }
    } finally {
      database.shutdown();
    }
  }

  private static RuleInput rule(String value) {
    return new RuleInput("Workflow discount", "PERCENTAGE", value, 10, "workflow", "0",
        List.of(), List.of(), true);
  }
}