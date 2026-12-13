package com.pos.platform.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

class DatabaseMigrationTest {

  @Test
  void migratesOnceAndPreservesExistingDataOnRestart() {
    var database = new EmbeddedDatabaseBuilder().generateUniqueName(true)
        .setType(EmbeddedDatabaseType.H2).build();
    try {
      var flyway = Flyway.configure().dataSource(database).load();
      assertEquals(34,flyway.migrate().migrationsExecuted);
      var jdbc = JdbcClient.create(database);
      assertEquals(0, jdbc.sql("select count(*) from catalog_price_period").query(Integer.class).single());
      assertEquals(0, jdbc.sql("select count(*) from pricing_rule_revision").query(Integer.class).single());
      assertEquals(0, jdbc.sql("select count(*) from pricing_evaluation").query(Integer.class).single());
      assertEquals(3, jdbc.sql("select count(*) from access_permission where code in "
          + "('pricing.read','pricing.manage','pricing.simulate')").query(Integer.class).single());
      var id = UUID.randomUUID();
      jdbc.sql("insert into business values (?, ?)").params(id, "Test business").update();

      flyway.validate();
      assertEquals(0,flyway.migrate().migrationsExecuted);
      assertEquals("Test business", jdbc.sql("select name from business where id = ?")
          .param(id).query(String.class).single());
      assertEquals(0, jdbc.sql("select count(*) from catalog_search_term").query(Integer.class).single());
      assertThrows(FlywayException.class, flyway::clean);
    } finally {
      database.shutdown();
    }
  }

  @Test
  void upgradesExistingAccessSchemaWithoutChangingIdentityData() {
    var database = new EmbeddedDatabaseBuilder().generateUniqueName(true)
        .setType(EmbeddedDatabaseType.H2).build();
    try {
      Flyway.configure().dataSource(database).target("2").load().migrate();
      var jdbc = JdbcClient.create(database);
      var id = UUID.randomUUID();
      jdbc.sql("insert into business values (?, 'Existing business')").param(id).update();

      var flyway = Flyway.configure().dataSource(database).load();
      assertEquals(32,flyway.migrate().migrationsExecuted);
      assertEquals("Existing business", jdbc.sql("select name from business where id = ?")
          .param(id).query(String.class).single());
      assertEquals(0, jdbc.sql("select count(*) from audit_event").query(Integer.class).single());
      flyway.validate();
    } finally {
      database.shutdown();
    }
  }

  @Test
  void upgradesAuditFoundationWithoutLosingExistingEvents() throws Exception {
    var database = new EmbeddedDatabaseBuilder().generateUniqueName(true)
        .setType(EmbeddedDatabaseType.H2).build();
    try (var connection = database.getConnection()) {
      // H2 caches IN-check comparators against the creating session; keep it alive through the fixture.
      var dataSource = new SingleConnectionDataSource(connection, true);
      Flyway.configure().dataSource(dataSource).target("3").load().migrate();
      var jdbc = JdbcClient.create(dataSource);
      var tenant = UUID.randomUUID();
      var actor = UUID.randomUUID();
      var event = UUID.randomUUID();
      jdbc.sql("insert into business values (?, 'Existing business')").param(tenant).update();
      jdbc.sql("insert into app_user values (?, 'migration@example.test', 'Test', 'unused', true)")
          .param(actor).update();
      jdbc.sql("""
              insert into audit_event values (?, ?, null, 1, current_timestamp, current_timestamp,
                'USER', ?, 'ORGANIZATION', 0, 'BROWSER_CONTEXT_SELECTED', 'BUSINESS', ?,
                'SUCCESS', ?, 'BROWSER', 1)
              """).params(event, tenant, actor, tenant, UUID.randomUUID()).update();
      var flyway = Flyway.configure().dataSource(dataSource).load();
      assertEquals(31,flyway.migrate().migrationsExecuted);
      assertEquals(event, jdbc.sql("select id from audit_event").query(UUID.class).single());
      assertEquals(0, jdbc.sql("select count(*) from command_receipt").query(Integer.class).single());
      flyway.validate();
    } finally {
      database.shutdown();
    }
  }

