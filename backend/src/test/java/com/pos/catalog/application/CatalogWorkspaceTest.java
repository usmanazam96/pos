package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.pos.access.application.BrowserActor;
import com.pos.access.application.BrowserSessionService;
import com.pos.access.application.CredentialAuthenticationService.AuthenticatedUser;
import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.platform.audit.AuditRecorder.AuditUnavailableException;
import com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException;
import jakarta.servlet.http.Cookie;
import java.util.LinkedHashMap;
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
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:catalog-workspace;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CatalogWorkspaceTest {

  @Autowired CatalogService service;
  @Autowired JdbcClient jdbc;
  @Autowired MockMvc mvc;
  @Autowired JsonMapper json;
  @Autowired BrowserSessionService sessions;
  private UUID tenant;
  private UUID user;
  private UUID role;
  private BrowserActor actor;

  @BeforeEach
  void fixture() {
    tenant = UUID.randomUUID(); user = UUID.randomUUID(); role = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Catalog test')").param(tenant).update();
    jdbc.sql("insert into app_user values (?, ?, 'Operator', 'unused', true)")
        .params(user, user + "@example.test").update();
    jdbc.sql("insert into app_user_business values (?, ?, 0)").params(user, tenant).update();
    jdbc.sql("insert into access_role values (?, ?, 'Catalog test', true, 0)").params(role, tenant).update();
    for (String permission : List.of("catalog.read", "catalog.manage", "catalog.units.manage", "catalog.history.read")) {
      jdbc.sql("insert into access_role_permission values (?, ?)").params(role, permission).update();
    }
    jdbc.sql("""
        insert into user_role_grant values (?, ?, ?, 'ORGANIZATION', null,
          timestamp with time zone '2026-01-01 00:00:00+00', null, null, 'Test fixture', 0)
        """).params(UUID.randomUUID(), user, role).update();
    actor = new BrowserActor(user, tenant, null, "Operator", 0, List.of(), List.of("catalog.manage"));
    authenticate();
  }

  @AfterEach
  void clearIdentity() { SecurityContextHolder.clearContext(); }

  private record BarcodeFixture(UUID product, UUID variant, UUID unit) {}

  private record PackFixture(UUID product, UUID variant, UUID base, UUID pack, UUID carton) {
    List<PackEdge> edges() { return List.of(new PackEdge(carton, pack, "12"), new PackEdge(pack, base, "6")); }
  }
  private PackFixture packFixture() {
    var fixture = barcodeVariant("PACK-GRAPH");
    var pack = service.createUnit(key(), new UnitInput("PACK", Dimension.COUNT, 0, false)).id();
    var carton = service.createUnit(key(), new UnitInput("CARTON", Dimension.COUNT, 0, false)).id();
    service.setVariantUnit(fixture.variant(), pack, 1, key(), new VariantUnitInput("6", true, true, true, "Pack"));
    service.setVariantUnit(fixture.variant(), carton, 2, key(), new VariantUnitInput("72", true, true, true, "Carton"));
    return new PackFixture(fixture.product(), fixture.variant(), fixture.unit(), pack, carton);
  }

  @Test
  void convertsSavedUnitsWithoutChangingParentMappingsOrEvidenceAndRejectsUnsafeTargets() throws Exception {
    var fixture = packFixture();
    var counts = List.of("catalog_change", "audit_event", "outbox_event", "command_receipt").stream().map(this::count).toList();
    var product = service.product(fixture.product());
    var result = service.previewUnitConversion(fixture.variant(), fixture.carton(), fixture.pack(), "2.00");
    assertEquals("24", result.convertedQuantity()); assertEquals("144", result.baseQuantity()); assertEquals("2", result.quantity());
    assertEquals(product.version(), result.version()); assertEquals(product, service.product(fixture.product()));
    assertEquals(counts, List.of("catalog_change", "audit_event", "outbox_event", "command_receipt").stream().map(this::count).toList());
    assertEquals("EXCESS_QUANTITY_PRECISION", assertThrows(com.pos.catalog.domain.CatalogValidationException.class,
        () -> service.previewUnitConversion(fixture.variant(), fixture.pack(), fixture.carton(), "1")).code());
    failure("NOT_FOUND", () -> service.previewUnitConversion(fixture.variant(), fixture.carton(), key(), "1"));
    failure("INVALID_QUERY", () -> service.previewUnitConversion(fixture.variant(), fixture.carton(), fixture.pack(), "1e2"));
    var session = browserSession(); var cookie = new Cookie("__Host-pos-session", session.sessionId());
    var path = "/api/v1/catalog/variants/" + fixture.variant() + "/unit-conversion";
    mvc.perform(get(path).cookie(cookie).param("fromUnitId", fixture.carton().toString()).param("toUnitId", fixture.pack().toString()).param("quantity", "2"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.convertedQuantity").value("24"))
        .andExpect(header().string("Cache-Control", "no-store")).andExpect(header().string("ETag", "\"" + product.version() + "\""));
    mvc.perform(get(path).cookie(cookie).param("fromUnitId", fixture.carton().toString()).param("toUnitId", fixture.pack().toString()).param("quantity", "2").param("tenantId", tenant.toString()))
        .andExpect(status().isBadRequest());
    SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of()));
    jdbc.sql("update catalog_unit set active = false where id = ?").param(fixture.pack()).update();
    failure("INACTIVE_UNIT", () -> service.previewUnitConversion(fixture.variant(), fixture.carton(), fixture.pack(), "2"));
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.read'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.previewUnitConversion(fixture.variant(), fixture.carton(), fixture.pack(), "2"));
  }

  @Test void packHierarchySavesExactRelationshipsReplaysAndExplicitlyClearsWithoutChangingMappings() {
    var fixture = packFixture(); var before = service.variantUnits(fixture.variant()); var identity = service.variant(fixture.variant());
    var command = key(); var input = new PackHierarchyInput(fixture.edges(), "Packaging diagram");
    var saved = service.setPackHierarchy(fixture.variant(), 3, command, input);
    assertEquals(fixture.product(), saved.id()); assertEquals(4, saved.version());
    var snapshot = service.packHierarchy(fixture.variant());
    assertEquals(3, snapshot.units().size()); assertEquals(java.util.Set.copyOf(fixture.edges()), java.util.Set.copyOf(snapshot.edges()));
    assertEquals(before.items(), service.variantUnits(fixture.variant()).items()); assertEquals(identity, service.variant(fixture.variant()));
    service.setPackHierarchy(fixture.variant(), 4, key(), new PackHierarchyInput(List.of(), "Clear unused diagram"));
    assertEquals(saved, service.setPackHierarchy(fixture.variant(), 3, command, input));
    assertTrue(service.packHierarchy(fixture.variant()).edges().isEmpty()); assertEquals(5, service.packHierarchy(fixture.variant()).version());
  }

  @Test void packHierarchyRejectsInvalidReferencesCountsDuplicatesCyclesAndStaleWrites() {
    var fixture = packFixture();
    for (String count : List.of("0", "1.5", "-1", "100000000000000", "")) {
      assertThrows(com.pos.catalog.domain.CatalogValidationException.class, () -> service.setPackHierarchy(fixture.variant(), 3, key(), new PackHierarchyInput(List.of(new PackEdge(fixture.pack(), fixture.base(), count)), "Invalid")));
    }
    assertThrows(com.pos.catalog.domain.CatalogValidationException.class, () -> service.setPackHierarchy(fixture.variant(), 3, key(), new PackHierarchyInput(List.of(new PackEdge(fixture.pack(), key(), "6")), "Unknown")));
    assertThrows(com.pos.catalog.domain.CatalogValidationException.class, () -> service.setPackHierarchy(fixture.variant(), 3, key(), new PackHierarchyInput(List.of(fixture.edges().getFirst(),fixture.edges().getFirst()), "Duplicate")));
    assertThrows(com.pos.catalog.domain.CatalogValidationException.class, () -> service.setPackHierarchy(fixture.variant(), 3, key(), new PackHierarchyInput(List.of(new PackEdge(fixture.pack(), fixture.base(), "5")), "Mismatch")));
    assertThrows(com.pos.catalog.domain.CatalogValidationException.class, () -> service.setPackHierarchy(fixture.variant(), 3, key(), new PackHierarchyInput(List.of(new PackEdge(fixture.pack(),fixture.base(),"6"),new PackEdge(fixture.base(),fixture.pack(),"1")), "Cycle")));
    assertTrue(service.packHierarchy(fixture.variant()).edges().isEmpty());
    service.setPackHierarchy(fixture.variant(), 3, key(), new PackHierarchyInput(fixture.edges(), "Valid"));
    failure("VERSION_CONFLICT", () -> service.setPackHierarchy(fixture.variant(), 3, key(), new PackHierarchyInput(List.of(), "Stale")));
  }

  @Test void savedPackHierarchyPreventsFactorDriftUntilItsUnusedEdgesAreExplicitlyCleared() {
    var fixture = packFixture(); service.setPackHierarchy(fixture.variant(),3,key(),new PackHierarchyInput(fixture.edges(),"Diagram"));
    var before = service.variantUnits(fixture.variant());
    assertThrows(com.pos.catalog.domain.CatalogValidationException.class, () -> service.setVariantUnit(fixture.variant(),fixture.pack(),4,key(),new VariantUnitInput("5",true,true,true,"Would break diagram")));
    assertEquals(before, service.variantUnits(fixture.variant()));
    service.setPackHierarchy(fixture.variant(),4,key(),new PackHierarchyInput(List.of(),"Remove diagram before changing factor"));
    service.setVariantUnit(fixture.variant(),fixture.pack(),5,key(),new VariantUnitInput("5",true,true,true,"New reviewed factor"));
    assertEquals("5", service.variantUnits(fixture.variant()).items().stream().filter(item -> item.unitId().equals(fixture.pack())).findFirst().orElseThrow().baseFactor());
  }

  @Test void packHierarchyRequiresBothLiveManageGrantsIncludingReplayAndRejectsHistoricalRelationshipChanges() {
    var fixture = packFixture(); var command=key(); var input=new PackHierarchyInput(fixture.edges(),"Diagram");
    service.setPackHierarchy(fixture.variant(),3,command,input);
    jdbc.sql("update catalog_variant_unit set historical_used=true where tenant_id=? and variant_id=? and unit_id=?").params(tenant,fixture.variant(),fixture.pack()).update();
    failure("HISTORICAL_UNIT_IN_USE", () -> service.setPackHierarchy(fixture.variant(),4,key(),new PackHierarchyInput(List.of(),"Cannot clear used relationships")));
    jdbc.sql("delete from access_role_permission where role_id=? and permission_code='catalog.units.manage'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.setPackHierarchy(fixture.variant(),3,command,input));
    assertEquals(2, service.packHierarchy(fixture.variant()).edges().size());
    jdbc.sql("insert into access_role_permission values (?, 'catalog.units.manage')").param(role).update();
    jdbc.sql("delete from access_role_permission where role_id=? and permission_code='catalog.manage'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.setPackHierarchy(fixture.variant(),3,command,input));
    jdbc.sql("delete from access_role_permission where role_id=? and permission_code='catalog.read'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.packHierarchy(fixture.variant()));
  }

  @Test void packHierarchyAuditFailureRollsBackFullReplacementRevisionAndEvidence() {
    var fixture=packFixture(); var before=service.packHierarchy(fixture.variant()); var command=key(); var input=new PackHierarchyInput(fixture.edges(),"Diagram");
    var counts=List.of("catalog_change","audit_event","outbox_event","command_receipt").stream().map(this::count).toList();
    var ids=jdbc.sql("select id from outbox_event where tenant_id=?").param(tenant).query(UUID.class).list().stream().map(value -> "'"+value+"'").collect(java.util.stream.Collectors.joining(","));
    jdbc.sql("alter table outbox_event add constraint test_pack_block check (tenant_id <> '"+tenant+"' or id in ("+ids+"))").update();
    try { assertThrows(AuditUnavailableException.class, () -> service.setPackHierarchy(fixture.variant(),3,command,input)); }
    finally { jdbc.sql("alter table outbox_event drop constraint test_pack_block").update(); }
    assertEquals(before,service.packHierarchy(fixture.variant())); assertEquals(counts,List.of("catalog_change","audit_event","outbox_event","command_receipt").stream().map(this::count).toList());
    service.setPackHierarchy(fixture.variant(),3,command,input); assertEquals(2,service.packHierarchy(fixture.variant()).edges().size());
  }

  @Test void packHierarchyAndVariableWeightCannotBeEnabledTogetherInEitherOrder() {
    var base=service.createUnit(key(),new UnitInput("KG",Dimension.MASS,3,true)).id();
    var grams=service.createUnit(key(),new UnitInput("G",Dimension.MASS,3,true)).id();
    var product=service.createProduct(key(),input("PACK-WEIGHT",Map.of("en","Measured"),category("Measured",null).id(),ProductType.STOCKED_GOOD));
    var variant=service.createVariant(product.id(),0,key(),new VariantInput("PACK-WEIGHT-V",Map.of(),base));
    service.setVariantUnit(variant.id(),grams,1,key(),new VariantUnitInput("0.001",true,true,true,"Gram unit"));
    var graph=new PackHierarchyInput(List.of(new PackEdge(base,grams,"1000")),"Unit diagram");
    service.setPackHierarchy(variant.id(),2,key(),graph);
    var policy=new VariantTrackingInput(com.pos.catalog.domain.TrackingPolicy.BaseKind.MASS,com.pos.catalog.domain.TrackingPolicy.TrackingMode.NONE,false,null,0,0,true,"Actual weight capture");
    assertThrows(com.pos.catalog.domain.CatalogValidationException.class, () -> service.setVariantTracking(variant.id(),3,key(),policy));
    assertNull(service.variantTracking(variant.id()).policy());
    service.setPackHierarchy(variant.id(),3,key(),new PackHierarchyInput(List.of(),"Remove fixed graph"));
    service.setVariantTracking(variant.id(),4,key(),policy);
    assertThrows(com.pos.catalog.domain.CatalogValidationException.class, () -> service.setPackHierarchy(variant.id(),5,key(),graph));
    assertTrue(service.packHierarchy(variant.id()).edges().isEmpty());
  }

  @Test void packHierarchyDoesNotDiscloseAnotherBusinessVariantOrAcceptItsUnits() {
    var home=actor; var own=packFixture(); fixture(); var foreign=packFixture();
    actor=home; authenticate();
    failure("NOT_FOUND", () -> service.packHierarchy(foreign.variant()));
    failure("NOT_FOUND", () -> service.setPackHierarchy(foreign.variant(),3,key(),new PackHierarchyInput(List.of(),"Foreign")));
    assertThrows(com.pos.catalog.domain.CatalogValidationException.class, () -> service.setPackHierarchy(own.variant(),3,key(),new PackHierarchyInput(List.of(new PackEdge(foreign.pack(),own.base(),"6")),"Foreign unit")));
  }

  @Test void packHierarchyHttpRequiresExplicitStringCountsReasonParentEtagAndCsrf() throws Exception {
    var fixture=packFixture(); var session=browserSession(); var cookie=new Cookie("__Host-pos-session",session.sessionId());
    var path="/api/v1/catalog/variants/"+fixture.variant()+"/pack-hierarchy";
    var body=json.writeValueAsString(new PackHierarchyInput(fixture.edges(),"Diagram"));
    mvc.perform(get(path).cookie(cookie)).andExpect(status().isOk()).andExpect(header().string("ETag","\"3\""));
    mvc.perform(put(path).cookie(cookie).header("Origin","https://localhost:5173").header("X-CSRF-Token",session.csrfToken()).header("Idempotency-Key",key()).contentType("application/json").content(body)).andExpect(status().isPreconditionRequired());
    mvc.perform(put(path).cookie(cookie).header("Origin","https://localhost:5173").header("Idempotency-Key",key()).header("If-Match","\"3\"").contentType("application/json").content(body)).andExpect(status().isForbidden());
    for (var invalid:List.of(body.replace("\"12\"","12"), body.substring(0,body.length()-1)+",\"baseFactor\":\"999\"}")) {
      mvc.perform(put(path).cookie(cookie).header("Origin","https://localhost:5173").header("X-CSRF-Token",session.csrfToken()).header("Idempotency-Key",key()).header("If-Match","\"3\"").contentType("application/json").content(invalid)).andExpect(status().isBadRequest());
    }
    mvc.perform(put(path).cookie(cookie).header("Origin","https://localhost:5173").header("X-CSRF-Token",session.csrfToken()).header("Idempotency-Key",key()).header("If-Match","\"3\"").contentType("application/json").content(body))
        .andExpect(status().isOk()).andExpect(header().string("ETag","\"4\"")).andExpect(jsonPath("$.id").value(fixture.product().toString()));
    mvc.perform(get(path).cookie(cookie).param("tenantId",tenant.toString())).andExpect(status().isBadRequest());
  }

  @Test
  void descriptiveDetailsPreserveIdentityNormalizeTextAndSupportExplicitClearing() {
    var fixture = barcodeVariant("DETAILS"); var id = fixture.variant();
    var before = service.variant(id); var product = service.product(fixture.product());
    assertNull(service.variantDetails(id).details());
    var first = service.setVariantDetails(id, product.version(), key(), new VariantDetailsInput(" 001-aB ", " Cafe\u0301 ", " Keep dry\r\nAvoid sunlight ", "Supplier details"));
    assertEquals(fixture.product(), first.id()); assertEquals(product.version() + 1, first.version());
    assertEquals(new VariantDetails("001-aB", "Café", "Keep dry\nAvoid sunlight"), service.variantDetails(id).details());
    assertEquals(before, service.variant(id)); assertEquals(product.names(), service.product(fixture.product()).names());
    assertEquals(product.sku(), service.product(fixture.product()).sku());
    service.setVariantDetails(id, first.version(), key(), new VariantDetailsInput("", "", "", "Remove obsolete supplied text"));
    assertEquals(new VariantDetails("", "", ""), service.variantDetails(id).details());
    assertEquals(1, count("catalog_variant_descriptive_details"));
    assertEquals(product.version() + 2, service.variantDetails(id).version());
  }

  @Test
  void descriptiveDetailsBindVariantPayloadAndOriginalRevisionOnReplay() {
    var fixture = barcodeVariant("DETAIL-REPLAY"); var id = fixture.variant(); var version = service.product(fixture.product()).version();
    var input = new VariantDetailsInput("00123", "Pakistan", "Dry storage", "Supplied text"); var command = key();
    var first = service.setVariantDetails(id, version, command, input);
    service.setVariantDetails(id, version + 1, key(), new VariantDetailsInput("Updated", "", "", "Another update"));
    assertEquals(first, service.setVariantDetails(id, version, command, input));
    assertEquals("Updated", service.variantDetails(id).details().manufacturerPartNumber());
    failure("VERSION_CONFLICT", () -> service.setVariantDetails(id, version, key(), input));
    assertThrows(IdempotencyConflictException.class, () -> service.setVariantDetails(id, version, command, new VariantDetailsInput("Different", "Pakistan", "Dry storage", "Supplied text")));
    var second = service.createVariant(fixture.product(), version + 2, key(), new VariantInput("DETAIL-SECOND", Map.of("size", "Other"), fixture.unit()));
    assertThrows(IdempotencyConflictException.class, () -> service.setVariantDetails(second.id(), version, command, input));
  }

  @Test
  void descriptiveDetailsRejectIncompleteOverlongAndControlTextWithoutEvidenceWrites() {
    var fixture = barcodeVariant("DETAIL-VALIDATE"); var id = fixture.variant(); var version = service.product(fixture.product()).version();
    int receipts = count("command_receipt");
    failure("INVALID_CATALOG_INPUT", () -> service.setVariantDetails(id, version, key(), new VariantDetailsInput(null, "", "", "Reason")));
    for (var input : List.of(new VariantDetailsInput("a".repeat(201), "", "", "Reason"),
        new VariantDetailsInput("", "a".repeat(201), "", "Reason"), new VariantDetailsInput("", "", "a".repeat(2001), "Reason"),
        new VariantDetailsInput("", "", "bad\u0000text", "Reason"), new VariantDetailsInput("", "", "bad\rtext", "Reason"), new VariantDetailsInput("", "", "", " "))) {
      assertThrows(com.pos.catalog.domain.CatalogValidationException.class, () -> service.setVariantDetails(id, version, key(), input));
    }
    assertNull(service.variantDetails(id).details()); assertEquals(version, service.product(fixture.product()).version());
    assertEquals(receipts, count("command_receipt"));
  }

  @Test
  void descriptiveDetailsDoNotDiscloseOrModifyAnotherBusinessVariant() {
    var home = actor;
    fixture();
    var foreign = barcodeVariant("FOREIGN-DETAILS");
    service.setVariantDetails(foreign.variant(), 1, key(), new VariantDetailsInput("Foreign part", "", "", "Foreign details"));
    actor = home; authenticate();
    failure("NOT_FOUND", () -> service.variantDetails(foreign.variant()));
    failure("NOT_FOUND", () -> service.setVariantDetails(foreign.variant(), 2, key(), new VariantDetailsInput("Overwrite", "", "", "Foreign attempt")));
    assertEquals("Foreign part", jdbc.sql("select manufacturer_part_number from catalog_variant_descriptive_details where tenant_id = ? and variant_id = ?")
        .params(tenant, foreign.variant()).query(String.class).single());
  }

  @Test
  void descriptiveDetailsRequireLiveOwnerGrantsAndRemainSeparateFromUnitAndTrackingEdits() {
    var fixture = barcodeVariant("DETAIL-GRANTS"); var id = fixture.variant(); var version = service.product(fixture.product()).version();
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.units.manage'").param(role).update();
    var command = key(); var input = new VariantDetailsInput("001", "Origin", "Notes", "Reason");
    service.setVariantDetails(id, version, command, input);
    jdbc.sql("insert into access_role_permission values (?, 'catalog.units.manage')").param(role).update();
    service.setVariantUnit(id, fixture.unit(), version + 1, key(), new VariantUnitInput("1", true, true, true, "Base mapping"));
    assertEquals(new VariantDetails("001", "Origin", "Notes"), service.variantDetails(id).details());
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.manage'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.setVariantDetails(id, version, command, input));
    assertNotNull(service.variantDetails(id).details());
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.read'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.variantDetails(id));
  }

  @Test
  void descriptiveDetailsOutboxFailureRollsBackCreationAndReplacementAndAllowsSameKeyRetry() {
    var fixture = barcodeVariant("DETAIL-ROLLBACK"); var id = fixture.variant();
    for (int attempt = 0; attempt < 2; attempt++) {
      var before = service.variantDetails(id); var command = key(); var input = new VariantDetailsInput("Part " + attempt, "Origin", "Notes", "Update");
      var counts = List.of("catalog_change", "audit_event", "outbox_event", "command_receipt").stream().map(this::count).toList();
      var existingIds = jdbc.sql("select id from outbox_event where tenant_id = ?").param(tenant)
          .query(UUID.class).list().stream().map(value -> "'" + value + "'").collect(java.util.stream.Collectors.joining(","));
      jdbc.sql("alter table outbox_event add constraint test_detail_block check (tenant_id <> '" + tenant + "' or id in (" + existingIds + "))").update();
      try { assertThrows(AuditUnavailableException.class, () -> service.setVariantDetails(id, before.version(), command, input)); }
      finally { jdbc.sql("alter table outbox_event drop constraint test_detail_block").update(); }
      assertEquals(before, service.variantDetails(id));
      assertEquals(counts, List.of("catalog_change", "audit_event", "outbox_event", "command_receipt").stream().map(this::count).toList());
      service.setVariantDetails(id, before.version(), command, input);
    }
  }

  @Test
  void descriptiveDetailHttpRequiresClosedStringInputCsrfAndReviewedParentVersion() throws Exception {
    var fixture = barcodeVariant("DETAIL-HTTP"); var id = fixture.variant(); var version = service.product(fixture.product()).version();
    var session = browserSession(); var cookie = new Cookie("__Host-pos-session", session.sessionId());
    var path = "/api/v1/catalog/variants/" + id + "/descriptive-details";
    var body = "{\"manufacturerPartNumber\":\"00123\",\"countryOfOrigin\":\"Pakistan\",\"storageNotes\":\"Dry\",\"reason\":\"Supplier text\"}";
    mvc.perform(get(path).cookie(cookie)).andExpect(status().isOk()).andExpect(header().string("ETag", "\"" + version + "\""));
    mvc.perform(put(path).cookie(cookie).header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
        .header("Idempotency-Key", key()).contentType("application/json").content(body)).andExpect(status().isPreconditionRequired());
    mvc.perform(put(path).cookie(cookie).header("Origin", "https://localhost:5173").header("Idempotency-Key", key())
        .header("If-Match", "\"" + version + "\"").contentType("application/json").content(body)).andExpect(status().isForbidden());
    for (String invalid : List.of(body.replace("\"00123\"", "123"), body.substring(0, body.length() - 1) + ",\"sku\":\"OTHER\"}")) {
      mvc.perform(put(path).cookie(cookie).header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
          .header("Idempotency-Key", key()).header("If-Match", "\"" + version + "\"").contentType("application/json").content(invalid)).andExpect(status().isBadRequest());
    }
    mvc.perform(put(path).cookie(cookie).header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
        .header("Idempotency-Key", key()).header("If-Match", "\"" + version + "\"").contentType("application/json").content(body))
        .andExpect(status().isOk()).andExpect(header().string("ETag", "\"" + (version + 1) + "\""));
    mvc.perform(get(path).cookie(cookie)).andExpect(status().isOk()).andExpect(jsonPath("$.details.manufacturerPartNumber").value("00123"));
    mvc.perform(get(path).cookie(cookie).param("tenantId", tenant.toString())).andExpect(status().isBadRequest());
    authenticate(); failure("NOT_FOUND", () -> service.variantDetails(key()));
  }

  @Test
  void compatibleBrandPagesFilterBeforePaginationAndBindManufacturerAndActiveFilters() {
    var manufacturer = service.createManufacturer(key(), new ManufacturerInput("COMPAT", "Legal", "Compatible", true)).id();
    var other = service.createManufacturer(key(), new ManufacturerInput("OTHER", "Other", "Other", true)).id();
    var linked = service.createBrand(key(), new BrandInput("Linked", manufacturer)).id();
    var unlinked = service.createBrand(key(), new BrandInput("Unlinked", null)).id();
    var excluded = service.createBrand(key(), new BrandInput("Different", other)).id();
    int evidence = count("catalog_change");
    var first = service.compatibleBrands(null, true, manufacturer, 1, null);
    assertEquals(1, first.items().size()); assertNotNull(first.nextCursor());
    var second = service.compatibleBrands(null, true, manufacturer, 1, first.nextCursor());
    assertEquals(1, second.items().size()); assertNull(second.nextCursor());
    assertEquals(java.util.Set.of(linked, unlinked), java.util.Set.of(first.items().getFirst().id(), second.items().getFirst().id()));
    assertEquals(List.of(unlinked), service.compatibleBrands(null, true, null, 50, null).items().stream().map(Master::id).toList());
    assertEquals(3, service.masters(Kind.BRAND, null, true, null, 50, null).items().size());
    failure("INVALID_CURSOR", () -> service.compatibleBrands(null, true, other, 1, first.nextCursor()));
    failure("INVALID_CURSOR", () -> service.compatibleBrands(null, true, null, 1, first.nextCursor()));
    failure("INVALID_CURSOR", () -> service.compatibleBrands(null, false, manufacturer, 1, first.nextCursor()));
    failure("INVALID_CURSOR", () -> service.masters(Kind.BRAND, null, true, null, 1, first.nextCursor()));
    assertEquals(evidence, count("catalog_change"));
    assertTrue(service.compatibleBrands(null, true, manufacturer, 50, null).items().stream().noneMatch(item -> item.id().equals(excluded)));
  }

  @Test
  void compatibleBrandsKeepLiteralSearchAndActiveSemanticsWithoutChangingReferences() {
    var id = service.createManufacturer(key(), new ManufacturerInput("MATCH", "Legal", "Display", true)).id();
    var literal = service.createBrand(key(), new BrandInput("100%_!", id)).id();
    service.createBrand(key(), new BrandInput("100XXX", id));
    assertEquals(literal, service.compatibleBrands("%_!", true, id, 50, null).items().getFirst().id());
    service.setMasterStatus(Kind.BRAND, literal, 0, key(), new MasterStatusInput(false, "Pause"));
    assertTrue(service.compatibleBrands("%_!", true, id, 50, null).items().isEmpty());
    assertEquals(literal, service.compatibleBrands("%_!", false, id, 50, null).items().getFirst().id());
    assertEquals(2, service.compatibleBrands(null, null, id, 50, null).items().size());
    assertEquals(id, service.master(Kind.BRAND, literal).manufacturerId());
  }

  @Test
  void compatibleBrandsAuthorizeLiveAndHideForeignManufacturersAndBrands() {
    var foreign = key(); var manufacturer = key(); var brand = key();
    jdbc.sql("insert into business values (?, 'Foreign')").param(foreign).update();
    jdbc.sql("insert into catalog_manufacturer values (?,?,'FOREIGN','Legal','Display',true,0,current_timestamp,current_timestamp)").params(manufacturer, foreign).update();
    jdbc.sql("insert into catalog_brand values (?,?,'Foreign unlinked',null,true,0,current_timestamp,current_timestamp)").params(brand, foreign).update();
    assertTrue(service.compatibleBrands(null, null, null, 50, null).items().isEmpty());
    failure("NOT_FOUND", () -> service.compatibleBrands(null, null, manufacturer, 50, null));
    failure("NOT_FOUND", () -> service.compatibleBrands(null, null, key(), 50, null));
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.read'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.compatibleBrands(null, null, null, 50, null));
    assertEquals(0, count("command_receipt"));
  }

  @Test
  void compatibleBrandHttpIsAReadAndRejectsAmbiguousMalformedAndUnknownSelectors() throws Exception {
    var id = service.createManufacturer(key(), new ManufacturerInput("HTTP-COMPAT", "Legal", "Display", true)).id();
    service.createBrand(key(), new BrandInput("Linked", id)); service.createBrand(key(), new BrandInput("Unlinked", null));
    var session = browserSession(); var cookie = new Cookie("__Host-pos-session", session.sessionId());
    var path = "/api/v1/catalog/brands/compatible";
    mvc.perform(get(path).cookie(cookie).param("manufacturerId", id.toString()).param("active", "true"))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(header().string("Vary", "Cookie")).andExpect(jsonPath("$.items.length()").value(2));
    mvc.perform(get(path).cookie(cookie)).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
    for (var invalid : Map.of("manufacturerId", "", "active", "1", "limit", "201", "tenantId", tenant.toString(), "parentId", id.toString(), "cursor", "broken").entrySet()) {
      mvc.perform(get(path).cookie(cookie).param(invalid.getKey(), invalid.getValue())).andExpect(status().isBadRequest());
    }
    mvc.perform(get(path).cookie(cookie).param("manufacturerId", id.toString(), id.toString())).andExpect(status().isBadRequest());
    mvc.perform(get(path)).andExpect(status().isUnauthorized());
  }

  @Test
  void unitNamesPreserveSemanticsProductRevisionsAndCapturedMappings() {
    var fixture = barcodeVariant("UNIT-NAME");
    service.setVariantUnit(fixture.variant(), fixture.unit(), 1, key(), new VariantUnitInput("1", true, true, false, "Explicit base"));
    var before = service.master(Kind.UNIT, fixture.unit());
    var product = service.product(fixture.product());
    var mappings = service.variantUnits(fixture.variant());
    var input = new UnitNameInput("  Cafe\u0301 piece %_!  ", "Correct spelling"); var command = key();
    var first = service.updateUnitName(fixture.unit(), 0, command, input);
    var changed = service.master(Kind.UNIT, fixture.unit());
    assertEquals("Café piece %_!", changed.names().get("en"));
    assertEquals(before.code(), changed.code()); assertEquals(before.dimension(), changed.dimension());
    assertEquals(before.precision(), changed.precision()); assertEquals(before.fractionalAllowed(), changed.fractionalAllowed());
    assertEquals(before.active(), changed.active()); assertEquals(1, changed.version());
    assertEquals(product, service.product(fixture.product())); assertEquals(mappings, service.variantUnits(fixture.variant()));
    assertTrue(service.masters(Kind.UNIT, "%_!", null, null, 50, null).items().stream().anyMatch(value -> value.id().equals(fixture.unit())));
    assertTrue(service.masters(Kind.UNIT, before.code(), null, null, 50, null).items().stream().anyMatch(value -> value.id().equals(fixture.unit())));
    service.setMasterStatus(Kind.UNIT, fixture.unit(), 1, key(), new MasterStatusInput(false, "Inactive"));
    service.updateUnitName(fixture.unit(), 2, key(), new UnitNameInput("Single piece", "Label correction"));
    assertFalse(service.master(Kind.UNIT, fixture.unit()).active());
    assertEquals(first, service.updateUnitName(fixture.unit(), 0, command, input));
    failure("VERSION_CONFLICT", () -> service.updateUnitName(fixture.unit(), 0, key(), input));
    assertThrows(IdempotencyConflictException.class, () -> service.updateUnitName(fixture.unit(), 0, command, new UnitNameInput("Changed", "Reason")));
    assertEquals(4, service.history(Kind.UNIT, fixture.unit(), 50, null).items().size());
  }

  @Test
  void unitNameValidationAndBothLivePermissionsApplyBeforeReplay() {
    var id = service.createUnit(key(), new UnitInput("EA", Dimension.COUNT, 0, false)).id();
    for (var invalid : List.of("", " ", "a".repeat(201), "Bad\u0000name")) {
      assertThrows(com.pos.catalog.domain.CatalogValidationException.class,
          () -> service.updateUnitName(id, 0, key(), new UnitNameInput(invalid, "Reason")));
    }
    assertThrows(com.pos.catalog.domain.CatalogValidationException.class,
        () -> service.updateUnitName(id, 0, key(), new UnitNameInput("Piece", " ")));
    var input = new UnitNameInput("Piece", "Correction"); var command = key();
    service.updateUnitName(id, 0, command, input);
    for (var permission : List.of("catalog.units.manage", "catalog.manage")) {
      jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = ?").params(role, permission).update();
      assertThrows(AccessDeniedException.class, () -> service.updateUnitName(id, 0, command, input));
      jdbc.sql("insert into access_role_permission values (?, ?)").params(role, permission).update();
    }
    failure("NOT_FOUND", () -> service.updateUnitName(key(), 0, key(), input));
  }

  @Test
  void masterNameCorrectionsPreserveCodesStatusesAndProductRelationships() {
    var masters = statusMasters(); var manufacturer = masters.get(Kind.MANUFACTURER); var brand = masters.get(Kind.BRAND);
    var product = service.createProduct(key(), new ProductInput("NAME-REF", Map.of("en", "Product"), "",
        masters.get(Kind.CATEGORY), manufacturer, brand, ProductType.STOCKED_GOOD));
    var productBefore = service.product(product.id());
    service.setMasterStatus(Kind.MANUFACTURER, manufacturer, 0, key(), new MasterStatusInput(false, "Temporarily inactive"));
    var manufacturerBefore = service.master(Kind.MANUFACTURER, manufacturer);
    service.updateManufacturerNames(manufacturer, 1, key(), new ManufacturerNamesInput("  Cafe\u0301 Ltd  ", " Correct display ", "Correction"));
    service.updateBrandName(brand, 0, key(), new BrandNameInput(" Correct brand ", "Spelling"));
    var current = service.master(Kind.MANUFACTURER, manufacturer);
    assertEquals(Map.of("legal", "Café Ltd", "display", "Correct display"), current.names());
    assertEquals(manufacturerBefore.code(), current.code()); assertFalse(current.active()); assertEquals(2, current.version());
    var currentBrand = service.master(Kind.BRAND, brand);
    assertEquals("Correct brand", currentBrand.names().get("en")); assertEquals(manufacturer, currentBrand.manufacturerId());
    assertTrue(currentBrand.active()); assertEquals(1, currentBrand.version());
    assertEquals(productBefore, service.product(product.id()));
    assertEquals(3, service.history(Kind.MANUFACTURER, manufacturer, 50, null).items().size());
    assertEquals(2, service.history(Kind.BRAND, brand, 50, null).items().size());
    assertEquals("Correct display", service.masters(Kind.MANUFACTURER, "Correct display", null, null, 50, null).items().getFirst().names().get("display"));
    assertTrue(service.masters(Kind.BRAND, "Correct brand", null, null, 50, null).items().stream().anyMatch(item -> item.id().equals(brand)));
  }

  @Test
  void masterNamesReplayOriginalResultsRejectStaleAndBindTheCompleteInput() {
    var masters = statusMasters(); var id = masters.get(Kind.MANUFACTURER); var brand = masters.get(Kind.BRAND);
    var command = key(); var input = new ManufacturerNamesInput("Legal", "Display", "Correction");
    var original = service.updateManufacturerNames(id, 0, command, input);
    service.updateManufacturerNames(id, 1, key(), new ManufacturerNamesInput("Legal two", "Display two", "Another correction"));
    assertEquals(original, service.updateManufacturerNames(id, 0, command, input));
    assertEquals("Display two", service.master(Kind.MANUFACTURER, id).names().get("display"));
    failure("VERSION_CONFLICT", () -> service.updateManufacturerNames(id, 0, key(), input));
    assertThrows(IdempotencyConflictException.class, () -> service.updateManufacturerNames(id, 0, command, new ManufacturerNamesInput("Changed", "Display", "Correction")));
    var brandKey = key(); var brandInput = new BrandNameInput("Name", "Correction");
    var brandResult = service.updateBrandName(brand, 0, brandKey, brandInput);
    service.updateBrandName(brand, 1, key(), new BrandNameInput("Another name", "Second"));
    assertEquals(brandResult, service.updateBrandName(brand, 0, brandKey, brandInput));
    failure("VERSION_CONFLICT", () -> service.updateBrandName(brand, 0, key(), brandInput));
    assertThrows(IdempotencyConflictException.class, () -> service.updateBrandName(brand, 0, brandKey, new BrandNameInput("Name", "Changed reason")));
  }

  @Test
  void masterNamesRejectInvalidTextWithoutWritingAndRecheckLivePermissionOnReplay() {
    var masters = statusMasters(); var id = masters.get(Kind.MANUFACTURER); var brand = masters.get(Kind.BRAND);
    int before = count("command_receipt");
    for (String invalid : java.util.Arrays.asList(null, " ", "a".repeat(201), "bad\nname")) {
      assertThrows(com.pos.catalog.domain.CatalogValidationException.class,
          () -> service.updateManufacturerNames(id, 0, key(), new ManufacturerNamesInput(invalid, "Display", "Reason")));
      assertThrows(com.pos.catalog.domain.CatalogValidationException.class,
          () -> service.updateBrandName(brand, 0, key(), new BrandNameInput(invalid, "Reason")));
    }
    assertThrows(com.pos.catalog.domain.CatalogValidationException.class,
        () -> service.updateManufacturerNames(id, 0, key(), new ManufacturerNamesInput("Legal", " ", "Reason")));
    assertThrows(com.pos.catalog.domain.CatalogValidationException.class,
        () -> service.updateBrandName(brand, 0, key(), new BrandNameInput("Name", " ")));
    assertEquals(before, count("command_receipt"));
    var command = key(); var input = new BrandNameInput("Corrected", "Reason");
    service.updateBrandName(brand, 0, command, input);
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.manage'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.updateBrandName(brand, 0, command, input));
    assertThrows(AccessDeniedException.class, () -> service.updateManufacturerNames(id, 0, key(), new ManufacturerNamesInput("Legal", "Display", "Reason")));
  }

  @Test
  void nameCorrectionsCannotAddressForeignBusinessMasters() {
    var foreign = key(); var manufacturer = key(); var brand = key();
    jdbc.sql("insert into business values (?, 'Foreign')").param(foreign).update();
    jdbc.sql("insert into catalog_manufacturer values (?,?,'FOREIGN','Legal','Display',true,0,current_timestamp,current_timestamp)")
        .params(manufacturer, foreign).update();
    jdbc.sql("insert into catalog_brand values (?,?,'Foreign brand',?,true,0,current_timestamp,current_timestamp)")
        .params(brand, foreign, manufacturer).update();
    failure("NOT_FOUND", () -> service.updateManufacturerNames(manufacturer, 0, key(), new ManufacturerNamesInput("Legal", "Display", "Reason")));
    failure("NOT_FOUND", () -> service.updateBrandName(brand, 0, key(), new BrandNameInput("Name", "Reason")));
    assertEquals(0, count("command_receipt"));
  }

  @Test
  void failedMasterNameEvidenceRollsBackBothKindsAndAllowsSameKeyRetry() {
    var masters = statusMasters();
    for (var kind : List.of(Kind.MANUFACTURER, Kind.BRAND, Kind.UNIT)) {
      var id = masters.get(kind); var before = service.master(kind, id); var command = key();
      var existingIds = jdbc.sql("select id from outbox_event where tenant_id = ?").param(tenant)
          .query(UUID.class).list().stream().map(value -> "'" + value + "'").collect(java.util.stream.Collectors.joining(","));
      var counts = List.of("catalog_change", "audit_event", "outbox_event", "command_receipt").stream().map(this::count).toList();
      jdbc.sql("alter table outbox_event add constraint test_name_block check (tenant_id <> '" + tenant + "' or id in (" + existingIds + "))").update();
      Runnable change = () -> {
        if (kind == Kind.MANUFACTURER) service.updateManufacturerNames(id, 0, command, new ManufacturerNamesInput("Corrected legal", "Corrected display", "Reason"));
        else if (kind == Kind.BRAND) service.updateBrandName(id, 0, command, new BrandNameInput("Corrected brand", "Reason"));
        else service.updateUnitName(id, 0, command, new UnitNameInput("Corrected unit", "Reason"));
      };
      try { assertThrows(AuditUnavailableException.class, change::run); }
      finally { jdbc.sql("alter table outbox_event drop constraint test_name_block").update(); }
      assertEquals(before, service.master(kind, id));
      assertEquals(counts, List.of("catalog_change", "audit_event", "outbox_event", "command_receipt").stream().map(this::count).toList());
      change.run(); assertEquals(1, service.master(kind, id).version());
    }
  }

  @Test
  void aliasHttpRequiresClosedStringInputAndReviewedParentEtag() throws Exception {
    var id = barcodeVariant("ALIAS-HTTP").product();
    var version = service.product(id).version();
    var session = browserSession(); var cookie = new Cookie("__Host-pos-session", session.sessionId());
    var path = "/api/v1/catalog/products/" + id + "/search-aliases";
    mvc.perform(get(path).cookie(cookie)).andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"" + version + "\""))
        .andExpect(header().string("Cache-Control", "no-store"));
    for (String invalid : List.of("{\"items\":[{\"locale\":\"en\",\"text\":12}],\"reason\":\"Edit\"}",
        "{\"items\":[],\"reason\":\"Edit\",\"tenantId\":\"other\"}")) {
      mvc.perform(put(path).cookie(cookie).header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
          .header("Idempotency-Key", key()).header("If-Match", "\"" + version + "\"")
          .contentType("application/json").content(invalid)).andExpect(status().isBadRequest());
    }
    mvc.perform(put(path).cookie(cookie).header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
        .header("Idempotency-Key", key()).header("If-Match", "\"" + version + "\"")
        .contentType("application/json").content("{\"items\":[{\"locale\":\"ur-Latn\",\"text\":\"Doodh\"}],\"reason\":\"Local name\"}"))
        .andExpect(status().isOk()).andExpect(header().string("ETag", "\"" + (version + 1) + "\""));
    mvc.perform(get(path).cookie(cookie)).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].text").value("Doodh"));
  }

  @Test
  void nameCorrectionHttpUsesClosedTextInputsAndMasterPreconditions() throws Exception {
    var masters = statusMasters(); var session = browserSession(); var cookie = new Cookie("__Host-pos-session", session.sessionId());
    for (var kind : List.of(Kind.MANUFACTURER, Kind.BRAND, Kind.UNIT)) {
      var path = "/api/v1/catalog/" + (kind == Kind.MANUFACTURER ? "manufacturers/" : kind == Kind.BRAND ? "brands/" : "units/")
          + masters.get(kind) + (kind == Kind.UNIT ? "/name" : "");
      var body = kind == Kind.MANUFACTURER ? "{\"legalName\":\"Correct legal\",\"displayName\":\"Correct display\",\"reason\":\"Correction\"}"
          : "{\"name\":\"Correct brand\",\"reason\":\"Correction\"}";
      mvc.perform(patch(path).cookie(cookie).header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
          .header("Idempotency-Key", key()).contentType("application/json").content(body)).andExpect(status().isPreconditionRequired());
      mvc.perform(patch(path).cookie(cookie).header("Origin", "https://localhost:5173").header("Idempotency-Key", key())
          .header("If-Match", "\"0\"").contentType("application/json").content(body)).andExpect(status().isForbidden());
      for (String invalid : List.of(body.replace("\"Correction\"", "12"), body.substring(0, body.length() - 1) + ",\"active\":false}",
          body.substring(0, body.length() - 1) + ",\"manufacturerId\":null}")) {
        mvc.perform(patch(path).cookie(cookie).header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
            .header("Idempotency-Key", key()).header("If-Match", "\"0\"").contentType("application/json").content(invalid)).andExpect(status().isBadRequest());
      }
      mvc.perform(patch(path + "?tenantId=" + tenant).cookie(cookie).header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
          .header("Idempotency-Key", key()).header("If-Match", "\"0\"").contentType("application/json").content(body)).andExpect(status().isBadRequest());
      var command = key();
      for (int attempt = 0; attempt < 2; attempt++) {
        mvc.perform(patch(path).cookie(cookie).header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
            .header("Idempotency-Key", command).header("If-Match", "\"0\"").contentType("application/json").content(body))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"1\""))
            .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$.status").value("READY"));
      }
    }
  }

  @Test
  void aliasesReplaceAtomicallyNormalizeAndReplayOriginalRevision() {
    var id = barcodeVariant("ALIASES").product();
    var before = service.product(id);
    var version = before.version();
    var command = key();
    var input = new SearchAliasesInput(List.of(new SearchAlias("ur-Latn", "  Doodh  "),
        new SearchAlias("en", "Cafe\u0301"), new SearchAlias("ur", "دودھ")), "Local search names");
    var result = service.setProductSearchAliases(id, version, command, input);
    assertEquals(version + 1, result.version());
    assertEquals(List.of(new SearchAlias("ur-Latn", "Doodh"), new SearchAlias("en", "Café"),
        new SearchAlias("ur", "دودھ")), service.productSearchAliases(id).items());
    assertEquals(before.sku(), service.product(id).sku());
    assertEquals(before.names(), service.product(id).names());
    service.setProductSearchAliases(id, version + 1, key(), new SearchAliasesInput(List.of(), "Clear"));
    assertTrue(service.productSearchAliases(id).items().isEmpty());
    assertEquals(result, service.setProductSearchAliases(id, version, command, input));
    assertEquals(version + 2, service.productSearchAliases(id).version());
  }

  @Test
  void aliasesRejectInvalidListsDuplicatesStaleAndRevokedAuthority() {
    var id = barcodeVariant("ALIAS-VALIDATION").product();
    var version = service.product(id).version();
    failure("INVALID_SEARCH_ALIASES", () -> service.setProductSearchAliases(id, version, key(), new SearchAliasesInput(null, "Reason")));
    failure("INVALID_SEARCH_ALIASES", () -> service.setProductSearchAliases(id, version, key(),
        new SearchAliasesInput(java.util.Collections.nCopies(21, new SearchAlias("en", "Alias")), "Reason")));
    failure("INVALID_SEARCH_ALIASES", () -> service.setProductSearchAliases(id, version, key(),
        new SearchAliasesInput(List.of(new SearchAlias("fr", "Alias")), "Reason")));
    failure("DUPLICATE_SEARCH_ALIAS", () -> service.setProductSearchAliases(id, version, key(),
        new SearchAliasesInput(List.of(new SearchAlias("en", "Café"), new SearchAlias("ur-Latn", " CAFE\u0301 ")), "Reason")));
    assertEquals(version, service.product(id).version());
    var command = key(); var input = new SearchAliasesInput(List.of(new SearchAlias("en", "Alias")), "Reason");
    service.setProductSearchAliases(id, version, command, input);
    failure("VERSION_CONFLICT", () -> service.setProductSearchAliases(id, version, key(), input));
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.manage'").param(role).update();
    assertEquals(1, service.productSearchAliases(id).items().size());
    assertThrows(AccessDeniedException.class, () -> service.setProductSearchAliases(id, version, command, input));
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.read'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.productSearchAliases(id));
  }

  @Test
  void aliasOutboxFailureRestoresFullListParentRevisionAndReceipt() {
    var id = barcodeVariant("ALIAS-ROLLBACK").product();
    var version = service.product(id).version();
    service.setProductSearchAliases(id, version, key(), new SearchAliasesInput(List.of(new SearchAlias("en", "Original")), "Initial"));
    var before = service.productSearchAliases(id);
    var counts = List.of("catalog_change", "audit_event", "outbox_event", "command_receipt").stream().map(this::count).toList();
    var existingIds = jdbc.sql("select id from outbox_event where tenant_id = ?").param(tenant)
        .query(UUID.class).list().stream().map(value -> "'" + value + "'").collect(java.util.stream.Collectors.joining(","));
    jdbc.sql("alter table outbox_event add constraint test_alias_block check (tenant_id <> '" + tenant + "' or id in (" + existingIds + "))").update();
    var command = key(); var input = new SearchAliasesInput(List.of(new SearchAlias("ur-Latn", "Replacement")), "Replace");
    try { assertThrows(AuditUnavailableException.class, () -> service.setProductSearchAliases(id, before.version(), command, input)); }
    finally { jdbc.sql("alter table outbox_event drop constraint test_alias_block").update(); }
    assertEquals(before, service.productSearchAliases(id));
    assertEquals(counts, List.of("catalog_change", "audit_event", "outbox_event", "command_receipt").stream().map(this::count).toList());
    service.setProductSearchAliases(id, before.version(), command, input);
    assertEquals(input.items(), service.productSearchAliases(id).items());
  }

  private Map<Kind, UUID> statusMasters() {
    var manufacturer = service.createManufacturer(key(), new ManufacturerInput("STATUS", "Status Ltd", "Status", true));
    var brand = service.createBrand(key(), new BrandInput("Status brand", manufacturer.id()));
    var category = category("Status category", null);
    var unit = service.createUnit(key(), new UnitInput("STATUS-EA", Dimension.COUNT, 0, false));
    return Map.of(Kind.MANUFACTURER, manufacturer.id(), Kind.BRAND, brand.id(), Kind.CATEGORY, category.id(), Kind.UNIT, unit.id());
  }

  @Test
  void changesAndReactivatesEachMasterWithoutChangingIdentityAndReplaysOriginalStatusRevision() {
    var masters = statusMasters();
    for (var entry : masters.entrySet()) {
      var kind = entry.getKey(); var id = entry.getValue();
      var before = service.master(kind, id);
      var command = key(); var input = new MasterStatusInput(false, "Temporarily unavailable");
      var result = service.setMasterStatus(kind, id, 0, command, input);
      assertEquals("READY", result.status()); assertEquals(1, result.version());
      var inactive = service.master(kind, id);
      assertFalse(inactive.active()); assertEquals(before.names(), inactive.names());
      assertEquals(before.code(), inactive.code()); assertEquals(before.dimension(), inactive.dimension());
      assertEquals(before.precision(), inactive.precision()); assertEquals(before.fractionalAllowed(), inactive.fractionalAllowed());
      service.setMasterStatus(kind, id, 1, key(), new MasterStatusInput(true, "Available again"));
      assertEquals(result, service.setMasterStatus(kind, id, 0, command, input));
      assertTrue(service.master(kind, id).active()); assertEquals(2, service.master(kind, id).version());
      assertEquals(3, service.history(kind, id, 50, null).items().size());
    }
    for (String table : List.of("catalog_change", "audit_event", "outbox_event", "command_receipt")) assertEquals(12, count(table));
  }

  @Test
  void statusChangesRejectNoOpsStaleVersionsMissingFlagsAndChangedRetryPayloads() {
    var id = category("Status", null).id();
    failure("MASTER_STATUS_UNCHANGED", () -> service.setMasterStatus(Kind.CATEGORY, id, 0, key(), new MasterStatusInput(true, "Already active")));
    failure("INVALID_CATALOG_INPUT", () -> service.setMasterStatus(Kind.CATEGORY, id, 0, key(), new MasterStatusInput(null, "Missing flag")));
    assertThrows(com.pos.catalog.domain.CatalogValidationException.class,
        () -> service.setMasterStatus(Kind.CATEGORY, id, 0, key(), new MasterStatusInput(false, " ")));
    var command = key();
    service.setMasterStatus(Kind.CATEGORY, id, 0, command, new MasterStatusInput(false, "Pause"));
    failure("VERSION_CONFLICT", () -> service.setMasterStatus(Kind.CATEGORY, id, 0, key(), new MasterStatusInput(true, "Stale")));
    assertThrows(IdempotencyConflictException.class,
        () -> service.setMasterStatus(Kind.CATEGORY, id, 0, command, new MasterStatusInput(false, "Changed reason")));
    assertEquals(2, count("catalog_change")); assertEquals(2, count("command_receipt"));
  }

  @Test
  void unitStatusRechecksBothManageGrantsAndDoesNotChangeSavedFactorsOrProductRevision() {
    var fixture = barcodeVariant("MASTER-STATUS");
    service.setVariantUnit(fixture.variant(), fixture.unit(), 1, key(), new VariantUnitInput("1", true, true, true, "Unit"));
    var mappings = service.variantUnits(fixture.variant());
    var command = key(); var input = new MasterStatusInput(false, "Pause unit");
    service.setMasterStatus(Kind.UNIT, fixture.unit(), 0, command, input);
    assertEquals("INACTIVE_UNIT", setupCheck(service.reviewVariantSetup(fixture.variant()), "BASE_UNIT").issueCode());
    assertEquals(mappings, service.variantUnits(fixture.variant()));
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.units.manage'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.setMasterStatus(Kind.UNIT, fixture.unit(), 0, command, input));
    jdbc.sql("insert into access_role_permission values (?, 'catalog.units.manage')").param(role).update();
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.manage'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.setMasterStatus(Kind.UNIT, fixture.unit(), 1, key(), new MasterStatusInput(true, "Reactivate")));
  }

  @Test
  void masterStatusDoesNotCascadeAndForeignIdsAreNotDisclosed() {
    var masters = statusMasters();
    var child = category("Child", masters.get(Kind.CATEGORY));
    service.setMasterStatus(Kind.CATEGORY, masters.get(Kind.CATEGORY), 0, key(), new MasterStatusInput(false, "Pause parent"));
    service.setMasterStatus(Kind.MANUFACTURER, masters.get(Kind.MANUFACTURER), 0, key(), new MasterStatusInput(false, "Pause manufacturer"));
    assertTrue(service.master(Kind.CATEGORY, child.id()).active());
    assertTrue(service.master(Kind.BRAND, masters.get(Kind.BRAND)).active());
    var foreign = key(); var foreignId = key();
    jdbc.sql("insert into business values (?, 'Other')").param(foreign).update();
    jdbc.sql("insert into catalog_category values (?,?,'Other category',null,true,0,current_timestamp,current_timestamp)").params(foreignId, foreign).update();
    failure("NOT_FOUND", () -> service.setMasterStatus(Kind.CATEGORY, foreignId, 0, key(), new MasterStatusInput(false, "Foreign")));
  }

  @Test
  void masterStatusAuditFailureRollsBackStatusVersionAndReceiptAndAllowsSameKeyRecovery() {
    var id = category("Status rollback", null).id();
    var existingIds = jdbc.sql("select id from outbox_event where tenant_id = ?").param(tenant)
        .query(UUID.class).list().stream().map(value -> "'" + value + "'").collect(java.util.stream.Collectors.joining(","));
    jdbc.sql("alter table outbox_event add constraint test_status_block check (tenant_id <> '" + tenant + "' or id in (" + existingIds + "))").update();
    var command = key(); var input = new MasterStatusInput(false, "Pause");
    try { assertThrows(AuditUnavailableException.class, () -> service.setMasterStatus(Kind.CATEGORY, id, 0, command, input)); }
    finally { jdbc.sql("alter table outbox_event drop constraint test_status_block").update(); }
    assertTrue(service.master(Kind.CATEGORY, id).active()); assertEquals(0, service.master(Kind.CATEGORY, id).version());
    for (String table : List.of("catalog_change", "audit_event", "outbox_event", "command_receipt")) assertEquals(1, count(table));
    service.setMasterStatus(Kind.CATEGORY, id, 0, command, input);
    assertFalse(service.master(Kind.CATEGORY, id).active());
  }

  @Test
  void masterStatusHttpUsesClosedBooleanInputStrongVersionCsrfAndOriginalResult() throws Exception {
    var masters = statusMasters();
    var session = browserSession(); var cookie = new Cookie("__Host-pos-session", session.sessionId());
    for (var entry : masters.entrySet()) {
      var collection = switch (entry.getKey()) {
        case MANUFACTURER -> "manufacturers"; case BRAND -> "brands"; case CATEGORY -> "categories"; case UNIT -> "units";
        default -> throw new AssertionError();
      };
      var path = "/api/v1/catalog/" + collection + "/" + entry.getValue() + "/status";
      mvc.perform(patch(path).cookie(cookie).header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
          .header("Idempotency-Key", key()).header("If-Match", "\"0\"").contentType("application/json")
          .content("{\"active\":false,\"reason\":\"Pause\"}"))
          .andExpect(status().isOk()).andExpect(header().string("ETag", "\"1\""))
          .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$.status").value("READY"));
      for (String invalid : List.of("{\"active\":\"true\",\"reason\":\"Coercion\"}", "{\"active\":true,\"reason\":\"Edit\",\"code\":\"OTHER\"}")) {
        mvc.perform(patch(path).cookie(cookie).header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
            .header("Idempotency-Key", key()).header("If-Match", "\"1\"").contentType("application/json").content(invalid))
            .andExpect(status().isBadRequest());
      }
      mvc.perform(patch(path).cookie(cookie).header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
          .header("Idempotency-Key", key()).contentType("application/json").content("{\"active\":true,\"reason\":\"Resume\"}"))
          .andExpect(status().isPreconditionRequired());
      mvc.perform(patch(path).cookie(cookie).header("Origin", "https://localhost:5173")
          .header("Idempotency-Key", key()).header("If-Match", "\"1\"").contentType("application/json").content("{\"active\":true,\"reason\":\"Resume\"}"))
          .andExpect(status().isForbidden());
    }
  }

  private SetupCheck setupCheck(VariantSetupReview review, String code) {
    return review.checks().stream().filter(check -> check.code().equals(code)).findFirst().orElseThrow();
  }

  @Test
  void setupReviewShowsMissingConfigurationWithReadOnlyAccessAndNoEvidenceWrites() {
    var fixture = barcodeVariant("SETUP-EMPTY");
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code <> 'catalog.read'").param(role).update();
    var before = count("catalog_change");
    var review = service.reviewVariantSetup(fixture.variant());
    assertEquals(fixture.product(), review.productId());
    assertEquals(1, review.version());
    assertEquals(8, review.checks().size());
    assertFalse(review.activationAvailable());
    assertEquals("DRAFT_CONFIGURATION_ONLY", review.scope());
    assertEquals(SetupStatus.CONFIGURED, setupCheck(review, "BASE_UNIT").status());
    assertEquals(SetupStatus.NOT_CONFIGURED, setupCheck(review, "UNIT_MAPPINGS").status());
    assertEquals(SetupStatus.NOT_CONFIGURED, setupCheck(review, "TRACKING_POLICY").status());
    assertEquals(SetupStatus.NOT_ASSESSED, setupCheck(review, "TRADING_READINESS").status());
    for (String table : List.of("catalog_change", "audit_event", "outbox_event", "command_receipt")) assertEquals(before, count(table));
  }

  @Test
  void configuredSetupStillDoesNotAssessTradingAndDoesNotInventPurchaseRequirements() {
    var fixture = barcodeVariant("SETUP-CONFIGURED");
    service.setVariantUnit(fixture.variant(), fixture.unit(), 1, key(), new VariantUnitInput("1", true, false, true, "Sale entry"));
    service.setVariantTracking(fixture.variant(), 2, key(), new VariantTrackingInput(
        com.pos.catalog.domain.TrackingPolicy.BaseKind.PIECE, com.pos.catalog.domain.TrackingPolicy.TrackingMode.NONE,
        false, null, 0, 0, false, "Explicit policy"));
    var review = service.reviewVariantSetup(fixture.variant());
    assertEquals(3, review.version());
    for (String code : List.of("UNIT_MAPPINGS", "SALE_UNITS", "TRACKING_POLICY", "TRACKING_MAPPING_COMPATIBILITY")) {
      assertEquals(SetupStatus.CONFIGURED, setupCheck(review, code).status());
    }
    assertEquals(SetupStatus.NOT_CONFIGURED, setupCheck(review, "PURCHASE_UNITS").status());
    assertFalse(review.activationAvailable());
    assertEquals(SetupStatus.NOT_ASSESSED, setupCheck(review, "TRADING_READINESS").status());
  }

  @Test
  void setupReviewRechecksCurrentMasterStateAndSavedConversionWithoutChangingRows() {
    var fixture = barcodeVariant("SETUP-DRIFT");
    service.setVariantUnit(fixture.variant(), fixture.unit(), 1, key(), new VariantUnitInput("1", true, true, true, "Unit"));
    jdbc.sql("update catalog_unit set active = false where tenant_id = ? and id = ?").params(tenant, fixture.unit()).update();
    var review = service.reviewVariantSetup(fixture.variant());
    assertEquals("INACTIVE_UNIT", setupCheck(review, "BASE_UNIT").issueCode());
    assertEquals(SetupStatus.NEEDS_REVIEW, setupCheck(review, "UNIT_MAPPINGS").status());
    jdbc.sql("update catalog_unit set active = true where tenant_id = ? and id = ?").params(tenant, fixture.unit()).update();
    jdbc.sql("update catalog_variant_unit set base_factor = 0.1 where tenant_id = ? and variant_id = ?").params(tenant, fixture.variant()).update();
    review = service.reviewVariantSetup(fixture.variant());
    assertEquals("INVALID_CONVERSION", setupCheck(review, "UNIT_MAPPINGS").issueCode());
    jdbc.sql("update catalog_category set active = false where tenant_id = ?").param(tenant).update();
    assertEquals("INACTIVE_CATALOG_REFERENCE", setupCheck(service.reviewVariantSetup(fixture.variant()), "CATALOG_REFERENCES").issueCode());
    assertEquals(2, service.product(fixture.product()).version());
  }

  @Test
  void setupReviewRejectsRevokedReadAndForeignVariantIds() {
    var fixture = barcodeVariant("SETUP-SCOPE");
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.read'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.reviewVariantSetup(fixture.variant()));
    var other = key(); var otherRole = key();
    jdbc.sql("insert into business values (?, 'Other business')").param(other).update();
    jdbc.sql("insert into app_user_business values (?, ?, 0)").params(user, other).update();
    jdbc.sql("insert into access_role values (?, ?, 'Other reader', true, 0)").params(otherRole, other).update();
    jdbc.sql("insert into access_role_permission values (?, 'catalog.read')").param(otherRole).update();
    jdbc.sql("""
        insert into user_role_grant values (?, ?, ?, 'ORGANIZATION', null,
          timestamp with time zone '2026-01-01 00:00:00+00', null, null, 'Other business', 0)
        """).params(key(), user, otherRole).update();
    actor = new BrowserActor(user, other, null, "Operator", 0, List.of(), List.of()); authenticate();
    failure("NOT_FOUND", () -> service.reviewVariantSetup(fixture.variant()));
  }

  @Test
  void setupReviewDetectsTrackingConflictsEvenWhenSavedConversionStillWorks() {
    var base = service.createUnit(key(), new UnitInput("KG", Dimension.MASS, 3, true));
    var mapped = service.createUnit(key(), new UnitInput("G", Dimension.MASS, 0, false));
    var product = service.createProduct(key(), input("WEIGHED", Map.of("en", "Rice"), category("Food", null).id(), ProductType.STOCKED_GOOD));
    var variant = service.createVariant(product.id(), 0, key(), new VariantInput("WEIGHED-V", Map.of(), base.id()));
    service.setVariantUnit(variant.id(), mapped.id(), 1, key(), new VariantUnitInput("0.001", true, true, true, "Measured unit"));
    service.setVariantTracking(variant.id(), 2, key(), new VariantTrackingInput(
        com.pos.catalog.domain.TrackingPolicy.BaseKind.MASS, com.pos.catalog.domain.TrackingPolicy.TrackingMode.NONE,
        false, null, 0, 0, true, "Actual weight"));
    // Simulate a later master change: a fixed pack mapping remains arithmetically valid but conflicts with variable weight.
    jdbc.sql("update catalog_unit set code = 'BAG', dimension = 'COUNT' where tenant_id = ? and id = ?").params(tenant, mapped.id()).update();
    var review = service.reviewVariantSetup(variant.id());
    assertEquals(SetupStatus.CONFIGURED, setupCheck(review, "UNIT_MAPPINGS").status());
    assertEquals(SetupStatus.CONFIGURED, setupCheck(review, "TRACKING_POLICY").status());
    assertEquals(SetupStatus.NEEDS_REVIEW, setupCheck(review, "TRACKING_MAPPING_COMPATIBILITY").status());
    assertEquals("INVALID_TRACKING_POLICY", setupCheck(review, "TRACKING_MAPPING_COMPATIBILITY").issueCode());
    assertFalse(review.activationAvailable());
  }

  @Test
  void setupReviewHttpUsesParentVersionAndRejectsUnexpectedSelectors() throws Exception {
    var fixture = barcodeVariant("SETUP-HTTP");
    var session = browserSession();
    var cookie = new Cookie("__Host-pos-session", session.sessionId());
    var path = "/api/v1/catalog/variants/" + fixture.variant() + "/setup-review";
    mvc.perform(get(path).cookie(cookie)).andExpect(status().isOk())
        .andExpect(header().string("ETag", "\"1\""))
        .andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(jsonPath("$.activationAvailable").value(false)).andExpect(jsonPath("$.checks.length()").value(8));
    mvc.perform(get(path).cookie(cookie).param("branchId", key().toString())).andExpect(status().isBadRequest());
    mvc.perform(get(path)).andExpect(status().isUnauthorized());
  }

  @Test
  void administrativeBarcodeLookupMatchesEquivalentFormsAndShowsRetiredRecordsWithoutWriting() {
    var fixture = barcodeFixture("LOOKUP");
    service.assignDraftBarcode(fixture.variant(), 1, key(), new DraftBarcodeInput(fixture.unit(), "036000291452", "UPC_A", "Label"));
    var before = count("catalog_change");
    var input = new CatalogService.BarcodeValidationInput("0036000291452", "EAN_13");
    var result = service.lookupDraftBarcode(input);
    assertEquals(fixture.product(), result.productId());
    assertEquals(fixture.variant(), result.assignment().variantId());
    assertEquals(fixture.unit(), result.assignment().unitId());
    assertEquals("036000291452", result.assignment().rawValue());
    assertEquals("Test", result.productNames().get("en"));
    assertEquals("DRAFT", result.assignment().status());
    for (String table : List.of("catalog_change", "audit_event", "outbox_event", "command_receipt")) {
      assertEquals(before, count(table));
    }
    service.retireDraftBarcode(fixture.variant(), result.assignment().id(), 2, key(), new RetireDraftBarcodeInput("Retire"));
    var retired = service.lookupDraftBarcode(input);
    assertEquals("RETIRED", retired.assignment().status());
    assertEquals(3, retired.productVersion());
    assertEquals(result.assignment().id(), retired.assignment().id());
    failure("NOT_FOUND", () -> service.lookupDraftBarcode(new CatalogService.BarcodeValidationInput("4006381333931", "EAN_13")));
    assertThrows(com.pos.catalog.domain.CatalogValidationException.class,
        () -> service.lookupDraftBarcode(new CatalogService.BarcodeValidationInput("036000291453", "UPC_A")));
  }

  @Test
  void barcodeLookupRequiresBothLiveReadPermissionsAndDoesNotDiscloseAnotherBusiness() {
    var fixture = barcodeFixture("LOOKUP-SCOPE");
    service.assignDraftBarcode(fixture.variant(), 1, key(), new DraftBarcodeInput(fixture.unit(), "036000291452", "UPC_A", "Label"));
    var input = new CatalogService.BarcodeValidationInput("036000291452", "UPC_A");
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'barcode.read'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.lookupDraftBarcode(input));
    jdbc.sql("insert into access_role_permission values (?, 'barcode.read')").param(role).update();
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.read'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.lookupDraftBarcode(input));
    var foreign = key(); var foreignRole = key();
    jdbc.sql("insert into business values (?, 'Other business')").param(foreign).update();
    jdbc.sql("insert into app_user_business values (?, ?, 0)").params(user, foreign).update();
    jdbc.sql("insert into access_role values (?, ?, 'Other reader', true, 0)").params(foreignRole, foreign).update();
    for (String permission : List.of("catalog.read", "barcode.read")) {
      jdbc.sql("insert into access_role_permission values (?, ?)").params(foreignRole, permission).update();
    }
    jdbc.sql("""
        insert into user_role_grant values (?, ?, ?, 'ORGANIZATION', null,
          timestamp with time zone '2026-01-01 00:00:00+00', null, null, 'Other business', 0)
        """).params(key(), user, foreignRole).update();
    actor = new BrowserActor(user, foreign, null, "Operator", 0, List.of(), List.of());
    authenticate();
    failure("NOT_FOUND", () -> service.lookupDraftBarcode(input));
  }

  @Test
  void barcodeLookupHttpIsCsrfProtectedStatelessAndRejectsSelectorsOrCoercion() throws Exception {
    var fixture = barcodeFixture("LOOKUP-HTTP");
    service.assignDraftBarcode(fixture.variant(), 1, key(), new DraftBarcodeInput(fixture.unit(), "036000291452", "UPC_A", "Label"));
    var session = browserSession();
    var cookie = new Cookie("__Host-pos-session", session.sessionId());
    var path = "/api/v1/catalog/barcodes/lookup";
    var body = "{\"rawValue\":\"036000291452\",\"symbology\":\"UPC_A\"}";
    mvc.perform(post(path).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", session.csrfToken()).contentType("application/json").content(body))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(header().doesNotExist("ETag"))
        .andExpect(jsonPath("$.assignment.variantId").value(fixture.variant().toString()));
    mvc.perform(post(path).cookie(cookie).header("Origin", "https://localhost:5173")
        .contentType("application/json").content(body)).andExpect(status().isForbidden());
    mvc.perform(post(path).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", session.csrfToken()).param("tenantId", tenant.toString())
        .contentType("application/json").content(body)).andExpect(status().isBadRequest());
    mvc.perform(post(path).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", session.csrfToken()).contentType("application/json")
        .content("{\"rawValue\":36000291452,\"symbology\":\"UPC_A\"}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void retiresDraftBarcodeOnceWithOriginalSnapshotReservationAndReplayPreserved() {
    var fixture = barcodeFixture("RETIRE");
    service.assignDraftBarcode(fixture.variant(), 1, key(), new DraftBarcodeInput(fixture.unit(), "036000291452", "UPC_A", "Label"));
    var original = service.draftBarcodes(fixture.variant()).items().getFirst();
    var before = count("catalog_change");
    var command = key();
    var input = new RetireDraftBarcodeInput("Wrong label selected");
    var result = service.retireDraftBarcode(fixture.variant(), original.id(), 2, command, input);
    assertEquals(3, result.version());
    assertEquals(result, service.retireDraftBarcode(fixture.variant(), original.id(), 2, command, input));
    var retired = service.draftBarcodes(fixture.variant()).items().getFirst();
    assertEquals("RETIRED", retired.status());
    assertEquals(original.id(), retired.id());
    assertEquals(original.rawValue(), retired.rawValue());
    assertEquals(original.baseFactor(), retired.baseFactor());
    assertEquals(1, count("catalog_draft_barcode_retirement"));
    for (String table : List.of("catalog_change", "audit_event", "outbox_event", "command_receipt")) {
      assertEquals(before + 1, count(table));
    }
    failure("VERSION_CONFLICT", () -> service.retireDraftBarcode(fixture.variant(), original.id(), 2, key(), input));
    failure("BARCODE_ALREADY_RETIRED", () -> service.retireDraftBarcode(fixture.variant(), original.id(), 3, key(), input));
    failure("BARCODE_CONFLICT", () -> service.assignDraftBarcode(fixture.variant(), 3, key(),
        new DraftBarcodeInput(fixture.unit(), "0036000291452", "EAN_13", "Cannot reuse retired code")));
    assertEquals(3, service.product(fixture.product()).version());
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'barcode.manage'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.retireDraftBarcode(fixture.variant(), original.id(), 2, command, input));
  }

  @Test
  void retirementRejectsWrongVariantUnknownIdsAndBlankReasonsWithoutChangingRows() {
    var first = barcodeFixture("OWNER");
    var other = barcodeVariant("OTHER");
    service.assignDraftBarcode(first.variant(), 1, key(), new DraftBarcodeInput(first.unit(), "036000291452", "UPC_A", "Label"));
    var id = service.draftBarcodes(first.variant()).items().getFirst().id();
    var input = new RetireDraftBarcodeInput("Retire");
    failure("NOT_FOUND", () -> service.retireDraftBarcode(other.variant(), id, 1, key(), input));
    failure("NOT_FOUND", () -> service.retireDraftBarcode(first.variant(), key(), 2, key(), input));
    assertThrows(com.pos.catalog.domain.CatalogValidationException.class,
        () -> service.retireDraftBarcode(first.variant(), id, 2, key(), new RetireDraftBarcodeInput(" ")));
    assertEquals(0, count("catalog_draft_barcode_retirement"));
    assertEquals("DRAFT", service.draftBarcodes(first.variant()).items().getFirst().status());
  }

  @Test
  void retirementAuditFailureRollsBackFactAndParentAndAllowsSameKeyRetry() {
    var fixture = barcodeFixture("RETIRE-FAIL");
    service.assignDraftBarcode(fixture.variant(), 1, key(), new DraftBarcodeInput(fixture.unit(), "036000291452", "UPC_A", "Label"));
    var id = service.draftBarcodes(fixture.variant()).items().getFirst().id();
    var existingIds = jdbc.sql("select id from outbox_event where tenant_id = ?").param(tenant)
        .query(UUID.class).list().stream().map(value -> "'" + value + "'").collect(java.util.stream.Collectors.joining(","));
    jdbc.sql("alter table outbox_event add constraint test_retire_block check (tenant_id <> '" + tenant
        + "' or id in (" + existingIds + "))").update();
    var command = key();
    var input = new RetireDraftBarcodeInput("Correction");
    try {
      assertThrows(AuditUnavailableException.class, () -> service.retireDraftBarcode(fixture.variant(), id, 2, command, input));
    } finally { jdbc.sql("alter table outbox_event drop constraint test_retire_block").update(); }
    assertEquals(0, count("catalog_draft_barcode_retirement"));
    assertEquals(2, service.product(fixture.product()).version());
    service.retireDraftBarcode(fixture.variant(), id, 2, command, input);
    assertEquals("RETIRED", service.draftBarcodes(fixture.variant()).items().getFirst().status());
  }

  @Test
  void retirementHttpUsesReviewedParentAndVerifiesCsrfAndClosedInput() throws Exception {
    var fixture = barcodeFixture("RETIRE-HTTP");
    service.assignDraftBarcode(fixture.variant(), 1, key(), new DraftBarcodeInput(fixture.unit(), "036000291452", "UPC_A", "Label"));
    var id = service.draftBarcodes(fixture.variant()).items().getFirst().id();
    var session = browserSession();
    var cookie = new Cookie("__Host-pos-session", session.sessionId());
    var path = "/api/v1/catalog/variants/" + fixture.variant() + "/barcodes/" + id + "/retire";
    mvc.perform(post(path).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("Idempotency-Key", key()).header("If-Match", "\"2\"")
        .contentType("application/json").content("{\"reason\":\"Correction\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(post(path).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", session.csrfToken()).header("Idempotency-Key", key()).header("If-Match", "\"2\"")
        .contentType("application/json").content("{\"reason\":\"Correction\",\"releaseCode\":true}"))
        .andExpect(status().isBadRequest());
    mvc.perform(post(path).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", session.csrfToken()).header("Idempotency-Key", key()).header("If-Match", "\"2\"")
        .contentType("application/json").content("{\"reason\":\"Correction\"}"))
        .andExpect(status().isOk()).andExpect(header().string("ETag", "\"3\""))
        .andExpect(jsonPath("$.id").value(fixture.product().toString()));
  }

  @Test
  void draftBarcodeHttpCommandsRequireKeysVersionsAndVerifiedSessionCsrf() throws Exception {
    var fixture = barcodeFixture("HTTP");
    var session = browserSession();
    var cookie = new Cookie("__Host-pos-session", session.sessionId());
    var path = "/api/v1/catalog/variants/" + fixture.variant() + "/barcodes";
    var body = json.writeValueAsString(new DraftBarcodeInput(fixture.unit(), "036000291452", "UPC_A", "Label"));
    mvc.perform(post(path).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", session.csrfToken()).header("Idempotency-Key", key()).header("If-Match", "\"1\"")
        .contentType("application/json").content(body))
        .andExpect(status().isOk()).andExpect(header().string("ETag", "\"2\""));
    mvc.perform(get(path).cookie(cookie)).andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].rawValue").value("036000291452"));
    mvc.perform(get(path).param("branchId", key().toString()).cookie(cookie)).andExpect(status().isBadRequest());
    mvc.perform(post(path).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", session.csrfToken()).contentType("application/json").content(body))
        .andExpect(status().isBadRequest());
    mvc.perform(post(path).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", session.csrfToken()).header("Idempotency-Key", key())
        .contentType("application/json").content(body)).andExpect(status().isPreconditionRequired());
    mvc.perform(post(path).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("Idempotency-Key", key()).header("If-Match", "\"2\"").contentType("application/json").content(body))
        .andExpect(status().isForbidden());
  }

  private BarcodeFixture barcodeFixture(String suffix) {
    for (String permission : List.of("barcode.read", "barcode.manage")) {
      jdbc.sql("insert into access_role_permission values (?,?)").params(role, permission).update();
    }
    return barcodeVariant(suffix);
  }

  private BarcodeFixture barcodeVariant(String suffix) {
    var unit = service.createUnit(key(), new UnitInput("EA-" + suffix, Dimension.COUNT, 0, false));
    var product = service.createProduct(key(), input("P-" + suffix, Map.of("en", "Test"), category("Test", null).id(), ProductType.STOCKED_GOOD));
    var variant = service.createVariant(product.id(), 0, key(), new VariantInput("V-" + suffix, Map.of(), unit.id()));
    return new BarcodeFixture(product.id(), variant.id(), unit.id());
  }

  @Test
  void assignsDraftBarcodeOnceWithParentRevisionAndAtomicEvidence() {
    var fixture = barcodeFixture("ONE");
    var input = new DraftBarcodeInput(fixture.unit(), "036000291452", "UPC_A", "Manufacturer label");
    var command = key();
    var before = count("catalog_change");
    var result = service.assignDraftBarcode(fixture.variant(), 1, command, input);
    assertEquals(2, result.version());
    assertEquals(fixture.product(), result.id());
    assertEquals(result, service.assignDraftBarcode(fixture.variant(), 1, command, input));
    var rows = service.draftBarcodes(fixture.variant());
    assertEquals(1, rows.items().size());
    assertEquals("00036000291452", rows.items().getFirst().canonicalGtin14());
    assertEquals("1", rows.items().getFirst().baseFactor());
    assertEquals("DRAFT", rows.items().getFirst().status());
    assertFalse(json.writeValueAsString(service.history(Kind.PRODUCT, fixture.product(), 50, null)).contains("036000291452"));
    for (String table : List.of("catalog_change", "audit_event", "outbox_event", "command_receipt")) {
      assertEquals(before + 1, count(table));
    }
    failure("VERSION_CONFLICT", () -> service.assignDraftBarcode(fixture.variant(), 1, key(), input));
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'barcode.manage'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.assignDraftBarcode(fixture.variant(), 1, command, input));
  }

  @Test
  void equivalentUpcAndEanCannotBeAssignedToDifferentVariantsInOneBusiness() {
    var first = barcodeFixture("FIRST");
    var second = barcodeVariant("SECOND");
    service.assignDraftBarcode(first.variant(), 1, key(), new DraftBarcodeInput(first.unit(), "036000291452", "UPC_A", "Label"));
    failure("BARCODE_CONFLICT", () -> service.assignDraftBarcode(second.variant(), 1, key(),
        new DraftBarcodeInput(second.unit(), "0036000291452", "EAN_13", "Same identity")));
    assertEquals(1, service.product(second.product()).version());
    assertTrue(service.draftBarcodes(second.variant()).items().isEmpty());
  }

  @Test
  void barcodeUnitNeedsAnExplicitMappingAndCapturesItsExactFactor() {
    var fixture = barcodeFixture("PACK");
    var pack = service.createUnit(key(), new UnitInput("BOX", Dimension.COUNT, 0, false));
    var input = new DraftBarcodeInput(pack.id(), "6291041500213", "EAN_13", "Pack label");
    failure("BARCODE_MAPPING_REQUIRED", () -> service.assignDraftBarcode(fixture.variant(), 1, key(), input));
    service.setVariantUnit(fixture.variant(), pack.id(), 1, key(), new VariantUnitInput("6", true, true, true, "Six pieces"));
    service.assignDraftBarcode(fixture.variant(), 2, key(), input);
    assertEquals("6", service.draftBarcodes(fixture.variant()).items().getFirst().baseFactor());
  }

  @Test
  void barcodeScopeAndPermissionsFailClosedAndAuditFailureRollsBackReservation() {
    var fixture = barcodeFixture("ROLLBACK");
    var input = new DraftBarcodeInput(fixture.unit(), "036000291452", "UPC_A", "Label");
    failure("NOT_FOUND", () -> service.draftBarcodes(key()));
    var existingIds = jdbc.sql("select id from outbox_event where tenant_id = ?").param(tenant)
        .query(UUID.class).list().stream().map(id -> "'" + id + "'").collect(java.util.stream.Collectors.joining(","));
    jdbc.sql("alter table outbox_event add constraint test_barcode_block check (tenant_id <> '" + tenant
        + "' or id in (" + existingIds + "))").update();
    var command = key();
    try {
      assertThrows(AuditUnavailableException.class, () -> service.assignDraftBarcode(fixture.variant(), 1, command, input));
    } finally { jdbc.sql("alter table outbox_event drop constraint test_barcode_block").update(); }
    assertTrue(service.draftBarcodes(fixture.variant()).items().isEmpty());
    assertEquals(1, service.product(fixture.product()).version());
    service.assignDraftBarcode(fixture.variant(), 1, command, input);
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'barcode.read'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.draftBarcodes(fixture.variant()));
  }

  @Test
  void barcodeCompletionRequiresLiveReadAndCreatesNoBusinessEvidence() {
    var input = new CatalogService.BarcodeCompletionInput("03600029145", "UPC_A");
    assertEquals("036000291452", service.completeBarcode(input).value());
    for (String table : List.of("catalog_change", "audit_event", "outbox_event", "command_receipt", "catalog_draft_barcode")) {
      assertEquals(0, count(table));
    }
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.read'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.completeBarcode(input));
    SecurityContextHolder.clearContext();
    assertThrows(AccessDeniedException.class, () -> service.completeBarcode(input));
  }

  @Test
  void barcodeCompletionHttpIsClosedCsrfProtectedAndDoesNotRequireACommandKey() throws Exception {
    var session = browserSession(); var cookie = new Cookie("__Host-pos-session", session.sessionId());
    var path = "/api/v1/catalog/barcodes/check-digit";
    var body = "{\"digits\":\"03600029145\",\"symbology\":\"UPC_A\"}";
    mvc.perform(post(path).cookie(cookie).header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
        .contentType("application/json").content(body)).andExpect(status().isOk())
        .andExpect(jsonPath("$.value").value("036000291452")).andExpect(jsonPath("$.canonicalGtin14").value("00036000291452"))
        .andExpect(header().string("Cache-Control", "no-store")).andExpect(header().string("Vary", "Cookie"))
        .andExpect(header().doesNotExist("ETag"));
    for (var invalid : List.of("{\"digits\":3600029145,\"symbology\":\"UPC_A\"}",
        "{\"digits\":\"03600029145\",\"symbology\":\"UPC_A\",\"variantId\":null}")) {
      mvc.perform(post(path).cookie(cookie).header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
          .contentType("application/json").content(invalid)).andExpect(status().isBadRequest());
    }
    mvc.perform(post(path + "?tenantId=" + tenant).cookie(cookie).header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", session.csrfToken()).contentType("application/json").content(body)).andExpect(status().isBadRequest());
    mvc.perform(post(path).cookie(cookie).header("Origin", "https://localhost:5173").contentType("application/json").content(body))
        .andExpect(status().isForbidden());
    mvc.perform(post(path).cookie(cookie).header("Origin", "https://evil.example").header("X-CSRF-Token", session.csrfToken())
        .contentType("application/json").content(body)).andExpect(status().isForbidden());
    mvc.perform(post(path).contentType("application/json").content(body)).andExpect(status().isUnauthorized());
  }

  @Test
  void barcodeValidationRequiresLiveReadAccessAndCreatesNoBusinessEvidence() {
    var input = new CatalogService.BarcodeValidationInput("036000291452", "UPC_A");
    assertEquals("00036000291452", service.validateBarcode(input).canonicalGtin14());
    for (String table : List.of("catalog_change", "audit_event", "outbox_event", "command_receipt")) {
      assertEquals(0, count(table));
    }
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'catalog.read'")
        .param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.validateBarcode(input));
    SecurityContextHolder.clearContext();
    assertThrows(AccessDeniedException.class, () -> service.validateBarcode(input));
  }

  @Test
  void barcodeValidationUsesVerifiedBrowserCsrfAndDoesNotRequireIdempotency() throws Exception {
    var session = browserSession();
    var cookie = new Cookie("__Host-pos-session", session.sessionId());
    var body = "{\"rawValue\":\"036000291452\",\"symbology\":\"UPC_A\"}";
    mvc.perform(post("/api/v1/catalog/barcodes/validate").cookie(cookie)
        .header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
        .contentType("application/json").content(body))
        .andExpect(status().isOk()).andExpect(jsonPath("$.canonicalGtin14").value("00036000291452"));
    mvc.perform(post("/api/v1/catalog/barcodes/validate").cookie(cookie)
        .header("Origin", "https://localhost:5173").contentType("application/json").content(body))
        .andExpect(status().isForbidden());
    mvc.perform(post("/api/v1/catalog/barcodes/validate").cookie(cookie)
        .header("Origin", "https://evil.example").header("X-CSRF-Token", session.csrfToken())
        .contentType("application/json").content(body))
        .andExpect(status().isForbidden());
    mvc.perform(post("/api/v1/catalog/barcodes/validate").contentType("application/json").content(body))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void createsFullMasterAndBilingualDraftWorkflowWithAtomicEvidence() {
    var manufacturer = service.createManufacturer(key(), new ManufacturerInput(" ACME ", "Acme Ltd", "Acme", true));
    var brand = service.createBrand(key(), new BrandInput("Example", manufacturer.id()));
    var root = category("Hardware", null);
    var leaf = category("Tools", root.id());
    var unit = service.createUnit(key(), new UnitInput("kg", Dimension.MASS, 3, true));
    var product = service.createProduct(key(), new ProductInput("sku-1", Map.of("en", "Drill", "ur", "ڈرل"),
        "Plain text", leaf.id(), manufacturer.id(), brand.id(), ProductType.STOCKED_GOOD));

    assertEquals("DRAFT", product.status());
    assertEquals(Map.of("en", "Drill", "ur", "ڈرل"), service.product(product.id()).names());
    assertTrue(service.product(product.id()).variants().isEmpty());
    assertEquals(Map.of("trackInventory", true), service.product(product.id()).inventoryPolicy());
    assertEquals(List.of(root.id(), leaf.id()), service.master(Kind.CATEGORY, leaf.id()).pathIds());
    assertEquals("KG", service.master(Kind.UNIT, unit.id()).code());
    for (String table : List.of("catalog_change", "audit_event", "outbox_event", "command_receipt")) {
      assertEquals(6, count(table));
    }
    assertEquals(6, jdbc.sql("""
        select count(*) from catalog_change c join audit_event a on a.target_id = c.id and a.tenant_id = c.tenant_id
        join outbox_event o on o.id = a.id and o.tenant_id = a.tenant_id where c.tenant_id = ?
        """).param(tenant).query(Integer.class).single());
  }

  @Test
  void createAndEditRetriesReturnOriginalRevisionEvenAfterLaterEdits() {
    var createKey = key();
    var original = service.createCategory(createKey, new CategoryInput("A", null, null));
    var editKey = key();
    var edit = new CategoryInput("B", null, "Correct name");
    var firstEdit = service.updateCategory(original.id(), 0, editKey, edit);
    service.updateCategory(original.id(), 1, key(), new CategoryInput("C", null, "Second correction"));
    assertEquals(original, service.createCategory(createKey, new CategoryInput("A", null, null)));
    assertEquals(firstEdit, service.updateCategory(original.id(), 0, editKey, edit));
    assertEquals(2, service.master(Kind.CATEGORY, original.id()).version());
    assertEquals(3, count("catalog_change"));
    assertEquals(3, count("command_receipt"));
    assertThrows(IdempotencyConflictException.class,
        () -> service.createCategory(createKey, new CategoryInput("Different", null, null)));
    assertThrows(IdempotencyConflictException.class,
        () -> service.updateCategory(original.id(), 1, editKey, edit));
  }

  @Test
  void canonicalPayloadIgnoresLanguageMapInsertionOrderButNotChangedValues() {
    var category = category("Root", null);
    var names = new LinkedHashMap<String, String>(); names.put("ur", "اوزار"); names.put("en", "Tools");
    var command = key();
    var product = service.createProduct(command, input("map", names, category.id(), ProductType.STOCKED_GOOD));
    names.clear(); names.put("en", "Tools"); names.put("ur", "اوزار");
    assertEquals(product, service.createProduct(command, input("map", names, category.id(), ProductType.STOCKED_GOOD)));
    assertThrows(IdempotencyConflictException.class,
        () -> service.createProduct(command, input("map", Map.of("en", "Changed"), category.id(), ProductType.STOCKED_GOOD)));
  }

  @Test
  void categoryCyclesAndStaleVersionsNeverCommitReceiptsOrEvidence() {
    var root = category("Root", null);
    var leaf = category("Leaf", root.id());
    failure("CATEGORY_CYCLE", () -> service.updateCategory(root.id(), 0, key(), new CategoryInput("Root", leaf.id(), "Move")));
    failure("CATEGORY_CYCLE", () -> service.updateCategory(leaf.id(), 0, key(), new CategoryInput("Leaf", leaf.id(), "Move")));
    failure("VERSION_CONFLICT", () -> service.updateCategory(leaf.id(), 1, key(), new CategoryInput("Leaf", null, "Move")));
    assertEquals(2, count("catalog_change"));
    assertEquals(2, count("command_receipt"));
    assertEquals(List.of(root.id(), leaf.id()), service.master(Kind.CATEGORY, leaf.id()).pathIds());
  }

  @Test
  void subtreeDepthCannotBeBrokenByMovingAnAncestor() {
    UUID parent = null;
    for (int i = 0; i < 31; i++) { parent = category("Deep " + i, parent).id(); }
    var deep = parent;
    var root = category("Subtree root", null);
    category("Subtree leaf", root.id());
    failure("CATEGORY_DEPTH_EXCEEDED", () -> service.updateCategory(root.id(), 0, key(),
        new CategoryInput("Root", deep, "Move subtree")));
    var last = category("Depth 32", deep);
    failure("CATEGORY_DEPTH_EXCEEDED", () -> category("Depth 33", last.id()));
  }

  @Test
  void categoryMoveChangesDerivedDescendantPathsWithoutRewritingTheirHistory() {
    var a = category("A", null); var b = category("B", null); var child = category("Child", a.id());
    service.updateCategory(a.id(), 0, key(), new CategoryInput("A", b.id(), "Reorganize"));
    assertEquals(List.of(b.id(), a.id(), child.id()), service.master(Kind.CATEGORY, child.id()).pathIds());
    assertEquals(1, service.history(Kind.CATEGORY, child.id(), 50, null).items().size());
  }

  @Test
  void normalizedSkuAndMasterCodeUniquenessRetainDisplayNames() {
    var category = category("Root", null);
    var product = service.createProduct(key(), input(" sku-1 ", Map.of("en", "Same"), category.id(), ProductType.STOCKED_GOOD));
    assertEquals("sku-1", service.product(product.id()).sku());
    failure("SKU_CONFLICT", () -> service.createProduct(key(), input("SKU-1", Map.of("en", "Same"), category.id(), ProductType.STOCKED_GOOD)));
    service.createProduct(key(), input("SKU-2", Map.of("en", "Same"), category.id(), ProductType.STOCKED_GOOD));
    service.createUnit(key(), new UnitInput("pc", Dimension.COUNT, 0, false));
    failure("CODE_CONFLICT", () -> service.createUnit(key(), new UnitInput("PC", Dimension.COUNT, 0, false)));
  }

  @Test
  void metadataEditPreservesSkuTypeAndServiceInventoryPolicy() {
    var category = category("Services", null);
    var product = service.createProduct(key(), input("labour", Map.of("en", "Labour"), category.id(), ProductType.NON_STOCK_SERVICE));
    var edited = service.updateProduct(product.id(), 0, key(), new ProductMetadata(Map.of("ur", "خدمت"),
        "New description", category.id(), null, null, "Translate"));
    var detail = service.product(product.id());
    assertEquals(1, edited.version());
    assertEquals("labour", detail.sku());
    assertEquals(ProductType.NON_STOCK_SERVICE, detail.type());
    assertEquals(Map.of("trackInventory", false), detail.inventoryPolicy());
    failure("VERSION_CONFLICT", () -> service.updateProduct(product.id(), 0, key(),
        new ProductMetadata(Map.of("en", "Stale"), "", category.id(), null, null, "Stale")));
  }

  @Test
  void brandCannotSilentlyContradictManufacturer() {
    var category = category("Root", null);
    var manufacturer = service.createManufacturer(key(), new ManufacturerInput("M", "Maker", "Maker", true));
    var brand = service.createBrand(key(), new BrandInput("Brand", manufacturer.id()));
    failure("BRAND_MANUFACTURER_MISMATCH", () -> service.createProduct(key(), new ProductInput("P", Map.of("en", "P"),
        "", category.id(), null, brand.id(), ProductType.STOCKED_GOOD)));
    assertEquals(0, count("catalog_product"));
  }

  @Test
  void allForeignIdsAndHistoriesAreScopedWithoutDisclosingOtherTenantData() {
    var own = category("Own", null);
    var otherTenant = UUID.randomUUID(); var foreignCategory = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Other')").param(otherTenant).update();
    jdbc.sql("""
        insert into catalog_category values (?,?,'Private name',null,true,0,current_timestamp,current_timestamp)
        """).params(foreignCategory, otherTenant).update();
    failure("NOT_FOUND", () -> service.master(Kind.CATEGORY, foreignCategory));
    failure("NOT_FOUND", () -> service.history(Kind.CATEGORY, foreignCategory, 50, null));
    failure("NOT_FOUND", () -> service.createProduct(key(), input("P", Map.of("en", "P"), foreignCategory, ProductType.STOCKED_GOOD)));
    failure("NOT_FOUND", () -> service.updateCategory(own.id(), 0, key(), new CategoryInput("Own", foreignCategory, "Move")));
    assertEquals(List.of(own.id()), service.masters(Kind.CATEGORY, null, null, null, 50, null).items().stream().map(Master::id).toList());
  }

  @Test
  void liveRoleRevocationBlocksReadsMutationsAndEvenSuccessfulReplay() {
    var key = key(); var body = new CategoryInput("Root", null, null);
    var category = service.createCategory(key, body);
    jdbc.sql("update access_role set active = false where id = ?").param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.createCategory(key, body));
    assertThrows(AccessDeniedException.class, () -> service.master(Kind.CATEGORY, category.id()));
    assertEquals(1, count("catalog_change"));
  }

  @Test
  void membershipRemovalRetainsHistoryWithoutPreventingRevocation() {
    var category = category("Retained evidence", null);
    assertEquals(1, jdbc.sql("delete from app_user_business where user_id = ? and business_id = ?")
        .params(user, tenant).update());
    assertEquals(1, count("catalog_change"));
    assertEquals(1, count("audit_event"));
    assertEquals(1, count("outbox_event"));
    assertThrows(AccessDeniedException.class, () -> service.master(Kind.CATEGORY, category.id()));
    assertThrows(AccessDeniedException.class, () -> service.history(Kind.CATEGORY, category.id(), 50, null));
  }

  @Test
  void organizationGrantAndSeparateUnitsAndHistoryPermissionsAreRequired() {
    var category = category("Root", null);
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code in ('catalog.units.manage','catalog.history.read')")
        .param(role).update();
    assertThrows(AccessDeniedException.class, () -> service.createUnit(key(), new UnitInput("PC", Dimension.COUNT, 0, false)));
    assertThrows(AccessDeniedException.class, () -> service.history(Kind.CATEGORY, category.id(), 50, null));
    assertNotNull(service.master(Kind.CATEGORY, category.id()));
    var branch = UUID.randomUUID();
    jdbc.sql("insert into branch values (?, ?, 'Branch')").params(branch, tenant).update();
    jdbc.sql("insert into app_user_branch values (?, ?)").params(user, branch).update();
    jdbc.sql("update user_role_grant set scope_kind = 'BRANCH', branch_id = ? where role_id = ?").params(branch, role).update();
    actor = new BrowserActor(user, tenant, branch, "Operator", 0, List.of(), List.of("catalog.manage"));
    authenticate();
    assertThrows(AccessDeniedException.class, () -> service.createCategory(key(), new CategoryInput("Forbidden", null, null)));
  }

  @Test
  void historiesShowPersistedPermittedBeforeAfterAndRequireReasons() {
    var category = category("Before", null);
    service.updateCategory(category.id(), 0, key(), new CategoryInput("After", null, "Reviewed rename"));
    var history = service.history(Kind.CATEGORY, category.id(), 50, null);
    assertEquals(List.of("UPDATED", "CREATED"), history.items().stream().map(HistoryEntry::action).toList());
    var update = history.items().getFirst();
    assertEquals(0L, update.fromVersion()); assertEquals(1, update.toVersion());
    assertEquals("Reviewed rename", update.safeReason()); assertFalse(update.actorRef().readable());
    var names = update.changes().stream().filter(change -> change.field().equals("names")).findFirst().orElseThrow();
    assertEquals(Map.of("en", "Before"), names.before()); assertEquals(Map.of("en", "After"), names.after());
    assertFalse(json.writeValueAsString(history).contains("authorizationEpoch"));
    assertThrows(RuntimeException.class, () -> service.updateCategory(category.id(), 1, key(), new CategoryInput("X", null, " ")));
  }

  @Test
  void keysetPagesRejectTamperingQueryAndUserSubstitution() {
    for (int i = 0; i < 5; i++) { category("Root " + i, null); }
    var page = service.masters(Kind.CATEGORY, null, true, null, 2, null);
    assertEquals(2, page.items().size()); assertNotNull(page.nextCursor());
    var next = service.masters(Kind.CATEGORY, null, true, null, 2, page.nextCursor());
    assertEquals(page.asOf(), next.asOf());
    assertTrue(next.items().stream().noneMatch(page.items()::contains));
    assertEquals(1, service.masters(Kind.CATEGORY, null, true, null, 2, next.nextCursor()).items().size());
    failure("INVALID_CURSOR", () -> service.masters(Kind.CATEGORY, "Root", true, null, 2, page.nextCursor()));
    failure("INVALID_CURSOR", () -> service.masters(Kind.CATEGORY, null, true, null, 3, page.nextCursor()));
    failure("INVALID_CURSOR", () -> service.masters(Kind.CATEGORY, null, true, null, 2, "broken"));
    var token = page.nextCursor();
    failure("INVALID_CURSOR", () -> service.masters(Kind.CATEGORY, null, true, null, 2,
        (token.charAt(0) == 'A' ? "B" : "A") + token.substring(1)));
    var secondUser = UUID.randomUUID();
    jdbc.sql("insert into app_user values (?,?,'Second','unused',true)").params(secondUser, secondUser + "@example.test").update();
    jdbc.sql("insert into app_user_business values (?,?,0)").params(secondUser, tenant).update();
    jdbc.sql("insert into user_role_grant values (?, ?, ?, 'ORGANIZATION', null, timestamp with time zone '2026-01-01 00:00:00+00', null, null, 'Test', 0)")
        .params(key(), secondUser, role).update();
    actor = new BrowserActor(secondUser, tenant, null, "Second", 0, List.of(), List.of()); authenticate();
    failure("INVALID_CURSOR", () -> service.masters(Kind.CATEGORY, null, true, null, 2, page.nextCursor()));
  }

  @Test
  void masterQueriesEscapeSqlWildcardsAndRespectRootAndChildFilters() {
    var root = category("100%_!", null); category("Child", root.id()); category("100XX", null);
    assertEquals(1, service.masters(Kind.CATEGORY, "%_!", null, null, 50, null).items().size());
    assertEquals("Child", service.masters(Kind.CATEGORY, null, null, root.id(), 50, null).items().getFirst().names().get("en"));
    failure("INVALID_QUERY", () -> service.masters(Kind.UNIT, null, null, root.id(), 50, null));
    failure("INVALID_QUERY", () -> service.masters(Kind.CATEGORY, null, null, null, 201, null));
  }

  @Test
  void outboxFailureRollsBackCatalogChangeAuditAndReceiptAndAllowsSameKeyRetry() {
    var command = key();
    jdbc.sql("alter table outbox_event add constraint test_catalog_outbox_block check (tenant_id <> '" + tenant + "')").update();
    try {
      assertThrows(AuditUnavailableException.class, () -> service.createCategory(command, new CategoryInput("Rollback", null, null)));
      for (String table : List.of("catalog_category", "catalog_change", "audit_event", "command_receipt", "outbox_event")) {
        assertEquals(0, count(table), table);
      }
    } finally {
      jdbc.sql("alter table outbox_event drop constraint test_catalog_outbox_block").update();
    }
    var result = service.createCategory(command, new CategoryInput("Rollback", null, null));
    assertEquals(result, service.createCategory(command, new CategoryInput("Rollback", null, null)));
    assertEquals(1, count("catalog_change"));
  }

  @Test
  void realBrowserSessionCanCreateEditAndReadWithApplicationCsrfWithoutServletSession() throws Exception {
    var session = browserSession();
    var cookie = new Cookie("__Host-pos-session", session.sessionId());
    var command = key();
    var body = "{\"name\":\"HTTP category\"}";
    var response = mvc.perform(post("/api/v1/catalog/categories").cookie(cookie)
        .header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
        .header("Idempotency-Key", command).contentType("application/json").content(body))
        .andExpect(status().isCreated()).andExpect(header().string("ETag", "\"0\""))
        .andExpect(header().string("Cache-Control", "no-store")).andReturn();
    var id = json.readTree(response.getResponse().getContentAsString()).get("id").asString();
    assertNull(response.getRequest().getSession(false));
    mvc.perform(get("/api/v1/catalog/categories/" + id).cookie(cookie))
        .andExpect(status().isOk()).andExpect(jsonPath("$.names.en").value("HTTP category"));
    mvc.perform(patch("/api/v1/catalog/categories/" + id).cookie(cookie)
        .header("Origin", "https://localhost:5173").header("X-CSRF-Token", session.csrfToken())
        .header("Idempotency-Key", key()).header("If-Match", "\"0\"")
        .contentType("application/json").content("{\"name\":\"Renamed\",\"reason\":\"Correction\"}"))
        .andExpect(status().isOk()).andExpect(header().string("ETag", "\"1\""));
    mvc.perform(get("/api/v1/catalog/categories/" + id + "/history").cookie(cookie))
        .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2));
  }

  @Test
  void csrfOriginSessionAndUnknownRoutesFailClosedWithoutMutation() throws Exception {
    var session = browserSession(); var cookie = new Cookie("__Host-pos-session", session.sessionId());
    for (String origin : List.of("https://evil.example", "null", "")) {
      mvc.perform(post("/api/v1/catalog/categories").cookie(cookie).header("Origin", origin)
          .header("X-CSRF-Token", session.csrfToken()).header("Idempotency-Key", key())
          .contentType("application/json").content("{\"name\":\"Forbidden\"}"))
          .andExpect(status().isForbidden());
    }
    mvc.perform(post("/api/v1/catalog/categories").cookie(cookie).header("Origin", "https://localhost:5173")
        .header("Idempotency-Key", key()).contentType("application/json").content("{\"name\":\"Forbidden\"}"))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/v1/catalog/categories")).andExpect(status().isUnauthorized());
    mvc.perform(post("/api/v1/catalog/products/" + key() + "/activate").cookie(cookie))
        .andExpect(status().isForbidden());
    assertEquals(0, count("catalog_category"));
  }

  private BrowserSessionService.RotatedSession browserSession() {
    SecurityContextHolder.clearContext();
    var pre = sessions.createPreSession();
    var session = sessions.createAuthenticatedSession(pre.sessionId(), new AuthenticatedUser(user, "Operator"));
    return sessions.switchContext(session.sessionId(), tenant, null);
  }

  private MutationResult category(String name, UUID parent) {
    return service.createCategory(key(), new CategoryInput(name, parent, null));
  }

  private static ProductInput input(String sku, Map<String, String> names, UUID category, ProductType type) {
    return new ProductInput(sku, names, "", category, null, null, type);
  }

  private int count(String table) {
    return jdbc.sql("select count(*) from " + table + " where tenant_id = ?").param(tenant).query(Integer.class).single();
  }

  private static UUID key() { return UUID.randomUUID(); }

  private void authenticate() {
    SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor, null, List.of()));
  }

  private static void failure(String code, Runnable action) {
    assertEquals(code, assertThrows(CatalogException.class, action::run).code());
  }
}
