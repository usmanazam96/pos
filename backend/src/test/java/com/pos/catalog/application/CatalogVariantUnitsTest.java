package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.pos.access.application.BrowserActor;
import com.pos.access.application.BrowserSessionService;
import com.pos.access.application.CredentialAuthenticationService.AuthenticatedUser;
import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.catalog.infrastructure.CatalogRepository;
import jakarta.servlet.http.Cookie;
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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:catalog-variant-units;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CatalogVariantUnitsTest {

  @Autowired CatalogService catalog;
  @Autowired CatalogRepository repository;
  @Autowired JdbcClient jdbc;
  @Autowired BrowserSessionService sessions;
  @Autowired MockMvc mvc;
  @Autowired JsonMapper json;
  private UUID tenant;
  private UUID role;
  private UUID product;
  private UUID variant;
  private UUID base;
  private UUID pack;
  private UUID carton;
  private Cookie cookie;
  private String csrf;
  private int initialEvidence;

  @BeforeEach
  void fixture() {
    tenant = UUID.randomUUID(); role = UUID.randomUUID(); var user = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Unit mapping test')").param(tenant).update();
    jdbc.sql("insert into app_user values (?, ?, 'Operator', 'unused', true)")
        .params(user, user + "@example.test").update();
    jdbc.sql("insert into app_user_business values (?, ?, 0)").params(user, tenant).update();
    jdbc.sql("insert into access_role values (?, ?, 'Unit mapping test', true, 0)").params(role, tenant).update();
    for (var permission : List.of("catalog.read", "catalog.manage", "catalog.units.manage", "catalog.history.read")) {
      jdbc.sql("insert into access_role_permission values (?, ?)").params(role, permission).update();
    }
    jdbc.sql("""
        insert into user_role_grant values (?, ?, ?, 'ORGANIZATION', null,
          timestamp with time zone '2026-01-01 00:00:00+00', null, null, 'Test fixture', 0)
        """).params(UUID.randomUUID(), user, role).update();
    SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
        new BrowserActor(user, tenant, null, "Operator", 0, List.of(), List.of()), null, List.of()));
    var category = catalog.createCategory(UUID.randomUUID(), new CategoryInput("Groceries", null, null));
    product = catalog.createProduct(UUID.randomUUID(), new ProductInput("BISCUIT", Map.of("en", "Biscuit"), "",
        category.id(), null, null, ProductType.STOCKED_GOOD)).id();
    base = catalog.createUnit(UUID.randomUUID(), new UnitInput("EA", Dimension.COUNT, 0, false)).id();
    pack = catalog.createUnit(UUID.randomUUID(), new UnitInput("PACK", Dimension.COUNT, 0, false)).id();
    carton = catalog.createUnit(UUID.randomUUID(), new UnitInput("CARTON", Dimension.COUNT, 0, false)).id();
    variant = catalog.createVariant(product, 0, UUID.randomUUID(), new VariantInput("BISCUIT-PLAIN", Map.of(), base)).id();
    initialEvidence = count("catalog_change");
    SecurityContextHolder.clearContext();
    var pre = sessions.createPreSession();
    var authenticated = sessions.createAuthenticatedSession(pre.sessionId(), new AuthenticatedUser(user, "Operator"));
    var selected = sessions.switchContext(authenticated.sessionId(), tenant, null);
    cookie = new Cookie("__Host-pos-session", selected.sessionId()); csrf = selected.csrfToken();
  }

  @AfterEach
  void clearIdentity() { SecurityContextHolder.clearContext(); }

  @Test
  void persistsOneStockPoolPackCartonAndBaseMappingsWithExactReadOnlyPreviews() throws Exception {
    mappings().andExpect(status().isOk()).andExpect(header().string("ETag", "\"1\""))
        .andExpect(jsonPath("$.items.length()").value(0));
    save(pack, 1, UUID.randomUUID(), input("6.00000000")).andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(product.toString())).andExpect(jsonPath("$.version").value(2))
        .andExpect(jsonPath("$.status").value("DRAFT")).andExpect(header().string("ETag", "\"2\""));
    save(carton, 2, UUID.randomUUID(), input("72")).andExpect(status().isOk());
    save(base, 3, UUID.randomUUID(), input("1")).andExpect(status().isOk());
    var detail = body(mappings().andExpect(status().isOk()).andExpect(header().string("ETag", "\"4\""))
        .andExpect(header().string("Cache-Control", "no-store")).andExpect(header().string("Vary", "Cookie"))
        .andExpect(jsonPath("$.items.length()").value(3)));
    assertEquals(variant.toString(), detail.path("variantId").asString());
    var ids = new java.util.ArrayList<String>();
    detail.path("items").forEach(item -> {
      ids.add(item.path("unitId").asString());
      assertEquals(0, item.path("version").asLong());
      assertFalse(item.path("historicalUsed").asBoolean());
    });
    // PostgreSQL UUID ordering and H2 UUID ordering agree on unsigned lexical identity.
    assertEquals(ids.stream().sorted().toList(), ids);
    preview(pack, "2").andExpect(status().isOk()).andExpect(jsonPath("$.baseQuantity").value("12"))
        .andExpect(jsonPath("$.baseFactor").value("6")).andExpect(jsonPath("$.version").value(4))
        .andExpect(jsonPath("$.mappingVersion").value(0));
    preview(carton, "2").andExpect(status().isOk()).andExpect(jsonPath("$.baseQuantity").value("144"));
    preview(base, "3.000000").andExpect(status().isOk()).andExpect(jsonPath("$.quantity").value("3"));
    preview(pack, "0.5").andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("EXCESS_QUANTITY_PRECISION"));
    mvc.perform(get("/api/v1/catalog/variants/" + variant).cookie(cookie))
        .andExpect(status().isOk()).andExpect(header().string("ETag", "\"0\""))
        .andExpect(jsonPath("$.units").doesNotExist());
    assertEvidence(3);
  }

  @Test
  void replacementKeepsMappingIdentityAndReplayPreservesOriginalParentRevision() throws Exception {
    var key = UUID.randomUUID();
    var original = body(save(pack, 1, key, input("6.00")).andExpect(status().isOk()));
    var first = body(mappings()).path("items").get(0);
    save(pack, 2, UUID.randomUUID(), input("12")).andExpect(status().isOk());
    var second = body(mappings()).path("items").get(0);
    assertEquals(first.path("id"), second.path("id")); assertEquals(1, second.path("version").asLong());
    assertEquals(original, body(save(pack, 1, key, input("6")).andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"2\""))));
    save(pack, 1, key, input("7")).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_MISMATCH"));
    save(carton, 1, key, input("6")).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_MISMATCH"));
    save(pack, 2, key, input("6")).andExpect(status().isConflict());
    save(carton, 2, UUID.randomUUID(), input("72")).andExpect(status().isPreconditionFailed())
        .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    preview(pack, "2").andExpect(status().isOk()).andExpect(jsonPath("$.baseQuantity").value("24"));
    assertEvidence(2); assertEquals(1, count("catalog_variant_unit"));
  }

  @Test
  void explicitFractionalMappingConvertsWithoutRoundingAndAllowsDisabledDraftFlags() throws Exception {
    save(pack, 1, UUID.randomUUID(), input("0.5")).andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("EXCESS_QUANTITY_PRECISION"));
    jdbc.sql("update catalog_unit set quantity_precision = 1, fractional_allowed = true where id = ?").param(pack).update();
    var fractional = new HashMap<>(input("10")); fractional.put("wholePackOnly", false);
    fractional.put("saleAllowed", false); fractional.put("purchaseAllowed", false);
    save(pack, 1, UUID.randomUUID(), fractional).andExpect(status().isOk());
    mappings().andExpect(status().isOk()).andExpect(jsonPath("$.items[0].saleAllowed").value(false))
        .andExpect(jsonPath("$.items[0].purchaseAllowed").value(false));
    preview(pack, "0.5").andExpect(status().isOk()).andExpect(jsonPath("$.baseQuantity").value("5"));
    preview(pack, "0.15").andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("EXCESS_QUANTITY_PRECISION"));
    preview(pack, "0").andExpect(status().is(422)).andExpect(jsonPath("$.code").value("INVALID_CONVERSION"));
    var unusable = new HashMap<>(fractional); unusable.put("baseFactor", "6");
    save(pack, 2, UUID.randomUUID(), unusable).andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("EXCESS_QUANTITY_PRECISION"));
    assertEvidence(1);
  }

  @Test
  void historyCapturesOnlyChangedMappingAndReasonWithoutGrowingChildArrays() throws Exception {
    save(pack, 1, UUID.randomUUID(), input("6")).andExpect(status().isOk());
    save(pack, 2, UUID.randomUUID(), input("12")).andExpect(status().isOk());
    var history = body(mvc.perform(get("/api/v1/catalog/products/" + product + "/history").cookie(cookie))
        .andExpect(status().isOk()));
    var item = history.path("items").get(0);
    assertEquals("Reviewed pack definition", item.path("safeReason").asString());
    assertEquals(2, item.path("fromVersion").asLong()); assertEquals(3, item.path("toVersion").asLong());
    assertEquals(2, item.path("changes").size());
    var mapping = item.path("changes").get(0);
    assertEquals("unitMapping", mapping.path("field").asString());
    assertEquals("6", mapping.path("before").path("baseFactor").asString());
    assertEquals("12", mapping.path("after").path("baseFactor").asString());
  }

  @Test
  void validatesClosedTransportExplicitFlagsAndStrictDecimalStrings() throws Exception {
    for (var factor : List.of("0", "-1", "1e2", " 6", "6 ", "0.000000001", "10000000000000000")) {
      save(pack, 1, UUID.randomUUID(), input(factor)).andExpect(status().is(422))
          .andExpect(jsonPath("$.code").value("INVALID_CONVERSION"));
    }
    for (var field : List.of("baseFactor", "saleAllowed", "purchaseAllowed", "wholePackOnly", "reason")) {
      var missing = new HashMap<>(input("6")); missing.remove(field);
      save(pack, 1, UUID.randomUUID(), missing).andExpect(status().is(422));
      missing.put(field, null);
      save(pack, 1, UUID.randomUUID(), missing).andExpect(status().is(422));
    }
    var numeric = new HashMap<>(input("6")); numeric.put("baseFactor", 6);
    save(pack, 1, UUID.randomUUID(), numeric).andExpect(status().isBadRequest());
    for (var field : List.of("saleAllowed", "purchaseAllowed", "wholePackOnly")) {
      for (var value : List.of("true", 1, List.of(true))) {
        var coerced = new HashMap<>(input("6")); coerced.put(field, value);
        save(pack, 1, UUID.randomUUID(), coerced).andExpect(status().isBadRequest());
      }
    }
    var extra = new HashMap<>(input("6")); extra.put("historicalUsed", false);
    save(pack, 1, UUID.randomUUID(), extra).andExpect(status().isBadRequest());
    save(base, 1, UUID.randomUUID(), input("2")).andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("INVALID_CONVERSION"));
    assertEvidence(0); assertEquals(0, count("catalog_variant_unit"));
  }

  @Test
  void mappingPreconditionsAndQueryAllowlistsFailClosed() throws Exception {
    mvc.perform(put(path(pack)).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", csrf).header("Idempotency-Key", UUID.randomUUID())
        .contentType("application/json").content(json.writeValueAsString(input("6"))))
        .andExpect(status().is(428)).andExpect(jsonPath("$.code").value("PRECONDITION_REQUIRED"));
    mvc.perform(put(path(pack)).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", csrf).header("Idempotency-Key", UUID.randomUUID()).header("If-Match", "*")
        .contentType("application/json").content(json.writeValueAsString(input("6"))))
        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_PRECONDITION"));
    mvc.perform(get("/api/v1/catalog/variants/" + variant + "/units").cookie(cookie).param("branchId", UUID.randomUUID().toString()))
        .andExpect(status().isBadRequest());
    for (var quantity : List.of("", "1e2", "-1", " 2", "1.0000001", "100000000000000")) {
      preview(pack, quantity).andExpect(status().isBadRequest());
    }
    mvc.perform(get(path(pack) + "/conversion").cookie(cookie)).andExpect(status().isBadRequest());
    mvc.perform(get(path(pack) + "/conversion").cookie(cookie).param("quantity", "1", "2"))
        .andExpect(status().isBadRequest());
    assertEvidence(0);
  }

  @Test
  void livePermissionsProtectWritesReplaysAndReadsAndCsrfIsMandatory() throws Exception {
    var key = UUID.randomUUID();
    save(pack, 1, key, input("6")).andExpect(status().isOk());
    mvc.perform(get(path(pack) + "/conversion").param("quantity", "1")).andExpect(status().isUnauthorized());
    mvc.perform(put(path(pack)).cookie(cookie).header("Idempotency-Key", UUID.randomUUID()).header("If-Match", "\"2\"")
        .contentType("application/json").content(json.writeValueAsString(input("6"))))
        .andExpect(status().isForbidden());
    revoke("catalog.units.manage");
    save(pack, 1, key, input("6")).andExpect(status().isForbidden());
    save(carton, 2, UUID.randomUUID(), input("72")).andExpect(status().isForbidden());
    mappings().andExpect(status().isOk());
    revoke("catalog.read");
    mappings().andExpect(status().isForbidden()); preview(pack, "1").andExpect(status().isForbidden());
    assertEvidence(1);
  }

  @Test
  void historicalMappingsAreReadOnlyEvenWhenOnlyDisablingTradeFlags() throws Exception {
    save(pack, 1, UUID.randomUUID(), input("6")).andExpect(status().isOk());
    jdbc.sql("update catalog_variant_unit set historical_used = true where tenant_id = ?").param(tenant).update();
    var disabled = new HashMap<>(input("6")); disabled.put("saleAllowed", false); disabled.put("purchaseAllowed", false);
    save(pack, 2, UUID.randomUUID(), disabled).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("HISTORICAL_UNIT_IN_USE"));
    mappings().andExpect(status().isOk()).andExpect(jsonPath("$.items[0].historicalUsed").value(true));
    assertEvidence(1);
  }

  @Test
  void inactiveUnitAndMissingMappingFailWithoutInventingImplicitBaseMapping() throws Exception {
    preview(base, "1").andExpect(status().isNotFound());
    jdbc.sql("update catalog_unit set active = false where tenant_id = ? and id = ?").params(tenant, pack).update();
    save(pack, 1, UUID.randomUUID(), input("6")).andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("INACTIVE_UNIT"));
    jdbc.sql("update catalog_unit set active = false where tenant_id = ? and id = ?").params(tenant, base).update();
    save(carton, 1, UUID.randomUUID(), input("72")).andExpect(status().is(422));
    assertEvidence(0);
  }

  @Test
  void foreignUnitsAndVariantsAreIndistinguishableFromUnknownIdsAndDatabaseFksAgree() throws Exception {
    var other = UUID.randomUUID(); var foreign = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Other merchant')").param(other).update();
    jdbc.sql("""
        insert into catalog_unit
          (id,tenant_id,code,dimension,quantity_precision,fractional_allowed,active,version,created_at,updated_at)
        values (?,?,'EA','COUNT',0,false,true,0,current_timestamp,current_timestamp)
        """).params(foreign, other).update();
    save(foreign, 1, UUID.randomUUID(), input("6")).andExpect(status().isNotFound());
    mvc.perform(get("/api/v1/catalog/variants/" + UUID.randomUUID() + "/units").cookie(cookie))
        .andExpect(status().isNotFound());
    save(pack, 1, UUID.randomUUID(), input("6")).andExpect(status().isOk());
    assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbc.sql(
        "update catalog_variant_unit set unit_id = ? where tenant_id = ?").params(foreign, tenant).update());
    assertEvidence(1);
  }

  @Test
  void fullMappingCollectionIsBoundedButExistingMappingsCanStillBeReplaced() throws Exception {
    for (int index = 0; index < 50; index++) {
      var id = index == 0 ? pack : UUID.randomUUID();
      if (index != 0) { insertUnit(id, "UNIT-" + index, "COUNT", 0, false); }
      repository.saveVariantUnit(tenant, new VariantUnit(UUID.randomUUID(), variant, id,
          "6", true, true, true, false, 0), null, Instant.parse("2026-01-01T00:00:00Z"));
    }
    mappings().andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(50));
    save(carton, 1, UUID.randomUUID(), input("72")).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("UNIT_MAPPING_LIMIT_REACHED"));
    save(pack, 1, UUID.randomUUID(), input("12")).andExpect(status().isOk());
    assertEquals(50, count("catalog_variant_unit")); assertEvidence(1);
  }

  @Test
  void outboxFailureRollsBackMappingParentVersionHistoryAuditAndReceipt() throws Exception {
    var key = UUID.randomUUID();
    var existing = jdbc.sql("select id from outbox_event where tenant_id = ?").param(tenant).query(UUID.class).list()
        .stream().map(id -> "'" + id + "'").collect(java.util.stream.Collectors.joining(","));
    jdbc.sql("alter table outbox_event add constraint test_unit_outbox_block check (tenant_id <> '"
        + tenant + "' or id in (" + existing + "))").update();
    try {
      save(pack, 1, key, input("6")).andExpect(status().isServiceUnavailable());
      assertEquals(0, count("catalog_variant_unit")); assertEvidence(0);
      mappings().andExpect(status().isOk()).andExpect(header().string("ETag", "\"1\""));
    } finally {
      jdbc.sql("alter table outbox_event drop constraint test_unit_outbox_block").update();
    }
    save(pack, 1, key, input("6")).andExpect(status().isOk()); assertEvidence(1);
  }

  @Test
  void measuredGoodsUseExactRatiosAndRejectWrongDimensionsAndPrecision() throws Exception {
    // The base UUID stays fixed; this fixture has no mappings or historical use yet.
    jdbc.sql("update catalog_unit set code = 'KG', dimension = 'MASS', quantity_precision = 3, fractional_allowed = true where id = ?")
        .param(base).update();
    var grams = UUID.randomUUID(); insertUnit(grams, "G", "MASS", 0, false);
    var litres = UUID.randomUUID(); insertUnit(litres, "L", "VOLUME", 3, true);
    save(grams, 1, UUID.randomUUID(), input("0.002")).andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("INVALID_CONVERSION"));
    save(litres, 1, UUID.randomUUID(), input("1")).andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("INCOMPATIBLE_DIMENSION"));
    save(grams, 1, UUID.randomUUID(), input("0.001")).andExpect(status().isOk());
    preview(grams, "750").andExpect(status().isOk()).andExpect(jsonPath("$.baseQuantity").value("0.75"));
    var loosePack = new HashMap<>(input("25")); loosePack.put("wholePackOnly", false);
    save(pack, 2, UUID.randomUUID(), loosePack).andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("INCOMPATIBLE_DIMENSION"));
    save(pack, 2, UUID.randomUUID(), input("25")).andExpect(status().isOk());
    preview(pack, "2").andExpect(status().isOk()).andExpect(jsonPath("$.baseQuantity").value("50"));
    preview(pack, "0.5").andExpect(status().is(422));
    preview(pack, "99999999999999").andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("QUANTITY_OUT_OF_RANGE"));
    assertEvidence(2);
  }

  private void insertUnit(UUID id, String code, String dimension, int precision, boolean fractional) {
    jdbc.sql("""
        insert into catalog_unit
          (id,tenant_id,code,dimension,quantity_precision,fractional_allowed,active,version,created_at,updated_at)
        values (?,?,?,?,?,?,true,0,current_timestamp,current_timestamp)
        """).params(id, tenant, code, dimension, precision, fractional).update();
  }

  private void revoke(String permission) {
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = ?").params(role, permission).update();
  }

  private Map<String, Object> input(String factor) {
    return Map.of("baseFactor", factor, "saleAllowed", true, "purchaseAllowed", true,
        "wholePackOnly", true, "reason", "Reviewed pack definition");
  }

  private String path(UUID unit) { return "/api/v1/catalog/variants/" + variant + "/units/" + unit; }

  private ResultActions mappings() throws Exception {
    return mvc.perform(get("/api/v1/catalog/variants/" + variant + "/units").cookie(cookie));
  }

  private ResultActions preview(UUID unit, String quantity) throws Exception {
    return mvc.perform(get(path(unit) + "/conversion").cookie(cookie).param("quantity", quantity));
  }

  private ResultActions save(UUID unit, long version, UUID key, Map<String, Object> input) throws Exception {
    return mvc.perform(put(path(unit)).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", csrf).header("Idempotency-Key", key).header("If-Match", "\"" + version + "\"")
        .contentType("application/json").content(json.writeValueAsString(input)));
  }

  private JsonNode body(ResultActions response) throws Exception {
    return json.readTree(response.andReturn().getResponse().getContentAsString());
  }

  private int count(String table) {
    return jdbc.sql("select count(*) from " + table + " where tenant_id = ?").param(tenant).query(Integer.class).single();
  }

  private void assertEvidence(int added) {
    assertEquals(initialEvidence + added, count("catalog_change"));
    assertEquals(initialEvidence + added, count("command_receipt"));
    assertEquals(initialEvidence + added, jdbc.sql("select count(*) from audit_event where tenant_id = ? and action = 'CATALOG_CHANGED'")
        .param(tenant).query(Integer.class).single());
    assertEquals(initialEvidence + added, jdbc.sql("select count(*) from outbox_event where tenant_id = ? and event_type = 'CATALOG_CHANGED'")
        .param(tenant).query(Integer.class).single());
  }
}