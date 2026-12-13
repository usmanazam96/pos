package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.pos.access.application.BrowserActor;
import com.pos.access.application.BrowserSessionService;
import com.pos.access.application.CredentialAuthenticationService.AuthenticatedUser;
import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.domain.TrackingPolicy.BaseKind;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.catalog.domain.TrackingPolicy.TrackingMode;
import com.pos.catalog.infrastructure.CatalogRepository;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:catalog-variant-tracking;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CatalogVariantTrackingTest {

  @Autowired CatalogService catalog;
  @Autowired CatalogRepository repository;
  @Autowired JdbcClient jdbc;
  @Autowired BrowserSessionService sessions;
  @Autowired MockMvc mvc;
  @Autowired JsonMapper json;
  private UUID tenant;
  private UUID user;
  private UUID role;
  private UUID product;
  private UUID variant;
  private UUID base;
  private UUID pack;
  private Cookie cookie;
  private String csrf;
  private int initialEvidence;

  @BeforeEach
  void fixture() {
    tenant = UUID.randomUUID(); user = UUID.randomUUID(); role = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Tracking test')").param(tenant).update();
    jdbc.sql("insert into app_user values (?, ?, 'Operator', 'unused', true)")
        .params(user, user + "@example.test").update();
    jdbc.sql("insert into app_user_business values (?, ?, 0)").params(user, tenant).update();
    jdbc.sql("insert into access_role values (?, ?, 'Tracking test', true, 0)").params(role, tenant).update();
    for (var permission : List.of("catalog.read", "catalog.manage", "catalog.units.manage", "catalog.history.read")) {
      jdbc.sql("insert into access_role_permission values (?, ?)").params(role, permission).update();
    }
    grant(role);
    authenticate();
    var category = catalog.createCategory(UUID.randomUUID(), new CategoryInput("Groceries", null, null));
    product = catalog.createProduct(UUID.randomUUID(), new ProductInput("TRACKED", Map.of("en", "Tracked item"), "",
        category.id(), null, null, ProductType.STOCKED_GOOD)).id();
    base = catalog.createUnit(UUID.randomUUID(), new UnitInput("EA", Dimension.COUNT, 0, false)).id();
    pack = catalog.createUnit(UUID.randomUUID(), new UnitInput("PACK", Dimension.COUNT, 0, false)).id();
    variant = catalog.createVariant(product, 0, UUID.randomUUID(), new VariantInput("TRACKED-PLAIN", Map.of(), base)).id();
    initialEvidence = count("catalog_change");
    SecurityContextHolder.clearContext();
    var pre = sessions.createPreSession();
    var authenticated = sessions.createAuthenticatedSession(pre.sessionId(), new AuthenticatedUser(user, "Operator"));
    selectContext(authenticated.sessionId(), tenant, null);
  }

  @AfterEach
  void clearIdentity() { SecurityContextHolder.clearContext(); }

  @Test
  void absentPolicyIsExplicitAndReadOnlyWithParentEtagAndClosedProjection() throws Exception {
    revoke("catalog.manage"); revoke("catalog.units.manage"); revoke("catalog.history.read");
    var detail = body(tracking().andExpect(status().isOk()).andExpect(header().string("ETag", "\"1\""))
        .andExpect(header().string("Cache-Control", "no-store")).andExpect(header().string("Vary", "Cookie")));
    assertEquals(4, detail.size());
    assertEquals(variant.toString(), detail.path("variantId").asString());
    assertEquals(product.toString(), detail.path("productId").asString());
    assertEquals(1, detail.path("version").asLong());
    assertTrue(detail.path("policy").isNull());
    assertEquals(0, count("catalog_tracking_policy")); assertEquals(0, count("catalog_variant_unit"));
    assertEvidence(0);
  }

  @Test
  void fullReplacementRetainsPolicyIdentityAdvancesOnlyParentAndClearsOptionalShelfLife() throws Exception {
    var lot = input(BaseKind.PIECE, TrackingMode.LOT);
    lot.put("expiryRequired", true); lot.put("shelfLifeDays", 365);
    lot.put("minimumRemainingDays", 14); lot.put("nearExpiryDays", 30);
    save(1, UUID.randomUUID(), lot).andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(product.toString())).andExpect(jsonPath("$.version").value(2))
        .andExpect(jsonPath("$.status").value("DRAFT")).andExpect(header().string("ETag", "\"2\""))
        .andExpect(header().doesNotExist("Location")).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(header().string("Vary", "Cookie"));
    var first = body(tracking().andExpect(header().string("ETag", "\"2\""))).path("policy");
    assertEquals(11, first.size()); assertEquals(variant.toString(), first.path("variantId").asString());
    assertEquals("PIECE", first.path("baseKind").asString()); assertEquals("LOT", first.path("trackingMode").asString());
    assertTrue(first.path("expiryRequired").asBoolean()); assertEquals(365, first.path("shelfLifeDays").asInt());
    assertEquals(14, first.path("minimumRemainingDays").asInt()); assertEquals(30, first.path("nearExpiryDays").asInt());
    assertFalse(first.path("variableWeight").asBoolean()); assertFalse(first.path("historicalUsed").asBoolean());
    assertEquals(0, first.path("version").asLong()); assertNotNull(UUID.fromString(first.path("id").asString()));
    save(2, UUID.randomUUID(), input()).andExpect(status().isOk()).andExpect(header().string("ETag", "\"3\""));
    var second = body(tracking()).path("policy");
    assertEquals(first.path("id"), second.path("id")); assertEquals(1, second.path("version").asLong());
    assertEquals("NONE", second.path("trackingMode").asString()); assertTrue(second.path("shelfLifeDays").isNull());
    assertEquals(0, second.path("nearExpiryDays").asInt());
    save(3, UUID.randomUUID(), input()).andExpect(status().isOk()).andExpect(header().string("ETag", "\"4\""));
    assertEquals(2, body(tracking()).path("policy").path("version").asLong());
    mvc.perform(get("/api/v1/catalog/variants/" + variant).cookie(cookie))
        .andExpect(status().isOk()).andExpect(header().string("ETag", "\"0\""))
        .andExpect(jsonPath("$.version").value(0)).andExpect(jsonPath("$.trackingPolicy").doesNotExist());
    mvc.perform(get("/api/v1/catalog/products/" + product).cookie(cookie))
        .andExpect(status().isOk()).andExpect(header().string("ETag", "\"4\""))
        .andExpect(jsonPath("$.variants[0].version").value(0));
    assertEquals(1, count("catalog_tracking_policy")); assertEquals(0, count("catalog_variant_unit")); assertEvidence(3);
  }

  @Test
  void lotTrackedVariableWeightMassAllowsCompatiblePhysicalMappingsInBothOrders() throws Exception {
    setBase("KG", Dimension.MASS, 3, true);
    var grams = insertUnit("G", Dimension.MASS, 0, false);
    mapping(grams, 1, mappingInput("0.001", false)).andExpect(status().isOk());
    var policy = input(BaseKind.MASS, TrackingMode.LOT);
    policy.put("expiryRequired", true); policy.put("shelfLifeDays", 90);
    policy.put("minimumRemainingDays", 7); policy.put("nearExpiryDays", 14); policy.put("variableWeight", true);
    save(2, UUID.randomUUID(), policy).andExpect(status().isOk());
    mapping(grams, 3, mappingInput("0.001", false)).andExpect(status().isOk());
    tracking().andExpect(status().isOk()).andExpect(header().string("ETag", "\"4\""))
        .andExpect(jsonPath("$.policy.baseKind").value("MASS")).andExpect(jsonPath("$.policy.trackingMode").value("LOT"))
        .andExpect(jsonPath("$.policy.variableWeight").value(true)).andExpect(jsonPath("$.policy.version").value(0));
    mvc.perform(get("/api/v1/catalog/variants/" + variant + "/units/" + grams + "/conversion")
        .cookie(cookie).param("quantity", "750")).andExpect(status().isOk())
        .andExpect(jsonPath("$.baseQuantity").value("0.75"));
    assertEvidence(3);
  }

  @Test
  void countClassificationIsExplicitForCustomCodesAndPhysicalKindsMatchDimensions() throws Exception {
    setBase("CUSTOM-BOX", Dimension.COUNT, 0, false);
    save(1, UUID.randomUUID(), input(BaseKind.PIECE, TrackingMode.SERIAL)).andExpect(status().isOk());
    save(2, UUID.randomUUID(), input(BaseKind.PACK, TrackingMode.NONE)).andExpect(status().isOk());
    tracking().andExpect(jsonPath("$.policy.baseKind").value("PACK"));
    long version = 3;
    for (var kind : List.of(BaseKind.MASS, BaseKind.VOLUME, BaseKind.LENGTH)) {
      setBase("CUSTOM-" + kind, Dimension.valueOf(kind.name()), 2, true);
      save(version++, UUID.randomUUID(), input(kind, TrackingMode.LOT)).andExpect(status().isOk());
      tracking().andExpect(jsonPath("$.policy.baseKind").value(kind.name()));
    }
    assertEvidence(5);
  }

  @Test
  void historyRecordsOnlyOneBoundedPolicyChangeAndParentVersionPerWrite() throws Exception {
    var policy = input(); policy.put("reason", "\u2003Re\u0301vise\u0301\u2003");
    save(1, UUID.randomUUID(), policy).andExpect(status().isOk());
    var first = body(tracking()).path("policy");
    var initialHistory = body(history()).path("items").get(0);
    assertEquals("Révisé", initialHistory.path("safeReason").asString());
    assertEquals("UPDATED", initialHistory.path("action").asString());
    assertEquals(1, initialHistory.path("fromVersion").asLong()); assertEquals(2, initialHistory.path("toVersion").asLong());
    assertEquals(2, initialHistory.path("changes").size());
    var added = change(initialHistory, "trackingPolicy");
    assertTrue(added.path("before").isNull()); assertEquals(first, added.path("after"));
    var revision = change(initialHistory, "version");
    assertEquals(1, revision.path("before").asLong()); assertEquals(2, revision.path("after").asLong());
    save(2, UUID.randomUUID(), input(BaseKind.PIECE, TrackingMode.LOT)).andExpect(status().isOk());
    var replacementHistory = body(history()).path("items").get(0);
    assertEquals(2, replacementHistory.path("fromVersion").asLong()); assertEquals(3, replacementHistory.path("toVersion").asLong());
    assertEquals(2, replacementHistory.path("changes").size());
    var replaced = change(replacementHistory, "trackingPolicy");
    assertEquals(first, replaced.path("before")); assertEquals(body(tracking()).path("policy"), replaced.path("after"));
    assertEquals(11, replaced.path("after").size());
    assertEquals(0, jdbc.sql("select count(*) from catalog_change where tenant_id = ? and resource_id = ?")
        .params(tenant, variant).query(Integer.class).single());
    assertEvidence(2);
  }

  @Test
  void missingAndNullRequiredPolicyFieldsAreSemanticErrorsWithoutDefaults() throws Exception {
    for (var field : List.of("baseKind", "trackingMode", "expiryRequired", "minimumRemainingDays", "nearExpiryDays", "variableWeight")) {
      var policy = input(); policy.remove(field);
      rejected(policy, "INVALID_TRACKING_POLICY");
      policy.put(field, null); rejected(policy, "INVALID_TRACKING_POLICY");
    }
    assertAbsentAndUnchanged();
    var optional = input(); optional.put("shelfLifeDays", null);
    save(1, UUID.randomUUID(), optional).andExpect(status().isOk());
    tracking().andExpect(jsonPath("$.policy.version").value(0)); assertEvidence(1);
  }

  @Test
  void dayValuesRejectInvalidSemanticsWithoutWritingEvidence() throws Exception {
    for (var field : List.of("minimumRemainingDays", "nearExpiryDays")) {
      rejected(changed(input(), field, -1), "INVALID_TRACKING_POLICY");
      rejected(changed(input(), field, Integer.MIN_VALUE), "INVALID_TRACKING_POLICY");
    }
    for (var days : List.of(0, -1, Integer.MIN_VALUE)) {
      rejected(changed(input(), "shelfLifeDays", days), "INVALID_TRACKING_POLICY");
    }
    assertAbsentAndUnchanged();
  }

  @Test
  void dayFieldsRejectStringsFloatingTokensOverflowAndOtherJsonTypesAsInvalidRequest() throws Exception {
    for (var field : List.of("shelfLifeDays", "minimumRemainingDays", "nearExpiryDays")) {
      for (var value : List.of("1", "1.0", new BigDecimal("1.0"), new BigDecimal("1.5"),
          2147483648L, true, List.of(1), Map.of("days", 1))) {
        transportRejected(changed(input(), field, value));
      }
    }
    assertAbsentAndUnchanged();
  }

  @Test
  void booleanFieldsRequireJsonBooleansAndEnumsRequireNamesNotOrdinals() throws Exception {
    for (var field : List.of("expiryRequired", "variableWeight")) {
      for (var value : List.of("true", "false", 0, 1, List.of(true), Map.of("value", true))) {
        transportRejected(changed(input(), field, value));
      }
    }
    for (var field : List.of("baseKind", "trackingMode")) {
      for (var value : List.of("UNKNOWN", "none", 0, 1, "0", "1", List.of("NONE"), Map.of("name", "NONE"))) {
        transportRejected(changed(input(), field, value));
      }
    }
    assertAbsentAndUnchanged();
  }

  @Test
  void malformedAndUnknownJsonFieldsCannotAssignServerOwnedState() throws Exception {
    for (var field : List.of("id", "variantId", "tenantId", "version", "historicalUsed", "status", "stock", "policy")) {
      transportRejected(changed(input(), field, false));
    }
    for (var malformed : List.of("{", "[]", "null", "{\"trackingMode\":}")) {
      mvc.perform(write(variant, 1, UUID.randomUUID()).content(malformed))
          .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }
    assertAbsentAndUnchanged();
  }

  @Test
  void reasonValidationKeepsCatalogTextErrorCodeAndRejectsMissingBlankControlsAndOversize() throws Exception {
    var missing = input(); missing.remove("reason"); rejected(missing, "INVALID_CATALOG_INPUT");
    rejected(changed(input(), "reason", null), "INVALID_CATALOG_INPUT");
    for (var reason : List.of("", " \u2003 ", "Invalid\nreason", "x".repeat(501))) {
      rejected(changed(input(), "reason", reason), "INVALID_CATALOG_INPUT");
    }
    assertAbsentAndUnchanged();
    save(1, UUID.randomUUID(), changed(input(), "reason", "x".repeat(500))).andExpect(status().isOk());
    assertEvidence(1);
  }

  @Test
  void requiredExpiryNeedsLotTrackingAndSerialNeedsPieceNonfractionalBase() throws Exception {
    rejected(changed(input(), "expiryRequired", true), "INVALID_TRACKING_POLICY");
    rejected(changed(input(BaseKind.PIECE, TrackingMode.SERIAL), "expiryRequired", true), "INVALID_TRACKING_POLICY");
    for (var mode : List.of(TrackingMode.SERIAL, TrackingMode.LOT_AND_SERIAL)) {
      rejected(input(BaseKind.PACK, mode), "INVALID_TRACKING_POLICY");
    }
    setBase("FRACTIONAL-PIECE", Dimension.COUNT, 1, true);
    rejected(input(BaseKind.PIECE, TrackingMode.SERIAL), "INVALID_TRACKING_POLICY");
    rejected(input(BaseKind.PIECE, TrackingMode.LOT_AND_SERIAL), "INVALID_TRACKING_POLICY");
    setBase("KG", Dimension.MASS, 3, true);
    rejected(input(BaseKind.MASS, TrackingMode.SERIAL), "INVALID_TRACKING_POLICY");
    assertAbsentAndUnchanged();
    setBase("EA", Dimension.COUNT, 0, false);
    var both = input(BaseKind.PIECE, TrackingMode.LOT_AND_SERIAL); both.put("expiryRequired", true);
    save(1, UUID.randomUUID(), both).andExpect(status().isOk()); assertEvidence(1);
  }

  @Test
  void nonStockServiceAllowsOnlyNoneWithoutExpiryDaysOrWeight() throws Exception {
    jdbc.sql("update catalog_product set product_type = 'NON_STOCK_SERVICE' where id = ?").param(product).update();
    for (var mode : List.of(TrackingMode.LOT, TrackingMode.SERIAL, TrackingMode.LOT_AND_SERIAL)) {
      rejected(input(BaseKind.PIECE, mode), "INVALID_TRACKING_POLICY");
    }
    for (var field : List.of("expiryRequired", "variableWeight")) {
      rejected(changed(input(), field, true), "INVALID_TRACKING_POLICY");
    }
    for (var field : List.of("shelfLifeDays", "minimumRemainingDays", "nearExpiryDays")) {
      rejected(changed(input(), field, 1), "INVALID_TRACKING_POLICY");
    }
    assertAbsentAndUnchanged();
    save(1, UUID.randomUUID(), input()).andExpect(status().isOk()); assertEvidence(1);
  }

  @Test
  void variableWeightRequiresStockedFractionalMassWithPositivePrecision() throws Exception {
    rejected(changed(input(), "variableWeight", true), "INVALID_TRACKING_POLICY");
    setBase("L", Dimension.VOLUME, 3, true);
    rejected(changed(input(BaseKind.VOLUME, TrackingMode.NONE), "variableWeight", true), "INVALID_TRACKING_POLICY");
    setBase("KG", Dimension.MASS, 0, false);
    var weight = changed(input(BaseKind.MASS, TrackingMode.NONE), "variableWeight", true);
    rejected(weight, "INVALID_TRACKING_POLICY");
    setBase("KG", Dimension.MASS, 0, true);
    rejected(weight, "INVALID_TRACKING_POLICY");
    setBase("KG", Dimension.MASS, 3, true);
    jdbc.sql("update catalog_product set product_type = 'NON_STOCK_SERVICE' where id = ?").param(product).update();
    rejected(weight, "INVALID_TRACKING_POLICY"); assertAbsentAndUnchanged();
  }

  @Test
  void explicitKindsMustMatchBaseDimensionAndCanonicalPhysicalCodesCannotLie() throws Exception {
    for (var kind : List.of(BaseKind.MASS, BaseKind.VOLUME, BaseKind.LENGTH)) {
      rejected(input(kind, TrackingMode.NONE), "INVALID_TRACKING_POLICY");
    }
    for (var dimension : List.of(Dimension.MASS, Dimension.VOLUME, Dimension.LENGTH)) {
      setBase("CUSTOM", dimension, 2, true);
      for (var kind : BaseKind.values()) {
        if (!kind.name().equals(dimension.name())) { rejected(input(kind, TrackingMode.NONE), "INVALID_TRACKING_POLICY"); }
      }
    }
    for (var code : List.of("KG", "G", "L", "ML", "M", "CM")) {
      setBase(code, Dimension.COUNT, 0, false);
      rejected(input(), "INCOMPATIBLE_DIMENSION");
    }
    assertAbsentAndUnchanged();
  }

  @Test
  void inactiveBaseCannotReceivePolicyEvenWhenItsDimensionIsOtherwiseValid() throws Exception {
    jdbc.sql("update catalog_unit set active = false where id = ?").param(base).update();
    rejected(input(), "INACTIVE_UNIT"); assertAbsentAndUnchanged();
  }

  @Test
  void serialPolicyChecksExistingMappingsAndLaterMappingWritesCheckPolicy() throws Exception {
    var fractional = insertUnit("FRACTIONAL-PACK", Dimension.COUNT, 1, true);
    mapping(fractional, 1, mappingInput("10", false)).andExpect(status().isOk());
    save(2, UUID.randomUUID(), input(BaseKind.PIECE, TrackingMode.SERIAL)).andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("INVALID_TRACKING_POLICY"));
    assertEquals(0, count("catalog_tracking_policy")); assertParentVersion(2); assertEvidence(1);
    mapping(fractional, 2, mappingInput("10", true)).andExpect(status().isOk());
    save(3, UUID.randomUUID(), input(BaseKind.PIECE, TrackingMode.SERIAL)).andExpect(status().isOk());
    var stored = body(tracking());
    mapping(fractional, 4, mappingInput("10", false)).andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("INVALID_TRACKING_POLICY"));
    mapping(pack, 4, mappingInput("0.5", true)).andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("INVALID_TRACKING_POLICY"));
    assertEquals(stored, body(tracking())); assertEquals(1, count("catalog_variant_unit")); assertEvidence(3);
    mapping(pack, 4, mappingInput("6", false)).andExpect(status().isOk());
    assertEvidence(4);
  }

  @Test
  void serialPolicyRejectsNonintegerFactorAlreadyStoredByOwner() throws Exception {
    repository.saveVariantUnit(tenant, new VariantUnit(UUID.randomUUID(), variant, pack,
        "0.5", true, true, true, false, 0), null, Instant.parse("2026-01-01T00:00:00Z"));
    rejected(input(BaseKind.PIECE, TrackingMode.SERIAL), "INVALID_TRACKING_POLICY");
    assertEquals(0, count("catalog_tracking_policy")); assertParentVersion(1); assertEvidence(0);
  }

  @Test
  void variableWeightRejectsPreviouslyConfiguredCountPackagingEvenWhenDisabled() throws Exception {
    setBase("KG", Dimension.MASS, 3, true);
    var disabled = mappingInput("25", true); disabled.put("saleAllowed", false); disabled.put("purchaseAllowed", false);
    mapping(pack, 1, disabled).andExpect(status().isOk());
    save(2, UUID.randomUUID(), changed(input(BaseKind.MASS, TrackingMode.NONE), "variableWeight", true))
        .andExpect(status().is(422)).andExpect(jsonPath("$.code").value("INVALID_TRACKING_POLICY"));
    assertEquals(0, count("catalog_tracking_policy")); assertParentVersion(2); assertEvidence(1);
  }

  @Test
  void installedVariableWeightRejectsNewCountPackagingEvenWhenDisabled() throws Exception {
    setBase("KG", Dimension.MASS, 3, true);
    save(1, UUID.randomUUID(), changed(input(BaseKind.MASS, TrackingMode.NONE), "variableWeight", true))
        .andExpect(status().isOk());
    var before = body(tracking());
    var disabled = mappingInput("25", true); disabled.put("saleAllowed", false); disabled.put("purchaseAllowed", false);
    mapping(pack, 2, disabled).andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("INVALID_TRACKING_POLICY"));
    assertEquals(before, body(tracking())); assertEquals(0, count("catalog_variant_unit")); assertEvidence(1);
  }

  @Test
  void historicalPolicyCannotBeReplacedEvenByAnUnchangedInput() throws Exception {
    var key = UUID.randomUUID();
    var original = body(save(1, key, input()).andExpect(status().isOk()));
    jdbc.sql("update catalog_tracking_policy set historical_used = true where tenant_id = ?").param(tenant).update();
    var before = body(tracking().andExpect(jsonPath("$.policy.historicalUsed").value(true)));
    save(2, UUID.randomUUID(), input()).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("TRACKING_MIGRATION_REQUIRED"));
    save(2, UUID.randomUUID(), input(BaseKind.PIECE, TrackingMode.LOT)).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("TRACKING_MIGRATION_REQUIRED"));
    assertEquals(original, body(save(1, key, input()).andExpect(status().isOk()).andExpect(header().string("ETag", "\"2\""))));
    assertEquals(before, body(tracking())); assertEvidence(1);
  }

  @Test
  void anyHistoricallyUsedMappingBlocksFirstPolicyAndLaterPolicyReplacement() throws Exception {
    var disabled = mappingInput("6", true); disabled.put("saleAllowed", false); disabled.put("purchaseAllowed", false);
    mapping(pack, 1, disabled).andExpect(status().isOk());
    jdbc.sql("update catalog_variant_unit set historical_used = true where tenant_id = ?").param(tenant).update();
    save(2, UUID.randomUUID(), input()).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("TRACKING_MIGRATION_REQUIRED"));
    assertEquals(0, count("catalog_tracking_policy")); assertParentVersion(2); assertEvidence(1);
    jdbc.sql("update catalog_variant_unit set historical_used = false where tenant_id = ?").param(tenant).update();
    save(2, UUID.randomUUID(), input()).andExpect(status().isOk());
    jdbc.sql("update catalog_variant_unit set historical_used = true where tenant_id = ?").param(tenant).update();
    var before = body(tracking());
    save(3, UUID.randomUUID(), input(BaseKind.PIECE, TrackingMode.LOT)).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("TRACKING_MIGRATION_REQUIRED"));
    assertEquals(before, body(tracking())); assertEvidence(2);
  }

  @Test
  void replayPreservesOriginalResponseAfterPolicyMappingAndProductEditsAndBindsEntireIntent() throws Exception {
    var key = UUID.randomUUID(); var policy = changed(input(), "reason", "\u2003Re\u0301vise\u0301 ");
    var original = body(save(1, key, policy).andExpect(status().isOk()));
    mapping(pack, 2, mappingInput("6", true)).andExpect(status().isOk());
    mapping(pack, 3, mappingInput("12", true)).andExpect(status().isOk());
    save(4, UUID.randomUUID(), input(BaseKind.PIECE, TrackingMode.LOT)).andExpect(status().isOk());
    var detail = body(mvc.perform(get("/api/v1/catalog/products/" + product).cookie(cookie)).andExpect(status().isOk()));
    mvc.perform(patch("/api/v1/catalog/products/" + product).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", csrf).header("Idempotency-Key", UUID.randomUUID()).header("If-Match", "\"5\"")
        .contentType("application/json").content(json.writeValueAsString(Map.of("names", Map.of("en", "Renamed"),
            "categoryId", detail.path("categoryId").asString(), "reason", "Reviewed description"))))
        .andExpect(status().isOk());
    var otherVariant = body(mvc.perform(post("/api/v1/catalog/products/" + product + "/variants").cookie(cookie)
        .header("Origin", "https://localhost:5173").header("X-CSRF-Token", csrf)
        .header("Idempotency-Key", UUID.randomUUID()).header("If-Match", "\"6\"").contentType("application/json")
        .content(json.writeValueAsString(Map.of("sku", "TRACKED-OTHER", "attributes", Map.of("model", "Other"), "baseUnitId", base))))
        .andExpect(status().isCreated())).path("id").asString();
    var normalized = changed(input(), "reason", "Révisé");
    assertEquals(original, body(save(1, key, normalized).andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"2\"")).andExpect(header().doesNotExist("Location"))));
    save(1, key, changed(normalized, "trackingMode", "LOT")).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_MISMATCH"));
    save(1, key, changed(normalized, "reason", "Different intent")).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_MISMATCH"));
    save(2, key, normalized).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_MISMATCH"));
    save(UUID.fromString(otherVariant), 1, key, normalized).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_MISMATCH"));
    save(1, UUID.randomUUID(), normalized).andExpect(status().isPreconditionFailed())
        .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    tracking().andExpect(header().string("ETag", "\"7\""))
        .andExpect(jsonPath("$.policy.trackingMode").value("LOT")).andExpect(jsonPath("$.policy.version").value(1));
    assertEquals(1, count("catalog_tracking_policy")); assertEvidence(6);
  }

  @Test
  void requiresParentPreconditionAndExactlyOneUuidCommandKey() throws Exception {
    mvc.perform(command(variant).header("Idempotency-Key", UUID.randomUUID()).content(json.writeValueAsString(input())))
        .andExpect(status().is(428)).andExpect(jsonPath("$.code").value("PRECONDITION_REQUIRED"));
    for (var tag : List.of("*", "1", "W/\"1\"", "\"-1\"", "\"1\",\"2\"", "\"9223372036854775808\"")) {
      mvc.perform(command(variant).header("Idempotency-Key", UUID.randomUUID()).header("If-Match", tag)
          .content(json.writeValueAsString(input()))).andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("INVALID_PRECONDITION"));
    }
    mvc.perform(command(variant).header("Idempotency-Key", UUID.randomUUID()).header("If-Match", "\"1\"", "\"1\"")
        .content(json.writeValueAsString(input()))).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_PRECONDITION"));
    mvc.perform(command(variant).header("If-Match", "\"1\"").content(json.writeValueAsString(input())))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
    mvc.perform(command(variant).header("If-Match", "\"1\"").header("Idempotency-Key", "not-a-uuid")
        .content(json.writeValueAsString(input()))).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));
    mvc.perform(write(variant, 1, UUID.randomUUID()).header("Idempotency-Key", UUID.randomUUID())
        .content(json.writeValueAsString(input()))).andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("INVALID_IDEMPOTENCY_KEY"));
    save(0, UUID.randomUUID(), input()).andExpect(status().isPreconditionFailed())
        .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    assertAbsentAndUnchanged();
  }

  @Test
  void bothRoutesRejectEveryQueryParameterIncludingBranchAndTenantHints() throws Exception {
    for (var name : List.of("branchId", "tenantId", "limit", "trackingMode")) {
      mvc.perform(get(path(variant)).cookie(cookie).param(name, UUID.randomUUID().toString()))
          .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_QUERY"));
      mvc.perform(write(variant, 1, UUID.randomUUID()).param(name, "ignored").content(json.writeValueAsString(input())))
          .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_QUERY"));
    }
    assertAbsentAndUnchanged();
  }

  @Test
  void browserSessionOriginAndCsrfAreMandatoryForWrites() throws Exception {
    mvc.perform(get(path(variant))).andExpect(status().isUnauthorized());
    mvc.perform(put(path(variant)).header("Origin", "https://localhost:5173").header("X-CSRF-Token", csrf)
        .header("If-Match", "\"1\"").header("Idempotency-Key", UUID.randomUUID())
        .contentType("application/json").content(json.writeValueAsString(input()))).andExpect(status().isUnauthorized());
    mvc.perform(put(path(variant)).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("If-Match", "\"1\"").header("Idempotency-Key", UUID.randomUUID())
        .contentType("application/json").content(json.writeValueAsString(input()))).andExpect(status().isForbidden());
    mvc.perform(put(path(variant)).cookie(cookie).header("X-CSRF-Token", csrf)
        .header("If-Match", "\"1\"").header("Idempotency-Key", UUID.randomUUID())
        .contentType("application/json").content(json.writeValueAsString(input()))).andExpect(status().isForbidden());
    mvc.perform(put(path(variant)).cookie(cookie).header("Origin", "https://untrusted.example").header("X-CSRF-Token", csrf)
        .header("If-Match", "\"1\"").header("Idempotency-Key", UUID.randomUUID())
        .contentType("application/json").content(json.writeValueAsString(input()))).andExpect(status().isForbidden());
    mvc.perform(put(path(variant)).cookie(cookie).header("Origin", "https://localhost:5173").header("X-CSRF-Token", "invalid")
        .header("If-Match", "\"1\"").header("Idempotency-Key", UUID.randomUUID())
        .contentType("application/json").content(json.writeValueAsString(input()))).andExpect(status().isForbidden());
    assertAbsentAndUnchanged();
  }

  @Test
  void writeNeedsOnlyCurrentCatalogManageAndReplayRechecksRevocation() throws Exception {
    revoke("catalog.units.manage"); revoke("catalog.read"); revoke("catalog.history.read");
    var key = UUID.randomUUID();
    save(1, key, input()).andExpect(status().isOk());
    save(1, key, input()).andExpect(status().isOk());
    tracking().andExpect(status().isForbidden());
    revoke("catalog.manage");
    save(1, key, input()).andExpect(status().isForbidden());
    save(2, UUID.randomUUID(), input()).andExpect(status().isForbidden());
    assertParentVersion(2); assertEquals(1, count("catalog_tracking_policy")); assertEvidence(1);
  }

  @Test
  void readPermissionDoesNotGrantWriteAndServiceMethodsEnforceLivePermissions() throws Exception {
    authenticate();
    assertNull(catalog.variantTracking(variant).policy());
    var result = catalog.setVariantTracking(variant, 1, UUID.randomUUID(), new VariantTrackingInput(
        BaseKind.PIECE, TrackingMode.NONE, false, null, 0, 0, false, "Reviewed tracking policy"));
    assertEquals(product, result.id()); assertEquals(2, result.version());
    assertEquals(0, catalog.variantTracking(variant).policy().version());
    revoke("catalog.manage");
    assertThrows(AccessDeniedException.class, () -> catalog.setVariantTracking(variant, 2, UUID.randomUUID(),
        new VariantTrackingInput(BaseKind.PIECE, TrackingMode.NONE, false, null, 0, 0, false, "Denied")));
    SecurityContextHolder.clearContext();
    tracking().andExpect(status().isOk());
    save(2, UUID.randomUUID(), input()).andExpect(status().isForbidden());
    revoke("catalog.read"); authenticate();
    assertThrows(AccessDeniedException.class, () -> catalog.variantTracking(variant));
    SecurityContextHolder.clearContext();
    tracking().andExpect(status().isForbidden()); assertEvidence(1);
  }

  @Test
  void branchScopedGrantsDoNotAuthorizeOrganizationPolicyReadsOrWrites() throws Exception {
    var branch = UUID.randomUUID();
    jdbc.sql("insert into branch values (?, ?, 'Tracking branch')").params(branch, tenant).update();
    jdbc.sql("insert into app_user_branch values (?, ?)").params(user, branch).update();
    jdbc.sql("update user_role_grant set scope_kind = 'BRANCH', branch_id = ? where role_id = ?").params(branch, role).update();
    selectContext(cookie.getValue(), tenant, branch);
    tracking().andExpect(status().isForbidden());
    save(1, UUID.randomUUID(), input()).andExpect(status().isForbidden());
    assertEquals(0, count("catalog_tracking_policy")); assertParentVersion(1); assertEvidence(0);
  }

  @Test
  void unknownAndCrossTenantVariantsAreNotFoundOnReadAndWriteWithoutEvidence() throws Exception {
    save(1, UUID.randomUUID(), input()).andExpect(status().isOk());
    var otherTenant = UUID.randomUUID(); var otherRole = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Other tracking merchant')").param(otherTenant).update();
    jdbc.sql("insert into app_user_business values (?, ?, 0)").params(user, otherTenant).update();
    jdbc.sql("insert into access_role values (?, ?, 'Other tracking role', true, 0)").params(otherRole, otherTenant).update();
    for (var permission : List.of("catalog.read", "catalog.manage")) {
      jdbc.sql("insert into access_role_permission values (?, ?)").params(otherRole, permission).update();
    }
    grant(otherRole); selectContext(cookie.getValue(), otherTenant, null);
    for (var id : List.of(variant, UUID.randomUUID())) {
      var problem = body(mvc.perform(get(path(id)).cookie(cookie)).andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("NOT_FOUND")));
      assertFalse(problem.toString().contains(product.toString()));
      save(id, 2, UUID.randomUUID(), input()).andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
    for (var table : List.of("catalog_tracking_policy", "catalog_change", "command_receipt")) {
      assertEquals(0, jdbc.sql("select count(*) from " + table + " where tenant_id = ?")
          .param(otherTenant).query(Integer.class).single(), table);
    }
    assertEquals(0, jdbc.sql("select count(*) from audit_event where tenant_id = ? and action = 'CATALOG_CHANGED'")
        .param(otherTenant).query(Integer.class).single());
    assertEquals(0, jdbc.sql("select count(*) from outbox_event where tenant_id = ? and event_type = 'CATALOG_CHANGED'")
        .param(otherTenant).query(Integer.class).single());
    selectContext(cookie.getValue(), tenant, null);
    var missing = UUID.randomUUID();
    mvc.perform(get(path(missing)).cookie(cookie)).andExpect(status().isNotFound());
    save(missing, 2, UUID.randomUUID(), input()).andExpect(status().isNotFound());
    tracking().andExpect(status().isOk()).andExpect(jsonPath("$.policy.version").value(0)); assertEvidence(1);
  }

  @Test
  void parentAndVariantMustBothRemainDraft() throws Exception {
    // H2's installed draft-only checks normally prevent either state from being represented.
    for (var table : List.of("catalog_product", "catalog_variant")) {
      var id = table.equals("catalog_product") ? product : variant;
      var constraint = jdbc.sql("""
          select t.constraint_name from information_schema.table_constraints t
          join information_schema.check_constraints c on t.constraint_catalog = c.constraint_catalog
            and t.constraint_schema = c.constraint_schema and t.constraint_name = c.constraint_name
          where t.table_name = ? and c.check_clause like '%STATUS%'
          """).param(table.toUpperCase(java.util.Locale.ROOT)).query(String.class).single();
      jdbc.sql("alter table " + table + " drop constraint \"" + constraint + "\"").update();
      try {
        jdbc.sql("update " + table + " set status = 'ACTIVE' where id = ?").param(id).update();
        save(1, UUID.randomUUID(), input()).andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("INVALID_PRODUCT_STATE"));
        assertEquals(0, count("catalog_tracking_policy")); assertParentVersion(1); assertEvidence(0);
      } finally {
        jdbc.sql("update " + table + " set status = 'DRAFT' where id = ?").param(id).update();
        jdbc.sql("alter table " + table + " add constraint \"" + constraint + "\" check (status = 'DRAFT')").update();
      }
    }
  }

  @Test
  void outboxFailureRollsBackFirstPolicyParentAndAllEvidenceAndAllowsSameKeyRetry() throws Exception {
    var key = UUID.randomUUID(); blockOutbox();
    try {
      save(1, key, input()).andExpect(status().isServiceUnavailable())
          .andExpect(jsonPath("$.code").value("CATALOG_UNAVAILABLE"));
      assertAbsentAndUnchanged();
    } finally {
      unblockOutbox();
    }
    save(1, key, input()).andExpect(status().isOk()); assertParentVersion(2); assertEvidence(1);
  }

  @Test
  void outboxFailureRollsBackPolicyReplacementIncludingStableIdentityAndRevision() throws Exception {
    save(1, UUID.randomUUID(), input()).andExpect(status().isOk());
    var before = body(tracking()); var key = UUID.randomUUID();
    var replacement = input(BaseKind.PIECE, TrackingMode.LOT);
    blockOutbox();
    try {
      save(2, key, replacement).andExpect(status().isServiceUnavailable());
      assertEquals(before, body(tracking())); assertParentVersion(2); assertEvidence(1);
      assertEquals(1, count("catalog_tracking_policy"));
    } finally {
      unblockOutbox();
    }
    save(2, key, replacement).andExpect(status().isOk());
    var after = body(tracking()).path("policy");
    assertEquals(before.path("policy").path("id"), after.path("id")); assertEquals(1, after.path("version").asLong());
    assertParentVersion(3); assertEvidence(2);
  }

  private void authenticate() {
    SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
        new BrowserActor(user, tenant, null, "Operator", 0, List.of(), List.of()), null, List.of()));
  }

  private void grant(UUID grantedRole) {
    jdbc.sql("""
        insert into user_role_grant values (?, ?, ?, 'ORGANIZATION', null,
          timestamp with time zone '2026-01-01 00:00:00+00', null, null, 'Test fixture', 0)
        """).params(UUID.randomUUID(), user, grantedRole).update();
  }

  private void selectContext(String sessionId, UUID business, UUID branch) {
    var selected = sessions.switchContext(sessionId, business, branch);
    cookie = new Cookie("__Host-pos-session", selected.sessionId()); csrf = selected.csrfToken();
  }

  private void revoke(String permission) {
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = ?").params(role, permission).update();
  }

  private void setBase(String code, Dimension dimension, int precision, boolean fractional) {
    jdbc.sql("update catalog_unit set code = ?, dimension = ?, quantity_precision = ?, fractional_allowed = ? where id = ?")
        .params(code, dimension.name(), precision, fractional, base).update();
  }

  private UUID insertUnit(String code, Dimension dimension, int precision, boolean fractional) {
    var id = UUID.randomUUID();
    jdbc.sql("""
        insert into catalog_unit
          (id,tenant_id,code,dimension,quantity_precision,fractional_allowed,active,version,created_at,updated_at)
        values (?,?,?,?,?,?,true,0,current_timestamp,current_timestamp)
        """).params(id, tenant, code, dimension.name(), precision, fractional).update();
    return id;
  }

  private Map<String, Object> input() { return input(BaseKind.PIECE, TrackingMode.NONE); }

  private Map<String, Object> input(BaseKind kind, TrackingMode mode) {
    return new HashMap<>(Map.of("baseKind", kind.name(), "trackingMode", mode.name(), "expiryRequired", false,
        "minimumRemainingDays", 0, "nearExpiryDays", 0, "variableWeight", false, "reason", "Reviewed tracking policy"));
  }

  private Map<String, Object> changed(Map<String, Object> input, String field, Object value) {
    var result = new HashMap<>(input); result.put(field, value); return result;
  }

  private Map<String, Object> mappingInput(String factor, boolean wholePackOnly) {
    return new HashMap<>(Map.of("baseFactor", factor, "saleAllowed", true, "purchaseAllowed", true,
        "wholePackOnly", wholePackOnly, "reason", "Reviewed pack definition"));
  }

  private String path(UUID id) { return "/api/v1/catalog/variants/" + id + "/tracking-policy"; }

  private MockHttpServletRequestBuilder command(UUID id) {
    return put(path(id)).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", csrf).contentType("application/json");
  }

  private MockHttpServletRequestBuilder write(UUID id, long version, UUID key) {
    return command(id).header("If-Match", "\"" + version + "\"").header("Idempotency-Key", key);
  }

  private ResultActions tracking() throws Exception { return mvc.perform(get(path(variant)).cookie(cookie)); }

  private ResultActions history() throws Exception {
    return mvc.perform(get("/api/v1/catalog/products/" + product + "/history").cookie(cookie)).andExpect(status().isOk());
  }

  private ResultActions save(long version, UUID key, Map<String, Object> input) throws Exception {
    return save(variant, version, key, input);
  }

  private ResultActions save(UUID id, long version, UUID key, Map<String, Object> input) throws Exception {
    return mvc.perform(write(id, version, key).content(json.writeValueAsString(input)));
  }

  private ResultActions mapping(UUID unit, long version, Map<String, Object> input) throws Exception {
    return mvc.perform(put("/api/v1/catalog/variants/" + variant + "/units/" + unit).cookie(cookie)
        .header("Origin", "https://localhost:5173").header("X-CSRF-Token", csrf)
        .header("If-Match", "\"" + version + "\"").header("Idempotency-Key", UUID.randomUUID())
        .contentType("application/json").content(json.writeValueAsString(input)));
  }

  private void rejected(Map<String, Object> input, String code) throws Exception {
    save(1, UUID.randomUUID(), input).andExpect(status().is(422)).andExpect(jsonPath("$.code").value(code));
  }

  private void transportRejected(Map<String, Object> input) throws Exception {
    save(1, UUID.randomUUID(), input).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
  }

  private JsonNode body(ResultActions response) throws Exception {
    return json.readTree(response.andReturn().getResponse().getContentAsString());
  }

  private JsonNode change(JsonNode entry, String field) {
    for (var item : entry.path("changes")) {
      if (field.equals(item.path("field").asString())) { return item; }
    }
    throw new AssertionError("Missing history field: " + field);
  }

  private int count(String table) {
    return jdbc.sql("select count(*) from " + table + " where tenant_id = ?").param(tenant).query(Integer.class).single();
  }

  private void assertParentVersion(long version) {
    assertEquals(version, jdbc.sql("select version from catalog_product where tenant_id = ? and id = ?")
        .params(tenant, product).query(Long.class).single());
    assertEquals(0L, jdbc.sql("select version from catalog_variant where tenant_id = ? and id = ?")
        .params(tenant, variant).query(Long.class).single());
  }

  private void assertAbsentAndUnchanged() throws Exception {
    tracking().andExpect(status().isOk()).andExpect(header().string("ETag", "\"1\""));
    assertEquals(0, count("catalog_tracking_policy")); assertParentVersion(1); assertEvidence(0);
  }

  private void assertEvidence(int added) {
    assertEquals(initialEvidence + added, count("catalog_change"));
    assertEquals(initialEvidence + added, count("command_receipt"));
    assertEquals(initialEvidence + added, jdbc.sql("select count(*) from audit_event where tenant_id = ? and action = 'CATALOG_CHANGED'")
        .param(tenant).query(Integer.class).single());
    assertEquals(initialEvidence + added, jdbc.sql("select count(*) from outbox_event where tenant_id = ? and event_type = 'CATALOG_CHANGED'")
        .param(tenant).query(Integer.class).single());
    assertEquals(initialEvidence + added, jdbc.sql("""
        select count(*) from catalog_change c join audit_event a on a.target_id = c.id and a.tenant_id = c.tenant_id
        join outbox_event o on o.id = a.id and o.tenant_id = a.tenant_id where c.tenant_id = ?
        """).param(tenant).query(Integer.class).single());
  }

  private void blockOutbox() {
    var existing = jdbc.sql("select id from outbox_event where tenant_id = ?").param(tenant).query(UUID.class).list()
        .stream().map(id -> "'" + id + "'").collect(java.util.stream.Collectors.joining(","));
    jdbc.sql("alter table outbox_event add constraint test_tracking_outbox_block check (tenant_id <> '"
        + tenant + "' or id in (" + existing + "))").update();
  }

  private void unblockOutbox() { jdbc.sql("alter table outbox_event drop constraint test_tracking_outbox_block").update(); }
}