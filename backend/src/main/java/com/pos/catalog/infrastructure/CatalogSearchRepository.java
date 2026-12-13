package com.pos.catalog.infrastructure;

import com.pos.catalog.domain.CatalogSearchTextV1;
import com.pos.catalog.domain.CatalogValidationException;
import com.pos.catalog.application.CatalogModels.Variant;
import com.pos.catalog.application.CatalogSearchCursor.SortTuple;
import com.pos.catalog.application.CatalogSearchModels.MatchType;
import com.pos.catalog.application.CatalogSearchModels.ProductDiscoveryItem;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class CatalogSearchRepository {

  private static final String INSERT_SQL = """
      insert into catalog_search_term
        (tenant_id, product_id, variant_id, subject_kind, subject_id, locale, kind,
         display_text, normalized_text, normalization_version, source_revision)
      values (?, ?, ?, ?, ?, ?, 'NAME', ?, ?, 1, ?)
      """;

  private final JdbcTemplate jdbc;
  private final JsonMapper json;

  public CatalogSearchRepository(JdbcTemplate jdbc, JsonMapper json) {
    this.jdbc = jdbc;
    this.json = json;
  }

  public void replaceProductTerms(UUID tenantId, UUID productId, long sourceRevision,
      Map<String, String> names, List<UUID> variantIds) {
    jdbc.update("delete from catalog_search_term where tenant_id = ? and product_id = ?", tenantId, productId);
    insertTerms(termsForProduct(tenantId, productId, sourceRevision, names, variantIds));
  }

  public void insertTerms(List<SearchTerm> terms) {
    if (terms.isEmpty()) { return; }
    jdbc.batchUpdate(INSERT_SQL, terms, 500, (statement, term) -> {
      statement.setObject(1, term.tenantId());
      statement.setObject(2, term.productId());
      if (term.variantId() == null) { statement.setNull(3, Types.OTHER); }
      else { statement.setObject(3, term.variantId()); }
      statement.setString(4, term.subjectKind());
      statement.setObject(5, term.subjectId());
      statement.setString(6, term.locale());
      statement.setString(7, term.displayText());
      statement.setString(8, term.normalizedText());
      statement.setLong(9, term.sourceRevision());
    });
  }

  public List<SearchRow> search(UUID tenantId, String normalizedQuery, String skuIdentity, String partNumberQuery,
      UUID categoryId, UUID manufacturerId, UUID brandId, int limit, SortTuple after) {
    var sql = new StringBuilder("""
        with search_input as (
          select ?::text as query_text, ?::text as sku_identity, ?::text as prefix_pattern, ?::text as substring_pattern,
                 ?::text as part_query, ?::text as part_prefix
        ), filtered_products as (
          select p.* from catalog_product p where p.tenant_id = ? and p.status = 'DRAFT'
        """);
    var parameters = new ArrayList<Object>();
    parameters.add(normalizedQuery);
    parameters.add(skuIdentity);
    parameters.add(likePattern(normalizedQuery) + "%");
    parameters.add("%" + likePattern(normalizedQuery) + "%");
    parameters.add(partNumberQuery);
    parameters.add(likePattern(partNumberQuery) + "%");
    parameters.add(tenantId);
    if (categoryId != null) { sql.append(" and p.category_id = ?"); parameters.add(categoryId); }
    if (manufacturerId != null) { sql.append(" and p.manufacturer_id = ?"); parameters.add(manufacturerId); }
    if (brandId != null) { sql.append(" and p.brand_id = ?"); parameters.add(brandId); }
    sql.append("""
        ), term_keys as (
          select st.tenant_id, st.product_id, st.subject_kind, st.subject_id,
                 min(st.normalized_text collate "C") as sort_name_key
          from catalog_search_term st join filtered_products p
            on p.tenant_id = st.tenant_id and p.id = st.product_id
          where st.normalization_version = 1 and st.kind = 'NAME'
          group by st.tenant_id, st.product_id, st.subject_kind, st.subject_id
        ), raw_candidates as (
        """);
    appendProductSkuCandidates(sql);
    sql.append(" union all ");
    appendVariantSkuCandidates(sql);
    sql.append(" union all ");
    if (normalizedQuery.isBlank()) { appendBrowseCandidates(sql); }
    else {
      appendNameCandidates(sql, normalizedQuery.codePointCount(0, normalizedQuery.length()) >= 3);
      sql.append(" union all ");
      appendAliasCandidates(sql);
      sql.append(" union all ");
      appendPartNumberCandidates(sql);
    }
    sql.append("""
        ), ranked_candidates as (
          select raw_candidates.*,
            row_number() over (
              partition by product_id, subject_kind, subject_id
              order by match_class, similarity_score desc, sort_name_key collate "C",
                case when match_type in ('EXACT_PART_NUMBER','PART_NUMBER_PREFIX') then 2
                     when match_type in ('EXACT_ALIAS','ALIAS_PREFIX') then 1 else 0 end,
                product_id, subject_id, subject_kind collate "C"
            ) as subject_rank
          from raw_candidates
        )
        select * from ranked_candidates where subject_rank = 1
        """);
    if (after != null) { appendAfterTuple(sql, parameters, after); }
    sql.append(" order by match_class, similarity_score desc, sort_name_key collate \"C\", product_id, subject_id, subject_kind collate \"C\" limit ?");
    parameters.add(limit);
    return jdbc.query(sql.toString(), (rs, row) -> mapSearchRow(rs), parameters.toArray());
  }

  private static void appendProductSkuCandidates(StringBuilder sql) {
    sql.append("""
        select
        """).append(ROW_FIELDS).append("""
          case when v.id is null then 'PRODUCT' else 'VARIANT' end as subject_kind,
          coalesce(v.id, p.id) as subject_id, 'EXACT_PRODUCT_SKU' as match_type, 1 as match_class,
          0 as similarity_score, coalesce(tk.sort_name_key, '') collate "C" as sort_name_key
        from filtered_products p cross join search_input si
        left join catalog_variant v on v.tenant_id = p.tenant_id and v.product_id = p.id and v.status = 'DRAFT'
        left join term_keys tk on tk.tenant_id = p.tenant_id and tk.product_id = p.id
          and tk.subject_id = coalesce(v.id, p.id)
          and tk.subject_kind = case when v.id is null then 'PRODUCT' else 'VARIANT' end
        where si.sku_identity is not null and p.normalized_sku = si.sku_identity
        """);
  }

  private static void appendAliasCandidates(StringBuilder sql) {
    sql.append("select ").append(ROW_FIELDS).append("""
          case when v.id is null then 'PRODUCT' else 'VARIANT' end as subject_kind,
          coalesce(v.id, p.id) as subject_id,
          case when a.normalized_text collate "C" = si.query_text then 'EXACT_ALIAS' else 'ALIAS_PREFIX' end as match_type,
          case when a.normalized_text collate "C" = si.query_text then 3 else 4 end as match_class,
          0 as similarity_score, a.normalized_text collate "C" as sort_name_key
        from catalog_product_search_alias a join filtered_products p
          on p.tenant_id = a.tenant_id and p.id = a.product_id
        cross join search_input si
        left join catalog_variant v on v.tenant_id = p.tenant_id and v.product_id = p.id and v.status = 'DRAFT'
        where a.normalization_version = 1 and si.query_text <> ''
          and (a.normalized_text collate "C" = si.query_text
            or a.normalized_text collate "C" like si.prefix_pattern escape '!')
        """);
  }

  private static void appendPartNumberCandidates(StringBuilder sql) {
    sql.append("select ").append(ROW_FIELDS).append("""
          'VARIANT' as subject_kind, v.id as subject_id,
          case when d.manufacturer_part_number collate "C" = si.part_query then 'EXACT_PART_NUMBER' else 'PART_NUMBER_PREFIX' end as match_type,
          case when d.manufacturer_part_number collate "C" = si.part_query then 3 else 4 end as match_class,
          0 as similarity_score, d.manufacturer_part_number collate "C" as sort_name_key
        from catalog_variant_descriptive_details d join catalog_variant v
          on v.tenant_id = d.tenant_id and v.id = d.variant_id and v.status = 'DRAFT'
        join filtered_products p on p.tenant_id = v.tenant_id and p.id = v.product_id
        cross join search_input si
        where si.part_query <> '' and d.manufacturer_part_number <> ''
          and (d.manufacturer_part_number collate "C" = si.part_query
            or d.manufacturer_part_number collate "C" like si.part_prefix escape '!')
        """);
  }

  private static void appendVariantSkuCandidates(StringBuilder sql) {
    sql.append("""
        select
        """).append(ROW_FIELDS).append("""
          'VARIANT' as subject_kind, v.id as subject_id, 'EXACT_VARIANT_SKU' as match_type, 2 as match_class,
          0 as similarity_score, coalesce(tk.sort_name_key, '') collate "C" as sort_name_key
        from filtered_products p join catalog_variant v
          on v.tenant_id = p.tenant_id and v.product_id = p.id and v.status = 'DRAFT'
        cross join search_input si
        left join term_keys tk on tk.tenant_id = p.tenant_id and tk.product_id = p.id
          and tk.subject_kind = 'VARIANT' and tk.subject_id = v.id
        where si.sku_identity is not null and v.normalized_sku = si.sku_identity
        """);
  }

  private static void appendBrowseCandidates(StringBuilder sql) {
    sql.append("""
        select
        """).append(ROW_FIELDS).append("""
          case when v.id is null then 'PRODUCT' else 'VARIANT' end as subject_kind,
          coalesce(v.id, p.id) as subject_id, 'BROWSE' as match_type, 7 as match_class,
          0 as similarity_score, tk.sort_name_key as sort_name_key
        from filtered_products p
        left join catalog_variant v on v.tenant_id = p.tenant_id and v.product_id = p.id and v.status = 'DRAFT'
        join term_keys tk on tk.tenant_id = p.tenant_id and tk.product_id = p.id
          and tk.subject_id = coalesce(v.id, p.id)
          and tk.subject_kind = case when v.id is null then 'PRODUCT' else 'VARIANT' end
        """);
  }

  private static void appendNameCandidates(StringBuilder sql, boolean fuzzy) {
    var exact = "st.normalized_text collate \"C\" = si.query_text";
    var prefix = "st.normalized_text collate \"C\" like si.prefix_pattern escape '!'";
    var substring = "st.normalized_text collate \"C\" like si.substring_pattern escape '!'";
    var fuzzyMatch = "(st.normalized_text collate \"C\") % si.query_text";
    var matchType = "case when " + exact + " then 'EXACT_NAME' when " + prefix + " then 'NAME_PREFIX'"
        + (fuzzy ? " when " + substring + " then 'NAME_SUBSTRING' else 'NAME_FUZZY' end" : " else 'NAME_PREFIX' end");
    var matchClass = "case when " + exact + " then 3 when " + prefix + " then 4"
        + (fuzzy ? " when " + substring + " then 5 else 6 end" : " else 4 end");
    var matches = exact + " or " + prefix + (fuzzy ? " or " + substring + " or " + fuzzyMatch : "");
    sql.append("""
        select
        """).append(ROW_FIELDS).append("""
          st.subject_kind as subject_kind, st.subject_id as subject_id,
        """).append(matchType).append(" as match_type, ").append(matchClass)
        .append(" as match_class, ")
        .append(fuzzy ? "case when " + fuzzyMatch + " then round(similarity(st.normalized_text, si.query_text) * 1000000)::integer else 0 end"
            : "0")
        .append(" as similarity_score, st.normalized_text collate \"C\" as sort_name_key ")
        .append(" from catalog_search_term st join filtered_products p")
        .append(" on p.tenant_id = st.tenant_id and p.id = st.product_id ")
        .append(" cross join search_input si left join catalog_variant v")
        .append(" on st.subject_kind = 'VARIANT' and v.tenant_id = st.tenant_id")
        .append(" and v.product_id = st.product_id and v.id = st.variant_id and v.status = 'DRAFT'")
        .append(" where st.normalization_version = 1 and st.kind = 'NAME' and si.query_text <> ''")
        .append(" and ((st.subject_kind = 'PRODUCT' and st.subject_id = p.id and st.variant_id is null")
        .append(" and not exists (select 1 from catalog_variant child where child.tenant_id = p.tenant_id")
        .append(" and child.product_id = p.id and child.status = 'DRAFT'))")
        .append(" or (st.subject_kind = 'VARIANT' and st.subject_id = st.variant_id and v.id is not null))")
        .append(" and (").append(matches).append(")");
  }

  private static void appendAfterTuple(StringBuilder sql, List<Object> parameters, SortTuple tuple) {
    sql.append(" and (")
        .append("match_class > ?")
        .append(" or (match_class = ? and similarity_score < ?)")
        .append(" or (match_class = ? and similarity_score = ? and sort_name_key collate \"C\" > ?)")
        .append(" or (match_class = ? and similarity_score = ? and sort_name_key collate \"C\" = ? and product_id > ?)")
        .append(" or (match_class = ? and similarity_score = ? and sort_name_key collate \"C\" = ? and product_id = ? and subject_id > ?)")
        .append(" or (match_class = ? and similarity_score = ? and sort_name_key collate \"C\" = ? and product_id = ? and subject_id = ? and subject_kind collate \"C\" > ?))");
    parameters.add(tuple.matchClass());
    parameters.add(tuple.matchClass()); parameters.add(tuple.similarityScore());
    parameters.add(tuple.matchClass()); parameters.add(tuple.similarityScore()); parameters.add(tuple.sortNameKey());
    parameters.add(tuple.matchClass()); parameters.add(tuple.similarityScore()); parameters.add(tuple.sortNameKey());
    parameters.add(tuple.productId());
    parameters.add(tuple.matchClass()); parameters.add(tuple.similarityScore()); parameters.add(tuple.sortNameKey());
    parameters.add(tuple.productId()); parameters.add(tuple.subjectId());
    parameters.add(tuple.matchClass()); parameters.add(tuple.similarityScore()); parameters.add(tuple.sortNameKey());
    parameters.add(tuple.productId()); parameters.add(tuple.subjectId()); parameters.add(tuple.subjectKind());
  }

  private SearchRow mapSearchRow(java.sql.ResultSet rs) throws java.sql.SQLException {
    var names = new HashMap<String, String>();
    if (rs.getString("name_en") != null) { names.put("en", rs.getString("name_en")); }
    if (rs.getString("name_ur") != null) { names.put("ur", rs.getString("name_ur")); }
    var productId = rs.getObject("product_id", UUID.class);
    var variantId = rs.getObject("variant_id", UUID.class);
    var variants = variantId == null ? List.<Variant>of() : List.of(new Variant(variantId, productId,
        rs.getString("variant_sku"), attributes(rs.getString("variant_attributes")),
        rs.getObject("base_unit_id", UUID.class), rs.getString("variant_status"), rs.getLong("variant_version")));
    var item = new ProductDiscoveryItem(productId, rs.getString("sku"), names, rs.getString("product_status"),
        ProductType.valueOf(rs.getString("product_type")), rs.getObject("category_id", UUID.class),
        rs.getObject("manufacturer_id", UUID.class), rs.getObject("brand_id", UUID.class), variants,
        MatchType.valueOf(rs.getString("match_type")));
    var tuple = new SortTuple(rs.getInt("match_class"), rs.getInt("similarity_score"),
        rs.getString("sort_name_key"), productId, rs.getObject("subject_id", UUID.class), rs.getString("subject_kind"));
    return new SearchRow(item, tuple);
  }

  private Map<String, String> attributes(String jsonText) {
    var attributes = new HashMap<String, String>();
    json.readTree(jsonText).properties().forEach(entry -> attributes.put(entry.getKey(), entry.getValue().asString()));
    return Map.copyOf(attributes);
  }

  private static String likePattern(String value) {
    return value.replace("!", "!!").replace("%", "!%").replace("_", "!_");
  }

  public static List<SearchTerm> termsForProduct(UUID tenantId, UUID productId, long sourceRevision,
      Map<String, String> names, List<UUID> variantIds) {
    if (tenantId == null || productId == null || sourceRevision < 0 || names == null || names.isEmpty()
        || variantIds == null) {
      throw new CatalogValidationException("INVALID_CATALOG_INPUT");
    }
    var orderedNames = new TreeMap<>(names);
    if (orderedNames.keySet().stream().anyMatch(locale -> !locale.equals("en") && !locale.equals("ur"))) {
      throw new CatalogValidationException("INVALID_CATALOG_INPUT");
    }
    var subjects = variantIds.isEmpty() ? List.of(new Subject("PRODUCT", productId, null))
        : variantIds.stream().map(id -> new Subject("VARIANT", id, id)).toList();
    var terms = new ArrayList<SearchTerm>(subjects.size() * orderedNames.size());
    for (var subject : subjects) {
      orderedNames.forEach((locale, displayText) -> {
        var normalized = CatalogSearchTextV1.normalize(displayText);
        if (normalized.isEmpty()) { throw new CatalogValidationException("INVALID_CATALOG_INPUT"); }
        terms.add(new SearchTerm(tenantId, productId, subject.variantId(), subject.kind(), subject.id(), locale,
            displayText, normalized, sourceRevision));
      });
    }
    return List.copyOf(terms);
  }

  public record SearchTerm(UUID tenantId, UUID productId, UUID variantId, String subjectKind,
      UUID subjectId, String locale, String displayText, String normalizedText, long sourceRevision) {}

  public record SearchRow(ProductDiscoveryItem item, SortTuple sortTuple) {}

  private record Subject(String kind, UUID id, UUID variantId) {}

  private static final String ROW_FIELDS = """
      p.id as product_id, p.sku as sku, p.name_en as name_en, p.name_ur as name_ur, p.status as product_status,
      p.product_type as product_type, p.category_id as category_id, p.manufacturer_id as manufacturer_id,
      p.brand_id as brand_id, v.id as variant_id, v.sku as variant_sku, v.attributes as variant_attributes,
      v.base_unit_id as base_unit_id, v.status as variant_status, v.version as variant_version,
      """;
}
