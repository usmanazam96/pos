package db.migration;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Replace only the exact legacy draft-only predicates, preserving every other identity/FK constraint. */
public class V31__catalog_lifecycle_states extends BaseJavaMigration {
  @Override
  public void migrate(Context context) throws SQLException {
    var connection = context.getConnection();
    var product = legacyChecks(connection,"catalog_product",Set.of("STATUS='DRAFT'"));
    var variant = legacyChecks(connection,"catalog_variant",Set.of("STATUS='DRAFT'","VERSION=0","VERSION=CAST0ASBIGINT"));
    if (product.size() != 1 || variant.size() != 2) throw new SQLException("Expected exact draft catalog lifecycle checks");
    try (var statement = connection.createStatement()) {
      for (var check : product) statement.execute("alter table " + check.table() + " drop constraint " + quote(check.name()));
      for (var check : variant) statement.execute("alter table " + check.table() + " drop constraint " + quote(check.name()));
      statement.execute("alter table catalog_product add constraint ck_catalog_product_lifecycle_status check (status in ('DRAFT','ACTIVE','INACTIVE','DISCONTINUED'))");
      statement.execute("alter table catalog_variant add constraint ck_catalog_variant_lifecycle_status check (status in ('DRAFT','ACTIVE','INACTIVE','DISCONTINUED'))");
      statement.execute("alter table catalog_variant add constraint ck_catalog_variant_lifecycle_version check (version >= 0)");
    }
  }

  private static List<LegacyCheck> legacyChecks(Connection connection, String table, Set<String> clauses)
      throws SQLException {
    var checks = new ArrayList<LegacyCheck>();
    var storedTable = connection.getMetaData().storesUpperCaseIdentifiers() ? table.toUpperCase(Locale.ROOT) : table;
    try (var statement = connection.prepareStatement("""
        select tc.constraint_name, cc.check_clause
        from information_schema.table_constraints tc
        join information_schema.check_constraints cc
          on cc.constraint_catalog = tc.constraint_catalog
          and cc.constraint_schema = tc.constraint_schema and cc.constraint_name = tc.constraint_name
        where tc.table_schema = ? and tc.table_name = ? and tc.constraint_type = 'CHECK'
        """)) {
      statement.setString(1, connection.getSchema());
      statement.setString(2, storedTable);
      try (var result = statement.executeQuery()) {
        while (result.next()) {
          // PostgreSQL adds text casts; H2 quotes identifiers. Match only the complete old predicate.
          var clause = normalizeClause(result.getString("check_clause"));
          if (clauses.contains(clause)) {
            checks.add(new LegacyCheck(table, result.getString("constraint_name")));
          }
        }
      }
    }
    return List.copyOf(checks);
  }

  private static String normalizeClause(String clause) {
    var normalized = new StringBuilder();
    var parts = Pattern.compile("'(?:[^']|'')*'|[^']+").matcher(clause);
    while (parts.find()) {
      var part = parts.group();
      normalized.append(part.startsWith("'") ? part : part.toUpperCase(Locale.ROOT)
          .replaceAll("::(?:CHARACTER VARYING|TEXT)", "").replaceAll("[\\s()\"]", ""));
    }
    return normalized.toString();
  }

  private static String quote(String identifier) {
    return "\"" + identifier.replace("\"", "\"\"") + "\"";
  }

  private record LegacyCheck(String table, String name) {}
}
