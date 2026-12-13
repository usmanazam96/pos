package db.migration;

import com.pos.catalog.infrastructure.CatalogSearchRepository;
import com.pos.catalog.infrastructure.CatalogSearchRepository.SearchTerm;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

public class V15__backfill_catalog_search_terms extends BaseJavaMigration {

  private static final int PRODUCT_BATCH_SIZE = 100;
  private static final int INSERT_BATCH_SIZE = 500;
  private static final int MAX_VARIANTS_PER_PRODUCT = 200;

  @Override
  public void migrate(Context context) throws SQLException {
    var connection = context.getConnection();
    var pending = new ArrayList<SearchTerm>(INSERT_BATCH_SIZE);
    try (var insert = connection.prepareStatement(INSERT_SQL)) {
      UUID lastProductId = null;
      while (true) {
        var products = readProducts(connection, lastProductId);
        if (products.isEmpty()) { break; }
        var variants = readVariants(connection, products);
        for (var product : products) {
          var productVariants = variants.getOrDefault(product.id(), List.of());
          if (productVariants.size() > MAX_VARIANTS_PER_PRODUCT) {
            throw new SQLException("Catalog product variant bound exceeded during search backfill");
          }
          pending.addAll(CatalogSearchRepository.termsForProduct(product.tenantId(), product.id(), product.revision(),
              product.names(), productVariants));
          if (pending.size() >= INSERT_BATCH_SIZE) {
            insertBatch(insert, pending);
          }
        }
        lastProductId = products.getLast().id();
      }
      if (!pending.isEmpty()) { insertBatch(insert, pending); }
    }
  }

  private static List<Product> readProducts(Connection connection, UUID lastProductId) throws SQLException {
    var sql = lastProductId == null
        ? "select id, tenant_id, version, name_en, name_ur from catalog_product order by id limit ?"
        : "select id, tenant_id, version, name_en, name_ur from catalog_product where id > ? order by id limit ?";
    try (var statement = connection.prepareStatement(sql)) {
      if (lastProductId == null) { statement.setInt(1, PRODUCT_BATCH_SIZE); }
      else {
        statement.setObject(1, lastProductId);
        statement.setInt(2, PRODUCT_BATCH_SIZE);
      }
      try (var results = statement.executeQuery()) {
        var products = new ArrayList<Product>();
        while (results.next()) {
          var names = new TreeMap<String, String>();
          var english = results.getString("name_en");
          var urdu = results.getString("name_ur");
          if (english != null) { names.put("en", english); }
          if (urdu != null) { names.put("ur", urdu); }
          products.add(new Product(results.getObject("id", UUID.class),
              results.getObject("tenant_id", UUID.class), results.getLong("version"), Map.copyOf(names)));
        }
        return products;
      }
    }
  }

  private static Map<UUID, List<UUID>> readVariants(Connection connection, List<Product> products) throws SQLException {
    var placeholders = String.join(",", products.stream().map(ignored -> "?").toList());
    var sql = "select product_id, id from catalog_variant where product_id in (" + placeholders + ") order by product_id, id";
    var variants = new HashMap<UUID, List<UUID>>();
    try (var statement = connection.prepareStatement(sql)) {
      for (var index = 0; index < products.size(); index++) {
        statement.setObject(index + 1, products.get(index).id());
      }
      try (var results = statement.executeQuery()) {
        while (results.next()) {
          variants.computeIfAbsent(results.getObject("product_id", UUID.class), ignored -> new ArrayList<>())
              .add(results.getObject("id", UUID.class));
        }
      }
    }
    return variants;
  }

  private static void insertBatch(PreparedStatement insert, List<SearchTerm> terms) throws SQLException {
    for (var term : terms) {
      insert.setObject(1, term.tenantId());
      insert.setObject(2, term.productId());
      if (term.variantId() == null) { insert.setNull(3, java.sql.Types.OTHER); }
      else { insert.setObject(3, term.variantId()); }
      insert.setString(4, term.subjectKind());
      insert.setObject(5, term.subjectId());
      insert.setString(6, term.locale());
      insert.setString(7, term.displayText());
      insert.setString(8, term.normalizedText());
      insert.setLong(9, term.sourceRevision());
      insert.addBatch();
    }
    insert.executeBatch();
    terms.clear();
  }

  private static final String INSERT_SQL = """
      insert into catalog_search_term
        (tenant_id, product_id, variant_id, subject_kind, subject_id, locale, kind,
         display_text, normalized_text, normalization_version, source_revision)
      values (?, ?, ?, ?, ?, ?, 'NAME', ?, ?, 1, ?)
      """;

  private record Product(UUID id, UUID tenantId, long revision, Map<String, String> names) {}
}
