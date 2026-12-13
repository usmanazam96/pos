package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.pos.access.application.BrowserActor;
import com.pos.access.application.BrowserSessionService;
import com.pos.access.application.CredentialAuthenticationService.AuthenticatedUser;
import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.catalog.domain.VariantAttributes;
import com.pos.catalog.infrastructure.CatalogRepository;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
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

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:catalog-variants;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CatalogVariantsTest {

  @Autowired CatalogService catalog;
  @Autowired JdbcClient jdbc;
  @Autowired BrowserSessionService sessions;
  @Autowired MockMvc mvc;
  @Autowired JsonMapper json;
  @Autowired CatalogRepository repository;
  private UUID tenant;
  private UUID role;
  private UUID product;
  private UUID unit;
  private Cookie cookie;
  private String csrf;

  @BeforeEach
  void fixture() {
    tenant = UUID.randomUUID(); role = UUID.randomUUID();
    var user = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Variant test')").param(tenant).update();
    jdbc.sql("insert into app_user values (?, ?, 'Operator', 'unused', true)")
        .params(user, user + "@example.test").update();
    jdbc.sql("insert into app_user_business values (?, ?, 0)").params(user, tenant).update();
    jdbc.sql("insert into access_role values (?, ?, 'Variant test', true, 0)").params(role, tenant).update();
    for (var permission : List.of("catalog.read", "catalog.manage", "catalog.units.manage", "catalog.history.read")) {
      jdbc.sql("insert into access_role_permission values (?, ?)").params(role, permission).update();
    }
    jdbc.sql("""
        insert into user_role_grant values (?, ?, ?, 'ORGANIZATION', null,
          timestamp with time zone '2026-01-01 00:00:00+00', null, null, 'Test fixture', 0)
        """).params(UUID.randomUUID(), user, role).update();
    SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
        new BrowserActor(user, tenant, null, "Operator", 0, List.of(), List.of()), null, List.of()));
    var category = catalog.createCategory(UUID.randomUUID(), new CategoryInput("Clothes", null, null));
    product = catalog.createProduct(UUID.randomUUID(), new ProductInput("SHIRT", Map.of("en", "Shirt"), "",
        category.id(), null, null, ProductType.STOCKED_GOOD)).id();
    unit = catalog.createUnit(UUID.randomUUID(), new UnitInput("EA", Dimension.COUNT, 0, false)).id();
    SecurityContextHolder.clearContext();
    var pre = sessions.createPreSession();
    var authenticated = sessions.createAuthenticatedSession(pre.sessionId(), new AuthenticatedUser(user, "Operator"));
    var selected = sessions.switchContext(authenticated.sessionId(), tenant, null);
    cookie = new Cookie("__Host-pos-session", selected.sessionId()); csrf = selected.csrfToken();
  }

  @AfterEach
  void clearIdentity() { SecurityContextHolder.clearContext(); }

  @Test
  void createsDraftIdentityAndReadsItThroughProductAndVariantWithAtomicEvidence() throws Exception {
    var result = body(create(product, 0, UUID.randomUUID(), input("shirt-red", Map.of("color", "سرخ", "size", " M ")))
        .andExpect(status().isCreated()).andExpect(header().string("ETag", "\"0\""))
        .andExpect(header().string("Cache-Control", "no-store")));
    var id = result.path("id").asString();
    mvc.perform(get("/api/v1/catalog/variants/" + id).cookie(cookie))
        .andExpect(status().isOk()).andExpect(header().string("ETag", "\"0\""))
        .andExpect(jsonPath("$.productId").value(product.toString()))
        .andExpect(jsonPath("$.attributes.color").value("سرخ"))
        .andExpect(jsonPath("$.attributes.size").value("M"))
        .andExpect(jsonPath("$.baseUnitId").value(unit.toString()))
        .andExpect(jsonPath("$.status").value("DRAFT"))
        .andExpect(jsonPath("$.cost").doesNotExist()).andExpect(jsonPath("$.stock").doesNotExist());
    mvc.perform(get("/api/v1/catalog/products/" + product).cookie(cookie))
        .andExpect(status().isOk()).andExpect(header().string("ETag", "\"1\""))
        .andExpect(jsonPath("$.variants[0].id").value(id));
    mvc.perform(get("/api/v1/catalog/products/" + product + "/history").cookie(cookie))
        .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].toVersion").value(1))
        .andExpect(jsonPath("$.items[0].changes[?(@.field == 'variantAdded')].after.id").value(id));
    assertEquals(1, count("catalog_variant"));
    assertEquals(2, count("catalog_sku_identity"));
    assertEquals(4, count("catalog_change"));
    assertEquals(4, count("command_receipt"));
    assertEquals(4, jdbc.sql("select count(*) from audit_event where tenant_id = ? and action = 'CATALOG_CHANGED'")
        .param(tenant).query(Integer.class).single());
  }

  @Test
  void sameKeyReplayReturnsOriginalVariantAfterParentChangesAndRejectsChangedInput() throws Exception {
    var key = UUID.randomUUID(); var input = input("RED-M", Map.of("color", "Red", "size", "M"));
    var first = body(create(product, 0, key, input).andExpect(status().isCreated()));
    create(product, 1, UUID.randomUUID(), input("BLUE-M", Map.of("color", "Blue", "size", "M")))
        .andExpect(status().isCreated());
    assertEquals(first, body(create(product, 0, key, input).andExpect(status().isCreated())));
    create(product, 0, key, input("DIFFERENT", Map.of("color", "Red", "size", "M")))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_PAYLOAD_MISMATCH"));
    assertEquals(2, count("catalog_variant"));
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.manage'")
        .param(role).update();
    create(product, 0, key, input).andExpect(status().isForbidden());
  }

  @Test
  void rejectsSharedSkuAndCanonicalCombinationConflictsWithoutWritingEvidence() throws Exception {
    create(product, 0, UUID.randomUUID(), input(" shirt ", Map.of()))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SKU_CONFLICT"));
    create(product, 0, UUID.randomUUID(), input("RED", Map.of("color", "Red", "size", "M")))
        .andExpect(status().isCreated());
    create(product, 1, UUID.randomUUID(), input("OTHER", Map.of("size", "m", "color", " red ")))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VARIANT_COMBINATION_CONFLICT"));
    create(product, 1, UUID.randomUUID(), input(" red ", Map.of("color", "Blue")))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SKU_CONFLICT"));
    assertEquals(1, count("catalog_variant")); assertEquals(4, count("catalog_change"));
  }

  @Test
  void validatesPreconditionsAttributesReferencesAndClosedTransport() throws Exception {
    create(product, 1, UUID.randomUUID(), input("STALE", Map.of()))
        .andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    create(product, 0, UUID.randomUUID(), input("BAD", Map.of("price", "20")))
        .andExpect(status().is(422)).andExpect(jsonPath("$.code").value("INVALID_VARIANT_ATTRIBUTES"));
    create(product, 0, UUID.randomUUID(), Map.of("sku", "BAD", "baseUnitId", UUID.randomUUID(), "attributes", Map.of()))
        .andExpect(status().isNotFound());
    create(UUID.randomUUID(), 0, UUID.randomUUID(), input("BAD", Map.of())).andExpect(status().isNotFound());
    create(product, 0, UUID.randomUUID(), Map.of("sku", "BAD", "baseUnitId", unit, "attributes", Map.of(), "status", "ACTIVE"))
        .andExpect(status().isBadRequest());
    mvc.perform(post("/api/v1/catalog/products/" + product + "/variants").cookie(cookie)
        .header("Origin", "https://localhost:5173").header("X-CSRF-Token", csrf)
        .header("Idempotency-Key", UUID.randomUUID()).contentType("application/json")
        .content(json.writeValueAsString(input("NO-VERSION", Map.of()))))
        .andExpect(status().isPreconditionRequired());
    assertEquals(0, count("catalog_variant"));
  }

  @Test
  void newRoutesRequireVerifiedSessionCsrfAndLiveReadPermission() throws Exception {
    mvc.perform(get("/api/v1/catalog/variants/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
    mvc.perform(post("/api/v1/catalog/products/" + product + "/variants").cookie(cookie)
        .header("Origin", "https://localhost:5173").header("If-Match", "\"0\"")
        .header("Idempotency-Key", UUID.randomUUID()).contentType("application/json")
        .content(json.writeValueAsString(input("NO-CSRF", Map.of())))).andExpect(status().isForbidden());
    var result = body(create(product, 0, UUID.randomUUID(), input("READ", Map.of())).andExpect(status().isCreated()));
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.read'")
        .param(role).update();
    mvc.perform(get("/api/v1/catalog/variants/" + result.path("id").asString()).cookie(cookie))
        .andExpect(status().isForbidden());
  }

  @Test
  void outboxFailureRollsBackVariantSkuParentRevisionAndAllEvidence() throws Exception {
    var key = UUID.randomUUID(); var input = input("ROLLBACK", Map.of());
    var existing = jdbc.sql("select id from outbox_event where tenant_id = ?").param(tenant).query(UUID.class).list()
        .stream().map(id -> "'" + id + "'").collect(java.util.stream.Collectors.joining(","));
    jdbc.sql("alter table outbox_event add constraint test_variant_outbox_block check (tenant_id <> '"
        + tenant + "' or id in (" + existing + "))").update();
    try {
      create(product, 0, key, input).andExpect(status().isServiceUnavailable());
      assertEquals(0, count("catalog_variant")); assertEquals(1, count("catalog_sku_identity"));
      assertEquals(3, count("catalog_change")); assertEquals(3, count("command_receipt"));
      mvc.perform(get("/api/v1/catalog/products/" + product).cookie(cookie))
          .andExpect(status().isOk()).andExpect(header().string("ETag", "\"0\""));
    } finally {
      jdbc.sql("alter table outbox_event drop constraint test_variant_outbox_block").update();
    }
    create(product, 0, key, input).andExpect(status().isCreated());
  }

  @Test
  void descriptiveEditsRetainVariantsWithoutCopyingTheirCollectionIntoHistory() throws Exception {
    var result = body(create(product, 0, UUID.randomUUID(), input("KEPT", Map.of())).andExpect(status().isCreated()));
    var detail = body(mvc.perform(get("/api/v1/catalog/products/" + product).cookie(cookie)).andExpect(status().isOk()));
    var metadata = Map.of("names", Map.of("en", "Renamed"), "categoryId", detail.path("categoryId").asString(),
        "reason", "Reviewed correction");
    mvc.perform(patch("/api/v1/catalog/products/" + product).cookie(cookie)
        .header("Origin", "https://localhost:5173").header("X-CSRF-Token", csrf)
        .header("Idempotency-Key", UUID.randomUUID()).header("If-Match", "\"1\"")
        .contentType("application/json").content(json.writeValueAsString(metadata)))
        .andExpect(status().isOk()).andExpect(header().string("ETag", "\"2\""));
    mvc.perform(get("/api/v1/catalog/products/" + product).cookie(cookie))
        .andExpect(status().isOk()).andExpect(jsonPath("$.variants[0].id").value(result.path("id").asString()));
    var history = body(mvc.perform(get("/api/v1/catalog/products/" + product + "/history").cookie(cookie))
        .andExpect(status().isOk()));
    assertFalse(history.path("items").get(0).path("changes").toString().contains("variants"));
  }

  @Test
  void crossTenantUnitsCannotBeLinkedAndVariantsCannotBeReadFromAnotherWorkspace() throws Exception {
    var other = UUID.randomUUID(); var otherUnit = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Other merchant')").param(other).update();
    jdbc.sql("""
        insert into catalog_unit
          (id,tenant_id,code,dimension,quantity_precision,fractional_allowed,active,version,created_at,updated_at)
        values (?,?,'EA','COUNT',0,false,true,0,current_timestamp,current_timestamp)
        """).params(otherUnit, other).update();
    create(product, 0, UUID.randomUUID(), Map.of("sku", "FOREIGN", "attributes", Map.of(), "baseUnitId", otherUnit))
        .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
    var result = body(create(product, 0, UUID.randomUUID(), input("PRIVATE", Map.of())).andExpect(status().isCreated()));
    var ownId = UUID.fromString(result.path("id").asString());
    assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbc.sql(
        "update catalog_variant set base_unit_id = ? where tenant_id = ? and id = ?")
        .params(otherUnit, tenant, ownId).update());
    var user = jdbc.sql("select user_id from app_user_business where business_id = ?")
        .param(tenant).query(UUID.class).single();
    var otherRole = UUID.randomUUID();
    jdbc.sql("insert into app_user_business values (?, ?, 0)").params(user, other).update();
    jdbc.sql("insert into access_role values (?, ?, 'Other workspace', true, 0)").params(otherRole, other).update();
    jdbc.sql("insert into access_role_permission values (?, 'catalog.read')").param(otherRole).update();
    jdbc.sql("""
        insert into user_role_grant values (?, ?, ?, 'ORGANIZATION', null,
          timestamp with time zone '2026-01-01 00:00:00+00', null, null, 'Test fixture', 0)
        """).params(UUID.randomUUID(), user, otherRole).update();
    var selected = sessions.switchContext(cookie.getValue(), other, null);
    var otherCookie = new Cookie("__Host-pos-session", selected.sessionId());
    mvc.perform(get("/api/v1/catalog/variants/" + ownId).cookie(otherCookie))
        .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
    mvc.perform(get("/api/v1/catalog/products/" + product).cookie(otherCookie)).andExpect(status().isNotFound());
  }

  @Test
  void inactiveUnitsAndMissingAttributeObjectsAreRejected() throws Exception {
    create(product, 0, UUID.randomUUID(), Map.of("sku", "MISSING", "baseUnitId", unit))
        .andExpect(status().is(422)).andExpect(jsonPath("$.code").value("INVALID_VARIANT_ATTRIBUTES"));
    jdbc.sql("update catalog_unit set active = false where tenant_id = ? and id = ?").params(tenant, unit).update();
    create(product, 0, UUID.randomUUID(), input("INACTIVE", Map.of()))
        .andExpect(status().is(422)).andExpect(jsonPath("$.code").value("INACTIVE_BASE_UNIT"));
    assertEquals(0, count("catalog_variant")); assertEquals(3, count("catalog_change"));
  }

  private Map<String, Object> input(String sku, Map<String, String> attributes) {
    return Map.of("sku", sku, "attributes", attributes, "baseUnitId", unit);
  }

  @Test
  void fullVariantCollectionIsBoundedWithoutSilentlyTruncatingAndRejectedAddsLeaveNoEvidence() throws Exception {
    var first = UUID.randomUUID();
    var created = Instant.parse("2026-01-01T00:00:00Z");
    for (int index = 0; index < 200; index++) {
      var id = index == 0 ? first : UUID.randomUUID();
      var sku = "BOUND-" + index;
      var attributes = VariantAttributes.from(Map.of("model", Integer.toString(index)));
      repository.insertVariant(tenant, new Variant(id, product, sku, attributes.values(), unit, "DRAFT", 0),
          sku, attributes.signature(), created.plusSeconds(index));
    }
    mvc.perform(get("/api/v1/catalog/products/" + product).cookie(cookie))
        .andExpect(status().isOk()).andExpect(jsonPath("$.variants.length()").value(200))
        .andExpect(jsonPath("$.variants[0].id").value(first.toString()));
    create(product, 0, UUID.randomUUID(), input("OVER-BOUND", Map.of("model", "201")))
        .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VARIANT_LIMIT_REACHED"));
    assertEquals(200, count("catalog_variant")); assertEquals(3, count("catalog_change"));
    assertEquals(3, count("command_receipt"));
  }

  private ResultActions create(UUID parent, long version, UUID key, Map<String, Object> input) throws Exception {
    return mvc.perform(post("/api/v1/catalog/products/" + parent + "/variants").cookie(cookie)
        .header("Origin", "https://localhost:5173").header("X-CSRF-Token", csrf)
        .header("Idempotency-Key", key).header("If-Match", "\"" + version + "\"")
        .contentType("application/json").content(json.writeValueAsString(input)));
  }

  private JsonNode body(ResultActions response) throws Exception {
    return json.readTree(response.andReturn().getResponse().getContentAsString());
  }

  private int count(String table) {
    return jdbc.sql("select count(*) from " + table + " where tenant_id = ?").param(tenant).query(Integer.class).single();
  }
}