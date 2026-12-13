package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.access.application.BrowserActor;
import com.pos.catalog.application.CatalogModels.CategoryInput;
import com.pos.catalog.application.CatalogModels.Dimension;
import com.pos.catalog.application.CatalogModels.ProductInput;
import com.pos.catalog.application.CatalogModels.ProductMetadata;
import com.pos.catalog.application.CatalogModels.UnitInput;
import com.pos.catalog.application.CatalogModels.VariantInput;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.platform.idempotency.LocalCommandExecutor.CommandStorageUnavailableException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:catalog-search-projection;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@ActiveProfiles("test")
class CatalogSearchProjectionTest {

  @Autowired
  private CatalogService catalog;

  @Autowired
  private JdbcClient jdbc;

  private UUID tenant;
  private UUID category;
  private UUID unit;

  @BeforeEach
  void fixture() {
    tenant = UUID.randomUUID();
    var user = UUID.randomUUID();
    var role = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Search projection test')").param(tenant).update();
    jdbc.sql("insert into app_user values (?, ?, 'Operator', 'unused', true)")
        .params(user, user + "@example.test").update();
    jdbc.sql("insert into app_user_business values (?, ?, 0)").params(user, tenant).update();
    jdbc.sql("insert into access_role values (?, ?, 'Search projection test', true, 0)").params(role, tenant).update();
    for (var permission : List.of("catalog.read", "catalog.manage", "catalog.units.manage", "catalog.history.read")) {
      jdbc.sql("insert into access_role_permission values (?, ?)").params(role, permission).update();
    }
    jdbc.sql("""
        insert into user_role_grant values (?, ?, ?, 'ORGANIZATION', null,
          timestamp with time zone '2026-01-01 00:00:00+00', null, null, 'Test fixture', 0)
        """).params(UUID.randomUUID(), user, role).update();
    SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
        new BrowserActor(user, tenant, null, "Operator", 0, List.of(), List.of("catalog.manage")), null, List.of()));
    category = catalog.createCategory(UUID.randomUUID(), new CategoryInput("Search category", null, null)).id();
    unit = catalog.createUnit(UUID.randomUUID(), new UnitInput("EA", Dimension.COUNT, 0, false)).id();
  }

  @AfterEach
  void clearIdentity() { SecurityContextHolder.clearContext(); }

  @Test
  void projectsRootThenEveryVariantAndReplacesOnlyTheSubmittedBilingualNames() {
    var key = UUID.randomUUID();
    var input = new ProductInput("SEARCH-1", Map.of("en", " Café  Beans ", "ur", " اردو\u200cنام "),
        "", category, null, null, ProductType.STOCKED_GOOD);
    var product = catalog.createProduct(key, input);
    var rootTerms = terms(product.id());
    assertEquals(2, rootTerms.size());
    assertTrue(rootTerms.stream().allMatch(term -> term.subjectKind().equals("PRODUCT")
        && term.subjectId().equals(product.id()) && term.variantId() == null && term.sourceRevision() == 0));
    assertEquals("café beans", rootTerms.stream().filter(term -> term.locale().equals("en")).findFirst().orElseThrow()
        .normalizedText());

    assertEquals(product, catalog.createProduct(key, input));
    assertEquals(2, terms(product.id()).size());
    assertEquals(1, count("catalog_change", "resource_id = ?", product.id()));

    var firstVariant = catalog.createVariant(product.id(), 0, UUID.randomUUID(),
        new VariantInput("SEARCH-1-A", Map.of("size", "S"), unit));
    var firstTerms = terms(product.id());
    assertEquals(2, firstTerms.size());
    assertTrue(firstTerms.stream().allMatch(term -> term.subjectKind().equals("VARIANT")
        && term.subjectId().equals(firstVariant.id()) && term.variantId().equals(firstVariant.id())
        && term.sourceRevision() == 1));
    assertEquals(0, count("catalog_search_term", "subject_kind = 'PRODUCT' and product_id = ?", product.id()));

    var secondVariant = catalog.createVariant(product.id(), 1, UUID.randomUUID(),
        new VariantInput("SEARCH-1-B", Map.of("size", "M"), unit));
    var secondTerms = terms(product.id());
    assertEquals(4, secondTerms.size());
    assertEquals(2, secondTerms.stream().filter(term -> term.subjectId().equals(firstVariant.id())).count());
    assertEquals(2, secondTerms.stream().filter(term -> term.subjectId().equals(secondVariant.id())).count());
    assertTrue(secondTerms.stream().allMatch(term -> term.sourceRevision() == 2));

    catalog.updateProduct(product.id(), 2, UUID.randomUUID(),
        new ProductMetadata(Map.of("en", "Updated", "ur", "نیا نام"), "", category, null, null, "Reviewed names"));
    var replaced = terms(product.id());
    assertEquals(4, replaced.size());
    assertTrue(replaced.stream().allMatch(term -> term.sourceRevision() == 3));
    assertTrue(replaced.stream().noneMatch(term -> term.normalizedText().equals("café beans")));

    catalog.updateProduct(product.id(), 3, UUID.randomUUID(),
        new ProductMetadata(Map.of("ur", "صرف اردو"), "", category, null, null, "Remove English translation"));
    var urduOnly = terms(product.id());
    assertEquals(2, urduOnly.size());
    assertTrue(urduOnly.stream().allMatch(term -> term.locale().equals("ur") && term.sourceRevision() == 4));
  }

  @Test
  void rollsBackCatalogEvidenceAndProjectionWhenTermPersistenceFailsThenAllowsSameKeyRetry() {
    var key = UUID.randomUUID();
    var input = new ProductInput("ROLLBACK", Map.of("en", "Rollback"), "", category, null, null,
        ProductType.STOCKED_GOOD);
    var before = new Evidence(count("catalog_change"), count("audit_event"), count("outbox_event"), count("command_receipt"));
    jdbc.sql("alter table catalog_search_term add constraint test_search_term_reject check (normalized_text <> 'rollback')")
        .update();
    try {
      var failure = assertThrows(CommandStorageUnavailableException.class, () -> catalog.createProduct(key, input));
      assertTrue(failure.getCause() instanceof DataIntegrityViolationException);
      assertEquals(before, evidence());
      assertEquals(0, count("catalog_product", "normalized_sku = 'ROLLBACK'"));
      assertEquals(0, count("catalog_search_term", "normalized_text = 'rollback'"));
    } finally {
      jdbc.sql("alter table catalog_search_term drop constraint test_search_term_reject").update();
    }

    var created = catalog.createProduct(key, input);
    assertEquals(1, count("catalog_search_term", "product_id = ?", created.id()));
    assertEquals(before.changes() + 1, count("catalog_change"));
    assertEquals(before.receipts() + 1, count("command_receipt"));
  }

  private List<Term> terms(UUID product) {
    return jdbc.sql("""
        select subject_kind, subject_id, variant_id, locale, display_text, normalized_text, source_revision
        from catalog_search_term where tenant_id = ? and product_id = ? order by subject_kind, subject_id, locale
        """).params(tenant, product).query((rs, row) -> new Term(rs.getString("subject_kind"),
        rs.getObject("subject_id", UUID.class), rs.getObject("variant_id", UUID.class), rs.getString("locale"),
        rs.getString("display_text"), rs.getString("normalized_text"), rs.getLong("source_revision"))).list();
  }

  private int count(String table) { return count(table, "1 = 1"); }

  private int count(String table, String predicate, Object... parameters) {
    return jdbc.sql("select count(*) from " + table + " where tenant_id = ? and " + predicate)
        .params(concat(tenant, parameters)).query(Integer.class).single();
  }

  private Evidence evidence() {
    return new Evidence(count("catalog_change"), count("audit_event"), count("outbox_event"), count("command_receipt"));
  }

  private static Object[] concat(UUID tenant, Object[] parameters) {
    var values = new Object[parameters.length + 1];
    values[0] = tenant;
    System.arraycopy(parameters, 0, values, 1, parameters.length);
    return values;
  }

  private record Evidence(int changes, int audits, int outbox, int receipts) {}

  private record Term(String subjectKind, UUID subjectId, UUID variantId, String locale,
      String displayText, String normalizedText, long sourceRevision) {}
}
