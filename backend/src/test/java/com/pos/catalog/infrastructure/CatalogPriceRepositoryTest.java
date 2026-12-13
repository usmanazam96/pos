package com.pos.catalog.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.pos.catalog.application.CatalogException;
import com.pos.catalog.domain.CatalogValidationException;
import com.pos.catalog.domain.PricePeriod;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

class CatalogPriceRepositoryTest {

  private static final UUID RETAIL_TIER = UUID.fromString("00000000-0000-0000-0000-000000000001");
  private static final Instant FROM = Instant.parse("2026-10-01T00:00:00Z");

  @Test
  void resolvesBranchPriceBeforeDefaultAndAppliesCatalogQuantityPrecision() throws Exception {
    var database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
    try (var connection = database.getConnection()) {
      var dataSource = new SingleConnectionDataSource(connection, true);
      Flyway.configure().dataSource(dataSource).load().migrate();
      var jdbc = JdbcClient.create(dataSource);
      var tenant = UUID.randomUUID();
      var branch = UUID.randomUUID();
      var category = UUID.randomUUID();
      var unit = UUID.randomUUID();
      var product = UUID.randomUUID();
      var variant = UUID.randomUUID();
      jdbc.sql("insert into business values (?, 'Price tenant')").param(tenant).update();
      jdbc.sql("insert into branch values (?, ?, 'Main branch')").params(branch, tenant).update();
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

      var repository = new CatalogPriceRepository(jdbc);
      var defaultPrice = period(tenant, variant, unit, null, UUID.randomUUID(), "10");
      var branchPrice = period(tenant, variant, unit, branch, UUID.randomUUID(), "9");
      repository.insert(tenant, defaultPrice, FROM);
      repository.insert(tenant, branchPrice, FROM);

      var resolved = repository.resolve(tenant, variant, unit, branch, BigDecimal.ONE, FROM).orElseThrow();
      assertEquals(branchPrice.priceId(), resolved.priceId());
      assertEquals(0, new BigDecimal("9").compareTo(resolved.unitPrice()));
      assertEquals(variant, resolved.mappingId());
      assertThrows(CatalogValidationException.class,
          () -> repository.resolve(tenant, variant, unit, branch, new BigDecimal("0.5"), FROM));
      assertThrows(CatalogException.class,
          () -> repository.resolve(UUID.randomUUID(), variant, unit, branch, BigDecimal.ONE, FROM));
    } finally {
      database.shutdown();
    }
  }

  private static PricePeriod period(UUID tenant, UUID variant, UUID unit, UUID branch, UUID id, String amount) {
    return new PricePeriod(tenant, variant, unit, RETAIL_TIER, branch, id, 0,
        new BigDecimal(amount), false, FROM, null);
  }
}