  @Test
  void upgradesReceiptFoundationWithoutBackfillingOldAuditEvents() throws Exception {
    var database = new EmbeddedDatabaseBuilder().generateUniqueName(true)
        .setType(EmbeddedDatabaseType.H2).build();
    try (var connection = database.getConnection()) {
      var dataSource = new SingleConnectionDataSource(connection, true);
      Flyway.configure().dataSource(dataSource).target("5").load().migrate();
      var jdbc = JdbcClient.create(dataSource);
      var tenant = UUID.randomUUID();
      var actor = UUID.randomUUID();
      var source = UUID.randomUUID();
      jdbc.sql("insert into business values (?, 'Existing business')").param(tenant).update();
      jdbc.sql("insert into app_user values (?, 'outbox-migration@example.test', 'Test', 'unused', true)")
          .param(actor).update();
      jdbc.sql("""
              insert into command_receipt values (?, ?, null, ?, 'TEST_UPDATE', ?, 'BUSINESS', ?, 0,
                ?, 'SUCCEEDED', 'BUSINESS', ?, 1, current_timestamp)
              """).params(UUID.randomUUID(), tenant, actor, UUID.randomUUID(), tenant,
          "0".repeat(64), tenant).update();
      jdbc.sql("""
              insert into audit_event values (?, ?, null, 1, current_timestamp, current_timestamp,
                'USER', ?, 'ORGANIZATION', 0, 'BROWSER_CONTEXT_SELECTED', 'BUSINESS', ?,
                'SUCCESS', ?, 'BROWSER', 1)
              """).params(source, tenant, actor, tenant, UUID.randomUUID()).update();
      var flyway = Flyway.configure().dataSource(dataSource).load();
      assertEquals(30,flyway.migrate().migrationsExecuted);
      assertEquals(1, jdbc.sql("select count(*) from command_receipt").query(Integer.class).single());
      assertEquals(source, jdbc.sql("select id from audit_event").query(UUID.class).single());
      assertEquals(0, jdbc.sql("select count(*) from outbox_event").query(Integer.class).single());
      flyway.validate();
    } finally {
      database.shutdown();
    }
  }

