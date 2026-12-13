package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.PosApplication;
import com.pos.access.application.BrowserActor;
import com.pos.catalog.application.CatalogModels.CategoryInput;
import com.pos.catalog.application.CatalogModels.Dimension;
import com.pos.catalog.application.CatalogModels.ProductInput;
import com.pos.catalog.application.CatalogModels.UnitInput;
import com.pos.catalog.application.CatalogModels.VariantInput;
import com.pos.catalog.application.CatalogSearchModels.MatchType;
import com.pos.catalog.application.CatalogSearchModels.ProductDiscoveryPage;
import com.pos.catalog.application.CatalogSearchModels.Request;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(classes = PosApplication.class)
@Testcontainers
class PostgreSqlCatalogSearchIT {

  private static final List<String> PERMISSIONS = List.of(
      "catalog.read", "catalog.manage", "catalog.units.manage", "catalog.history.read");

  @Container
  private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6");

  @DynamicPropertySource
  static void databaseProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
  }

  @Autowired
  private JdbcClient jdbc;

  @Autowired
  private CatalogService catalog;

  @Autowired
  private CatalogQueryService queries;

  private UUID tenant;
  private UUID user;
  private UUID category;
  private UUID unit;
  private BrowserActor actor;

  @BeforeEach
  void createAuthorizedWorkspace() {
    tenant = UUID.randomUUID();
    user = UUID.randomUUID();
    var role = UUID.randomUUID();
    jdbc.sql("insert into app_user values (?, ?, 'Search operator', 'unused-test-hash', true)")
        .params(user, user + "@example.test").update();
    jdbc.sql("insert into business values (?, 'Search tenant')").param(tenant).update();
    jdbc.sql("insert into app_user_business values (?, ?, 0)").params(user, tenant).update();
    jdbc.sql("insert into access_role values (?, ?, 'Search role', true, 0)").params(role, tenant).update();
    for (var permission : PERMISSIONS) {
      jdbc.sql("insert into access_role_permission values (?, ?)").params(role, permission).update();
    }
    jdbc.sql("""
        insert into user_role_grant
          (id,user_id,role_id,scope_kind,effective_from,reason,version)
        values (?,?,?,'ORGANIZATION',?,'Search integration fixture',0)
        """).params(UUID.randomUUID(), user, role, OffsetDateTime.now().minusDays(1)).update();
    actor = new BrowserActor(user, tenant, null, "Search operator", 0, List.of(), List.of());
    authenticate();
    category = catalog.createCategory(UUID.randomUUID(), new CategoryInput("Search category", null, null)).id();
    unit = catalog.createUnit(UUID.randomUUID(), new UnitInput("EA", Dimension.COUNT, 0, false)).id();
  }

  @AfterEach
  void clearIdentity() { SecurityContextHolder.clearContext(); }

  @Test
  void partNumbersMatchLiteralCaseSensitiveExactAndPrefixesAndFollowCurrentDetails() {
    var product = createProduct("PART-SEARCH", Map.of("en","Official label"), category);
    var first = catalog.createVariant(product.id(),0,UUID.randomUUID(),new VariantInput("PART-V1",Map.of("size","A"),unit));
    var second = catalog.createVariant(product.id(),1,UUID.randomUUID(),new VariantInput("PART-V2",Map.of("size","B"),unit));
    catalog.setVariantDetails(first.id(),2,UUID.randomUUID(),new CatalogModels.VariantDetailsInput("00012-aB%_!","","","First part"));
    catalog.setVariantDetails(second.id(),3,UUID.randomUUID(),new CatalogModels.VariantDetailsInput("00012-aB%_!-X","","","Second part"));
    var matches = search("00012-aB%_!",20,null).items();
    assertEquals(2,matches.size());assertEquals(MatchType.EXACT_PART_NUMBER,matches.getFirst().matchType());
    assertEquals(first.id(),matches.getFirst().variants().getFirst().id());
    assertEquals(MatchType.PART_NUMBER_PREFIX,matches.getLast().matchType());
    assertEquals(2,search("00012-aB%_",20,null).items().size());
    assertTrue(search("00012-ab%_!",20,null).items().isEmpty());
    assertTrue(search("12-aB%_!",20,null).items().isEmpty());
    assertTrue(search("00012-aB%_?",20,null).items().isEmpty());
    catalog.setVariantDetails(first.id(),4,UUID.randomUUID(),new CatalogModels.VariantDetailsInput("","","","Clear first"));
    assertEquals(List.of(second.id()),search("00012-aB%_!",20,null).items().stream().map(item->item.variants().getFirst().id()).toList());
    catalog.setVariantDetails(second.id(),5,UUID.randomUUID(),new CatalogModels.VariantDetailsInput(" Cafe\u0301-01 ","","","Unicode part"));
    assertTrue(search("00012-aB%_!",20,null).items().isEmpty());
    assertEquals(MatchType.PART_NUMBER_PREFIX,search("Cafe\u0301",20,null).items().getFirst().matchType());
    assertEquals(MatchType.EXACT_PART_NUMBER,search(" Café-01 ",20,null).items().getFirst().matchType());
    assertTrue(search("CAFÉ-01",20,null).items().isEmpty());
  }

  @Test
  void duplicatePartNumbersDeduplicatePageRespectFiltersAndRemainBelowExactSkusAndInsideTheTenant() {
    var product=createProduct("PART-PAGE",Map.of("en","Official product"),category);
    var first=catalog.createVariant(product.id(),0,UUID.randomUUID(),new VariantInput("PAGE-V1",Map.of("size","A"),unit));
    var second=catalog.createVariant(product.id(),1,UUID.randomUUID(),new VariantInput("PAGE-V2",Map.of("size","B"),unit));
    catalog.setVariantDetails(first.id(),2,UUID.randomUUID(),new CatalogModels.VariantDetailsInput("PN-DUP","","","Part"));
    catalog.setVariantDetails(second.id(),3,UUID.randomUUID(),new CatalogModels.VariantDetailsInput("PN-DUP","","","Part"));
    catalog.setProductSearchAliases(product.id(),4,UUID.randomUUID(),new CatalogModels.SearchAliasesInput(List.of(new CatalogModels.SearchAlias("en","PN-DUP")),"Alias also matches"));
    var otherCategory=catalog.createCategory(UUID.randomUUID(),new CategoryInput("Other category",null,null)).id();
    var other=createProduct("PART-OTHER",Map.of("en","Another product"),otherCategory);
    var third=catalog.createVariant(other.id(),0,UUID.randomUUID(),new VariantInput("PAGE-V3",Map.of(),unit));
    catalog.setVariantDetails(third.id(),1,UUID.randomUUID(),new CatalogModels.VariantDetailsInput("PN-DUP","","","Part"));
    var sku=createProduct("PN-DUP",Map.of("en","Exact SKU winner"),category);
    var page=search("PN-DUP",1,null); assertEquals(sku.id(),page.items().getFirst().id());
    assertEquals(MatchType.EXACT_PRODUCT_SKU,page.items().getFirst().matchType());
    assertEquals("INVALID_CURSOR",assertThrows(CatalogException.class,()->search("pn-dup",1,page.nextCursor())).code());
    var ids=new java.util.HashSet<UUID>(); var cursor=page.nextCursor();
    while(cursor!=null) { var next=search("PN-DUP",1,cursor);assertEquals(1,next.items().size());assertTrue(ids.add(next.items().getFirst().variants().getFirst().id()));cursor=next.nextCursor(); }
    assertEquals(java.util.Set.of(first.id(),second.id(),third.id()),ids);
    var filtered=queries.products(new Request("PN-DUP",null,null,category,null,null,20,null));
    assertEquals(3,filtered.items().size());assertTrue(filtered.items().stream().noneMatch(item->item.id().equals(other.id())));
    assertTrue(jdbc.sql("select indexdef from pg_indexes where indexname='idx_catalog_variant_part_lookup'").query(String.class).single().contains("text_pattern_ops"));
    createAuthorizedWorkspace();assertTrue(search("PN-DUP",20,null).items().isEmpty());
  }

  @Test
  void compatibleBrandsApplyTenantAndManufacturerBeforeKeysetPaging() {
    var manufacturer = catalog.createManufacturer(UUID.randomUUID(), new CatalogModels.ManufacturerInput("COMPAT", "Legal", "Display", true)).id();
    var other = catalog.createManufacturer(UUID.randomUUID(), new CatalogModels.ManufacturerInput("OTHER", "Other", "Other", true)).id();
    var linked = catalog.createBrand(UUID.randomUUID(), new CatalogModels.BrandInput("Linked", manufacturer)).id();
    var unlinked = catalog.createBrand(UUID.randomUUID(), new CatalogModels.BrandInput("Independent", null)).id();
    catalog.createBrand(UUID.randomUUID(), new CatalogModels.BrandInput("Wrong manufacturer", other));
    var first = catalog.compatibleBrands(null, true, manufacturer, 1, null);
    assertTrue(first.nextCursor() != null);
    var next = catalog.compatibleBrands(null, true, manufacturer, 1, first.nextCursor());
    assertTrue(next.nextCursor() == null);
    assertEquals(java.util.Set.of(linked, unlinked), java.util.Set.of(first.items().getFirst().id(), next.items().getFirst().id()));
    assertEquals(List.of(unlinked), catalog.compatibleBrands(null, true, null, 50, null).items().stream().map(CatalogModels.Master::id).toList());
    assertEquals("INVALID_CURSOR", assertThrows(CatalogException.class,
        () -> catalog.compatibleBrands(null, true, other, 1, first.nextCursor())).code());
    createAuthorizedWorkspace();
    assertTrue(catalog.compatibleBrands(null, true, null, 50, null).items().isEmpty());
    assertEquals("NOT_FOUND", assertThrows(CatalogException.class,
        () -> catalog.compatibleBrands(null, true, manufacturer, 50, null)).code());
  }

  @Test
  void aliasCandidatesDeduplicatePageAndStayInsideTheAuthorizedTenant() {
    var product = createProduct("ALIAS-PAGE", Map.of("en", "Doodh"), category);
    catalog.setProductSearchAliases(product.id(), 0, UUID.randomUUID(), new CatalogModels.SearchAliasesInput(
        List.of(new CatalogModels.SearchAlias("en", "Doodh"), new CatalogModels.SearchAlias("ur-Latn", "Doodh local")), "Names"));
    var firstVariant = catalog.createVariant(product.id(), 1, UUID.randomUUID(), new VariantInput("AP-1", Map.of("size", "A"), unit));
    var secondVariant = catalog.createVariant(product.id(), 2, UUID.randomUUID(), new VariantInput("AP-2", Map.of("size", "B"), unit));
    var page = search("doodh", 1, null);
    assertEquals(1, page.items().size());
    assertEquals(MatchType.EXACT_NAME, page.items().getFirst().matchType());
    assertTrue(page.nextCursor() != null);
    var next = search("doodh", 1, page.nextCursor());
    assertEquals(1, next.items().size());
    assertEquals(java.util.Set.of(firstVariant.id(), secondVariant.id()), java.util.Set.of(
        page.items().getFirst().variants().getFirst().id(), next.items().getFirst().variants().getFirst().id()));
    assertTrue(next.nextCursor() == null);
    assertEquals(MatchType.EXACT_PRODUCT_SKU, search("ALIAS-PAGE", 20, null).items().getFirst().matchType());
    assertTrue(jdbc.sql("select indexdef from pg_indexes where indexname = 'idx_catalog_alias_lookup'")
        .query(String.class).single().contains("text_pattern_ops"));
    createAuthorizedWorkspace();
    assertTrue(search("doodh", 20, null).items().isEmpty());
    assertEquals("NOT_FOUND", assertThrows(CatalogException.class, () -> catalog.productSearchAliases(product.id())).code());
  }

  @Test
  void maintainedAliasesMatchExactAndLiteralPrefixAndDisappearAfterClearing() {
    var product = createProduct("ALIAS-SEARCH", Map.of("en", "Official name"), category);
    catalog.setProductSearchAliases(product.id(), 0, UUID.randomUUID(), new CatalogModels.SearchAliasesInput(
        List.of(new CatalogModels.SearchAlias("ur-Latn", "Doodh"), new CatalogModels.SearchAlias("en", "100%_! Milk"),
            new CatalogModels.SearchAlias("ur", "دودھ")), "Search names"));
    assertEquals(MatchType.EXACT_ALIAS, search("DOODH", 20, null).items().getFirst().matchType());
    assertEquals(MatchType.ALIAS_PREFIX, search("doo", 20, null).items().getFirst().matchType());
    assertEquals(MatchType.EXACT_ALIAS, search("دودھ", 20, null).items().getFirst().matchType());
    assertEquals(1, search("100%_!", 20, null).items().size());
    assertTrue(search("ood", 20, null).items().isEmpty());
    catalog.createVariant(product.id(), 1, UUID.randomUUID(), new VariantInput("ALIAS-V1", Map.of(), unit));
    assertEquals(1, search("doodh", 20, null).items().size());
    assertEquals(MatchType.EXACT_ALIAS, search("doodh", 20, null).items().getFirst().matchType());
    catalog.updateProduct(product.id(), 2, UUID.randomUUID(), new CatalogModels.ProductMetadata(
        Map.of("en", "Renamed official name"), "", category, null, null, "Rename product"));
    assertEquals(MatchType.EXACT_ALIAS, search("doodh", 20, null).items().getFirst().matchType());
    var version = catalog.product(product.id()).version();
    catalog.setProductSearchAliases(product.id(), version, UUID.randomUUID(), new CatalogModels.SearchAliasesInput(List.of(), "Clear"));
    assertTrue(search("doodh", 20, null).items().isEmpty());
  }

  @Test
  void installsTrigramExtensionAndDeterministicSearchIndexes() {
    assertEquals(1, jdbc.sql("select count(*) from pg_extension where extname = 'pg_trgm'")
        .query(Integer.class).single());
    var indexes = jdbc.sql("select indexname, indexdef from pg_indexes where tablename = 'catalog_search_term'")
        .query((rs, row) -> rs.getString("indexname") + " " + rs.getString("indexdef")).list();
    assertTrue(indexes.stream().anyMatch(index -> index.contains("idx_catalog_search_term_exact")
        && index.contains("COLLATE \"C\"")));
    assertTrue(indexes.stream().anyMatch(index -> index.contains("idx_catalog_search_term_prefix")
        && index.contains("text_pattern_ops")));
    assertTrue(indexes.stream().anyMatch(index -> index.contains("idx_catalog_search_term_trigram")
        && index.contains("gin_trgm_ops")));
  }

  @Test
  void exactPrefixAndTrigramPredicatesProduceAnalyzablePlans() {
    createProduct("PLAN-1", Map.of("en", "Café beans"), category);
    var exact = explain("""
        select count(*) from catalog_search_term where tenant_id = ? and normalization_version = 1
          and kind = 'NAME' and normalized_text collate "C" = ?
        """, tenant, "café beans");
    var prefix = explain("""
        select count(*) from catalog_search_term where tenant_id = ? and normalization_version = 1
          and kind = 'NAME' and normalized_text collate "C" like ? escape '!'
        """, tenant, "café%");
    var fuzzy = explain("""
        select count(*) from catalog_search_term where tenant_id = ? and normalization_version = 1
          and kind = 'NAME' and (normalized_text collate "C") % ?
        """, tenant, "café beans");

    assertTrue(!exact.isEmpty());
    assertTrue(!prefix.isEmpty());
    assertTrue(!fuzzy.isEmpty());
  }

  @Test
  void ranksExactSkusAndNamesDeduplicatesBilingualTermsAndPagesRootAndVariantRows() {
    var product = createProduct("00042", Map.of("en", "Café beans", "ur", "کافی\u200cبین"), category);
    var variant = catalog.createVariant(product.id(), 0, UUID.randomUUID(),
        new VariantInput("00042-A", Map.of("size", "A"), unit));
    createProduct("LOOSE", Map.of("en", "Spare filter"), category);

    var productSku = search("00042", 20, null);
    assertEquals(1, productSku.items().size());
    assertEquals(MatchType.EXACT_PRODUCT_SKU, productSku.items().getFirst().matchType());
    assertEquals(variant.id(), productSku.items().getFirst().variants().getFirst().id());

    var variantSku = search("00042-A", 20, null);
    assertEquals(1, variantSku.items().size());
    assertEquals(MatchType.EXACT_VARIANT_SKU, variantSku.items().getFirst().matchType());

    var exactName = search("CAFÉ BEANS", 20, null);
    assertEquals(1, exactName.items().size());
    assertEquals(MatchType.EXACT_NAME, exactName.items().getFirst().matchType());
    assertEquals(variant.id(), exactName.items().getFirst().variants().getFirst().id());

    var prefix = search("café", 20, null);
    assertEquals(MatchType.NAME_PREFIX, prefix.items().stream().filter(item -> item.id().equals(product.id()))
        .findFirst().orElseThrow().matchType());
    assertTrue(search("il", 20, null).items().isEmpty());
    assertEquals(MatchType.NAME_PREFIX, search("sp", 20, null).items().getFirst().matchType());
    assertEquals(MatchType.NAME_SUBSTRING, search("pare", 20, null).items().getFirst().matchType());
    assertEquals(MatchType.NAME_FUZZY, search("spare filtter", 20, null).items().getFirst().matchType());

    var first = search(null, 1, null);
    assertEquals(1, first.items().size());
    assertTrue(first.nextCursor() != null);
    var second = search(null, 1, first.nextCursor());
    assertEquals(1, second.items().size());
    assertTrue(!first.items().getFirst().id().equals(second.items().getFirst().id()));
  }

  @Test
  void appliesExactClassificationFiltersBeforeRankingAndRejectsRevokedOrganizationAccess() {
    var otherCategory = catalog.createCategory(UUID.randomUUID(), new CategoryInput("Other", null, null));
    var wanted = createProduct("FILTER-1", Map.of("en", "Filterable item"), category);
    var excluded = createProduct("FILTER-2", Map.of("en", "Filterable item"), otherCategory.id());
    var filtered = queries.products(new Request("Filterable", "CATALOG", "DRAFT", category, null, null, 1, null));
    assertEquals(1, filtered.items().size());
    assertEquals(wanted.id(), filtered.items().getFirst().id());
    assertTrue(filtered.items().stream().noneMatch(item -> item.id().equals(excluded.id())));

    jdbc.sql("delete from access_role_permission where role_id in (select role_id from user_role_grant where user_id = ?)")
        .param(user).update();
    assertThrows(AccessDeniedException.class, () -> search("Filterable", 20, null));
  }

  @Test
  void transactionLocalSearchSettingsDoNotLeakBackIntoTheConnectionPool() {
    createProduct("SETTING-1", Map.of("en", "Search settings"), category);
    var timeoutBefore = jdbc.sql("select current_setting('statement_timeout')").query(String.class).single();
    var thresholdBefore = jdbc.sql("select current_setting('pg_trgm.similarity_threshold')").query(String.class).single();

    search("search", 20, null);

    assertEquals(timeoutBefore, jdbc.sql("select current_setting('statement_timeout')").query(String.class).single());
    assertEquals(thresholdBefore,
        jdbc.sql("select current_setting('pg_trgm.similarity_threshold')").query(String.class).single());
  }

  private CatalogModels.MutationResult createProduct(String sku, Map<String, String> names, UUID categoryId) {
    return catalog.createProduct(UUID.randomUUID(), new ProductInput(sku, names, "", categoryId,
        null, null, ProductType.STOCKED_GOOD));
  }

  private ProductDiscoveryPage search(String q, int limit, String cursor) {
    return queries.products(new Request(q, null, null, null, null, null, limit, cursor));
  }

  private List<String> explain(String sql, Object... parameters) {
    return jdbc.sql("explain (analyze, buffers, format text) " + sql).params(parameters).query(String.class).list();
  }

  private void authenticate() {
    SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor, null,
        List.of()));
  }
}
