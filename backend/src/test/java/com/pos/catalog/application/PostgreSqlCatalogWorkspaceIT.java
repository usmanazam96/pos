package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.PosApplication;
import com.pos.access.application.BrowserActor;
import com.pos.catalog.application.CatalogModels.BrandInput;
import com.pos.catalog.application.CatalogModels.CategoryInput;
import com.pos.catalog.application.CatalogModels.Dimension;
import com.pos.catalog.application.CatalogModels.Kind;
import com.pos.catalog.application.CatalogModels.ManufacturerInput;
import com.pos.catalog.application.CatalogModels.MutationResult;
import com.pos.catalog.application.CatalogModels.ProductInput;
import com.pos.catalog.application.CatalogModels.ProductMetadata;
import com.pos.catalog.application.CatalogModels.UnitInput;
import com.pos.catalog.application.CatalogModels.VariantInput;
import com.pos.catalog.application.CatalogModels.VariantTrackingInput;
import com.pos.catalog.application.CatalogModels.VariantUnitInput;
import com.pos.catalog.domain.TrackingPolicy.BaseKind;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.catalog.domain.TrackingPolicy.TrackingMode;
import com.pos.platform.idempotency.LocalCommandExecutor.CommandStorageUnavailableException;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(classes = PosApplication.class)
@Testcontainers
class PostgreSqlCatalogWorkspaceIT {

  private static final List<String> PERMISSIONS = List.of(
      "catalog.read", "catalog.manage", "catalog.units.manage", "catalog.history.read");

  @Container
  private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6");