  @Test
  void backfillsExistingNamesToVariantSubjectsAndKeepsProductsWithoutVariants() throws Exception {
    var database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
    try (var connection = database.getConnection()) {
      var dataSource = new SingleConnectionDataSource(connection, true);
      Flyway.configure().dataSource(dataSource).target("12").load().migrate();
      var jdbc = JdbcClient.create(dataSource);
      var tenant = UUID.randomUUID();
      var category = UUID.randomUUID();
      var unit = UUID.randomUUID();
      var parent = UUID.randomUUID();
      var root = UUID.randomUUID();
      var firstVariant = UUID.randomUUID();
      var secondVariant = UUID.randomUUID();
      jdbc.sql("insert into business values (?, 'Search migration tenant')").param(tenant).update();
      jdbc.sql("""
          insert into catalog_category (id,tenant_id,name,active,version,created_at,updated_at)
          values (?,?,'Search category',true,0,current_timestamp,current_timestamp)
          """).params(category, tenant).update();
      jdbc.sql("""
          insert into catalog_unit
            (id,tenant_id,code,dimension,quantity_precision,fractional_allowed,active,version,created_at,updated_at)
          values (?,?,'EA','COUNT',0,false,true,0,current_timestamp,current_timestamp)
          """).params(unit, tenant).update();
      jdbc.sql("""
          insert into catalog_product
            (id,tenant_id,sku,normalized_sku,name_en,name_ur,description,category_id,status,product_type,version,
             created_at,updated_at)
          values (?,?,'PARENT','PARENT',' Café  Beans ','اوزار\u200cنام','',?,'DRAFT','STOCKED_GOOD',7,
                  current_timestamp,current_timestamp),
                 (?,?,'ROOT','ROOT','Root only',null,'',?,'DRAFT','NON_STOCK_SERVICE',3,
                  current_timestamp,current_timestamp)
          """).params(parent, tenant, category, root, tenant, category).update();
      jdbc.sql("""
          insert into catalog_variant
            (id,tenant_id,product_id,sku,normalized_sku,attributes,attribute_signature,base_unit_id,status,version,created_at)
          values (?,?,?,'CHILD-1','CHILD-1','{}',?,?,'DRAFT',0,current_timestamp),
                 (?,?,?,'CHILD-2','CHILD-2','{}',?,?,'DRAFT',0,current_timestamp)
          """).params(firstVariant, tenant, parent, "0".repeat(64), unit,
          secondVariant, tenant, parent, "1".repeat(64), unit).update();

      var latest = Flyway.configure().dataSource(dataSource).load();
      assertEquals(24,latest.migrate().migrationsExecuted);
      var terms = jdbc.sql("""
          select subject_kind, subject_id, product_id, variant_id, locale, display_text, normalized_text, source_revision
          from catalog_search_term order by subject_kind, subject_id, locale
          """).query((rs, row) -> new SearchTermRow(rs.getString("subject_kind"), rs.getObject("subject_id", UUID.class),
          rs.getObject("product_id", UUID.class), rs.getObject("variant_id", UUID.class), rs.getString("locale"),
          rs.getString("display_text"), rs.getString("normalized_text"), rs.getLong("source_revision"))).list();

      assertEquals(5, terms.size());
      assertEquals(0, jdbc.sql("select count(*) from catalog_search_term where product_id = ? and subject_kind = 'PRODUCT'")
          .param(parent).query(Integer.class).single());
      assertEquals(4, jdbc.sql("select count(*) from catalog_search_term where product_id = ? and subject_kind = 'VARIANT'")
          .param(parent).query(Integer.class).single());
      assertEquals(1, jdbc.sql("select count(*) from catalog_search_term where product_id = ? and subject_kind = 'PRODUCT'")
          .param(root).query(Integer.class).single());
      var english = terms.stream().filter(term -> term.variantId() != null && term.locale().equals("en")).findFirst().orElseThrow();
      assertEquals(" Café  Beans ", english.displayText());
      assertEquals("café beans", english.normalizedText());
      assertEquals(7, english.sourceRevision());
      assertEquals(1, terms.stream().filter(term -> term.subjectKind().equals("PRODUCT") && term.subjectId().equals(root)
          && term.variantId() == null && term.locale().equals("en")).count());
      assertEquals(0, jdbc.sql("select count(*) from catalog_change").query(Integer.class).single());
      assertEquals(0, jdbc.sql("select count(*) from audit_event").query(Integer.class).single());
      assertEquals(0, jdbc.sql("select count(*) from outbox_event").query(Integer.class).single());

      assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql("""
          insert into catalog_search_term
            (tenant_id,product_id,variant_id,subject_kind,subject_id,locale,kind,display_text,normalized_text,
             normalization_version,source_revision)
          values (?,? ,?,'VARIANT',?,'en','NAME','Invalid owner','invalid',1,7)
          """).params(tenant, root, firstVariant, firstVariant).update());
      assertEquals("52", latest.info().current().getVersion().toString());
      latest.validate();
    } finally {
      database.shutdown();
    }
  }

  @Test
  void failsBackfillInsteadOfServingAPartialProjectionForInvalidStoredNames() throws Exception {
    var database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
    try (var connection = database.getConnection()) {
      var dataSource = new SingleConnectionDataSource(connection, true);
      Flyway.configure().dataSource(dataSource).target("12").load().migrate();
      var jdbc = JdbcClient.create(dataSource);
      var tenant = UUID.randomUUID();
      var category = UUID.randomUUID();
      jdbc.sql("insert into business values (?, 'Invalid search source')").param(tenant).update();
      jdbc.sql("""
          insert into catalog_category (id,tenant_id,name,active,version,created_at,updated_at)
          values (?,?,'Search category',true,0,current_timestamp,current_timestamp)
          """).params(category, tenant).update();
      jdbc.sql("""
          insert into catalog_product
            (id,tenant_id,sku,normalized_sku,name_en,name_ur,description,category_id,status,product_type,version,
             created_at,updated_at)
          values (?,?,'BROKEN','BROKEN','','Valid Urdu name','',?,'DRAFT','STOCKED_GOOD',1,
                  current_timestamp,current_timestamp)
          """).params(UUID.randomUUID(), tenant, category).update();

      var latest = Flyway.configure().dataSource(dataSource).load();
      assertThrows(FlywayException.class, latest::migrate);
      assertEquals(0, jdbc.sql("select count(*) from catalog_search_term").query(Integer.class).single());
      assertEquals(0, jdbc.sql("select count(*) from catalog_change").query(Integer.class).single());
      assertEquals(0, jdbc.sql("select count(*) from audit_event").query(Integer.class).single());
      assertEquals(0, jdbc.sql("select count(*) from outbox_event").query(Integer.class).single());
    } finally {
      database.shutdown();
    }
  }

  @Test
  void refusesToAutomaticallyBaselineAnUnmanagedSchema() {
    var database = new EmbeddedDatabaseBuilder().generateUniqueName(true)
        .setType(EmbeddedDatabaseType.H2).build();
    try {
      var jdbc = JdbcClient.create(database);
      jdbc.sql("create table existing_data (id integer primary key)").update();
      jdbc.sql("insert into existing_data values (1)").update();

      assertThrows(FlywayException.class,
          () -> Flyway.configure().dataSource(database).load().migrate());
      assertEquals(1, jdbc.sql("select count(*) from existing_data").query(Integer.class).single());
    } finally {
      database.shutdown();
    }
  }

  @Test
  void extendsExistingProductSkuReservationsWithoutChangingTheirOwnership() throws Exception {
    var database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
    try (var connection = database.getConnection()) {
      var dataSource = new SingleConnectionDataSource(connection, true);
      Flyway.configure().dataSource(dataSource).target("8").load().migrate();
      var jdbc = JdbcClient.create(dataSource);
      var tenant = UUID.randomUUID(); var category = UUID.randomUUID(); var product = UUID.randomUUID();
      jdbc.sql("insert into business values (?, 'Existing catalog')").param(tenant).update();
      jdbc.sql("""
          insert into catalog_category (id,tenant_id,name,active,version,created_at,updated_at)
          values (?,?,'Legacy category',true,0,current_timestamp,current_timestamp)
          """).params(category, tenant).update();
      jdbc.sql("""
          insert into catalog_product
            (id,tenant_id,sku,normalized_sku,name_en,description,category_id,status,product_type,version,created_at,updated_at)
          values (?,?,'Legacy','LEGACY','Legacy product','',?,'DRAFT','STOCKED_GOOD',0,current_timestamp,current_timestamp)
          """).params(product, tenant, category).update();
      jdbc.sql("insert into catalog_sku_identity values (?,'LEGACY',?)").params(tenant, product).update();
      var before = jdbc.sql("select * from catalog_product where id = ?").param(product).query().singleRow();
      var latest = Flyway.configure().dataSource(dataSource).load();
      assertEquals(27,latest.migrate().migrationsExecuted);
      assertEquals("52", latest.info().current().getVersion().toString());
      assertEquals(before, jdbc.sql("select * from catalog_product where id = ?").param(product).query().singleRow());
      var reservation = jdbc.sql("select product_id, variant_id from catalog_sku_identity where tenant_id = ?")
          .param(tenant).query().singleRow();
      assertEquals(product, reservation.get("PRODUCT_ID")); assertNull(reservation.get("VARIANT_ID"));
      assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql(
          "update catalog_sku_identity set product_id = null where tenant_id = ?").param(tenant).update());
      assertEquals(0,latest.migrate().migrationsExecuted);
      latest.validate();
    } finally {
      database.shutdown();
    }
  }

  @Test
  void unitMappingUpgradePreservesExistingVariantIdentityWithoutInferringMappings() throws Exception {
    var database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
    try (var connection = database.getConnection()) {
      var dataSource = new SingleConnectionDataSource(connection, true);
      Flyway.configure().dataSource(dataSource).target("10").load().migrate();
      var jdbc = JdbcClient.create(dataSource);
      var tenant = UUID.randomUUID(); var category = UUID.randomUUID(); var product = UUID.randomUUID();
      var unit = UUID.randomUUID(); var variant = UUID.randomUUID();
      jdbc.sql("insert into business values (?, 'Existing variants')").param(tenant).update();
      jdbc.sql("""
          insert into catalog_category (id,tenant_id,name,active,version,created_at,updated_at)
          values (?,?,'Existing category',true,0,current_timestamp,current_timestamp)
          """).params(category, tenant).update();
      jdbc.sql("""
          insert into catalog_product
            (id,tenant_id,sku,normalized_sku,name_en,description,category_id,status,product_type,version,created_at,updated_at)
          values (?,?,'PARENT','PARENT','Existing product','',?,'DRAFT','STOCKED_GOOD',1,current_timestamp,current_timestamp)
          """).params(product, tenant, category).update();
      jdbc.sql("""
          insert into catalog_unit
            (id,tenant_id,code,dimension,quantity_precision,fractional_allowed,active,version,created_at,updated_at)
          values (?,?,'EA','COUNT',0,false,true,0,current_timestamp,current_timestamp)
          """).params(unit, tenant).update();
      jdbc.sql("""
          insert into catalog_variant
            (id,tenant_id,product_id,sku,normalized_sku,attributes,attribute_signature,base_unit_id,status,version,created_at)
          values (?,?,?,'CHILD','CHILD','{}',?,?,'DRAFT',0,current_timestamp)
          """).params(variant, tenant, product, "0".repeat(64), unit).update();
      jdbc.sql("insert into catalog_sku_identity (tenant_id,normalized_sku,variant_id) values (?,'CHILD',?)")
          .params(tenant, variant).update();
      var before = jdbc.sql("select * from catalog_variant").query().singleRow();
      var latest = Flyway.configure().dataSource(dataSource).load();
      assertEquals(26,latest.migrate().migrationsExecuted);
      assertEquals("52", latest.info().current().getVersion().toString());
      assertEquals(before, jdbc.sql("select * from catalog_variant").query().singleRow());
      assertEquals(0, jdbc.sql("select count(*) from catalog_variant_unit").query(Integer.class).single());
      assertEquals(variant, jdbc.sql("select variant_id from catalog_sku_identity").query(UUID.class).single());
      assertEquals(0,latest.migrate().migrationsExecuted); latest.validate();
    } finally {
      database.shutdown();
    }
  }

  @Test
  void trackingUpgradePreservesExistingMappingsWithoutInventingPolicyAndConstrainsNewRows() throws Exception {
    var database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
    try (var connection = database.getConnection()) {
      var dataSource = new SingleConnectionDataSource(connection, true);
      Flyway.configure().dataSource(dataSource).target("11").load().migrate();
      var jdbc = JdbcClient.create(dataSource);
      var tenant = UUID.randomUUID(); var category = UUID.randomUUID(); var product = UUID.randomUUID();
      var unit = UUID.randomUUID(); var variant = UUID.randomUUID(); var mapping = UUID.randomUUID();
      jdbc.sql("insert into business values (?, 'Existing mapped variants')").param(tenant).update();
      jdbc.sql("""
          insert into catalog_category (id,tenant_id,name,active,version,created_at,updated_at)
          values (?,?,'Existing category',true,0,current_timestamp,current_timestamp)
          """).params(category, tenant).update();
      jdbc.sql("""
          insert into catalog_product
            (id,tenant_id,sku,normalized_sku,name_en,description,category_id,status,product_type,version,created_at,updated_at)
          values (?,?,'PARENT','PARENT','Existing product','',?,'DRAFT','STOCKED_GOOD',2,current_timestamp,current_timestamp)
          """).params(product, tenant, category).update();
      jdbc.sql("""
          insert into catalog_unit
            (id,tenant_id,code,dimension,quantity_precision,fractional_allowed,active,version,created_at,updated_at)
          values (?,?,'EA','COUNT',0,false,true,0,current_timestamp,current_timestamp)
          """).params(unit, tenant).update();
      jdbc.sql("""
          insert into catalog_variant
            (id,tenant_id,product_id,sku,normalized_sku,attributes,attribute_signature,base_unit_id,status,version,created_at)
          values (?,?,?,'CHILD','CHILD','{}',?,?,'DRAFT',0,current_timestamp)
          """).params(variant, tenant, product, "0".repeat(64), unit).update();
      jdbc.sql("""
          insert into catalog_variant_unit
            (id,tenant_id,variant_id,unit_id,base_factor,sale_allowed,purchase_allowed,whole_pack_only,
             historical_used,version,created_at,updated_at)
          values (?,?,?,?,1,true,true,true,true,3,current_timestamp,current_timestamp)
          """).params(mapping, tenant, variant, unit).update();
      var originalMapping = jdbc.sql("select * from catalog_variant_unit").query().singleRow();
      var originalProduct = jdbc.sql("select * from catalog_product").query().singleRow();
      var latest = Flyway.configure().dataSource(dataSource).load();
      assertEquals(25,latest.migrate().migrationsExecuted);
      assertEquals("52", latest.info().current().getVersion().toString());
      assertEquals(originalMapping, jdbc.sql("select * from catalog_variant_unit").query().singleRow());
      assertEquals(originalProduct, jdbc.sql("select * from catalog_product").query().singleRow());
      assertEquals(0, jdbc.sql("select count(*) from catalog_tracking_policy").query(Integer.class).single());
      var policy = UUID.randomUUID();
      jdbc.sql("""
          insert into catalog_tracking_policy
            (id,tenant_id,variant_id,base_kind,tracking_mode,expiry_required,shelf_life_days,
             minimum_remaining_days,near_expiry_days,variable_weight,version,created_at,updated_at)
          values (?,?,?,'PIECE','LOT',true,365,1,30,false,0,current_timestamp,current_timestamp)
          """).params(policy, tenant, variant).update();
      assertEquals(false, jdbc.sql("select historical_used from catalog_tracking_policy").query(Boolean.class).single());
      for (var assignment : new String[] {"shelf_life_days = 0", "minimum_remaining_days = -1", "near_expiry_days = -1",
          "version = -1", "tracking_mode = 'NONE'", "base_kind = 'UNKNOWN'", "tracking_mode = 'UNKNOWN'",
          "variable_weight = true", "tracking_mode = 'SERIAL', base_kind = 'PACK'"}) {
        assertThrows(DataIntegrityViolationException.class,
            () -> jdbc.sql("update catalog_tracking_policy set " + assignment + " where id = ?").param(policy).update());
      }
      assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql("""
          insert into catalog_tracking_policy
            (id,tenant_id,variant_id,base_kind,tracking_mode,expiry_required,minimum_remaining_days,
             near_expiry_days,variable_weight,version,created_at,updated_at)
          values (?,?,?,'PIECE','NONE',false,0,30,false,0,current_timestamp,current_timestamp)
          """).params(UUID.randomUUID(), tenant, variant).update());
      var foreign = UUID.randomUUID();
      jdbc.sql("insert into business values (?, 'Foreign tenant')").param(foreign).update();
      assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql(
          "update catalog_tracking_policy set tenant_id = ? where id = ?").params(foreign, policy).update());
      assertEquals(0,latest.migrate().migrationsExecuted); latest.validate();
    } finally {
      database.shutdown();
    }
  }

  @Test
  void rejectsCrossBusinessSessionBranchesAndBranchWithoutBusiness() {
    var database = new EmbeddedDatabaseBuilder().generateUniqueName(true)
        .setType(EmbeddedDatabaseType.H2).build();
    try {
      Flyway.configure().dataSource(database).load().migrate();
      var jdbc = JdbcClient.create(database);
      var user = UUID.randomUUID();
      var business = UUID.randomUUID();
      var otherBusiness = UUID.randomUUID();
      var branch = UUID.randomUUID();
      jdbc.sql("insert into app_user values (?, 'test@example.test', 'Test', 'unused', true)")
          .param(user).update();
      jdbc.sql("insert into business values (?, 'A'), (?, 'B')").params(business, otherBusiness).update();
      jdbc.sql("insert into branch values (?, ?, 'Branch')").params(branch, business).update();
      jdbc.sql("""
              insert into browser_session
                (session_id_digest, user_id, csrf_token_digest, created_at, idle_expires_at,
                 absolute_expires_at, business_id, active_branch_id)
              values ('test-digest', ?, 'test-csrf', current_timestamp, current_timestamp,
                      current_timestamp, ?, ?)
              """)
          .params(user, business, branch).update();

      assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql(
              "update browser_session set business_id = ? where session_id_digest = 'test-digest'")
          .param(otherBusiness).update());
      assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql(
          "update browser_session set business_id = null where session_id_digest = 'test-digest'").update());
    } finally {
      database.shutdown();
    }
  }

  private record SearchTermRow(String subjectKind, UUID subjectId, UUID productId, UUID variantId, String locale,
      String displayText, String normalizedText, long sourceRevision) {}
}