  @DynamicPropertySource
  static void databaseProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("spring.datasource.hikari.connection-init-sql", () -> "set statement_timeout = '10s'");
  }

  @Autowired
  private JdbcClient jdbc;

  @Autowired
  private CatalogService catalog;

  private Identity identity;

  @BeforeEach
  void createIdentity() {
    identity = newIdentity();
  }

  @Test
  void unitNameAndStatusRaceOnOneReviewedRevisionWithoutChangingSemantics() throws Exception {
    var unit = asActor(identity.actor(), () -> catalog.createUnit(UUID.randomUUID(), new UnitInput("EA-NAME", Dimension.COUNT, 0, false)));
    var results = race(
        () -> catalog.updateUnitName(unit.id(), 0, UUID.randomUUID(), new CatalogModels.UnitNameInput("Single piece", "Spelling")),
        () -> catalog.setMasterStatus(Kind.UNIT, unit.id(), 0, UUID.randomUUID(), new CatalogModels.MasterStatusInput(false, "Pause")));
    singleSuccess(results, "VERSION_CONFLICT", 412);
    var current = asActor(identity.actor(), () -> catalog.master(Kind.UNIT, unit.id()));
    assertEquals(1, current.version()); assertEquals("EA-NAME", current.code()); assertEquals(Dimension.COUNT, current.dimension());
    assertEquals(0, current.precision()); assertEquals(false, current.fractionalAllowed());
    assertEquals(current.active() ? "Single piece" : "EA-NAME", current.names().get("en"));
    assertCatalogEvidence(2);
  }

  @Test
  void duplicateUnitNameCommandsReserveOneResultAndKeepTenantSearchLiteral() throws Exception {
    var unit = asActor(identity.actor(), () -> catalog.createUnit(UUID.randomUUID(), new UnitInput("EA-NAME", Dimension.COUNT, 0, false)));
    var command = UUID.randomUUID(); var input = new CatalogModels.UnitNameInput("Piece %_!", "Readable name");
    var results = race(() -> catalog.updateUnitName(unit.id(), 0, command, input), () -> catalog.updateUnitName(unit.id(), 0, command, input));
    assertTrue(results.stream().allMatch(result -> result.failure() == null && result.result().version() == 1));
    assertCatalogEvidence(2);
    assertEquals(unit.id(), asActor(identity.actor(), () -> catalog.masters(Kind.UNIT, "%_!", null, null, 50, null)).items().getFirst().id());
    var foreign = newIdentity();
    assertTrue(asActor(foreign.actor(), () -> catalog.masters(Kind.UNIT, "%_!", null, null, 50, null)).items().isEmpty());
    assertThrows(CatalogException.class, () -> asActor(foreign.actor(), () -> catalog.updateUnitName(unit.id(), 0, UUID.randomUUID(), input)));
    assertSqlState("23514", () -> jdbc.sql("update catalog_unit set display_name = ' ' where tenant_id = ? and id = ?")
        .params(identity.tenant(), unit.id()).update());
  }

  @Test
  void concurrentMasterStatusCommandsKeepOneReviewedRevision() throws Exception {
    var category = createCategory(identity, "Status race");
    var results = race(
        () -> catalog.setMasterStatus(Kind.CATEGORY, category.id(), 0, UUID.randomUUID(), new CatalogModels.MasterStatusInput(false, "Pause A")),
        () -> catalog.setMasterStatus(Kind.CATEGORY, category.id(), 0, UUID.randomUUID(), new CatalogModels.MasterStatusInput(false, "Pause B")));
    var result = singleSuccess(results, "VERSION_CONFLICT", 412);
    assertEquals(category.id(), result.id());
    var current = asActor(identity.actor(), () -> catalog.master(Kind.CATEGORY, category.id()));
    assertEquals(1, current.version()); assertEquals(false, current.active());
    assertCatalogEvidence(2);
  }

  @Test
  void exactUnitConversionUsesPersistedMappingsWithoutPostingAndRejectsForeignScope() {
    var fixture = mappingFixture(); var product = fixture.get(0); var variant = fixture.get(1); var pack = fixture.get(2);
    var carton = asActor(identity.actor(), () -> catalog.createUnit(UUID.randomUUID(), new UnitInput("CARTON", Dimension.COUNT, 0, false))).id();
    asActor(identity.actor(), () -> catalog.setVariantUnit(variant, pack, 1, UUID.randomUUID(), new VariantUnitInput("6", true, true, true, "Pack")));
    asActor(identity.actor(), () -> catalog.setVariantUnit(variant, carton, 2, UUID.randomUUID(), new VariantUnitInput("72", true, true, true, "Carton")));
    var result = asActor(identity.actor(), () -> catalog.previewUnitConversion(variant, carton, pack, "2"));
    assertEquals("24", result.convertedQuantity()); assertEquals("144", result.baseQuantity());
    assertEquals(3, result.version()); assertEquals(product, result.productId()); assertCatalogEvidence(8);
    var foreign = newIdentity();
    var failure = assertThrows(CatalogException.class, () -> asActor(foreign.actor(), () -> catalog.previewUnitConversion(variant, carton, pack, "2")));
    assertEquals("NOT_FOUND", failure.code()); assertCatalogEvidence(8);
  }

  @Test
  void partNumberIndexUpgradePreservesExistingDetailsVersionsAndEvidence() {
    var name="part_upgrade_"+UUID.randomUUID().toString().replace("-","");
    jdbc.sql("create database "+name).update();
    var dataSource=new DriverManagerDataSource("jdbc:postgresql://"+POSTGRES.getHost()+":"+POSTGRES.getMappedPort(5432)+"/"+name,POSTGRES.getUsername(),POSTGRES.getPassword());
    Flyway.configure().dataSource(dataSource).locations("classpath:db/migration","classpath:db/vendor/postgresql").target("22").load().migrate();
    var isolated=JdbcClient.create(dataSource);var owner=newIdentity(isolated);
    var category=UUID.randomUUID();var product=UUID.randomUUID();var variant=UUID.randomUUID();var unit=UUID.randomUUID();
    isolated.sql("insert into catalog_category values (?,?,'Existing',null,true,0,current_timestamp,current_timestamp)").params(category,owner.tenant()).update();
    isolated.sql("insert into catalog_unit (id,tenant_id,code,dimension,quantity_precision,fractional_allowed,active,version,created_at,updated_at) values (?,?,'EA','COUNT',0,false,true,0,current_timestamp,current_timestamp)").params(unit,owner.tenant()).update();
    isolated.sql("""
        insert into catalog_product (id,tenant_id,sku,normalized_sku,name_en,description,category_id,status,product_type,version,created_at,updated_at)
        values (?,?,'EXISTING','EXISTING','Existing','',?,'DRAFT','STOCKED_GOOD',14,current_timestamp,current_timestamp)
        """).params(product,owner.tenant(),category).update();
    isolated.sql("""
        insert into catalog_variant (id,tenant_id,product_id,sku,normalized_sku,attributes,attribute_signature,base_unit_id,status,version,created_at)
        values (?,?,?,'EXISTING-V','EXISTING-V','{}',?,?,'DRAFT',0,current_timestamp)
        """).params(variant,owner.tenant(),product,"0".repeat(64),unit).update();
    isolated.sql("insert into catalog_variant_descriptive_details values (?,?,'00012-aB%_!','پاکستان','Keep dry',current_timestamp,current_timestamp)").params(owner.tenant(),variant).update();
    var details=isolated.sql("select * from catalog_variant_descriptive_details").query().singleRow();
    var parent=isolated.sql("select * from catalog_product").query().singleRow();
    var latest=Flyway.configure().dataSource(dataSource).locations("classpath:db/migration","classpath:db/vendor/postgresql").load();
    assertEquals(31,latest.migrate().migrationsExecuted);assertEquals("53",latest.info().current().getVersion().toString());
    assertEquals(1, isolated.sql("select count(*) from catalog_unit where id = ? and display_name is null").param(unit).query(Integer.class).single());
    assertEquals(details,isolated.sql("select * from catalog_variant_descriptive_details").query().singleRow());
    assertEquals(parent,isolated.sql("select * from catalog_product").query().singleRow());
    for(var table:List.of("catalog_change","audit_event","outbox_event","command_receipt")) assertEquals(0,isolated.sql("select count(*) from "+table).query(Integer.class).single());
    assertEquals(0,latest.migrate().migrationsExecuted);latest.validate();
  }

  @Test
  void packHierarchyAndFactorChangesSerializeAndConcurrentReplayCommitsOneGraph() throws Exception {
    var ids=mappingFixture(); var product=ids.get(0); var variant=ids.get(1); var pack=ids.get(2);
    var base=asActor(identity.actor(),()->catalog.variant(variant)).baseUnitId();
    var carton=asActor(identity.actor(),()->catalog.createUnit(UUID.randomUUID(),new UnitInput("CARTON",Dimension.COUNT,0,false))).id();
    asActor(identity.actor(),()->catalog.setVariantUnit(variant,pack,1,UUID.randomUUID(),new VariantUnitInput("6",true,true,true,"Pack")));
    asActor(identity.actor(),()->catalog.setVariantUnit(variant,carton,2,UUID.randomUUID(),new VariantUnitInput("72",true,true,true,"Carton")));
    var input=new CatalogModels.PackHierarchyInput(List.of(new CatalogModels.PackEdge(carton,pack,"12"),new CatalogModels.PackEdge(pack,base,"6")),"Packaging");
    singleSuccess(race(()->catalog.setPackHierarchy(variant,3,UUID.randomUUID(),input),
        ()->catalog.setVariantUnit(variant,pack,3,UUID.randomUUID(),new VariantUnitInput("5",true,true,true,"Competing factor"))),"VERSION_CONFLICT",412);
    asActor(identity.actor(),()->catalog.setVariantUnit(variant,pack,4,UUID.randomUUID(),new VariantUnitInput("6",true,true,true,"Reviewed factor")));
    var key=UUID.randomUUID();
    var replay=race(()->catalog.setPackHierarchy(variant,5,key,input),()->catalog.setPackHierarchy(variant,5,key,input));
    assertTrue(replay.stream().allMatch(attempt->attempt.failure()==null&&attempt.result().version()==6));
    assertEquals(replay.getFirst().result(),replay.getLast().result());
    assertThrows(com.pos.catalog.domain.CatalogValidationException.class,()->asActor(identity.actor(),()->catalog.setVariantUnit(variant,pack,6,UUID.randomUUID(),new VariantUnitInput("5",true,true,true,"Cannot break saved graph"))));
    assertEquals(6,asActor(identity.actor(),()->catalog.product(product)).version());
    assertEquals(2,asActor(identity.actor(),()->catalog.packHierarchy(variant)).edges().size());
    assertCatalogEvidence(11);
    var other=newIdentity();
    assertSqlState("23503",()->jdbc.sql("insert into catalog_variant_pack_edge values (?,?,0,?,?,6)").params(other.tenant(),variant,pack,base).update());
  }

  @Test
  void descriptiveDetailsCompeteWithUnitWritesAndReplayOneRevisionAcrossConcurrentDelivery() throws Exception {
    var ids = mappingFixture(); var product = ids.get(0); var variant = ids.get(1);
    var input = new CatalogModels.VariantDetailsInput("001-aB", "Pakistan", "Keep dry\nAvoid sunlight", "Supplier information");
    var results = race(() -> catalog.setVariantDetails(variant, 1, UUID.randomUUID(), input),
        () -> catalog.setVariantUnit(variant, ids.get(2), 1, UUID.randomUUID(), new VariantUnitInput("6", true, true, true, "Pack mapping")));
    singleSuccess(results, "VERSION_CONFLICT", 412);
    var version = asActor(identity.actor(), () -> catalog.product(product)).version();
    assertEquals(2, version);
    var key = UUID.randomUUID();
    var replay = race(() -> catalog.setVariantDetails(variant, version, key, input),
        () -> catalog.setVariantDetails(variant, version, key, input));
    assertEquals(replay.getFirst().result(), replay.getLast().result());
    assertTrue(replay.stream().allMatch(attempt -> attempt.failure() == null && attempt.result().version() == 3));
    var current = asActor(identity.actor(), () -> catalog.variantDetails(variant));
    assertEquals(new CatalogModels.VariantDetails("001-aB", "Pakistan", "Keep dry\nAvoid sunlight"), current.details());
    assertEquals(3, current.version()); assertCatalogEvidence(7);
    var other = newIdentity();
    assertSqlState("23503", () -> jdbc.sql("""
        insert into catalog_variant_descriptive_details values (?,?,'Part','','',current_timestamp,current_timestamp)
        """).params(other.tenant(), variant).update());
    assertEquals(1, count("select count(*) from catalog_variant_descriptive_details where tenant_id = ?", identity.tenant()));
  }

  @Test
  void masterNamesCompeteWithStatusAndSameKeyDeliveryPreservesOneCommittedRevision() throws Exception {
    var manufacturer = asActor(identity.actor(), () -> catalog.createManufacturer(UUID.randomUUID(), new ManufacturerInput("NAMES", "Legal", "Original", true)));
    var brand = asActor(identity.actor(), () -> catalog.createBrand(UUID.randomUUID(), new BrandInput("Original brand", manufacturer.id())));
    for (var entry : Map.of(Kind.MANUFACTURER, manufacturer.id(), Kind.BRAND, brand.id()).entrySet()) {
      var kind = entry.getKey(); var id = entry.getValue();
      Supplier<MutationResult> rename = () -> kind == Kind.MANUFACTURER
          ? catalog.updateManufacturerNames(id, 0, UUID.randomUUID(), new CatalogModels.ManufacturerNamesInput("Correct legal", "Correct display", "Rename"))
          : catalog.updateBrandName(id, 0, UUID.randomUUID(), new CatalogModels.BrandNameInput("Correct brand", "Rename"));
      var results = race(rename, () -> catalog.setMasterStatus(kind, id, 0, UUID.randomUUID(), new CatalogModels.MasterStatusInput(false, "Pause")));
      singleSuccess(results, "VERSION_CONFLICT", 412);
      var current = asActor(identity.actor(), () -> catalog.master(kind, id));
      assertEquals(1, current.version());
      assertEquals(current.active() ? (kind == Kind.MANUFACTURER ? "Correct display" : "Correct brand")
          : (kind == Kind.MANUFACTURER ? "Original" : "Original brand"), current.names().get(kind == Kind.MANUFACTURER ? "display" : "en"));
      var key = UUID.randomUUID();
      Supplier<MutationResult> sameKey = () -> kind == Kind.MANUFACTURER
          ? catalog.updateManufacturerNames(id, 1, key, new CatalogModels.ManufacturerNamesInput("Final legal", "Final display", "Final"))
          : catalog.updateBrandName(id, 1, key, new CatalogModels.BrandNameInput("Final brand", "Final"));
      var replay = race(sameKey, sameKey);
      assertEquals(replay.getFirst().result(), replay.getLast().result());
      assertTrue(replay.stream().allMatch(result -> result.failure() == null && result.result().version() == 2));
    }
    assertCatalogEvidence(6);
    assertEquals(manufacturer.id(), asActor(identity.actor(), () -> catalog.master(Kind.BRAND, brand.id())).manufacturerId());
  }

  @Test
  void competingAliasReplacementsCommitOneCompleteListAndOneParentRevision() throws Exception {
    var category = createCategory(identity, "Alias race");
    var product = asActor(identity.actor(), () -> catalog.createProduct(UUID.randomUUID(), productInput("ALIAS-RACE", category.id())));
    var first = new CatalogModels.SearchAliasesInput(List.of(new CatalogModels.SearchAlias("en", "First"),
        new CatalogModels.SearchAlias("ur-Latn", "Pehla")), "First list");
    var second = new CatalogModels.SearchAliasesInput(List.of(new CatalogModels.SearchAlias("en", "Second")), "Second list");
    var results = race(
        () -> catalog.setProductSearchAliases(product.id(), 0, UUID.randomUUID(), first),
        () -> catalog.setProductSearchAliases(product.id(), 0, UUID.randomUUID(), second));
    singleSuccess(results, "VERSION_CONFLICT", 412);
    var current = asActor(identity.actor(), () -> catalog.productSearchAliases(product.id()));
    assertEquals(1, current.version());
    assertTrue(current.items().equals(first.items()) || current.items().equals(second.items()));
    assertCatalogEvidence(3);
  }

  @Test
  void competingEquivalentBarcodeAssignmentsReserveOneCanonicalIdentity() throws Exception {
    for (String permission : List.of("barcode.read", "barcode.manage")) {
      jdbc.sql("insert into access_role_permission select id, ? from access_role where business_id = ?")
          .params(permission, identity.tenant()).update();
    }
    var ids = mappingFixture();
    var first = asActor(identity.actor(), () -> catalog.variant(ids.get(1)));
    var category = createCategory(identity, "Second product");
    var product = asActor(identity.actor(), () -> catalog.createProduct(UUID.randomUUID(), productInput("OTHER", category.id())));
    var second = asActor(identity.actor(), () -> catalog.createVariant(product.id(), 0, UUID.randomUUID(),
        new VariantInput("OTHER-CHILD", Map.of(), first.baseUnitId())));
    var results = race(
        () -> catalog.assignDraftBarcode(first.id(), 1, UUID.randomUUID(),
            new CatalogModels.DraftBarcodeInput(first.baseUnitId(), "036000291452", "UPC_A", "Label")),
        () -> catalog.assignDraftBarcode(second.id(), 1, UUID.randomUUID(),
            new CatalogModels.DraftBarcodeInput(first.baseUnitId(), "0036000291452", "EAN_13", "Same identity")));
    singleSuccess(results, "BARCODE_CONFLICT", 409);
    assertEquals(1, count("select count(*) from catalog_draft_barcode where tenant_id = ?", identity.tenant()));
    var lookup = new CatalogService.BarcodeValidationInput("0036000291452", "EAN_13");
    assertEquals("DRAFT", asActor(identity.actor(), () -> catalog.lookupDraftBarcode(lookup)).assignment().status());
    assertSqlState("23505", () -> jdbc.sql("""
        insert into catalog_draft_barcode
          (id,tenant_id,variant_id,unit_id,symbology,raw_value,canonical_gtin14,base_factor,reason,created_at)
        select ?,tenant_id,variant_id,unit_id,symbology,raw_value,canonical_gtin14,base_factor,reason,created_at
        from catalog_draft_barcode where tenant_id = ?
        """).params(UUID.randomUUID(), identity.tenant()).update());
    var reserved = jdbc.sql("select * from catalog_draft_barcode where tenant_id = ?").param(identity.tenant()).query().singleRow();
    var barcodeId = (UUID) reserved.get("id");
    var variantId = (UUID) reserved.get("variant_id");
    var retirement = race(
        () -> catalog.retireDraftBarcode(variantId, barcodeId, 2, UUID.randomUUID(), new CatalogModels.RetireDraftBarcodeInput("Correction A")),
        () -> catalog.retireDraftBarcode(variantId, barcodeId, 2, UUID.randomUUID(), new CatalogModels.RetireDraftBarcodeInput("Correction B")));
    singleSuccess(retirement, "VERSION_CONFLICT", 412);
    assertEquals("RETIRED", asActor(identity.actor(), () -> catalog.lookupDraftBarcode(lookup)).assignment().status());
    assertEquals(1, count("select count(*) from catalog_draft_barcode_retirement where tenant_id = ?", identity.tenant()));
    assertEquals(reserved, jdbc.sql("select * from catalog_draft_barcode where tenant_id = ?").param(identity.tenant()).query().singleRow());
    var foreign = newIdentity();
    assertSqlState("23503", () -> jdbc.sql("""
        insert into catalog_draft_barcode_retirement (tenant_id,barcode_id,actor_id,retired_at,reason)
        values (?,?,?,current_timestamp,'Foreign assignment')
        """).params(foreign.tenant(), barcodeId, foreign.user()).update());
  }

  @Test
  void installedCapabilitiesAuthorizeRealUnitWritesReadsAndHistory() {
    assertEquals(4, jdbc.sql("select count(*) from access_permission where code in (?, ?, ?, ?)")
        .params(PERMISSIONS.toArray()).query(Integer.class).single());
    var unit = asActor(identity.actor(), () -> catalog.createUnit(UUID.randomUUID(),
        new UnitInput("UNIT-" + UUID.randomUUID(), Dimension.COUNT, 0, false)));

    var detail = asActor(identity.actor(), () -> catalog.master(Kind.UNIT, unit.id()));
    assertEquals(unit.id(), detail.id());
    assertEquals(0, detail.version());
    var history = asActor(identity.actor(), () -> catalog.history(Kind.UNIT, unit.id(), 10, null));
    assertEquals(1, history.items().size());
    assertEquals(identity.user(), history.items().getFirst().actorRef().sourceId());
    assertCatalogEvidence(1);
  }

  @Test
  void concurrentDistinctKeysReserveOneNormalizedSku() throws Exception {
    var category = createCategory(identity, "Products");
    var suffix = UUID.randomUUID().toString();
    var firstKey = UUID.randomUUID();
    var secondKey = UUID.randomUUID();
    var results = race(
        () -> catalog.createProduct(firstKey, productInput("sku-" + suffix, category.id())),
        () -> catalog.createProduct(secondKey, productInput("  SKU-" + suffix + "  ", category.id())));

    var winner = singleSuccess(results, "SKU_CONFLICT", 409);
    assertEquals(1, count("select count(*) from catalog_product where tenant_id = ?", identity.tenant()));
    assertEquals(1, count("select count(*) from catalog_sku_identity where tenant_id = ?", identity.tenant()));
    assertEquals(("sku-" + suffix).toUpperCase(Locale.ROOT), jdbc.sql("""
            select normalized_sku from catalog_sku_identity where tenant_id = ? and product_id = ?
            """).params(identity.tenant(), winner.id()).query(String.class).single());
    assertEquals(1, count("""
            select count(*) from command_receipt
            where tenant_id = ? and operation = 'CATALOG_PRODUCT_CREATE' and command_key in (?, ?)
            """, identity.tenant(), firstKey, secondKey));
    assertCatalogEvidence(2);
  }

  @Test
  void concurrentMetadataAndVariantWritesKeepSearchTermsAtTheCommittedRevision() throws Exception {
    var category = createCategory(identity, "Searchable products");
    var product = asActor(identity.actor(), () -> catalog.createProduct(UUID.randomUUID(), productInput("SEARCH-PARENT", category.id())));
    var unit = asActor(identity.actor(), () -> catalog.createUnit(UUID.randomUUID(),
        new UnitInput("EA", Dimension.COUNT, 0, false)));
    var firstMetadata = new ProductMetadata(Map.of("en", "First label", "ur", "پہلا نام"), "", category.id(),
        null, null, "First reviewed label");
    var secondMetadata = new ProductMetadata(Map.of("en", "Second label", "ur", "دوسرا نام"), "", category.id(),
        null, null, "Second reviewed label");
    var metadataResults = race(
        () -> catalog.updateProduct(product.id(), 0, UUID.randomUUID(), firstMetadata),
        () -> catalog.updateProduct(product.id(), 0, UUID.randomUUID(), secondMetadata));
    singleSuccess(metadataResults, "VERSION_CONFLICT", 412);

    var reviewed = asActor(identity.actor(), () -> catalog.product(product.id()));
    assertEquals(1, reviewed.version());
    assertEquals(2, count("select count(*) from catalog_search_term where tenant_id = ? and product_id = ? and subject_kind = 'PRODUCT'",
        identity.tenant(), product.id()));
    assertEquals(2, count("""
        select count(*) from catalog_search_term where tenant_id = ? and product_id = ? and source_revision = 1
          and ((locale = 'en' and display_text = ?) or (locale = 'ur' and display_text = ?))
        """, identity.tenant(), product.id(), reviewed.names().get("en"), reviewed.names().get("ur")));
    assertEquals(0, count("select count(*) from catalog_search_term where tenant_id = ? and product_id = ? and display_text in (?, ?)",
        identity.tenant(), product.id(),
        reviewed.names().get("en").equals("First label") ? "Second label" : "First label",
        reviewed.names().get("ur").equals("پہلا نام") ? "دوسرا نام" : "پہلا نام"));

    var variantResults = race(
        () -> catalog.createVariant(product.id(), 1, UUID.randomUUID(),
            new VariantInput("SEARCH-CHILD-A", Map.of("size", "A"), unit.id())),
        () -> catalog.createVariant(product.id(), 1, UUID.randomUUID(),
            new VariantInput("SEARCH-CHILD-B", Map.of("size", "B"), unit.id())));
    var variant = singleSuccess(variantResults, "VERSION_CONFLICT", 412);
    var committed = asActor(identity.actor(), () -> catalog.product(product.id()));
    assertEquals(2, committed.version());
    assertEquals(1, committed.variants().size());
    assertEquals(variant.id(), committed.variants().getFirst().id());
    assertEquals(2, count("""
        select count(*) from catalog_search_term where tenant_id = ? and product_id = ? and variant_id = ?
          and subject_kind = 'VARIANT' and subject_id = ? and source_revision = 2
        """, identity.tenant(), product.id(), variant.id(), variant.id()));
    assertEquals(0, count("select count(*) from catalog_search_term where tenant_id = ? and product_id = ? and subject_kind = 'PRODUCT'",
        identity.tenant(), product.id()));

    var foreignTenant = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Search isolation tenant')").param(foreignTenant).update();
    assertEquals(0, count("select count(*) from catalog_search_term where tenant_id = ? and product_id = ?",
        foreignTenant, product.id()));
    assertCatalogEvidence(5);
  }

  @Test
  void failedMetadataProjectionRestoresThePreviousCompleteTermsAndRevision() {
    var category = createCategory(identity, "Search rollback");
    var product = asActor(identity.actor(), () -> catalog.createProduct(UUID.randomUUID(), productInput("SEARCH-ROLLBACK", category.id())));
    var command = UUID.randomUUID();
    var previousTerms = jdbc.sql("""
        select locale || ':' || normalized_text from catalog_search_term
        where tenant_id = ? and product_id = ? order by locale
        """).params(identity.tenant(), product.id()).query(String.class).list();
    jdbc.sql("alter table catalog_search_term add constraint test_search_projection_reject check (normalized_text <> 'rejected name')")
        .update();
    try {
      var replacement = new ProductMetadata(Map.of("en", "Rejected Name"), "", category.id(), null, null,
          "Projection rollback");
      assertThrows(CommandStorageUnavailableException.class,
          () -> asActor(identity.actor(), () -> catalog.updateProduct(product.id(), 0, command, replacement)));
      assertEquals(0, count("""
          select count(*) from command_receipt where tenant_id = ? and operation = 'CATALOG_PRODUCT_UPDATE' and command_key = ?
          """, identity.tenant(), command));
    } finally {
      jdbc.sql("alter table catalog_search_term drop constraint test_search_projection_reject").update();
    }

    var saved = asActor(identity.actor(), () -> catalog.product(product.id()));
    assertEquals(0, saved.version());
    assertEquals(previousTerms, jdbc.sql("""
        select locale || ':' || normalized_text from catalog_search_term
        where tenant_id = ? and product_id = ? order by locale
        """).params(identity.tenant(), product.id()).query(String.class).list());
    assertEquals(0, count("select count(*) from catalog_search_term where tenant_id = ? and product_id = ? and normalized_text = 'rejected name'",
        identity.tenant(), product.id()));
    assertCatalogEvidence(2);
  }

  @Test
  void concurrentIdenticalCreateKeyReturnsOneResultAndOneEvidenceChain() throws Exception {
    var key = UUID.randomUUID();
    var input = new CategoryInput("One category", null, null);
    var results = race(() -> catalog.createCategory(key, input), () -> catalog.createCategory(key, input));

    assertNull(results.get(0).failure());
    assertNull(results.get(1).failure());
    var result = results.getFirst().result();
    assertEquals(result, results.get(1).result());
    assertEquals(result, asActor(identity.actor(), () -> catalog.createCategory(key, input)));
    assertEquals(1, count("select count(*) from catalog_category where tenant_id = ?", identity.tenant()));
    assertEquals(result.id(), jdbc.sql("select id from catalog_category where tenant_id = ?")
        .param(identity.tenant()).query(UUID.class).single());
    assertEquals(1, count("""
            select count(*) from command_receipt
            where tenant_id = ? and operation = 'CATALOG_CATEGORY_CREATE' and command_key = ?
              and result_id = ? and result_version = ?
            """, identity.tenant(), key, result.id(), result.version()));
    assertCatalogEvidence(1);
  }

  @Test
  void competingReparentsCommitOneDirectionAndRejectTheCycle() throws Exception {
    var a = createCategory(identity, "A");
    var b = createCategory(identity, "B");
    var results = race(
        () -> catalog.updateCategory(a.id(), 0, UUID.randomUUID(), new CategoryInput("A", b.id(), "Move A")),
        () -> catalog.updateCategory(b.id(), 0, UUID.randomUUID(), new CategoryInput("B", a.id(), "Move B")));

    singleSuccess(results, "CATEGORY_CYCLE", 422);
    var savedA = asActor(identity.actor(), () -> catalog.master(Kind.CATEGORY, a.id()));
    var savedB = asActor(identity.actor(), () -> catalog.master(Kind.CATEGORY, b.id()));
    assertTrue((b.id().equals(savedA.parentId()) && savedB.parentId() == null)
        || (a.id().equals(savedB.parentId()) && savedA.parentId() == null));
    assertEquals(1, savedA.version() + savedB.version());
    assertEquals(savedA.pathIds().size(), savedA.pathIds().stream().distinct().count());
    assertEquals(savedB.pathIds().size(), savedB.pathIds().stream().distinct().count());
    assertCatalogEvidence(3);
  }

  @Test
  void competingCategoryEditsAtVersionZeroCommitOnceAndReturn412() throws Exception {
    var category = createCategory(identity, "Original");
    var results = race(
        () -> catalog.updateCategory(category.id(), 0, UUID.randomUUID(),
            new CategoryInput("First edit", null, "First reason")),
        () -> catalog.updateCategory(category.id(), 0, UUID.randomUUID(),
            new CategoryInput("Second edit", null, "Second reason")));

    var winner = singleSuccess(results, "VERSION_CONFLICT", 412);
    assertEquals(category.id(), winner.id());
    assertEquals(1, winner.version());
    var detail = asActor(identity.actor(), () -> catalog.master(Kind.CATEGORY, category.id()));
    assertEquals(1, detail.version());
    assertEquals(results.getFirst().failure() == null ? "First edit" : "Second edit", detail.names().get("en"));
    assertEquals(List.of(0L, 1L), jdbc.sql("""
            select to_version from catalog_change where tenant_id = ? and resource_id = ? order by to_version
            """).params(identity.tenant(), category.id()).query(Long.class).list());
    assertCatalogEvidence(2);
  }

  @Test
  void competingProductEditsAtVersionZeroCommitOnceAndReturn412() throws Exception {
    var category = createCategory(identity, "Products");
    var product = asActor(identity.actor(), () -> catalog.createProduct(UUID.randomUUID(),
        productInput("SKU-" + UUID.randomUUID(), category.id())));
    var results = race(
        () -> catalog.updateProduct(product.id(), 0, UUID.randomUUID(),
            new ProductMetadata(Map.of("en", "First edit"), "First description", category.id(), null, null, "First reason")),
        () -> catalog.updateProduct(product.id(), 0, UUID.randomUUID(),
            new ProductMetadata(Map.of("en", "Second edit"), "Second description", category.id(), null, null, "Second reason")));

    var winner = singleSuccess(results, "VERSION_CONFLICT", 412);
    assertEquals(product.id(), winner.id());
    assertEquals(1, winner.version());
    var detail = asActor(identity.actor(), () -> catalog.product(product.id()));
    assertEquals(1, detail.version());
    assertEquals(results.getFirst().failure() == null ? "First edit" : "Second edit", detail.names().get("en"));
    assertEquals(results.getFirst().failure() == null ? "First description" : "Second description", detail.description());
    assertEquals(List.of(0L, 1L), jdbc.sql("""
            select to_version from catalog_change where tenant_id = ? and resource_id = ? order by to_version
            """).params(identity.tenant(), product.id()).query(Long.class).list());
    assertCatalogEvidence(3);
  }

  @Test
  void membershipCanBeRemovedWithoutDeletingEvidenceOrRetainingAuthority() {
    var category = createCategory(identity, "Retained evidence");
    assertEquals(1, jdbc.sql("delete from app_user_business where user_id = ? and business_id = ?")
        .params(identity.user(), identity.tenant()).update());
    assertCatalogEvidence(1);
    assertThrows(org.springframework.security.access.AccessDeniedException.class,
        () -> asActor(identity.actor(), () -> catalog.master(Kind.CATEGORY, category.id())));
  }

  @Test
  void directSqlRejectsCrossTenantCatalogForeignKeys() {
    var other = newIdentity();
    var ownCategory = createCategory(identity, "Own category");
    var otherCategory = createCategory(other, "Other category");
    var otherManufacturer = asActor(other.actor(), () -> catalog.createManufacturer(UUID.randomUUID(),
        new ManufacturerInput("M-" + UUID.randomUUID(), "Manufacturer", "Manufacturer", true)));
    var otherBrand = asActor(other.actor(), () -> catalog.createBrand(UUID.randomUUID(),
        new BrandInput("Other brand", otherManufacturer.id())));
    var ownBrand = asActor(identity.actor(), () -> catalog.createBrand(UUID.randomUUID(), new BrandInput("Own brand", null)));
    var ownProduct = asActor(identity.actor(), () -> catalog.createProduct(UUID.randomUUID(),
        productInput("OWN-" + UUID.randomUUID(), ownCategory.id())));
    var otherProduct = asActor(other.actor(), () -> catalog.createProduct(UUID.randomUUID(),
        productInput("OTHER-" + UUID.randomUUID(), otherCategory.id())));

    assertSqlState("23503", () -> jdbc.sql("update catalog_category set parent_id = ? where tenant_id = ? and id = ?")
        .params(otherCategory.id(), identity.tenant(), ownCategory.id()).update());
    assertSqlState("23503", () -> jdbc.sql("update catalog_brand set manufacturer_id = ? where tenant_id = ? and id = ?")
        .params(otherManufacturer.id(), identity.tenant(), ownBrand.id()).update());
    assertSqlState("23503", () -> jdbc.sql("update catalog_product set category_id = ? where tenant_id = ? and id = ?")
        .params(otherCategory.id(), identity.tenant(), ownProduct.id()).update());
    assertSqlState("23503", () -> jdbc.sql("update catalog_product set manufacturer_id = ? where tenant_id = ? and id = ?")
        .params(otherManufacturer.id(), identity.tenant(), ownProduct.id()).update());
    assertSqlState("23503", () -> jdbc.sql("update catalog_product set brand_id = ? where tenant_id = ? and id = ?")
        .params(otherBrand.id(), identity.tenant(), ownProduct.id()).update());
    assertSqlState("23503", () -> jdbc.sql("""
            insert into catalog_sku_identity (tenant_id, normalized_sku, product_id) values (?, ?, ?)
            """).params(identity.tenant(), "FOREIGN-" + UUID.randomUUID(), otherProduct.id()).update());
    assertSqlState("23503", () -> jdbc.sql("""
            insert into catalog_change
              (id, tenant_id, resource_kind, resource_id, actor_id, action, reason, from_version,
               to_version, before_state, after_state, occurred_at, correlation_id)
            values (?, ?, 'CATEGORY', ?, ?, 'UPDATED', 'Foreign actor', 0, 1, '{}', '{}', current_timestamp, ?)
            """).params(UUID.randomUUID(), identity.tenant(), ownCategory.id(), other.user(), UUID.randomUUID()).update());
    assertNull(asActor(identity.actor(), () -> catalog.master(Kind.CATEGORY, ownCategory.id())).parentId());
    assertNull(asActor(identity.actor(), () -> catalog.master(Kind.BRAND, ownBrand.id())).manufacturerId());
    var savedProduct = asActor(identity.actor(), () -> catalog.product(ownProduct.id()));
    assertEquals(ownCategory.id(), savedProduct.categoryId());
    assertNull(savedProduct.manufacturerId());
    assertNull(savedProduct.brandId());
    assertCatalogEvidence(3);
  }

  @Test
  void catalogChangesRejectUpdateDeleteAndTruncate() {
    createCategory(identity, "Immutable evidence");
    var before = jdbc.sql("select * from catalog_change where tenant_id = ?")
        .param(identity.tenant()).query().listOfRows();

    assertAppendOnlyRejected(() -> jdbc.sql("update catalog_change set reason = 'Changed' where tenant_id = ?")
        .param(identity.tenant()).update());
    assertAppendOnlyRejected(() -> jdbc.sql("delete from catalog_change where tenant_id = ?")
        .param(identity.tenant()).update());
    assertAppendOnlyRejected(() -> jdbc.sql("truncate table catalog_change cascade").update());

    assertEquals(before, jdbc.sql("select * from catalog_change where tenant_id = ?")
        .param(identity.tenant()).query().listOfRows());
    assertCatalogEvidence(1);
  }

  @Test
  void legacyAuditAndOutboxChecksStillRejectInvalidEnvelopes() {
    var other = newIdentity();
    var event = insertAudit(jdbc, identity, 1, "BROWSER_CONTEXT_SELECTED", "BUSINESS", identity.tenant());

    assertSqlState("23514", () -> insertAudit(jdbc, identity, 2,
        "BROWSER_CONTEXT_SELECTED", "CATALOG_CHANGE", identity.tenant()));
    assertSqlState("23514", () -> insertAudit(jdbc, identity, 2,
        "BROWSER_CONTEXT_SELECTED", "BUSINESS", other.tenant()));
    assertSqlState("23514", () -> insertAudit(jdbc, identity, 2,
        "CATALOG_CHANGED", "BUSINESS", identity.tenant()));
    assertSqlState("23514", () -> insertOutbox(jdbc, identity.tenant(), event, "UNREGISTERED_EVENT", event));
    assertSqlState("23514", () -> insertOutbox(jdbc, identity.tenant(), UUID.randomUUID(),
        "BROWSER_CONTEXT_SELECTED", event));

    insertOutbox(jdbc, identity.tenant(), event, "BROWSER_CONTEXT_SELECTED", event);
    assertEquals(1, count("select count(*) from audit_event where tenant_id = ?", identity.tenant()));
    assertEquals(1, count("select count(*) from outbox_event where tenant_id = ?", identity.tenant()));
  }

  @Test
  void catalogAuditAndOutboxReferencesMustExistInTheSameTenant() {
    var other = newIdentity();
    var ownCategory = createCategory(identity, "Own category");
    var otherCategory = createCategory(other, "Other category");
    var ownChange = changeId(identity, ownCategory.id());
    var otherChange = changeId(other, otherCategory.id());

    assertSqlState("23503", () -> insertAudit(jdbc, identity, 100,
        "CATALOG_CHANGED", "CATALOG_CHANGE", otherChange));
    assertSqlState("23503", () -> insertAudit(jdbc, identity, 100,
        "CATALOG_CHANGED", "CATALOG_CHANGE", UUID.randomUUID()));

    var otherEvent = insertAudit(jdbc, other, 100, "CATALOG_CHANGED", "CATALOG_CHANGE", otherChange);
    assertSqlState("23503", () -> insertOutbox(jdbc, identity.tenant(), otherEvent, "CATALOG_CHANGED", otherEvent));
    var ownEvent = insertAudit(jdbc, identity, 100, "CATALOG_CHANGED", "CATALOG_CHANGE", ownChange);
    insertOutbox(jdbc, identity.tenant(), ownEvent, "CATALOG_CHANGED", ownEvent);
    assertEquals(2, count("""
            select count(*) from audit_event a join outbox_event o on o.tenant_id = a.tenant_id and o.id = a.id
            where a.tenant_id = ? and a.action = 'CATALOG_CHANGED' and o.event_type = 'CATALOG_CHANGED'
            """, identity.tenant()));
  }

  @Test
  void versionSixDataSurvivesUpgradeInAnIsolatedDatabase() {
    var name = "catalog_upgrade_" + UUID.randomUUID().toString().replace("-", "");
    jdbc.sql("create database " + name).update();
    var url = "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + name;
    var dataSource = new DriverManagerDataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword());
    var legacy = Flyway.configure().dataSource(dataSource)
        .locations("classpath:db/migration", "classpath:db/vendor/postgresql").target("6").load();
    legacy.migrate();
    assertEquals("6", legacy.info().current().getVersion().toString());
    var isolated = JdbcClient.create(dataSource);
    var owner = newIdentity(isolated);
    var event = insertAudit(isolated, owner, 1, "BROWSER_CONTEXT_SELECTED", "BUSINESS", owner.tenant());
    insertOutbox(isolated, owner.tenant(), event, "BROWSER_CONTEXT_SELECTED", event);
    var receipt = UUID.randomUUID();
    isolated.sql("""
            insert into command_receipt
              (id, tenant_id, actor_id, operation, command_key, source_type, source_id, source_version,
               payload_hash, state, result_type, result_id, result_version, completed_at)
            values (?, ?, ?, 'LEGACY_TEST', ?, 'BUSINESS', ?, 0, ?, 'SUCCEEDED', 'BUSINESS', ?, 0, current_timestamp)
            """).params(receipt, owner.tenant(), owner.user(), UUID.randomUUID(), owner.tenant(),
                "a".repeat(64), owner.tenant()).update();
    var oldAudit = isolated.sql("select * from audit_event where id = ?").param(event).query().singleRow();
    var oldOutbox = isolated.sql("select * from outbox_event where id = ?").param(event).query().singleRow();
    var oldReceipt = isolated.sql("select * from command_receipt where id = ?").param(receipt).query().singleRow();

    var latest = Flyway.configure().dataSource(dataSource)
        .locations("classpath:db/migration", "classpath:db/vendor/postgresql").load();
    latest.migrate();
    latest.validate();

    assertNotEquals("6", latest.info().current().getVersion().toString());
    assertEquals(0, latest.info().pending().length);
    assertEquals(0,latest.migrate().migrationsExecuted);
    assertEquals(oldAudit, isolated.sql("select * from audit_event where id = ?").param(event).query().singleRow());
    assertEquals(oldOutbox, isolated.sql("select * from outbox_event where id = ?").param(event).query().singleRow());
    assertEquals(oldReceipt, isolated.sql("select * from command_receipt where id = ?").param(receipt).query().singleRow());
    assertEquals(owner.user(), isolated.sql("select user_id from app_user_business where business_id = ?")
        .param(owner.tenant()).query(UUID.class).single());
    assertEquals(4, isolated.sql("select count(*) from access_permission where code in (?, ?, ?, ?)")
        .params(PERMISSIONS.toArray()).query(Integer.class).single());
    assertEquals(0, isolated.sql("select count(*) from catalog_category").query(Integer.class).single());
    assertSqlState("23514", () -> insertAudit(isolated, owner, 2,
        "BROWSER_CONTEXT_SELECTED", "BUSINESS", UUID.randomUUID()));
    assertSqlState("23514", () -> insertOutbox(isolated, owner.tenant(), UUID.randomUUID(),
        "BROWSER_CONTEXT_SELECTED", event));
  }

  private Identity newIdentity() {
    var owner = newIdentity(jdbc);
    grantCatalog(owner);
    return owner;
  }

  private Identity newIdentity(JdbcClient database) {
    var user = UUID.randomUUID();
    var tenant = UUID.randomUUID();
    database.sql("insert into app_user values (?, ?, 'Catalog operator', 'unused-test-hash', true)")
        .params(user, user + "@example.test").update();
    database.sql("insert into business values (?, 'Catalog test tenant')").param(tenant).update();
    database.sql("insert into app_user_business values (?, ?, 0)").params(user, tenant).update();
    return new Identity(user, tenant,
        new BrowserActor(user, tenant, null, "Catalog operator", 0, List.of(), List.of()));
  }

  private void grantCatalog(Identity owner) {
    var role = UUID.randomUUID();
    jdbc.sql("insert into access_role values (?, ?, ?, true, 0)")
        .params(role, owner.tenant(), "Catalog role " + role).update();
    for (var permission : PERMISSIONS) {
      jdbc.sql("insert into access_role_permission values (?, ?)").params(role, permission).update();
    }
    jdbc.sql("""
            insert into user_role_grant
              (id, user_id, role_id, scope_kind, effective_from, reason, version)
            values (?, ?, ?, 'ORGANIZATION', ?, 'Catalog integration test grant', 0)
            """).params(UUID.randomUUID(), owner.user(), role, OffsetDateTime.now().minusDays(1)).update();
  }

  private MutationResult createCategory(Identity owner, String name) {
    return asActor(owner.actor(), () -> catalog.createCategory(UUID.randomUUID(), new CategoryInput(name, null, null)));
  }

  @Test
  void concurrentProductAndVariantCommandsShareOnePermanentSkuNamespace() throws Exception {
    var category = createCategory(identity, "Variants");
    var product = asActor(identity.actor(), () -> catalog.createProduct(UUID.randomUUID(), productInput("PARENT", category.id())));
    var unit = asActor(identity.actor(), () -> catalog.createUnit(UUID.randomUUID(), new UnitInput("EA", Dimension.COUNT, 0, false)));
    var results = race(
        () -> catalog.createVariant(product.id(), 0, UUID.randomUUID(), new VariantInput("shared", Map.of(), unit.id())),
        () -> catalog.createProduct(UUID.randomUUID(), productInput(" SHARED ", category.id())));
    singleSuccess(results, "SKU_CONFLICT", 409);
    assertEquals(2, count("select count(*) from catalog_sku_identity where tenant_id = ?", identity.tenant()));
    assertEquals(1, count("select count(*) from catalog_sku_identity where tenant_id = ? and normalized_sku = 'SHARED'", identity.tenant()));
    assertCatalogEvidence(4);
  }

  @Test
  void concurrentIdenticalVariantKeysReplayOneIdentityAndOneParentRevision() throws Exception {
    var category = createCategory(identity, "Variants");
    var product = asActor(identity.actor(), () -> catalog.createProduct(UUID.randomUUID(), productInput("PARENT", category.id())));
    var unit = asActor(identity.actor(), () -> catalog.createUnit(UUID.randomUUID(), new UnitInput("EA", Dimension.COUNT, 0, false)));
    var key = UUID.randomUUID(); var input = new VariantInput("RED-M", Map.of("color", "Red", "size", "M"), unit.id());
    var results = race(() -> catalog.createVariant(product.id(), 0, key, input),
        () -> catalog.createVariant(product.id(), 0, key, input));
    assertNull(results.getFirst().failure()); assertNull(results.getLast().failure());
    assertEquals(results.getFirst().result(), results.getLast().result());
    assertEquals(results.getFirst().result(), asActor(identity.actor(), () -> catalog.createVariant(product.id(), 0, key, input)));
    var detail = asActor(identity.actor(), () -> catalog.product(product.id()));
    assertEquals(1, detail.version()); assertEquals(1, detail.variants().size());
    assertEquals(results.getFirst().result().id(), detail.variants().getFirst().id());
    assertCatalogEvidence(4);
  }

  @Test
  void competingVariantAddsAtOneParentRevisionCommitOnlyOne() throws Exception {
    var category = createCategory(identity, "Variants");
    var product = asActor(identity.actor(), () -> catalog.createProduct(UUID.randomUUID(), productInput("PARENT", category.id())));
    var unit = asActor(identity.actor(), () -> catalog.createUnit(UUID.randomUUID(), new UnitInput("EA", Dimension.COUNT, 0, false)));
    var results = race(
        () -> catalog.createVariant(product.id(), 0, UUID.randomUUID(), new VariantInput("RED", Map.of("color", "Red"), unit.id())),
        () -> catalog.createVariant(product.id(), 0, UUID.randomUUID(), new VariantInput("BLUE", Map.of("color", "Blue"), unit.id())));
    var winner = singleSuccess(results, "VERSION_CONFLICT", 412);
    var detail = asActor(identity.actor(), () -> catalog.product(product.id()));
    assertEquals(1, detail.version()); assertEquals(1, detail.variants().size());
    assertEquals(winner.id(), detail.variants().getFirst().id());
    assertCatalogEvidence(4);
  }

  @Test
  void variantForeignKeysAndExclusiveSkuOwnershipFailClosed() {
    var category = createCategory(identity, "Variants");
    var product = asActor(identity.actor(), () -> catalog.createProduct(UUID.randomUUID(), productInput("PARENT", category.id())));
    var unit = asActor(identity.actor(), () -> catalog.createUnit(UUID.randomUUID(), new UnitInput("EA", Dimension.COUNT, 0, false)));
    var variant = asActor(identity.actor(), () -> catalog.createVariant(product.id(), 0, UUID.randomUUID(),
        new VariantInput("CHILD", Map.of(), unit.id())));
    var other = newIdentity();
    var foreignUnit = asActor(other.actor(), () -> catalog.createUnit(UUID.randomUUID(), new UnitInput("EA", Dimension.COUNT, 0, false)));
    assertSqlState("23503", () -> jdbc.sql("update catalog_variant set base_unit_id = ? where id = ?")
        .params(foreignUnit.id(), variant.id()).update());
    assertSqlState("23514", () -> jdbc.sql("update catalog_sku_identity set variant_id = ? where tenant_id = ? and product_id = ?")
        .params(variant.id(), identity.tenant(), product.id()).update());
    assertSqlState("23514", () -> jdbc.sql("update catalog_sku_identity set product_id = null where tenant_id = ? and product_id = ?")
        .params(identity.tenant(), product.id()).update());
    assertCatalogEvidence(4);
  }

  @Test
  void versionNineProductReservationsSurviveTheVariantUpgrade() {
    var name = "variant_upgrade_" + UUID.randomUUID().toString().replace("-", "");
    jdbc.sql("create database " + name).update();
    var dataSource = new DriverManagerDataSource("jdbc:postgresql://" + POSTGRES.getHost() + ":"
        + POSTGRES.getMappedPort(5432) + "/" + name, POSTGRES.getUsername(), POSTGRES.getPassword());
    Flyway.configure().dataSource(dataSource).locations("classpath:db/migration", "classpath:db/vendor/postgresql")
        .target("9").load().migrate();
    var isolated = JdbcClient.create(dataSource);
    var owner = newIdentity(isolated); var category = UUID.randomUUID(); var product = UUID.randomUUID();
    isolated.sql("""
        insert into catalog_category (id,tenant_id,name,active,version,created_at,updated_at)
        values (?,?,'Legacy category',true,0,current_timestamp,current_timestamp)
        """).params(category, owner.tenant()).update();
    isolated.sql("""
        insert into catalog_product
          (id,tenant_id,sku,normalized_sku,name_en,description,category_id,status,product_type,version,created_at,updated_at)
        values (?,?,'Legacy','LEGACY','Legacy product','',?,'DRAFT','STOCKED_GOOD',0,current_timestamp,current_timestamp)
        """).params(product, owner.tenant(), category).update();
    isolated.sql("insert into catalog_sku_identity values (?,'LEGACY',?)").params(owner.tenant(), product).update();
    var before = isolated.sql("select * from catalog_product where id = ?").param(product).query().singleRow();
    var latest = Flyway.configure().dataSource(dataSource).locations("classpath:db/migration", "classpath:db/vendor/postgresql").load();
    latest.migrate(); latest.validate();
    assertEquals("53", latest.info().current().getVersion().toString());
    assertEquals(before, isolated.sql("select * from catalog_product where id = ?").param(product).query().singleRow());
    var reservation = isolated.sql("select * from catalog_sku_identity where tenant_id = ? and normalized_sku = 'LEGACY'")
        .param(owner.tenant()).query().singleRow();
    assertEquals(product, reservation.get("product_id")); assertNull(reservation.get("variant_id"));
    assertEquals(0,latest.migrate().migrationsExecuted);
  }

  @Test
  void identicalMappingKeysCommitOneMappingParentRevisionAndEvidence() throws Exception {
    var ids = mappingFixture(); var key = UUID.randomUUID();
    var input = new VariantUnitInput("6", true, true, true, "Reviewed pack");
    var results = race(() -> catalog.setVariantUnit(ids.get(1), ids.get(2), 1, key, input),
        () -> catalog.setVariantUnit(ids.get(1), ids.get(2), 1, key, input));
    assertNull(results.getFirst().failure()); assertNull(results.getLast().failure());
    assertEquals(results.getFirst().result(), results.getLast().result());
    assertEquals(2, results.getFirst().result().version());
    var mappings = asActor(identity.actor(), () -> catalog.variantUnits(ids.get(1)));
    assertEquals(2, mappings.version()); assertEquals(1, mappings.items().size());
    assertEquals("6", mappings.items().getFirst().baseFactor());
    assertCatalogEvidence(6);
  }

  @Test
  void competingMappingWritesAtOneProductRevisionCommitOnlyOne() throws Exception {
    var ids = mappingFixture();
    var results = race(() -> catalog.setVariantUnit(ids.get(1), ids.get(2), 1, UUID.randomUUID(),
            new VariantUnitInput("6", true, true, true, "Pack of six")),
        () -> catalog.setVariantUnit(ids.get(1), ids.get(2), 1, UUID.randomUUID(),
            new VariantUnitInput("12", true, true, true, "Pack of twelve")));
    singleSuccess(results, "VERSION_CONFLICT", 412);
    var mappings = asActor(identity.actor(), () -> catalog.variantUnits(ids.get(1)));
    assertEquals(2, mappings.version()); assertEquals(1, mappings.items().size());
    assertCatalogEvidence(6);
  }

  @Test
  void mappingStorageRejectsDuplicateUnitNonpositiveFactorAndForeignTenantUnit() {
    var ids = mappingFixture();
    asActor(identity.actor(), () -> catalog.setVariantUnit(ids.get(1), ids.get(2), 1, UUID.randomUUID(),
        new VariantUnitInput("6", true, true, true, "Reviewed pack")));
    assertSqlState("23505", () -> jdbc.sql("""
        insert into catalog_variant_unit
          (id,tenant_id,variant_id,unit_id,base_factor,sale_allowed,purchase_allowed,whole_pack_only,version,created_at,updated_at)
        values (?,?,?,?,6,true,true,true,0,current_timestamp,current_timestamp)
        """).params(UUID.randomUUID(), identity.tenant(), ids.get(1), ids.get(2)).update());
    assertSqlState("23514", () -> jdbc.sql("update catalog_variant_unit set base_factor = 0 where tenant_id = ?")
        .param(identity.tenant()).update());
    var other = newIdentity();
    var foreign = asActor(other.actor(), () -> catalog.createUnit(UUID.randomUUID(), new UnitInput("EA", Dimension.COUNT, 0, false)));
    assertSqlState("23503", () -> jdbc.sql("update catalog_variant_unit set unit_id = ? where tenant_id = ?")
        .params(foreign.id(), identity.tenant()).update());
    assertCatalogEvidence(6);
  }

  @Test
  void identicalTrackingKeysCommitOnePolicyParentRevisionAndEvidence() throws Exception {
    var ids = mappingFixture(); var key = UUID.randomUUID(); var input = trackingInput(TrackingMode.LOT);
    var results = race(() -> catalog.setVariantTracking(ids.get(1), 1, key, input),
        () -> catalog.setVariantTracking(ids.get(1), 1, key, input));
    assertNull(results.getFirst().failure()); assertNull(results.getLast().failure());
    assertEquals(results.getFirst().result(), results.getLast().result());
    var detail = asActor(identity.actor(), () -> catalog.variantTracking(ids.get(1)));
    assertEquals(2, detail.version()); assertEquals(0, detail.policy().version());
    assertEquals(TrackingMode.LOT, detail.policy().trackingMode());
    assertEquals(1, count("select count(*) from catalog_tracking_policy where tenant_id = ?", identity.tenant()));
    assertCatalogEvidence(6);
  }

  @Test
  void competingTrackingAndMappingWritesShareTheParentPrecondition() throws Exception {
    var ids = mappingFixture();
    var results = race(() -> catalog.setVariantTracking(ids.get(1), 1, UUID.randomUUID(), trackingInput(TrackingMode.SERIAL)),
        () -> catalog.setVariantUnit(ids.get(1), ids.get(2), 1, UUID.randomUUID(),
            new VariantUnitInput("6", true, true, true, "Pack of six")));
    singleSuccess(results, "VERSION_CONFLICT", 412);
    assertEquals(2, asActor(identity.actor(), () -> catalog.product(ids.getFirst())).version());
    assertEquals(1, count("select count(*) from catalog_tracking_policy where tenant_id = ?", identity.tenant())
        + count("select count(*) from catalog_variant_unit where tenant_id = ?", identity.tenant()));
    assertCatalogEvidence(6);
  }

  @Test
  void trackingStorageRejectsDuplicateForeignTenantAndInvalidPolicies() {
    var ids = mappingFixture();
    asActor(identity.actor(), () -> catalog.setVariantTracking(ids.get(1), 1, UUID.randomUUID(), trackingInput(TrackingMode.LOT)));
    assertSqlState("23505", () -> jdbc.sql("""
        insert into catalog_tracking_policy
          (id,tenant_id,variant_id,base_kind,tracking_mode,expiry_required,minimum_remaining_days,
           near_expiry_days,variable_weight,version,created_at,updated_at)
        values (?,?,?,'PIECE','LOT',false,0,30,false,0,current_timestamp,current_timestamp)
        """).params(UUID.randomUUID(), identity.tenant(), ids.get(1)).update());
    for (var assignment : new String[] {"shelf_life_days = 0", "minimum_remaining_days = -1", "near_expiry_days = -1",
        "version = -1", "tracking_mode = 'UNKNOWN'", "expiry_required = true, tracking_mode = 'NONE'",
        "base_kind = 'PACK', tracking_mode = 'SERIAL'", "variable_weight = true"}) {
      assertSqlState("23514", () -> jdbc.sql("update catalog_tracking_policy set " + assignment + " where tenant_id = ?")
          .param(identity.tenant()).update());
    }
    var other = newIdentity();
    assertSqlState("23503", () -> jdbc.sql("update catalog_tracking_policy set tenant_id = ? where tenant_id = ?")
        .params(other.tenant(), identity.tenant()).update());
    assertCatalogEvidence(6);
  }

  private VariantTrackingInput trackingInput(TrackingMode mode) {
    return new VariantTrackingInput(BaseKind.PIECE, mode, false, null, 0, 30, false, "Reviewed tracking");
  }

  @Test
  void versionElevenMappingsAndHistoricalUseSurviveTrackingUpgradeWithoutPolicyBackfill() {
    var name = "tracking_upgrade_" + UUID.randomUUID().toString().replace("-", "");
    jdbc.sql("create database " + name).update();
    var dataSource = new DriverManagerDataSource("jdbc:postgresql://" + POSTGRES.getHost() + ":"
        + POSTGRES.getMappedPort(5432) + "/" + name, POSTGRES.getUsername(), POSTGRES.getPassword());
    Flyway.configure().dataSource(dataSource).locations("classpath:db/migration", "classpath:db/vendor/postgresql")
        .target("11").load().migrate();
    var isolated = JdbcClient.create(dataSource); var owner = newIdentity(isolated);
    var category = UUID.randomUUID(); var product = UUID.randomUUID(); var unit = UUID.randomUUID();
    var variant = UUID.randomUUID(); var mapping = UUID.randomUUID();
    isolated.sql("""
        insert into catalog_category (id,tenant_id,name,active,version,created_at,updated_at)
        values (?,?,'Existing category',true,0,current_timestamp,current_timestamp)
        """).params(category, owner.tenant()).update();
    isolated.sql("""
        insert into catalog_product
          (id,tenant_id,sku,normalized_sku,name_en,description,category_id,status,product_type,version,created_at,updated_at)
        values (?,?,'PARENT','PARENT','Existing product','',?,'DRAFT','STOCKED_GOOD',2,current_timestamp,current_timestamp)
        """).params(product, owner.tenant(), category).update();
    isolated.sql("""
        insert into catalog_unit
          (id,tenant_id,code,dimension,quantity_precision,fractional_allowed,active,version,created_at,updated_at)
        values (?,?,'EA','COUNT',0,false,true,0,current_timestamp,current_timestamp)
        """).params(unit, owner.tenant()).update();
    isolated.sql("""
        insert into catalog_variant
          (id,tenant_id,product_id,sku,normalized_sku,attributes,attribute_signature,base_unit_id,status,version,created_at)
        values (?,?,?,'CHILD','CHILD','{}',?,?,'DRAFT',0,current_timestamp)
        """).params(variant, owner.tenant(), product, "0".repeat(64), unit).update();
    isolated.sql("""
        insert into catalog_variant_unit
          (id,tenant_id,variant_id,unit_id,base_factor,sale_allowed,purchase_allowed,whole_pack_only,
           historical_used,version,created_at,updated_at)
        values (?,?,?,?,1,true,true,true,true,3,current_timestamp,current_timestamp)
        """).params(mapping, owner.tenant(), variant, unit).update();
    var originalMapping = isolated.sql("select * from catalog_variant_unit").query().singleRow();
    var originalProduct = isolated.sql("select * from catalog_product").query().singleRow();
    var latest = Flyway.configure().dataSource(dataSource)
        .locations("classpath:db/migration", "classpath:db/vendor/postgresql").load();
    assertEquals(42,latest.migrate().migrationsExecuted);
    assertEquals("53", latest.info().current().getVersion().toString());
    assertEquals(originalMapping, isolated.sql("select * from catalog_variant_unit").query().singleRow());
    assertEquals(originalProduct, isolated.sql("select * from catalog_product").query().singleRow());
    assertEquals(0, isolated.sql("select count(*) from catalog_tracking_policy").query(Integer.class).single());
    assertEquals(1, isolated.sql("""
        select count(*) from catalog_search_term where tenant_id = ? and product_id = ? and variant_id = ?
          and subject_kind = 'VARIANT' and normalized_text = 'existing product' and source_revision = 2
        """).params(owner.tenant(), product, variant).query(Integer.class).single());
    assertEquals(0,latest.migrate().migrationsExecuted); latest.validate();
  }

  private List<UUID> mappingFixture() {
    var category = createCategory(identity, "Mapping products");
    var product = asActor(identity.actor(), () -> catalog.createProduct(UUID.randomUUID(), productInput("PARENT", category.id())));
    var base = asActor(identity.actor(), () -> catalog.createUnit(UUID.randomUUID(), new UnitInput("EA", Dimension.COUNT, 0, false)));
    var pack = asActor(identity.actor(), () -> catalog.createUnit(UUID.randomUUID(), new UnitInput("PACK", Dimension.COUNT, 0, false)));
    var variant = asActor(identity.actor(), () -> catalog.createVariant(product.id(), 0, UUID.randomUUID(),
        new VariantInput("CHILD", Map.of(), base.id())));
    return List.of(product.id(), variant.id(), pack.id());
  }

  private ProductInput productInput(String sku, UUID category) {
    return new ProductInput(sku, Map.of("en", "Draft product"), "Description", category,
        null, null, ProductType.STOCKED_GOOD);
  }

  private UUID changeId(Identity owner, UUID resource) {
    return jdbc.sql("select id from catalog_change where tenant_id = ? and resource_id = ? and to_version = 0")
        .params(owner.tenant(), resource).query(UUID.class).single();
  }

  private UUID insertAudit(JdbcClient database, Identity owner, long sequence,
      String action, String targetType, UUID target) {
    var id = UUID.randomUUID();
    var correlation = action.equals("CATALOG_CHANGED") && targetType.equals("CATALOG_CHANGE")
        ? database.sql("select correlation_id from catalog_change where tenant_id = ? and id = ?")
            .params(owner.tenant(), target).query(UUID.class).optional().orElseGet(UUID::randomUUID)
        : UUID.randomUUID();
    database.sql("""
            insert into audit_event
              (id, tenant_id, branch_id, sequence_no, occurred_at, ingested_at, actor_type, actor_id,
               scope_kind, authorization_epoch, action, target_type, target_id, outcome,
               correlation_id, channel, schema_version)
            values (?, ?, null, ?, current_timestamp, current_timestamp, 'USER', ?, 'ORGANIZATION',
                    0, ?, ?, ?, 'SUCCESS', ?, 'BROWSER', 1)
            """).params(id, owner.tenant(), sequence, owner.user(), action, targetType, target, correlation).update();
    return id;
  }

  private void insertOutbox(JdbcClient database, UUID tenant, UUID id, String type, UUID aggregate) {
    database.sql("""
            insert into outbox_event
              (id, tenant_id, branch_id, event_type, schema_version, aggregate_type, aggregate_id,
               aggregate_version, occurred_at, correlation_id, state, attempt_count, next_attempt_at)
            select ?, ?, null, ?, 1, 'AUDIT_EVENT', ?, 1, occurred_at, correlation_id, 'PENDING', 0, current_timestamp
            from audit_event where id = ?
            """).params(id, tenant, type, aggregate, aggregate).update();
  }

  private void assertAppendOnlyRejected(Executable statement) {
    var failure = assertThrows(DataAccessException.class, statement);
    assertEquals("55000", assertInstanceOf(SQLException.class, failure.getMostSpecificCause()).getSQLState());
  }

  private void assertSqlState(String expected, Executable statement) {
    var failure = assertThrows(DataIntegrityViolationException.class, statement);
    assertEquals(expected, assertInstanceOf(SQLException.class, failure.getMostSpecificCause()).getSQLState());
  }

  private long count(String sql, Object... parameters) {
    return jdbc.sql(sql).params(parameters).query(Long.class).single();
  }

  private void assertCatalogEvidence(long expected) {
    assertEquals(expected, count("select count(*) from catalog_change where tenant_id = ?", identity.tenant()));
    assertEquals(expected, count("select count(*) from audit_event where tenant_id = ? and action = 'CATALOG_CHANGED'",
        identity.tenant()));
    assertEquals(expected, count("select count(*) from outbox_event where tenant_id = ? and event_type = 'CATALOG_CHANGED'",
        identity.tenant()));
    assertEquals(expected, count("select count(*) from command_receipt where tenant_id = ? and operation like 'CATALOG_%'",
        identity.tenant()));
    assertEquals(expected, count("""
            select count(*) from catalog_change c
            join audit_event a on a.tenant_id = c.tenant_id and a.target_id = c.id
              and a.target_type = 'CATALOG_CHANGE' and a.action = 'CATALOG_CHANGED'
            join outbox_event o on o.tenant_id = a.tenant_id and o.id = a.id and o.aggregate_id = a.id
              and o.event_type = 'CATALOG_CHANGED' and o.correlation_id = a.correlation_id
            where c.tenant_id = ? and c.correlation_id = a.correlation_id
            """, identity.tenant()));
  }

  private List<Attempt> race(Supplier<MutationResult> first, Supplier<MutationResult> second) throws Exception {
    var actor = identity.actor();
    var ready = new CountDownLatch(2);
    var start = new CountDownLatch(1);
    var executor = Executors.newFixedThreadPool(2);
    var futures = new ArrayList<Future<Attempt>>();
    try {
      for (var mutation : List.of(first, second)) {
        futures.add(executor.submit(() -> {
          ready.countDown();
          assertTrue(start.await(10, TimeUnit.SECONDS), "Concurrent catalog mutation did not start");
          return asActor(actor, () -> {
            try {
              return new Attempt(mutation.get(), null);
            } catch (CatalogException exception) {
              return new Attempt(null, exception);
            }
          });
        }));
      }
      assertTrue(ready.await(10, TimeUnit.SECONDS), "Both catalog workers must be ready");
      start.countDown();
      var deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
      var results = new ArrayList<Attempt>();
      for (var future : futures) {
        results.add(future.get(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS));
      }
      return List.copyOf(results);
    } finally {
      start.countDown();
      for (var future : futures) {
        future.cancel(true);
      }
      executor.shutdownNow();
      assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS), "Catalog workers must terminate");
    }
  }

  private MutationResult singleSuccess(List<Attempt> results, String code, int status) {
    var successes = results.stream().filter(result -> result.result() != null).toList();
    var failures = results.stream().filter(result -> result.failure() != null).toList();
    assertEquals(1, successes.size());
    assertEquals(1, failures.size());
    assertEquals(code, failures.getFirst().failure().code());
    assertEquals(status, failures.getFirst().failure().status());
    return successes.getFirst().result();
  }

  private <T> T asActor(BrowserActor actor, Supplier<T> invocation) {
    var previous = SecurityContextHolder.getContext();
    var context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of()));
    SecurityContextHolder.setContext(context);
    try {
      return invocation.get();
    } finally {
      SecurityContextHolder.clearContext();
      SecurityContextHolder.setContext(previous);
    }
  }

  private record Identity(UUID user, UUID tenant, BrowserActor actor) {}

  private record Attempt(MutationResult result, CatalogException failure) {}
}
